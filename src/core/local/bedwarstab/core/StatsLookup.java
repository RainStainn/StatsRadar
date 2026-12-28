package local.bedwarstab.core;

import com.google.gson.*;
import java.util.*;
import java.util.regex.Pattern;

/**
 * Local Bedwars stats, blacklist and denick commands: looks players up and hands back finished chat lines. {@link #start} and {@link #poll} belong to
 * the game thread and never wait; the name lookup runs in the background. Java 8 compatible: shared with the Forge mod.
 */
final class StatsLookup {
    static final String STATS = "/statsbw", CHECK = "/check", DENICK = "/denick";
    static String usage(String command) {
        return StatsService.CHAT_PREFIX + (command.equals(DENICK)
            ? "§7Usage: §f/denick <nick> [final_kills|beds_broken|kill_messages|cosmetic_type] <value>"
            : "§7Usage: §f" + command + " <player name>");
    }
    /** After this time the answer is shown with whatever has arrived. */
    static final long TIMEOUT_MILLIS = 15000;
    private static final int MAX_RUNNING = 5;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");
    private static final Set<String> DENICK_FILTERS = new HashSet<String>(Arrays.asList("final_kills", "beds_broken", "kill_effect",
        "victory_dance", "kill_messages", "island_topper", "npc_skin", "glyph", "bed_destroy", "wood_type", "figurine"));

    private static final class Running {
        final String command, typed; final long deadline;
        volatile String name, problem; volatile UUID uuid;
        volatile StatsService.NickMatch denickDetails;
        String evidenceFilter, evidenceValue;
        String color = "§f"; boolean requested;
        Running(String command, String typed, long deadline) { this.command = command; this.typed = typed; this.name = typed; this.deadline = deadline; }
    }
    private final StatsService service;
    private final List<Running> running = new ArrayList<Running>();
    private final List<String> ready = new ArrayList<String>();
    StatsLookup(StatsService service) { this.service = service; }

    /** The command a chat text starts with, or null for another command or ordinary chat. */
    static String commandIn(String text) {
        String first = text == null ? "" : text.trim().split("\\s+")[0];
        return first.equalsIgnoreCase(STATS) ? STATS : first.equalsIgnoreCase(CHECK) ? CHECK : first.equalsIgnoreCase(DENICK) ? DENICK : null;
    }
    /** The typed name, "" when it is missing or impossible, null when the text is another command or ordinary chat. */
    static String nameIn(String text) {
        if (commandIn(text) == null) return null;
        String[] words = text.trim().split("\\s+");
        if ((words.length == 2 || words.length == 4) && NAME.matcher(words[1]).matches()) {
            if (words.length == 2 || evidenceIn(text) != null) return words[1];
        }
        return "";
    }
    private static String[] evidenceIn(String text) {
        String[] words = text.trim().split("\\s+");
        if (words.length != 4 || !words[0].equalsIgnoreCase(DENICK) || !NAME.matcher(words[1]).matches()) return null;
        String filter = words[2].toLowerCase(Locale.ROOT), value = words[3];
        if (!DENICK_FILTERS.contains(filter)) return null;
        if (filter.equals("final_kills") || filter.equals("beds_broken")) {
            if (!value.matches("[0-9]{1,9}")) return null;
            try { if (Long.parseLong(value) <= 0) return null; } catch (NumberFormatException e) { return null; }
        } else if (!value.matches("[A-Za-z0-9_,]{1,100}")) return null;
        return new String[]{filter, value};
    }

