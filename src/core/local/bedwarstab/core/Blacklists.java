package local.bedwarstab.core;

import com.google.gson.*;
import java.util.*;

/**
 * The player blacklists shown together in one Tab column. Java 8 compatible: shared with the Forge mod.
 *
 * Urchin: GET https://api.urchin.gg/v3/player/tags?player=UUID, X-API-Key (https://api.urchin.gg/openapi.json).
 * Xadia: GET https://xadia.club/v1/player/UUID, X-API-Key (https://xadia.club/openapi.json), 600 requests / 5 min.
 * Watcher: https://docs.watchertag.com/docs, 60 requests / min; a request for 100 players counts once. Only its Bedwars list is asked.
 * Stain: https://api.stainbot.workers.dev/openapi.json, 120 requests / min and 5000 / day; a request for 32 players counts once.
 * Vega: https://api.bordic.xyz/openapi.yaml (Aurora API) and Caramel: https://foo.aurevelle.men/docs, 120 / min.
 * The last two are public: they need no key and are asked unless they are switched off.
 */
final class Blacklists {
    private Blacklists() { }

    enum Provider {
        URCHIN("Urchin", "U", "urchinKey", "tag_type", 1000),
        XADIA("Xadia", "X", "xadiaKey", "type", 500),
        WATCHER("Watcher", "W", "watcherKey", "type", 1050),
        STAIN("Stain", "S", "stainKey", "reason", 550),
        VEGA("Vega", "V", null, "type", 600),
        CARAMEL("Caramel", "C", null, "type", 550);
        /** setting: where the key is stored, null for a public list (these come last). letter: marks this list behind a tag in the Tab column. typeField: the tag category in its answer. paceMillis: request interval without quota headers. */
        final String title, letter, setting, typeField, toggle; final long paceMillis;
        Provider(String title, String letter, String setting, String typeField, long paceMillis) {
            this.title = title; this.letter = letter; this.setting = setting; this.typeField = typeField; this.paceMillis = paceMillis;
            this.toggle = "use" + title;
        }
        boolean needsKey() { return setting != null; }
        String key(Properties settings) { return needsKey() ? settings.getProperty(setting, "").trim() : ""; }
        private boolean bearer() { return this == WATCHER || this == STAIN; }
        /** Players asked for in one request. */
        int batch() { return this == STAIN ? 32 : this == WATCHER ? 100 : 1; }
        /** Request header for the key; "" sends none. */
        String header() {
            return !needsKey() ? "" : bearer() ? "Authorization" : "X-API-Key";
        }
        String headerValue(String key) { return bearer() ? "Bearer " + key : key; }
        static int keyCount() { int count = 0; for (Provider p : values()) if (p.needsKey()) count++; return count; }
    }

    /** Most serious first; this is also the order in the Tab column. */
    enum Kind {
        CHEAT("§c§l"), SNIPER("§6"), REPLAY("§e"), CAUTION("§e"), BOT("§e"), ALT("§7"), TAG("§7"), INFO("§7");
        final String color;
        Kind(String color) { this.color = color; }
    }

    /** One list's answer for one player: tags (value: false when only unverified reports exist) or an error label. */
    static final class Result {
        final Map<Kind, Boolean> tags; final String error;
        private Result(Map<Kind, Boolean> tags, String error) { this.tags = tags; this.error = error; }
        static Result error(String label) { return new Result(Collections.<Kind, Boolean>emptyMap(), label); }
        static Result of(Map<Kind, Boolean> tags) { return new Result(tags, null); }
    }

    // ---------- requests ----------
    static String address(Provider provider, UUID uuid) {
        switch (provider) {
            case URCHIN: return "https://api.urchin.gg/v3/player/tags?player=" + uuid;
            case XADIA: return "https://xadia.club/v1/player/" + uuid;
            case WATCHER: return "https://api.watchertag.com/api/v1/blacklist/bulk/bedwars"; // POST, see body
            case STAIN: return "https://api.stainbot.workers.dev/v1/check"; // POST, see body
            // Automatic tags are marked "not a cheating tag" by Vega itself.
            case VEGA: return "https://api.bordic.xyz/v3/player/blacklist?uuid=" + uuid + "&ignore_automatic_tags=true";
            default: return "https://foo.aurevelle.men/api/v1/player/" + uuid;
        }
    }

