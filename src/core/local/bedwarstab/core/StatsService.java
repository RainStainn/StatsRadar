package local.bedwarstab.core;

import com.google.gson.*;
import java.io.*;
import java.net.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.LongSupplier;
import local.bedwarstab.config.ColumnOrder;
import local.bedwarstab.config.DisplaySettings;
import local.bedwarstab.config.DisplaySettings.Category;

/** API calls happen exclusively on a daemon worker, never in the render loop. */
public final class StatsService implements AutoCloseable {
    private static final long[] WIN_COLORS = {150, 300, 450, 1500, 2250, 4500, 7500, 15000, 30000};
    private static final long[] FINAL_DEATH_COLORS = {500, 1000, 2500, 5000, 7500, 15000, 25000, 50000, 100000};
    private static final long[] BED_COLORS = {250, 500, 1250, 2500, 3750, 7500, 12500, 25000, 50000};
    private static final String[] TIER_COLORS = {"§f", "§a", "§2", "§e", "§6", "§c", "§4", "§d", "§5"};
    private volatile String hypixelKey;
    private volatile String denickerKey, trickApiKey;
    private volatile String mode;
    private final Path settingsRoot;
    private volatile DisplaySettings display;
    private final ScheduledExecutorService worker;
    private final ThreadPoolExecutor hypixelRequests;
    private final ThreadPoolExecutor nickRequests;
    private final Map<String, NickTabEntry> nickTabCache = new HashMap<String, NickTabEntry>();
    private final Object denickerPace = new Object(), trickPace = new Object();
    private long nextDenickerRequest, nextTrickRequest;
    private final ListState[] lists = new ListState[Blacklists.Provider.values().length];
    private final boolean scheduled;
    private final LinkedHashMap<UUID, Entry> cache = new LinkedHashMap<>(64, .75f, true);
    private final LinkedBlockingQueue<UUID> queue = new LinkedBlockingQueue<>(512);
    private final Gate hypixel = new Gate();
    private volatile boolean closed;
    private long nextCredentialCheck;
    private final Transport transport;
    private final LongSupplier clock;
    private final Set<HttpURLConnection> connections = ConcurrentHashMap.newKeySet();
    @FunctionalInterface interface Transport {
        Reply fetch(String address, String header, String key);
        default Reply post(String address, String header, String key, String json) { return fetch(address, header, key); }
    }