    /** online: the player's UUID when they are in the Tab list (nicked players have no version-4 UUID), else null. */
    void start(String command, String name, UUID online, String color) {
        start(command, name, command + " " + name, online, color);
    }
    void start(String command, String name, String raw, UUID online, String color) {
        if (name == null || !NAME.matcher(name).matches()) { ready.add(usage(command)); return; }
        if (!command.equals(DENICK) && online != null && online.version() != 4 && online.version() != 2) {
            ready.add(StatsService.CHAT_PREFIX + color + name + " §7is §enicked§7" + (command.equals(CHECK) ? ", so the blacklists cannot be asked." : ".")); return;
        }
        for (Running other : running) if (other.command.equals(command) && other.typed.equalsIgnoreCase(name)) return;
        if (running.size() >= MAX_RUNNING) { ready.add(StatsService.CHAT_PREFIX + "§ePlease wait for the other lookups first."); return; }
        String[] evidence = command.equals(DENICK) ? evidenceIn(raw) : null;
        final long timeout = command.equals(DENICK) ? 60000 : TIMEOUT_MILLIS;
        final Running lookup = new Running(command, name, service.now() + timeout);
        if (evidence != null) { lookup.evidenceFilter = evidence[0]; lookup.evidenceValue = evidence[1]; }
        running.add(lookup);
        if (!command.equals(DENICK) && online != null && online.version() == 4) { lookup.color = color; lookup.uuid = online; return; }
        Thread thread = new Thread(() -> resolve(lookup), "BedwarsTab-Lookup");
        thread.setDaemon(true); thread.start();
    }
    private void resolve(Running lookup) {
        if (lookup.command.equals(DENICK)) {
            StatsService.NickReply reply = lookup.evidenceFilter == null ? service.denick(lookup.typed)
                : service.denickByEvidence(lookup.typed, lookup.evidenceFilter, lookup.evidenceValue);
            if (reply.match != null) {
                if (reply.match.uuid == null) { lookup.problem = "§eTrickAPI found this nick, but its real UUID is not available."; return; }
                if (reply.match.name.isEmpty()) { lookup.problem = "§eA player matched, but TrickAPI could not return their real name."; return; }
                lookup.name = reply.match.name; lookup.uuid = reply.match.uuid; lookup.denickDetails = reply.match; return;
            }
            if (lookup.evidenceFilter != null && reply.trickCode == -1) lookup.problem = "§cSet your TrickAPI key in /config → API keys for filtered denicks.";
            else if (reply.denickerCode == -1 && reply.trickCode == -1) lookup.problem = "§cSet a Denicker or TrickAPI key in /config → API keys first.";
            else if (reply.denickerCode == 401 || reply.denickerCode == 403 || reply.trickCode == 401 || reply.trickCode == 403)
                lookup.problem = "§cA Denicker API key is missing, invalid, or does not have access. Check /config → API keys.";
            else if (reply.denickerCode == 429 || reply.trickCode == 429) lookup.problem = "§eDenick request limit reached. Try again later.";
            else if ((reply.denickerCode == 200 || reply.denickerCode == 404 || reply.denickerCode == -1)
                && (reply.trickCode == 200 || reply.trickCode == 404 || reply.trickCode == -1))
                lookup.problem = "§cNo player was found for nick §f" + lookup.typed + "§c.";
            else lookup.problem = "§cNick lookup failed. Try again in a moment.";
            return;
        }
        StatsService.Reply reply = service.profile(lookup.typed);
        try {
            if (reply.code == 200) {
                JsonObject profile = JsonParser.parseString(reply.body).getAsJsonObject();
                String id = profile.get("id").getAsString();
                if (!id.matches("[0-9a-fA-F]{32}")) throw new IllegalArgumentException("id");
                String name = profile.get("name").getAsString();
                if (NAME.matcher(name).matches()) lookup.name = name;
                lookup.uuid = UUID.fromString(id.replaceFirst("(.{8})(.{4})(.{4})(.{4})(.{12})", "$1-$2-$3-$4-$5"));
            } else if (reply.code == 404 || reply.code == 204) lookup.problem = "§cNo Minecraft player is called §f" + lookup.typed + "§c.";
            else lookup.problem = "§cThe name lookup failed (" + StatsService.label(reply.code) + "). Try again in a moment.";
        } catch (RuntimeException e) { lookup.problem = "§cThe name lookup failed (?). Try again in a moment."; }
    }

    /** Chat lines that are finished since the last call. */
    List<String> poll() {
        for (Iterator<Running> iterator = running.iterator(); iterator.hasNext();) {
            Running lookup = iterator.next();
            boolean late = service.now() >= lookup.deadline;
            if (lookup.problem != null) { ready.add(StatsService.CHAT_PREFIX + lookup.problem); iterator.remove(); continue; }
            if (lookup.uuid == null) {
                if (late) { ready.add(StatsService.CHAT_PREFIX + "§cThe name lookup took too long. Try again in a moment."); iterator.remove(); }
                continue;
            }
            service.requestLookup(lookup.uuid, !lookup.requested);
            lookup.requested = true;
            String name = lookup.color + lookup.name;
            List<String> lines = lookup.command.equals(CHECK) ? service.checkLines(lookup.uuid, name, late)
                : lookup.command.equals(DENICK) ? service.denickLines(lookup.typed, lookup.name, lookup.uuid, lookup.denickDetails, late) : service.lookupLines(lookup.uuid, name, late);
            if (lines != null) { ready.addAll(lines); iterator.remove(); }
        }
        if (ready.isEmpty()) return Collections.emptyList();
        List<String> result = new ArrayList<String>(ready); ready.clear(); return result;
    }
}