    /** Request body for several players. */
    static String body(List<UUID> players) {
        JsonArray list = new JsonArray();
        for (UUID player : players) list.add(new JsonPrimitive(player.toString()));
        JsonObject root = new JsonObject(); root.add("players", list); return root.toString();
    }
    /** One result per player in the order of the request; an answer that does not belong to its player is an error. */
    static List<Result> parseBatch(Provider provider, List<UUID> players, String json) {
        List<Result> results = new ArrayList<Result>();
        JsonArray answers = null;
        try { answers = JsonParser.parseString(json).getAsJsonObject().getAsJsonArray("results"); } catch (RuntimeException e) { /* every player gets an error */ }
        for (int i = 0; i < players.size(); i++) {
            Result result = Result.error("?");
            try {
                JsonObject answer = answers == null || answers.size() != players.size() ? null : answers.get(i).getAsJsonObject();
                if (answer != null && sameId(text(answer, provider == Provider.WATCHER ? "query" : "input"), players.get(i))) result = parse(provider, answer.toString());
            } catch (RuntimeException e) { /* stays an error */ }
            results.add(result);
        }
        return results;
    }

    private static boolean sameId(String answered, UUID player) { return answered.replace("-", "").equalsIgnoreCase(player.toString().replace("-", "")); }

    // ---------- adding a player ----------
    /** Stain: only keys of moderators may add players; the server checks that. */
    static final String ADD_ADDRESS = "https://api.stainbot.workers.dev/v1/blacklist";
    static final int REASON_MIN = 3, REASON_MAX = 200;
    static String addBody(UUID player, String reason) {
        JsonObject root = new JsonObject(); root.addProperty("player", player.toString()); root.addProperty("reason", reason); return root.toString();
    }

    /** The key as it is stored, or null when the input cannot be one. */
    static String normalize(String input) {
        String value = input == null ? "" : input.trim();
        if (value.isEmpty() || value.length() > 600) return null;
        for (int i = 0; i < value.length(); i++) if (value.charAt(i) <= ' ' || value.charAt(i) > '~') return null;
        // Some lists also hand out a ready-made Cubelify URL; take the key out of it.
        int key = value.indexOf("://") < 0 ? -1 : Math.max(value.indexOf("?key="), value.indexOf("&key="));
        if (key >= 0) { value = value.substring(key + 5); int end = value.indexOf('&'); if (end >= 0) value = value.substring(0, end); }
        return value.isEmpty() || value.contains("://") ? null : value;
    }