    /**
     * Per-provider pacing. {@code remaining}/{@code resetAt} come from the provider's own RateLimit headers;
     * -1 means the provider does not send them, and a fixed interval is used instead.
     */
    static final class Gate { volatile long until; long nextRequestAt; volatile boolean invalidKey; int remaining = -1; long resetAt; }
    /** Below this many requests left in the provider's window, the rest is spread evenly until the reset. */
    static final int QUOTA_RESERVE = 10;
    /** Lobby alert thresholds (settings alertStars / alertFkdr); a player must be strictly above one of them. */
    static final long DEFAULT_ALERT_STARS = 400, DEFAULT_ALERT_FKDR_HUNDREDTHS = 500;
    private volatile long alertStars = DEFAULT_ALERT_STARS, alertFkdrHundredths = DEFAULT_ALERT_FKDR_HUNDREDTHS;
    /** One blacklist with its own key, pace and workers, so a slow or broken one never holds up the others. */
    private static final class ListState {
        final Blacklists.Provider provider; final Gate gate = new Gate(); final ThreadPoolExecutor requests;
        volatile String credential = ""; volatile boolean on = true;
        ListState(final Blacklists.Provider provider) {
            this.provider = provider;
            // With several players per request, one worker is enough and never asks for a player twice.
            int workers = provider.batch() > 1 ? 1 : 2;
            requests = new ThreadPoolExecutor(workers, workers, 0, TimeUnit.MILLISECONDS, new ArrayBlockingQueue<>(32),
                r -> { Thread thread = new Thread(r, "BedwarsTab-" + provider.title); thread.setDaemon(true); return thread; });
        }
        boolean active() { return on && (!credential.isEmpty() || !provider.needsKey()); }
    }
    static final class Entry {
        volatile String bw = "§8BW:…";
        /** Per blacklist, guarded by the cache lock: last answer (null while loading) and when to ask again. */
        final Blacklists.Result[] lists = new Blacklists.Result[Blacklists.Provider.values().length];
        final long[] listDue = new long[lists.length];
        ParsedStats stats;
        volatile long statsDue, seen = System.currentTimeMillis();
        boolean queued;
        /** Asked for by an alert or a lookup, so it loads even when its Tab columns are hidden. */
        boolean alertWanted, listWanted;
        int pendingRequests;
    }
    public StatsService(Path root) throws IOException {
        this(root, null, System::currentTimeMillis, true);
    }
    StatsService(Path root, Transport transport, LongSupplier clock, boolean schedule) throws IOException {
        this.settingsRoot = root;
        this.clock = clock;
        this.scheduled = schedule;
        this.transport = transport != null ? transport : new Transport() {
            @Override public Reply fetch(String address, String header, String key) { return StatsService.this.fetch(address, header, key, null); }
            @Override public Reply post(String address, String header, String key, String json) { return StatsService.this.fetch(address, header, key, json); }
        };
        Properties p = DisplaySettings.read(root);
        hypixelKey = p.getProperty("hypixelKey", "").trim();
        denickerKey = p.getProperty("denickerKey", "").trim();
        trickApiKey = p.getProperty("trickApiKey", "").trim();
        mode = validMode(p.getProperty("mode", "overall"));
        applyAlertThresholds(p);
        display = DisplaySettings.from(p);
        worker = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "BedwarsTab-API"); thread.setDaemon(true); return thread;
        });
        for (Blacklists.Provider provider : Blacklists.Provider.values()) {
            ListState list = lists[provider.ordinal()] = new ListState(provider);
            list.credential = provider.key(p);
            list.on = Boolean.parseBoolean(p.getProperty(provider.toggle, "true"));
        }
        // Separate workers per provider: a request waiting for a blacklist's slower pace never holds up Hypixel stats.
        hypixelRequests = new ThreadPoolExecutor(4, 4, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(32), r -> { Thread thread = new Thread(r, "BedwarsTab-Hypixel"); thread.setDaemon(true); return thread; });
        nickRequests = new ThreadPoolExecutor(4, 4, 0, TimeUnit.MILLISECONDS,
            new ArrayBlockingQueue<>(32), r -> { Thread thread = new Thread(r, "StatsRadar-Denick"); thread.setDaemon(true); return thread; });
        if (schedule) worker.scheduleWithFixedDelay(this::dispatch, 100, 100, TimeUnit.MILLISECONDS);
    }
    static String validMode(String value) {
        return Arrays.asList("overall", "eight_one", "eight_two", "four_three", "four_four", "two_four").contains(value) ? value : "overall";
    }
    public String suffix(UUID uuid) {
        synchronized (cache) {
            DisplaySettings selected = display;
            if (closed || !selected.any()) return "";
            Entry entry = cache.get(uuid);
            if (entry == null) {
                if (cache.size() >= 512) { Iterator<UUID> iterator = cache.keySet().iterator(); iterator.next(); iterator.remove(); }
                entry = new Entry(); cache.put(uuid, entry);
            }
            long now = clock.getAsLong(); entry.seen = now;
            if (!entry.queued && ((selected.anyStats() && now >= entry.statsDue) ||
                (selected.enabled(Category.BLACKLIST) && listsDue(entry, now)))) entry.queued = queue.offer(uuid);
            return " §8│ " + (selected.anyStats() ? entry.bw : "") +
                (selected.enabled(Category.BLACKLIST) ? " §8BL:" + blacklistCell(entry) : "") + "§r";
        }
    }
    private boolean listsDue(Entry entry, long now) {
        for (ListState list : lists) if (list.active() && now >= entry.listDue[list.provider.ordinal()]) return true;
        return false;
    }
    private String blacklistCell(Entry entry) {
        boolean[] active = new boolean[lists.length];
        for (int i = 0; i < lists.length; i++) active[i] = lists[i].active();
        return Blacklists.cell(entry.lists, active);
    }
    /** Request Bedwars counters and blacklist tags for a chat message, even when their tab columns are hidden. */
    void requestAlertStats(UUID uuid) {
        if (uuid == null || uuid.version() != 4) return;
        synchronized (cache) {
            if (closed) return;
            Entry entry = cache.get(uuid);
            if (entry == null) {
                if (cache.size() >= 512) { Iterator<UUID> iterator = cache.keySet().iterator(); iterator.next(); iterator.remove(); }
                entry = new Entry(); cache.put(uuid, entry);
            }
            long now = clock.getAsLong();
            entry.seen = now;
            entry.alertWanted = entry.listWanted = true;
            if (!entry.queued && ((entry.stats == null && entry.statsDue != Long.MAX_VALUE && now >= entry.statsDue) || listsDue(entry, now)))
                entry.queued = queue.offer(uuid);
        }
    }
    // ---------- cheater alert and /statsbw ----------
    long now() { return clock.getAsLong(); }
    /** Name to UUID, for players who are not in the Tab list. Mojang's public service; no key is sent. */
    Reply profile(String name) { return transport.fetch("https://api.mojang.com/users/profiles/minecraft/" + name, "", ""); }
    /** Query both documented nick databases. The keys are read from local settings and never included in URLs. */
    NickReply denick(String nick) {
        String dKey = denickerKey, tKey = trickApiKey;
        Reply d = dKey.isEmpty() ? new Reply(-1, "", "", "", "") : pacedFetch(denickerPace, true,
            "https://denicker.dpdns.org/nick?nick=" + encode(nick) + "&sources=any", "x-api-key", dKey);
        Reply t = tKey.isEmpty() ? new Reply(-1, "", "", "", "") : trickFetch(
            "https://trickapi.duckdns.org/api/findnickVIP?search=" + encode(nick) + "&limit=1");
        NickMatch match = parseNick(d, true, nick);
        if (match == null) match = parseNick(t, false, nick);
        return new NickReply(match, d.code, t.code);
    }
    /** Filtered search using an observed stat or cosmetic, like the data collection in Sunflower's Denick plugin. */
    NickReply denickByEvidence(String nick, String filter, String value) {
        if (trickApiKey.isEmpty()) return new NickReply(null, -1, -1);
        Reply reply = trickFetch("https://trickapi.duckdns.org/api/bw-denick?time_range=60&recently_online=true&"
            + encode(filter) + "=" + encode(value));
        if (reply.code != 200) return new NickReply(null, -1, reply.code);
        try {
            JsonObject root = JsonParser.parseString(reply.body).getAsJsonObject();
            JsonArray players = root.getAsJsonArray("players");
            if (players == null) return new NickReply(null, -1, 200);
            for (JsonElement element : players) {
                JsonObject row = element.getAsJsonObject();
                String shown = string(row, "player_name"), id = string(row, "uuid");
                if (!shown.equalsIgnoreCase(nick)) continue;
                UUID uuid = parseUuid(id);
                if (uuid == null) return new NickReply(new NickMatch(shown, "", null, null, null, ""), -1, 200);
                String realName = playerDataName(uuid);
                Long finals = null;
                String killMessage = "";
                JsonObject stats = bwOverall(uuid);
                if (stats != null) finals = optionalNumber(stats, "final_kills");
                JsonObject cosmetics = bwActiveCosmetics(uuid);
                if (cosmetics != null) {
                    killMessage = string(cosmetics, "killmessages");
                    if (killMessage.isEmpty()) killMessage = string(cosmetics, "kill_messages");
                }
                return new NickReply(new NickMatch(shown, realName, uuid, finals, stats == null ? null : optionalNumber(stats, "final_deaths"), killMessage), -1, 200);
            }
            return new NickReply(null, -1, 200);
        } catch (RuntimeException ignored) { return new NickReply(null, -1, 200); }
    }
    private Reply trickFetch(String address) {
        String key = trickApiKey;
        return key.isEmpty() ? new Reply(-1, "", "", "", "") : pacedFetch(trickPace, false, address, "API-Key", key);
    }
    private String playerDataName(UUID uuid) {
        Reply reply = trickFetch("https://trickapi.duckdns.org/api/player-data?search=" + uuid.toString().replace("-", ""));
        if (reply.code != 200) return "";
        try {
            JsonObject root = JsonParser.parseString(reply.body).getAsJsonObject();
            JsonArray rows = root.getAsJsonArray("data");
            if (rows != null) for (JsonElement element : rows) {
                JsonObject row = element.getAsJsonObject();
                String name = string(row, "name");
                if (uuid.equals(parseUuid(string(row, "uuid"))) && name.matches("[A-Za-z0-9_]{1,16}")) return name;
            }
        } catch (RuntimeException ignored) { }
        return "";
    }
    private JsonObject bwOverall(UUID uuid) {
        Reply reply = trickFetch("https://trickapi.duckdns.org/api/bw-stats/" + uuid.toString().replace("-", ""));
        if (reply.code != 200) return null;
        try {
            JsonObject root = JsonParser.parseString(reply.body).getAsJsonObject();
            JsonArray rows = root.getAsJsonArray("data");
            if (rows == null || rows.size() == 0) return null;
            JsonObject stats = rows.get(0).getAsJsonObject().getAsJsonObject("stats");
            return stats == null ? null : stats.getAsJsonObject("overall");
        } catch (RuntimeException ignored) { return null; }
    }
    private JsonObject bwActiveCosmetics(UUID uuid) {
        Reply reply = trickFetch("https://trickapi.duckdns.org/api/bw-cosmetics/" + uuid.toString().replace("-", ""));
        if (reply.code != 200) return null;
        try {
            JsonObject root = JsonParser.parseString(reply.body).getAsJsonObject();
            JsonArray rows = root.getAsJsonArray("data");
            return rows == null || rows.size() == 0 ? null : rows.get(0).getAsJsonObject().getAsJsonObject("active");
        } catch (RuntimeException ignored) { return null; }
    }
    private static UUID parseUuid(String id) {
        if (id == null) return null;
        String compact = id.replace("-", "");
        if (!compact.matches("[0-9a-fA-F]{32}")) return null;
        try { return UUID.fromString(compact.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5")); }
        catch (IllegalArgumentException ignored) { return null; }
    }
    private static String string(JsonObject object, String key) {
        JsonElement value = object.get(key);
        return value == null || !value.isJsonPrimitive() || value.getAsJsonPrimitive().isJsonNull() ? "" : value.getAsString();
    }
    private static Long optionalNumber(JsonObject object, String key) {
        JsonElement value = object.get(key);
        try { return value == null || !value.isJsonPrimitive() ? null : value.getAsLong(); }
        catch (RuntimeException ignored) { return null; }
    }
    private Reply pacedFetch(Object gate, boolean first, String address, String header, String key) {
        synchronized (gate) {
            // Checked again after waiting: several nicks may wait at once and must not leave together.
            for (long wait; !closed && (wait = (first ? nextDenickerRequest : nextTrickRequest) - clock.getAsLong()) > 0; ) try { gate.wait(wait); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return new Reply(0, "", "", "", ""); }
            if (closed) return new Reply(0, "", "", "", "");
            if (first) nextDenickerRequest = clock.getAsLong() + 10000; else nextTrickRequest = clock.getAsLong() + 10000;
        }
        return transport.fetch(address, header, key);
    }
    /** Maps an in-game nick asynchronously; the render thread only reads this small cache. */
    UUID nickUuid(String nick) {
        if (nick == null || !nick.matches("[A-Za-z0-9_]{1,16}")) return null;
        String key = nick.toLowerCase(Locale.ROOT); long now = clock.getAsLong();
        synchronized (nickTabCache) {
            NickTabEntry entry = nickTabCache.get(key);
            if (entry != null && (entry.match != null || now < entry.retryAt)) return entry.match == null ? null : entry.match.uuid;
            if (entry == null && nickTabCache.size() >= 512) return null;
            if (entry == null) { entry = new NickTabEntry(); nickTabCache.put(key, entry); }
            entry.retryAt = Long.MAX_VALUE;
            final NickTabEntry target = entry;
            try { nickRequests.execute(() -> {
                NickReply result = denick(nick);
                synchronized (nickTabCache) {
                    if (closed) return;
                    target.match = result.match;
                    target.retryAt = result.match == null ? clock.getAsLong() + 120000 : Long.MAX_VALUE;
                }
            }); } catch (RejectedExecutionException e) { entry.retryAt = now + 30000; }
            return null;
        }
    }
    private static final class NickTabEntry { NickMatch match; long retryAt; }
    private static String encode(String value) { try { return java.net.URLEncoder.encode(value, "UTF-8"); } catch (Exception e) { return value; } }
    private static NickMatch parseNick(Reply reply, boolean denicker, String nick) {
        if (reply.code != 200) return null;
        try {
            JsonObject root = JsonParser.parseString(reply.body).getAsJsonObject();
            JsonArray rows = root.getAsJsonArray(denicker ? "nicks" : "data");
            if (rows == null) return null;
            for (JsonElement element : rows) {
                JsonObject row = element.getAsJsonObject();
                String shown = row.get("nick").getAsString();
                String real = row.get(denicker ? "username" : "realIGN").getAsString();
                String id = row.get("uuid").getAsString().replace("-", "");
                if (!shown.equalsIgnoreCase(nick) || !real.matches("[A-Za-z0-9_]{1,16}")) continue;
                UUID uuid = parseUuid(id);
                if (uuid == null || uuid.version() == 4) return new NickMatch(shown, real, uuid, null, null, "");
            }
        } catch (RuntimeException ignored) { }
        return null;
    }
    static final class NickMatch {
        final String nick, name, killMessage; final UUID uuid; final Long finals, finalDeaths;
        NickMatch(String nick, String name, UUID uuid, Long finals, Long finalDeaths, String killMessage) {
            this.nick = nick; this.name = name; this.uuid = uuid; this.finals = finals; this.finalDeaths = finalDeaths; this.killMessage = killMessage;
        }
    }
    static final class NickReply { final NickMatch match; final int denickerCode, trickCode; NickReply(NickMatch match, int denickerCode, int trickCode) { this.match = match; this.denickerCode = denickerCode; this.trickCode = trickCode; } }
    /**
     * Chat line for a player at least one blacklist reports for cheating, with stats and all tags. Null while that is
     * not known yet (also after a temporary error, which is asked again); "" when there is nothing to report.
     */
    String cheaterLine(UUID uuid, String coloredName) {
        if (uuid == null || uuid.version() != 4) return "";
        synchronized (cache) {
            Entry entry = cache.get(uuid);
            boolean cheater = false, open = false;
            for (ListState list : lists) {
                if (!list.active()) continue;
                Blacklists.Result result = entry == null ? null : entry.lists[list.provider.ordinal()];
                if (result == null || (result.error != null && entry.listDue[list.provider.ordinal()] != Long.MAX_VALUE)) open = true;
                else if (result.tags.containsKey(Blacklists.Kind.CHEAT)) cheater = true;
            }
            if (!cheater) return open ? null : "";
            String state = alertState(uuid);
            if (state.equals("pending")) return null;
            AlertStats stats = alertStats(uuid);
            return CHAT_PREFIX + coloredName + (stats == null ? "" : " " + stats.coloredText()) + " §cis blacklisted: " + blacklistCell(entry);
        }
    }
    /** Like requestAlertStats; a new lookup first drops an answer that is due for a refresh. */
    void requestLookup(UUID uuid, boolean first) {
        synchronized (cache) {
            Entry entry = cache.get(uuid);
            if (first && entry != null && !entry.queued && entry.pendingRequests <= 0 && clock.getAsLong() >= entry.statsDue) cache.remove(uuid);
            requestAlertStats(uuid);
        }
    }
    /** The answer to /statsbw, or null while something is still loading; {@code late} answers with what is there. */
    List<String> lookupLines(UUID uuid, String coloredName, boolean late) {
        synchronized (cache) {
            Entry entry = cache.get(uuid);
            String state = alertState(uuid);
            if (!late && (entry == null || state.equals("pending") || listsDue(entry, clock.getAsLong()))) return null;
            List<String> lines = new ArrayList<>();
            if (entry != null && state.equals("ready")) {
                lines.add(CHAT_PREFIX + entry.stats.fields.get(Category.STARS) + " " + coloredName);
                lines.add(CHAT_PREFIX + statList(entry.stats, Category.FKDR, Category.WLR, Category.BBLR, Category.KDR));
                lines.add(CHAT_PREFIX + statList(entry.stats, Category.WINS, Category.WINSTREAK, Category.FINAL_KILLS, Category.BEDS_BROKEN));
            } else lines.add(CHAT_PREFIX + coloredName + "§7: " + lookupProblem(state));
            lines.add(CHAT_PREFIX + "§7Blacklist: " + lookupTags(entry));
            return lines;
        }
    }
    /** One-line result for /denick: the typed lobby nick remains visible beside the real account's stats. */
    List<String> denickLines(String nick, String realName, UUID uuid, boolean late) {
        return denickLines(nick, realName, uuid, null, late);
    }
    List<String> denickLines(String nick, String realName, UUID uuid, NickMatch details, boolean late) {
        synchronized (cache) {
            Entry entry = cache.get(uuid);
            String state = alertState(uuid);
            if (!late && (entry == null || state.equals("pending") || listsDue(entry, clock.getAsLong()))) return null;
            StringBuilder line = new StringBuilder(CHAT_PREFIX).append("§7Nick §f").append(nick)
                .append(" §7→ real player §a").append(realName);
            if (entry != null && entry.stats != null && entry.stats.status == null) {
                line.append(" §8│ ").append(entry.stats.fields.get(Category.STARS))
                    .append(" §8│ ").append(entry.stats.fields.get(Category.FKDR));
            } else line.append(" §8│ §eBed Wars stats unavailable");
            if (details != null && details.finals != null) line.append(" §8│ §7Finals: §f").append(details.finals);
            if (details != null && !details.killMessage.isEmpty()) line.append(" §8│ §7Kill message: §f").append(details.killMessage);
            line.append(" §8│ §7Blacklist: ").append(lookupTags(entry));
            return Collections.singletonList(line.toString());
        }
    }
    /**
     * The answer to /check: one line per blacklist with tags or a problem, the others summed up, and one result. Null while a list is still loading. A
     * player without reports is never called clean, and a list that did not answer is always named.
     */
    List<String> checkLines(UUID uuid, String coloredName, boolean late) {
        synchronized (cache) {
            Entry entry = cache.get(uuid);
            if (!late && (entry == null || alertState(uuid).equals("pending") || listsDue(entry, clock.getAsLong()))) return null;
            AlertStats stats = alertStats(uuid);
            List<String> lines = new ArrayList<>();
            lines.add(CHAT_PREFIX + "§7Check: " + coloredName + (stats == null ? "" : " " + stats.coloredText()));
            boolean asked = false, complete = true, reported = false, confirmed = false;
            StringBuilder clean = new StringBuilder(), skipped = new StringBuilder();
            for (ListState list : lists) {
                Blacklists.Result result = entry == null ? null : entry.lists[list.provider.ordinal()];
                String answer;
                if (!list.active()) { skipped.append(skipped.length() == 0 ? "" : ", ").append(list.provider.title); continue; }
                asked = true;
                if (result == null || result.error != null) {
                    complete = false;
                    answer = result == null ? "§eno answer in time" : result.error.equals("AUTH") ? "§ckey rejected"
                        : result.error.equals("LIMIT") ? "§erequest limit reached" : "§enot available (" + result.error + ")";
                } else if (result.tags.isEmpty()) { clean.append(clean.length() == 0 ? "" : ", ").append(list.provider.title); continue; }
                else {
                    Boolean cheat = result.tags.get(Blacklists.Kind.CHEAT);
                    reported |= cheat != null; confirmed |= cheat != null && cheat;
                    StringBuilder tags = new StringBuilder();
                    for (Map.Entry<Blacklists.Kind, Boolean> tag : result.tags.entrySet())
                        tags.append(tags.length() == 0 ? "" : "§7, ").append(tag.getKey().color).append(tag.getKey().name()).append("§r").append(tag.getValue() ? "" : " §7(unverified)");
                    answer = tags.toString();
                }
                lines.add(CHAT_PREFIX + "§7" + list.provider.title + ": " + answer);
            }
            if (clean.length() > 0) lines.add(CHAT_PREFIX + "§7No tags: " + clean);
            if (skipped.length() > 0) lines.add(CHAT_PREFIX + "§8Not asked (off or no key): " + skipped);
            lines.add(CHAT_PREFIX + "§7Result: " + (!asked ? "§enot checked – turn on a blacklist in /config → Blacklists"
                : confirmed ? "§creported for cheating" : reported ? "§ereported for cheating, but not verified"
                : !complete ? "§enot fully checked, try again soon" : "§ano cheating reports §7(no proof of fair play)"));
            return lines;
        }
    }
    private static String statList(ParsedStats stats, Category... columns) {
        StringBuilder line = new StringBuilder();
        for (Category column : columns) {
            String value = stats.fields.get(column);
            line.append(line.length() == 0 ? "" : "  ").append("§7").append(ColumnOrder.header(column)).append(' ').append(value, 0, value.indexOf(' '));
        }
        return line.toString();
    }
    private static String lookupProblem(String state) {
        switch (state) {
            case "nick_or_unavailable": return "§eno Hypixel profile";
            case "api_auth_error": return "§cHypixel key expired or invalid – /config → API keys";
            case "api_key_missing": return "§eno Hypixel key – /config → API keys";
            case "api_rate_limited": return "§eHypixel request limit reached, try again soon";
            case "pending": return "§eHypixel did not answer in time";
            default: return "§eHypixel stats are not available right now";
        }
    }
    private String lookupTags(Entry entry) {
        boolean active = false;
        for (ListState list : lists) active |= list.active();
        if (!active) return "§8not set up";
        String cell = entry == null ? "§8…" : blacklistCell(entry);
        return cell.equals("§8–") ? "§ano tags" : cell.equals("§8…") ? "§eno answer in time" : cell;
    }
    /** Queue player stats for rendering without ever waiting on the render thread. */
    String nametagStats(UUID uuid) {
        if (uuid == null || uuid.version() != 4) return "§8NICK";
        Entry entry;
        synchronized (cache) {
            if (closed) return null;
            entry = cache.get(uuid);
            if (entry == null) {
                if (cache.size() >= 512) { Iterator<UUID> iterator = cache.keySet().iterator(); iterator.next(); iterator.remove(); }
                entry = new Entry(); cache.put(uuid, entry);
            }
            long now = clock.getAsLong(); entry.seen = now; entry.alertWanted = true;
            if (!entry.queued && now >= entry.statsDue && entry.statsDue != Long.MAX_VALUE)
                entry.queued = queue.offer(uuid);
            if (entry.stats != null && entry.stats.status == null) {
                String stars = entry.stats.fields.get(Category.STARS);
                String fkdr = entry.stats.fields.get(Category.FKDR);
                return stars == null || fkdr == null ? "§cERROR" : stars + " §8│ " + fkdr;
            }
            if (entry.stats != null && entry.stats.status != null) {
                String status = entry.stats.status.toUpperCase(Locale.ROOT);
                return status.contains("NICK") ? "§8NICK" : "§cERROR";
            }
            if (!entry.bw.equals("§8BW:…")) {
                if (entry.bw.toUpperCase(Locale.ROOT).contains("NICK")) return "§8NICK";
                if (entry.statsDue != 0) return "§cERROR";
            }
            return null; // Loading state is deliberately hidden.
        }
    }
    AlertStats alertStats(UUID uuid) {
        synchronized (cache) {
            Entry entry = cache.get(uuid);
            if (entry == null || entry.stats == null || entry.stats.status != null) return null;
            ParsedStats stats = entry.stats;
            return new AlertStats(stats.stars, stats.finalKills, stats.finalDeaths, alertStars, alertFkdrHundredths);
        }
    }
    /** A credential-free status for explaining why a lobby alert has not appeared yet. */
    String alertState(UUID uuid) {
        // Hypixel gives nicked players a UUID that is not version 4 and NPCs a version-2 UUID. Neither is ever
        // requested from the API, so without this they would stay "pending" forever and a nick never be reported.
        if (uuid != null && uuid.version() == 2) return "npc";
        if (uuid != null && uuid.version() != 4) return "nick_or_unavailable";
        synchronized (cache) {
            Entry entry = cache.get(uuid);
            // Hypixel's answer counts even while a blacklist request for the same player is still running.
            if (entry != null && entry.stats != null && entry.stats.status == null) return "ready";
            if (entry != null && entry.stats != null && entry.stats.status.contains("NICK")) return "nick_or_unavailable";
            if (entry == null || entry.statsDue == 0 || entry.queued || entry.pendingRequests > 0) return "pending";
            if (entry.stats != null && entry.stats.status != null) {
                String result = entry.stats.status.toUpperCase(Locale.ROOT);
                if (result.contains("NICK")) return "nick_or_unavailable";
                if (result.contains("AUTH")) return "api_auth_error";
                if (result.contains("KEY")) return "api_key_missing";
                if (result.contains("LIMIT")) return "api_rate_limited";
                if (result.contains("NET")) return "api_network_error";
                if (result.contains("HTTP")) return "api_http_error";
                if (result.contains("?")) return "api_response_error";
            }
            String status = entry.bw == null ? "" : entry.bw.toUpperCase(Locale.ROOT);
            if (status.contains("AUTH")) return "api_auth_error";
            if (status.contains("KEY")) return "api_key_missing";
            if (status.contains("LIMIT")) return "api_rate_limited";
            if (status.contains("NICK")) return "nick_or_unavailable";
            if (status.contains("NET")) return "api_network_error";
            if (status.contains("HTTP")) return "api_http_error";
            if (status.contains("?")) return "api_response_error";
            return "pending";
        }
    }
    /** Java 8 compatible value class (shared with the Forge 1.8.9 mod). */
    static final class AlertStats {
        final long stars, finalKills, finalDeaths, starsAbove, fkdrHundredthsAbove;
        AlertStats(long stars, long finalKills, long finalDeaths) {
            this(stars, finalKills, finalDeaths, DEFAULT_ALERT_STARS, DEFAULT_ALERT_FKDR_HUNDREDTHS);
        }
        AlertStats(long stars, long finalKills, long finalDeaths, long starsAbove, long fkdrHundredthsAbove) {
            this.stars = stars; this.finalKills = finalKills; this.finalDeaths = finalDeaths;
            this.starsAbove = starsAbove; this.fkdrHundredthsAbove = fkdrHundredthsAbove;
        }
        long stars() { return stars; }
        long finalKills() { return finalKills; }
        long finalDeaths() { return finalDeaths; }
        boolean qualifies() {
            // finals / deaths > threshold, compared exactly as finals * 100 > deaths * (threshold * 100).
            return stars > starsAbove || java.math.BigInteger.valueOf(finalKills).multiply(java.math.BigInteger.valueOf(100))
                .compareTo(java.math.BigInteger.valueOf(finalDeaths).multiply(java.math.BigInteger.valueOf(fkdrHundredthsAbove))) > 0;
        }
        String fkdr() { return ratio(finalKills, finalDeaths); }
        /** "FKDR/[stars✫]" in exactly the Tab list's colours: FKDR colour steps and the prestige colours. */
        String coloredText() { return fkdrColor(finalKills, finalDeaths) + fkdr() + "§7/" + Prestige.format(stars); }
    }
    /** Where worker events go: agent.log in the Badlion agent, the Forge log in the mod. Values never include keys. */
    static volatile java.util.function.Consumer<String> logger;
    private static void log(String message) { java.util.function.Consumer<String> target = logger; if (target != null) target.accept(message); }
    private static String urlEncode(String value) {
        try { return URLEncoder.encode(value, "UTF-8"); }
        catch (UnsupportedEncodingException impossible) { throw new IllegalStateException(impossible); }
    }
    DisplaySettings displaySettings() { return display; }
    /** Cells carry values only; category labels are rendered once in the table header. */
    String[] tableCells(UUID uuid, List<Category> columns) {
        synchronized (cache) {
            String[] cells = new String[columns.size()];
            if (uuid == null || uuid.version() != 4) { Arrays.fill(cells, "§8—"); return cells; }
            suffix(uuid); // Queue the same bounded, asynchronous requests used by the legacy display.
            Entry entry = cache.get(uuid);
            for (int i = 0; i < columns.size(); i++) {
                Category c = columns.get(i);
                if (entry == null) cells[i] = "§8…";
                else if (c == Category.BLACKLIST) cells[i] = blacklistCell(entry);
                else if (entry.stats != null && entry.stats.status == null) {
                    String value = entry.stats.fields.getOrDefault(c, "§8—");
                    int unit = value.indexOf(' ');
                    cells[i] = unit < 0 ? value : value.substring(0, unit);
                } else cells[i] = (entry.stats == null ? entry.bw : entry.stats.status).replace("BW:", "");
            }
            return cells;
        }
    }
    void applyDisplaySettings(DisplaySettings selection) {
        synchronized (cache) {
            display = selection;
            for (Entry entry : cache.values()) if (entry.stats != null)
                entry.bw = entry.stats.format(selection);
        }
    }
    void pump() {
        if (closed) return;
        reloadCredentials();
        UUID uuid = queue.poll();
        if (uuid == null || closed) return;
        Entry entry;
        synchronized (cache) { entry = cache.get(uuid); }
        if (entry == null) return;
        processPlayer(uuid, entry);
        synchronized (cache) { entry.queued = false; }
    }
    private void dispatch() {
        if (closed) return;
        long now = clock.getAsLong();
        if (now >= nextCredentialCheck) { reloadCredentials(); nextCredentialCheck = now + 1000; }
        // Up to 8 players per tick, so a full lobby is requested at once and each provider paces itself.
        for (int i = 0; i < 8 && hypixelRequests.getQueue().remainingCapacity() > 0; i++) {
            UUID uuid = queue.poll();
            if (uuid == null) return;
            Entry entry;
            boolean stats;
            List<ListState> due = new ArrayList<>();
            synchronized (cache) {
                entry = cache.get(uuid);
                if (entry == null) continue;
                now = clock.getAsLong();
                boolean recent = now - entry.seen <= 15000;
                stats = recent && (display.anyStats() || entry.alertWanted) && now >= entry.statsDue;
                // A blacklist without a free slot is skipped; the player is queued again by the next Tab render.
                if (recent && (display.enabled(Category.BLACKLIST) || entry.listWanted)) for (ListState list : lists)
                    if (list.active() && now >= entry.listDue[list.provider.ordinal()] && list.requests.getQueue().remainingCapacity() > 0) due.add(list);
                int count = (stats ? 1 : 0) + due.size();
                if (count == 0) { entry.queued = false; continue; }
                entry.pendingRequests = count;
            }
            if (stats) submitRequest(hypixelRequests, entry, () -> fetchStats(uuid, entry));
            for (ListState list : due) submitRequest(list.requests, entry, () -> fetchList(list, uuid, entry));
        }
    }
    private void submitRequest(ThreadPoolExecutor requests, Entry entry, Runnable request) {
        try {
            requests.execute(() -> { try { request.run(); } finally { requestDone(entry); } });
        } catch (RejectedExecutionException rejected) { requestDone(entry); }
    }
    private void requestDone(Entry entry) {
        synchronized (cache) { if (--entry.pendingRequests <= 0) entry.queued = false; }
    }
    private void processPlayer(UUID uuid, Entry entry) {
        if (closed || clock.getAsLong() - entry.seen > 15000) return;
        if ((display.anyStats() || entry.alertWanted) && clock.getAsLong() >= entry.statsDue) fetchStats(uuid, entry);
        for (ListState list : lists) if (!closed) fetchList(list, uuid, entry);
    }
    private void fetchStats(UUID uuid, Entry entry) {
        long now = clock.getAsLong();
        if (closed || now - entry.seen > 15000 || (!display.anyStats() && !entry.alertWanted) || now < entry.statsDue) return;
        String key = hypixelKey, selectedMode = mode;
        if (key.isEmpty()) { statsStatus(entry, "§8BW:KEY"); entry.statsDue = Long.MAX_VALUE; return; }
        if (hypixel.invalidKey) { statsStatus(entry, "§cBW:AUTH"); entry.statsDue = Long.MAX_VALUE; return; }
        if (now < hypixel.until) { statsStatus(entry, "§eBW:LIMIT"); entry.statsDue = hypixel.until; return; }
        try {
            if (!awaitPermit(hypixel, 250)) return;
            Reply r = transport.fetch("https://api.hypixel.net/v2/player?uuid=" + uuid.toString().replace("-", ""), "API-Key", key);
            // A late answer for a replaced key must not touch the new key's state.
            if (closed || !key.equals(hypixelKey)) return;
            long completed = clock.getAsLong(); updateGate(hypixel, r, completed);
            synchronized (cache) {
                entry.stats = r.code == 200 ? parseValues(r.body, selectedMode) : null;
                entry.bw = entry.stats != null ? entry.stats.format(display) : "§eBW:" + label(r.code);
            }
            entry.statsDue = nextDue(r, entry.stats != null && entry.stats.status == null, hypixel, completed);
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            if (!closed) { statsStatus(entry, "§eBW:?"); entry.statsDue = clock.getAsLong() + 60000; log("Hypixel worker: " + e.getClass().getSimpleName()); }
        }
    }
    private void fetchList(ListState list, UUID uuid, Entry entry) {
        int index = list.provider.ordinal();
        long now = clock.getAsLong();
        synchronized (cache) {
            if (closed || now - entry.seen > 15000 || (!display.enabled(Category.BLACKLIST) && !entry.listWanted) || !list.active() || now < entry.listDue[index]) return;
        }
        String credential = list.credential;
        if (list.gate.invalidKey) { listResult(list, credential, entry, Blacklists.Result.error("AUTH"), Long.MAX_VALUE); return; }
        if (now < list.gate.until) { listResult(list, credential, entry, Blacklists.Result.error("LIMIT"), list.gate.until); return; }
        try {
            if (!awaitPermit(list.gate, list.provider.paceMillis)) return;
            if (list.provider.batch() > 1) { fetchBatch(list, credential, uuid, entry); return; }
            String address = Blacklists.address(list.provider, uuid);
            Reply r = transport.fetch(address, list.provider.header(), list.provider.headerValue(credential));
            // A late answer for a replaced key must not touch the new key's state.
            if (closed || !credential.equals(list.credential)) return;
            long completed = clock.getAsLong(); updateGate(list.gate, r, completed);
            Blacklists.Result result = r.code == 200 ? Blacklists.parse(list.provider, r.body)
                : r.code == 404 ? Blacklists.notFound(list.provider, r.body) : Blacklists.Result.error(label(r.code));
            listResult(list, credential, entry, result, list.gate.invalidKey ? Long.MAX_VALUE
                : Math.max(completed + (result.error == null ? 300000 : 60000), list.gate.until));
        } catch (Exception e) {
            if (e instanceof InterruptedException) Thread.currentThread().interrupt();
            if (!closed) { listResult(list, credential, entry, Blacklists.Result.error("?"), clock.getAsLong() + 60000); log(list.provider.title + " worker: " + e.getClass().getSimpleName()); }
        }
    }
    /** Asks for this player and every other one who is due, so a whole lobby costs one request. */
    private void fetchBatch(ListState list, String credential, UUID uuid, Entry entry) {
        int index = list.provider.ordinal();
        List<UUID> players = new ArrayList<>(); List<Entry> entries = new ArrayList<>();
        players.add(uuid); entries.add(entry);
        synchronized (cache) {
            long now = clock.getAsLong(); boolean column = display.enabled(Category.BLACKLIST);
            for (Map.Entry<UUID, Entry> other : cache.entrySet()) {
                Entry next = other.getValue();
                if (players.size() >= list.provider.batch()) break;
                if (next != entry && now - next.seen <= 15000 && (column || next.listWanted) && now >= next.listDue[index]) { players.add(other.getKey()); entries.add(next); }
            }
        }
        List<Blacklists.Result> results; long due;
        try {
            Reply r = transport.post(Blacklists.address(list.provider, uuid), list.provider.header(), list.provider.headerValue(credential), Blacklists.body(players));
            if (closed || !credential.equals(list.credential)) return;
            long completed = clock.getAsLong(); updateGate(list.gate, r, completed);
            results = r.code == 200 ? Blacklists.parseBatch(list.provider, players, r.body) : Collections.nCopies(players.size(), Blacklists.Result.error(label(r.code)));
            due = list.gate.invalidKey ? Long.MAX_VALUE : completed;
        } catch (RuntimeException e) {
            log(list.provider.title + " worker: " + e.getClass().getSimpleName());
            results = Collections.nCopies(players.size(), Blacklists.Result.error("?")); due = clock.getAsLong();
        }
        for (int i = 0; i < players.size(); i++) listResult(list, credential, entries.get(i), results.get(i), due == Long.MAX_VALUE ? due
            : Math.max(due + (results.get(i).error == null ? 300000 : 60000), list.gate.until));
    }
    private void listResult(ListState list, String credential, Entry entry, Blacklists.Result result, long due) {
        synchronized (cache) {
            if (!credential.equals(list.credential)) return;
            // A used-up request limit does not make an earlier answer wrong.
            Blacklists.Result before = entry.lists[list.provider.ordinal()];
            if (!"LIMIT".equals(result.error) || before == null || before.error != null) entry.lists[list.provider.ordinal()] = result;
            entry.listDue[list.provider.ordinal()] = due;
        }
    }
    private boolean awaitPermit(Gate gate, long fallbackMillis) throws InterruptedException {
        if (!scheduled) return true;
        synchronized (gate) {
            while (!closed && !gate.invalidKey) {
                long now = clock.getAsLong();
                long ready = Math.max(gate.until, gate.nextRequestAt);
                if (now >= ready) {
                    gate.nextRequestAt = now + spacing(gate, now, fallbackMillis);
                    // Local estimate for parallel requests; the next reply's header corrects it.
                    if (gate.remaining > 0) gate.remaining--;
                    return true;
                }
                gate.wait(Math.max(1, ready - now));
            }
        }
        return false;
    }
    /**
     * Requests go out immediately while the provider reports plenty of quota left; the last ones are spread
     * evenly until its window resets, so the limit is never hit. Without quota headers: a fixed interval.
     */
    static long spacing(Gate gate, long now, long fallbackMillis) {
        // Caramel sends the quota left but not when it starts again: a burst would only run into its limit.
        if (gate.remaining < 0 || gate.resetAt == 0) return fallbackMillis;
        if (gate.remaining > QUOTA_RESERVE) return 0;
        long window = Math.max(0, gate.resetAt - now);
        return Math.max(fallbackMillis, window / Math.max(1, gate.remaining));
    }
    /** Runs only on the API worker, so old requests finish before credentials and gates change. */
    private void reloadCredentials() {
        try {
            Properties p = DisplaySettings.read(settingsRoot);
            String newHypixel = p.getProperty("hypixelKey", "").trim();
            denickerKey = p.getProperty("denickerKey", "").trim();
            trickApiKey = p.getProperty("trickApiKey", "").trim();
            String newMode = validMode(p.getProperty("mode", "overall"));
            applyAlertThresholds(p); // takes effect with the next alert check, no stats reload needed
            boolean hypixelChanged = !newHypixel.equals(hypixelKey), listChanged = false;
            for (ListState list : lists) {
                list.on = Boolean.parseBoolean(p.getProperty(list.provider.toggle, "true"));
                String credential = list.provider.key(p);
                if (credential.equals(list.credential)) continue;
                listChanged = true;
                synchronized (cache) {
                    list.credential = credential;
                    synchronized (list.gate) { list.gate.invalidKey = false; list.gate.until = 0; list.gate.remaining = -1; list.gate.notifyAll(); }
                    for (Entry entry : cache.values()) { entry.lists[list.provider.ordinal()] = null; entry.listDue[list.provider.ordinal()] = 0; }
                }
            }
            boolean modeChanged = !newMode.equals(mode);
            if (!hypixelChanged && !listChanged && !modeChanged) return;
            synchronized (cache) {
                // A display/mode change must not defeat a provider's rate limit or invalid-key gate. Reset before the new key
                // is visible, so the key reminder never blames it for the old one.
                if (hypixelChanged) synchronized (hypixel) { hypixel.invalidKey = false; hypixel.until = 0; hypixel.notifyAll(); }
                hypixelKey = newHypixel; mode = newMode;
                for (Entry entry : cache.values()) {
                    if (hypixelChanged || modeChanged) { entry.stats = null; entry.bw = "§8BW:…"; entry.statsDue = 0; }
                }
            }
            log("API settings reloaded (values omitted)");
        } catch (IOException | RuntimeException ignored) { /* Retain working credentials if a file read fails. */ }
    }
    /** Start of every StatsRadar chat line, so it is clear the message is local and comes from StatsRadar. */
    static final String CHAT_PREFIX = "§8[§aStatsRadar§8] ";
    /**
     * The colour a player's name has in the Tab list: the last colour code of the team prefix, else the colour
     * named by the team (Hypixel's "Red", "Blue", …), else white.
     */
    static String teamColor(String registeredName, String prefix) {
        String code = null;
        if (prefix != null) for (int i = 0; i + 1 < prefix.length(); i++)
            if (prefix.charAt(i) == '§' && "0123456789abcdef".indexOf(Character.toLowerCase(prefix.charAt(i + 1))) >= 0)
                code = "§" + Character.toLowerCase(prefix.charAt(i + 1));
        if (code != null) return code;
        String name = registeredName == null ? "" : registeredName.toLowerCase(Locale.ROOT);
        String[] colors = {"red", "blue", "green", "yellow", "aqua", "white", "pink", "gray"};
        String[] codes = {"§c", "§9", "§a", "§e", "§b", "§f", "§d", "§7"};
        for (int i = 0; i < colors.length; i++) if (name.contains(colors[i])) return codes[i];
        return "§f";
    }
    // ---------- /config: blacklists and keys (Badlion and Forge) ----------
    static int listCount() { return Blacklists.Provider.values().length; }
    /** "Urchin (U): ON"; the letter is the one shown behind a tag in the Tab column. */
    String listLabel(int index) {
        ListState list = lists[index];
        return list.provider.title + " (" + list.provider.letter + "): " + (!list.on ? "§cOFF" : list.active() ? "§aON" : "§eno key");
    }
    void toggleList(int index) throws IOException {
        ListState list = lists[index]; boolean next = !list.on;
        DisplaySettings.update(settingsRoot, p -> p.setProperty(list.provider.toggle, Boolean.toString(next)));
        list.on = next;
    }
    /** Keys that can be entered in /config: 0 is Hypixel, then every blacklist that needs one. */
    static int credentialCount() { return Blacklists.Provider.keyCount() + 3; }
    /** Name and whether a value is saved. The value itself is never returned. */
    String credentialLabel(int which) {
        Blacklists.Provider provider = which == 0 || which > Blacklists.Provider.keyCount() ? null : Blacklists.Provider.values()[which - 1];
        String special = which == 0 ? "hypixelKey" : which == Blacklists.Provider.keyCount() + 1 ? "denickerKey" : which == Blacklists.Provider.keyCount() + 2 ? "trickApiKey" : null;
        if (special != null && which != 0) provider = null;
        boolean saved = false;
        try { saved = !DisplaySettings.read(settingsRoot).getProperty(special != null ? special : provider.setting, "").trim().isEmpty(); }
        catch (IOException ignored) { /* shown as not saved */ }
        String label = special == null ? provider.title + " key" : which == 0 ? "Hypixel key" : which == Blacklists.Provider.keyCount() + 1 ? "Denicker key" : "TrickAPI key";
        return label + (saved ? " §a✓" : which == 0 ? " §c✗" : " §8–");
    }
    /** Saves a typed key ("-" removes it); the worker picks it up within a second. Returns the problem, or null when saved. */
    String saveCredential(int which, String input) throws IOException {
        Blacklists.Provider provider = which == 0 || which > Blacklists.Provider.keyCount() ? null : Blacklists.Provider.values()[which - 1];
        String setting = which == 0 ? "hypixelKey" : which == Blacklists.Provider.keyCount() + 1 ? "denickerKey" : which == Blacklists.Provider.keyCount() + 2 ? "trickApiKey" : provider == null ? "" : provider.setting;
        if (setting.isEmpty()) return "This is not a valid key";
        boolean remove = input.trim().equals("-");
        String value = remove ? "" : Blacklists.normalize(input);
        if (value == null) return (which == 0 ? "Hypixel" : provider != null ? provider.title : which == Blacklists.Provider.keyCount() + 1 ? "Denicker" : "TrickAPI") + ": this is not a valid key";
        DisplaySettings.update(settingsRoot, p -> { if (remove) p.remove(setting); else p.setProperty(setting, value); });
        return null;
    }
    /** Status line after saving; a blacklist key has no visible effect while its column is off. */
    String credentialSaved(int which) {
        return which > 0 && !display.enabled(Category.BLACKLIST) ? "§eSaved – now turn on the column under Blacklists" : "§aSaved – only on this PC";
    }
    static String formatFkdr(long hundredths) {
        return java.math.BigDecimal.valueOf(hundredths, 2).stripTrailingZeros().toPlainString();
    }
    /** Current limits as typed in /config: "400" and "5". */
    String alertStarsText() { return Long.toString(alertStars); }
    String alertFkdrText() { return formatFkdr(alertFkdrHundredths); }
    /**
     * Typed /config input for the star (true) or FKDR (false) limit: a valid value is saved and applies at once.
     * Returns false and changes nothing when the input is invalid.
     */
    boolean setAlertThreshold(boolean stars, String input) throws IOException {
        if (stars) {
            final long value = parseAlertStars(input);
            if (value < 0) return false;
            DisplaySettings.update(settingsRoot, p -> p.setProperty("alertStars", Long.toString(value)));
            alertStars = value;
        } else {
            final long value = parseAlertFkdr(input);
            if (value < 0) return false;
            DisplaySettings.update(settingsRoot, p -> p.setProperty("alertFkdr", formatFkdr(value)));
            alertFkdrHundredths = value;
        }
        return true;
    }
    // ---------- /config: extra chat lines ----------
    private static final String[] EXTRA_SETTINGS = {"showNeighbors", "showChatStats"}, EXTRA_LABELS = {"Neighbor teams", "Stats in chat"};
    private volatile boolean neighbors = true, chatStats = true;
    boolean neighborsEnabled() { return neighbors; }
    boolean chatStatsEnabled() { return chatStats; }
    static int extraCount() { return EXTRA_SETTINGS.length; }
    String extraLabel(int index) { return EXTRA_LABELS[index] + ": " + ((index == 0 ? neighbors : chatStats) ? "§aON" : "§cOFF"); }
    void toggleExtra(int index) throws IOException {
        final boolean next = !(index == 0 ? neighbors : chatStats);
        DisplaySettings.update(settingsRoot, p -> p.setProperty(EXTRA_SETTINGS[index], Boolean.toString(next)));
        if (index == 0) neighbors = next; else chatStats = next;
    }
    private PlayerNotes notes; private KeyReminder keyReminder;
    synchronized PlayerNotes notes() { if (notes == null) notes = new PlayerNotes(settingsRoot); return notes; }
    /** Reminder about an ending or rejected Hypixel key, once per key; null when there is nothing to say. */
    synchronized String keyNotice() {
        if (keyReminder == null) keyReminder = new KeyReminder(settingsRoot);
        return keyReminder.poll(hypixelKey, hypixel.invalidKey, clock.getAsLong());
    }
    // ---------- order of the Tab columns ----------
    private volatile List<String> columnOrder = ColumnOrder.DEFAULT;
    /** Header names of the visible columns, left to right. */
    List<String> visibleColumns() { return ColumnOrder.visible(columnOrder, display); }
    /** step -1 moves the column left, 1 right; a null column restores the original order. False: nothing to change. */
    boolean moveColumn(String column, int step) throws IOException {
        List<String> next = column == null ? ColumnOrder.DEFAULT : ColumnOrder.move(columnOrder, visibleColumns(), column, step);
        if (next.equals(columnOrder)) return false;
        DisplaySettings.update(settingsRoot, p -> p.setProperty(ColumnOrder.SETTING, ColumnOrder.text(next)));
        columnOrder = next;
        return true;
    }
    private void applyAlertThresholds(Properties p) {
        columnOrder = ColumnOrder.parse(p.getProperty(ColumnOrder.SETTING));
        neighbors = Boolean.parseBoolean(p.getProperty(EXTRA_SETTINGS[0], "true")); chatStats = Boolean.parseBoolean(p.getProperty(EXTRA_SETTINGS[1], "true"));
        alertStars = alertStars(p.getProperty("alertStars"));
        alertFkdrHundredths = alertFkdrHundredths(p.getProperty("alertFkdr"));
    }
    /** Whole stars 0–100000, or -1. */
    static long parseAlertStars(String value) {
        try {
            long stars = Long.parseLong(value == null ? "" : value.trim());
            return stars >= 0 && stars <= 100000 ? stars : -1;
        } catch (NumberFormatException e) { return -1; }
    }
    /** FKDR 0–1000 with up to two decimals ("5", "3.5", "2,25") in hundredths, or -1. */
    static long parseAlertFkdr(String value) {
        try {
            java.math.BigDecimal fkdr = new java.math.BigDecimal(value == null ? "" : value.trim().replace(',', '.'));
            if (fkdr.signum() < 0 || fkdr.compareTo(java.math.BigDecimal.valueOf(1000)) > 0 || fkdr.scale() > 2) return -1;
            return fkdr.movePointRight(2).longValueExact();
        } catch (NumberFormatException | ArithmeticException e) { return -1; }
    }
    /** Saved limits; a missing or broken value falls back to the default. */
    static long alertStars(String value) { long v = parseAlertStars(value); return v < 0 ? DEFAULT_ALERT_STARS : v; }
    static long alertFkdrHundredths(String value) { long v = parseAlertFkdr(value); return v < 0 ? DEFAULT_ALERT_FKDR_HUNDREDTHS : v; }
    static String label(int code) {
        if (code == 401 || code == 403) return "AUTH";
        if (code == 429) return "LIMIT";
        if (code == 0) return "NET";
        return "HTTP" + code;
    }
    private void statsStatus(Entry entry, String message) {
        synchronized (cache) { entry.stats = null; entry.bw = message; }
    }
    static void updateGate(Gate gate, Reply r) {
        updateGate(gate, r, System.currentTimeMillis());
    }
    static void updateGate(Gate gate, Reply r, long now) {
        synchronized (gate) {
            if (r.code == 401 || r.code == 403) gate.invalidKey = true;
            if (r.code == 429 || "0".equals(r.remaining)) {
                long seconds = 60;
                String delay = r.retryAfter.isEmpty() ? r.reset : r.retryAfter;
                try { seconds = Math.max(1, Long.parseLong(delay)); }
                catch (NumberFormatException ignored) {
                    try { seconds = Math.max(1, (java.time.ZonedDateTime.parse(delay, java.time.format.DateTimeFormatter.RFC_1123_DATE_TIME).toInstant().toEpochMilli() - now + 999) / 1000); }
                    catch (java.time.DateTimeException alsoIgnored) { }
                }
                gate.until = now + Math.min(seconds, 86400) * 1000;
            }
            // Quota left and seconds until the window resets (Hypixel's RateLimit-* headers).
            try { if (!r.remaining.isEmpty()) gate.remaining = Math.max(0, Integer.parseInt(r.remaining.trim())); } catch (NumberFormatException ignored) { }
            try { if (!r.reset.isEmpty()) gate.resetAt = now + Math.max(0, Long.parseLong(r.reset.trim())) * 1000; } catch (NumberFormatException ignored) { }
            gate.notifyAll();
        }
    }
    private static long nextDue(Reply r, boolean valid, Gate gate, long now) {
        if (gate.invalidKey) return Long.MAX_VALUE;
        return Math.max(now + (r.code == 200 && valid ? 300000 : 60000), gate.until);
    }
    static final class Reply {
        final int code; final String body, remaining, reset, retryAfter;
        Reply(int code, String body, String remaining, String reset, String retryAfter) {
            this.code = code; this.body = body; this.remaining = remaining; this.reset = reset; this.retryAfter = retryAfter;
        }
        int code() { return code; }
        String body() { return body; }
        String remaining() { return remaining; }
        String reset() { return reset; }
        String retryAfter() { return retryAfter; }
    }
    /** json: the body of a POST request, or null for GET. */
    private Reply fetch(String address, String header, String key, String json) {
        HttpURLConnection conn = null;
        try {
            conn = (HttpURLConnection) URI.create(address).toURL().openConnection();
            synchronized (connections) {
                if (closed) return new Reply(0, "", "", "", "");
                connections.add(conn);
            }
            conn.setConnectTimeout(5000); conn.setReadTimeout(5000); conn.setInstanceFollowRedirects(false);
            if (!header.isEmpty()) conn.setRequestProperty(header, key);
            conn.setRequestProperty("User-Agent", "StatsRadar/1.1.0");
            conn.setRequestProperty("Accept", "application/json");
            if (json != null) {
                byte[] body = json.getBytes(StandardCharsets.UTF_8);
                conn.setRequestMethod("POST"); conn.setDoOutput(true); conn.setRequestProperty("Content-Type", "application/json");
                conn.setFixedLengthStreamingMode(body.length);
                try (OutputStream stream = conn.getOutputStream()) { stream.write(body); }
            }
            int code = conn.getResponseCode();
            String body = "";
            // A 404 body tells "player not listed" from "address not found".
            InputStream answer = code == 200 ? conn.getInputStream() : code == 404 ? conn.getErrorStream() : null;
            if (answer != null) {
                try (InputStream stream = answer) {
                    ByteArrayOutputStream buffer = new ByteArrayOutputStream();
                    byte[] chunk = new byte[8192]; long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(10);
                    int count;
                    while ((count = stream.read(chunk)) != -1) {
                        if (closed || System.nanoTime() > deadline || buffer.size() + count > 2 * 1024 * 1024) return new Reply(0, "", "", "", "");
                        buffer.write(chunk, 0, count);
                    }
                    body = new String(buffer.toByteArray(), StandardCharsets.UTF_8);
                }
            }
            // Hypixel sends RateLimit-*, Urchin X-RateLimit-*.
            return new Reply(code, body, header(conn, "RateLimit-Remaining", "X-RateLimit-Remaining"),
                header(conn, "RateLimit-Reset", "X-RateLimit-Reset"), header(conn, "Retry-After", "Retry-After"));
        } catch (IOException | RuntimeException e) { return new Reply(0, "", "", "", ""); }
        finally { if (conn != null) { connections.remove(conn); conn.disconnect(); } }
    }
    private static String header(HttpURLConnection connection, String name, String alternative) {
        String value = connection.getHeaderField(name);
        if (value == null) value = connection.getHeaderField(alternative);
        return value == null ? "" : value;
    }
    public static String parseBedwars(String json, String mode, boolean showWins) {
        DisplaySettings settings = DisplaySettings.defaults();
        if (!showWins) settings = settings.toggle(Category.WINS);
        return parseBedwars(json, mode, settings);
    }
    public static String parseBedwars(String json, String mode, DisplaySettings settings) {
        if (!settings.anyStats()) return "";
        return parseValues(json, mode).format(settings);
    }
    /** Store only formatted counters, not complete Hypixel profiles, in the cache. */
    private static final class ParsedStats {
        final Map<Category, String> fields; final String status; final long stars, finalKills, finalDeaths;
        ParsedStats(Map<Category, String> fields, String status, long stars, long finalKills, long finalDeaths) {
            this.fields = fields; this.status = status; this.stars = stars; this.finalKills = finalKills; this.finalDeaths = finalDeaths;
        }
        String format(DisplaySettings settings) {
            if (!settings.anyStats()) return "";
            if (status != null) return status;
            List<String> visible = new ArrayList<>();
            for (Category c : Category.values()) if (settings.enabled(c) && fields.containsKey(c)) visible.add(fields.get(c));
            return String.join(" ", visible);
        }
    }
    private static ParsedStats unavailable(String message) { return new ParsedStats(Collections.emptyMap(), message, 0, 0, 0); }
    private static ParsedStats parseValues(String json, String mode) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (!success(root)) return unavailable("§eBW:?");
            if (!root.has("player") || root.get("player").isJsonNull()) return unavailable("§8BW:NICK/?");
            JsonObject player = root.getAsJsonObject("player");
            JsonObject bw = object(object(player, "stats"), "Bedwars");
            String prefix = validMode(mode).equals("overall") ? "" : validMode(mode) + "_";
            long kills = number(bw, prefix + "final_kills_bedwars");
            long deaths = number(bw, prefix + "final_deaths_bedwars");
            long wins = number(bw, prefix + "wins_bedwars");
            long losses = number(bw, prefix + "losses_bedwars");
            long bedsBroken = number(bw, prefix + "beds_broken_bedwars");
            long bedsLost = number(bw, prefix + "beds_lost_bedwars");
            long normalKills = number(bw, prefix + "kills_bedwars");
            long normalDeaths = number(bw, prefix + "deaths_bedwars");
            JsonObject achievements = object(player, "achievements");
            long stars = achievements.has("bedwars_level") ? number(achievements, "bedwars_level") : level(number(bw, "Experience"));
            String color = fkdrColor(kills, deaths);
            Map<Category, String> fields = new EnumMap<>(Category.class);
            fields.put(Category.STARS, Prestige.format(stars));
            fields.put(Category.FKDR, color + ratio(kills, deaths) + " FKDR");
            fields.put(Category.WINS, countColor(Category.WINS, wins) + compact(wins) + " W");
            fields.put(Category.WINSTREAK, winstreak(bw, prefix + "winstreak") + " WS");
            fields.put(Category.WLR, wlrColor(wins, losses) + ratio(wins, losses) + " WLR");
            fields.put(Category.FINAL_KILLS, "§b" + compact(kills) + " FK");
            fields.put(Category.FINAL_DEATHS, countColor(Category.FINAL_DEATHS, deaths) + compact(deaths) + " FD");
            fields.put(Category.BEDS_BROKEN, countColor(Category.BEDS_BROKEN, bedsBroken) + compact(bedsBroken) + " BB");
            fields.put(Category.BEDS_LOST, countColor(Category.BEDS_LOST, bedsLost) + compact(bedsLost) + " BLost");
            fields.put(Category.KDR, kdrColor(normalKills, normalDeaths) + ratio(normalKills, normalDeaths) + " KDR");
            fields.put(Category.BBLR, bblrColor(bedsBroken, bedsLost) + ratio(bedsBroken, bedsLost) + " BBLR");
            return new ParsedStats(Collections.unmodifiableMap(new LinkedHashMap<>(fields)), null, stars, kills, deaths);
        } catch (RuntimeException e) { return unavailable("§eBW:?"); }
    }
    static JsonObject object(JsonObject parent, String key) {
        if (!parent.has(key)) return new JsonObject();
        if (!parent.get(key).isJsonObject()) throw new IllegalArgumentException("Invalid object field");
        return parent.getAsJsonObject(key);
    }
    private static boolean success(JsonObject root) {
        return root.has("success") && root.get("success").isJsonPrimitive() && root.getAsJsonPrimitive("success").isBoolean() && root.get("success").getAsBoolean();
    }
    static long number(JsonObject parent, String key) {
        if (!parent.has(key)) return 0;
        JsonElement value = parent.get(key);
        if (!value.isJsonPrimitive() || !value.getAsJsonPrimitive().isNumber()) throw new IllegalArgumentException("Invalid numeric field");
        long number = value.getAsBigDecimal().longValueExact();
        if (number < 0) throw new IllegalArgumentException("Negative counter");
        return number;
    }
    /** Players can hide their winstreak; Hypixel then leaves the value out, which is not the same as 0. */
    static String winstreak(JsonObject bw, String key) {
        if (!bw.has(key)) return "§8?";
        long streak = number(bw, key);
        return (streak >= 100 ? "§5" : streak >= 50 ? "§c" : streak >= 25 ? "§6" : streak >= 10 ? "§e" : streak >= 5 ? "§a" : streak >= 1 ? "§f" : "§7") + streak;
    }
    static String compact(long n) { return n >= 10000 ? String.format(Locale.ROOT, "%.1fk", n / 1000d) : Long.toString(n); }
    static String countColor(Category category, long count) {
        long[] thresholds;
        switch (category) {
            case WINS: thresholds = WIN_COLORS; break;
            case FINAL_DEATHS: thresholds = FINAL_DEATH_COLORS; break;
            case BEDS_BROKEN: case BEDS_LOST: thresholds = BED_COLORS; break;
            default: throw new IllegalArgumentException("Unsupported count color category");
        }
        for (int tier = thresholds.length - 1; tier >= 0; tier--)
            if (count >= thresholds[tier]) return TIER_COLORS[tier];
        return "§7";
    }
    static String kdrColor(long kills, long deaths) {
        if (deaths == 0) return kills == 0 ? "§7" : "§5";
        int tenths = java.math.BigInteger.valueOf(kills).multiply(java.math.BigInteger.TEN)
            .divide(java.math.BigInteger.valueOf(deaths)).min(java.math.BigInteger.valueOf(80)).intValue();
        if (tenths >= 80) return "§5";
        if (tenths >= 70) return "§d";
        if (tenths >= 60) return "§4";
        if (tenths >= 50) return "§c";
        if (tenths >= 40) return "§6";
        if (tenths >= 30) return "§e";
        if (tenths >= 20) return "§2";
        if (tenths >= 10) return "§a";
        if (tenths >= 5) return "§f";
        return "§7";
    }
    static String fkdrColor(long kills, long deaths) {
        // Integer thresholds use the exact ratio, without display rounding or floating-point drift.
        long ratio = deaths == 0 ? (kills == 0 ? 0 : Long.MAX_VALUE) : kills / deaths;
        if (ratio >= 100) return "§5";
        if (ratio >= 50) return "§d";
        if (ratio >= 30) return "§4";
        if (ratio >= 20) return "§c";
        if (ratio >= 10) return "§6";
        if (ratio >= 7) return "§e";
        if (ratio >= 5) return "§2";
        if (ratio >= 3) return "§a";
        if (ratio >= 1) return "§f";
        return "§7";
    }
    static String wlrColor(long wins, long losses) {
        if (losses == 0) return wins == 0 ? "§7" : "§5";
        // Compare exact tenths without floating-point rounding or overflowing long counters.
        int tenths = java.math.BigInteger.valueOf(wins).multiply(java.math.BigInteger.TEN)
            .divide(java.math.BigInteger.valueOf(losses)).min(java.math.BigInteger.valueOf(300)).intValue();
        if (tenths >= 300) return "§5";
        if (tenths >= 150) return "§d";
        if (tenths >= 90) return "§4";
        if (tenths >= 60) return "§c";
        if (tenths >= 30) return "§6";
        if (tenths >= 21) return "§e";
        if (tenths >= 15) return "§2";
        if (tenths >= 9) return "§a";
        if (tenths >= 3) return "§f";
        return "§7";
    }
    static String bblrColor(long broken, long lost) {
        if (lost == 0) return broken == 0 ? "§7" : "§5";
        int tenths = java.math.BigInteger.valueOf(broken).multiply(java.math.BigInteger.TEN)
            .divide(java.math.BigInteger.valueOf(lost)).min(java.math.BigInteger.valueOf(200)).intValue();
        if (tenths >= 200) return "§5";
        if (tenths >= 100) return "§d";
        if (tenths >= 60) return "§4";
        if (tenths >= 40) return "§c";
        if (tenths >= 20) return "§6";
        if (tenths >= 14) return "§e";
        if (tenths >= 10) return "§2";
        if (tenths >= 6) return "§a";
        if (tenths >= 2) return "§f";
        return "§7";
    }
    static String ratio(long numerator, long denominator) {
        return denominator == 0 ? (numerator == 0 ? "0.00" : "∞") : String.format(Locale.ROOT, "%.2f", (double) numerator / denominator);
    }
    static long level(long xp) {
        long level = (xp / 487000) * 100; xp %= 487000;
        for (long cost : new long[] {500, 1000, 2000, 3500}) { if (xp < cost) return level; xp -= cost; level++; }
        return level + xp / 5000;
    }
    public void close() {
        closed = true; worker.shutdownNow(); hypixelRequests.shutdownNow(); nickRequests.shutdownNow(); for (ListState list : lists) list.requests.shutdownNow(); queue.clear();
        synchronized (hypixel) { hypixel.notifyAll(); }
        synchronized (denickerPace) { denickerPace.notifyAll(); }
        synchronized (trickPace) { trickPace.notifyAll(); }
        for (ListState list : lists) synchronized (list.gate) { list.gate.notifyAll(); }
        synchronized (connections) { for (HttpURLConnection connection : connections) connection.disconnect(); connections.clear(); }
        synchronized (cache) { cache.clear(); }
    }
}