    // ---------- answers ----------
    /** 404 means "not listed" only where the list says so; a moved or broken address must never look like a clean player. */
    static Result notFound(Provider provider, String json) {
        boolean clean;
        switch (provider) {
            case URCHIN: case XADIA: clean = true; break;
            case VEGA: clean = json.contains("No data found"); break;
            case WATCHER: case STAIN: clean = false; break; // asked with POST, never answered with 404 for a player
            default: clean = json.contains("player_not_found");
        }
        return clean ? Result.of(Collections.<Kind, Boolean>emptyMap()) : Result.error("HTTP404");
    }
    /** Only tag categories are read; free-form reasons and reporters' names are never shown. */
    static Result parse(Provider provider, String json) {
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            if (provider == Provider.WATCHER || provider == Provider.VEGA) return parseListed(provider, root);
            if (provider == Provider.STAIN) return parseStatus(root);
            JsonArray tags = root.getAsJsonArray("tags");
            if (tags == null) return Result.error("?");
            Map<Kind, Boolean> found = new EnumMap<Kind, Boolean>(Kind.class);
            for (JsonElement element : tags) {
                JsonObject tag = element.getAsJsonObject();
                String type = text(tag, provider.typeField);
                if (type.isEmpty()) return Result.error("?");
                JsonElement verified = tag.get("verified");
                add(found, kind(type), !(verified != null && verified.isJsonPrimitive() && !verified.getAsBoolean()));
            }
            return Result.of(found);
        } catch (RuntimeException e) { return Result.error("?"); }
    }
    /** Stain only lists cheaters; the reason names the cheat. */
    private static Result parseStatus(JsonObject root) {
        String status = text(root, "status");
        Map<Kind, Boolean> found = new EnumMap<Kind, Boolean>(Kind.class);
        if (status.equals("listed")) found.put(Kind.CHEAT, text(root.getAsJsonObject("entry"), "confidence").equals("confirmed"));
        else if (!status.equals("not_listed") && !status.equals("not_found")) return Result.error("?");
        return Result.of(found);
    }
    /** Lists that answer "blacklisted: true/false" with at most one entry. */
    private static Result parseListed(Provider provider, JsonObject root) {
        JsonPrimitive listed = root.getAsJsonPrimitive("blacklisted");
        if (!listed.isBoolean()) return Result.error("?");
        Map<Kind, Boolean> found = new EnumMap<Kind, Boolean>(Kind.class);
        if (!listed.getAsBoolean()) return Result.of(found);
        JsonElement entry = root.get(provider == Provider.VEGA ? "data" : "entry");
        JsonObject tag = entry != null && entry.isJsonObject() ? entry.getAsJsonObject() : new JsonObject();
        List<String> types = texts(tag, provider.typeField), status = texts(tag, "status");
        boolean verified = provider != Provider.WATCHER || !status.contains("pending") || status.contains("evidenced");
        for (String type : types) {
            if (provider == Provider.VEGA) {
                // "Cheater/Risky" is an older tag taken over from another list: shown, but as unverified.
                int risky = type.indexOf("/Risky");
                if (risky > 0) { verified = false; type = type.substring(0, risky); }
                if (type.equals("Other")) type = "caution"; // Vega's name for caution tags
            }
            add(found, kind(type), verified);
        }
        if (found.isEmpty()) found.put(Kind.TAG, verified); // listed without a category
        return Result.of(found);
    }
    /** A field that holds one text or a list of texts. */
    private static List<String> texts(JsonObject tag, String field) {
        List<String> values = new ArrayList<String>();
        JsonElement value = tag.get(field);
        if (value != null && value.isJsonArray()) {
            for (JsonElement item : value.getAsJsonArray()) if (item.isJsonPrimitive() && !item.getAsString().trim().isEmpty()) values.add(item.getAsString().trim());
        } else if (!text(tag, field).isEmpty()) values.add(text(tag, field));
        return values;
    }
    private static void add(Map<Kind, Boolean> found, Kind kind, boolean verified) {
        Boolean before = found.get(kind);
        found.put(kind, verified || before != null && before);
    }
    private static String text(JsonObject tag, String field) {
        JsonElement value = tag.get(field);
        return value == null || !value.isJsonPrimitive() ? "" : value.getAsString().replaceAll("§.", "").trim();
    }
    static Kind kind(String type) {
        String t = " " + type.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", " ").trim() + " ";
        if (t.contains("replay")) return Kind.REPLAY;
        if (t.contains("cheat") || t.contains("hack") || t.contains("blatant") || t.contains("closet")) return Kind.CHEAT;
        if (t.contains("snip")) return Kind.SNIPER;
        if (t.contains("caution") || t.contains("risky") || t.contains("suspicious") || t.contains("annoy")) return Kind.CAUTION;
        if (t.contains(" bot")) return Kind.BOT;
        if (t.contains(" alt") || t.contains("account")) return Kind.ALT;
        if (t.contains(" info")) return Kind.INFO;
        return Kind.TAG;
    }

    // ---------- Tab column ----------
    /**
     * All answers in one cell: every kind of tag followed by the letters of the lists that report it, for example
     * "CHEAT UX SNIPER U"; "?" marks a list with only unverified reports. {@code results} holds an entry per
     * provider, null while loading; lists that are off or have no key are not active.
     */
    static String cell(Result[] results, boolean[] active) {
        StringBuilder tags = new StringBuilder();
        for (Kind kind : Kind.values()) {
            StringBuilder letters = new StringBuilder();
            for (Provider p : Provider.values()) {
                Result result = results[p.ordinal()];
                Boolean verified = !active[p.ordinal()] || result == null ? null : result.tags.get(kind);
                if (verified != null) letters.append(p.letter).append(verified ? "" : "?");
            }
            if (letters.length() > 0) tags.append(tags.length() == 0 ? "" : " ").append(kind.color).append(kind.name()).append("§r§8 ").append(letters);
        }
        if (tags.length() > 0) return tags.toString();
        // Without a tag, "–" (clean) needs an answer from every active list: errors and loading are shown instead.
        boolean any = false, loading = false;
        for (Provider p : Provider.values()) if (active[p.ordinal()]) {
            any = true;
            Result result = results[p.ordinal()];
            // A request limit ends by itself and the player is asked again, so it counts as loading, not as clean.
            if (result == null || "LIMIT".equals(result.error)) loading = true;
            else if (result.error != null) return (result.error.equals("AUTH") ? "§c" : "§e") + p.letter + ":" + result.error;
        }
        return !any ? "§8KEY" : loading ? "§8…" : "§8–";
    }
}
