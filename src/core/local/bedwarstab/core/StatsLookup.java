package local.bedwarstab.core;

import com.google.gson.*;
import java.util.*;
import java.util.regex.Pattern;

/**
 * "/statsbw NAME" (stats and tags) and "/check NAME" (what each blacklist says): looks one player up and hands back finished chat lines. {@link #start} and {@link #poll} belong to
 * the game thread and never wait; the name lookup runs in the background. Java 8 compatible: shared with the Forge mod.
 */
final class StatsLookup {
    static final String STATS = "/statsbw", CHECK = "/check", NOTE = "/srnote", ADD = "/sradd", KEY = "/apikeycheck", HELP = "/srhelp";
    private static final String[] HELP_LINES = {"/config §7– settings, columns, blacklists and API keys", "/statsbw <player> §7– Bed Wars stats and blacklist tags",
        "/check <player> §7– what each blacklist says about a player", "/srnote <player> <note> §7– your own note; §f-§7 removes it, without a note it is shown",
        "/sradd <player> <reason> §7– add a player to the Stain blacklist (Stain moderators only)", "/apikeycheck §7– how long your Hypixel key should still work", "/srhelp §7– this list"};
    static String usage(String command) { return StatsService.CHAT_PREFIX + "§7Usage: §f" + command + " <player name>" + (command.equals(NOTE) ? " <note> §7(- removes it)" : command.equals(ADD) ? " <reason>" : ""); }
    /** After this time the answer is shown with whatever has arrived. */
    static final long TIMEOUT_MILLIS = 15000;
    private static final int MAX_RUNNING = 5;
    private static final Pattern NAME = Pattern.compile("[A-Za-z0-9_]{1,16}");

    private static final class Running {
        final String command, typed; long deadline;
        volatile String name, problem, answer; volatile UUID uuid;
        String color = "§f", note; boolean requested;
        Running(String command, String typed, long deadline) { this.command = command; this.typed = typed; this.name = typed; this.deadline = deadline; }
    }
    private final StatsService service;
    private final List<Running> running = new ArrayList<Running>();
    private final List<String> ready = new ArrayList<String>();
    StatsLookup(StatsService service) { this.service = service; }

    /** The command a chat text starts with, or null for another command or ordinary chat. */
    static String commandIn(String text) {
        String first = text == null ? "" : text.trim().split("\\s+")[0];
        return first.equalsIgnoreCase(STATS) ? STATS : first.equalsIgnoreCase(CHECK) ? CHECK : first.equalsIgnoreCase(NOTE) ? NOTE : first.equalsIgnoreCase(ADD) ? ADD : first.equalsIgnoreCase(KEY) ? KEY : first.equalsIgnoreCase(HELP) ? HELP : null;
    }
    /** The typed name, "" when it is missing or impossible, null when the text is another command or ordinary chat. */
    static String nameIn(String text) {
        if (commandIn(text) == null) return null;
        String[] words = text.trim().split("\\s+");
        return (words.length == 2 || words.length > 2 && takesText(commandIn(text))) && NAME.matcher(words[1]).matches() ? words[1] : "";
    }

    private static boolean takesText(String command) { return NOTE.equals(command) || ADD.equals(command); }
    /** The note or reason typed after the name, or null when there is none. */
    static String noteIn(String text) {
        String[] words = text.trim().split("\\s+", 3);
        return takesText(commandIn(text)) && words.length == 3 ? words[2] : null;
    }
    void start(String command, String name, UUID online, String color) { start(command, name, online, color, null); }
    /** online: the player's UUID when they are in the Tab list (nicked players have no version-4 UUID), else null. */
    void start(String command, String name, UUID online, String color, String note) {
        if (command.equals(HELP)) {
            ready.add(StatsService.CHAT_PREFIX + "§7Commands, handled only on your PC:");
            for (String line : HELP_LINES) ready.add("§f" + line);
            return;
        }
        if (command.equals(KEY)) { ready.addAll(service.keyLines()); return; }
        if (name == null || !NAME.matcher(name).matches()) { ready.add(usage(command)); return; }
        if (command.equals(ADD)) {
            note = note == null ? "" : note.replaceAll("§.?", "").replaceAll("\\s+", " ").trim();
            if (note.isEmpty()) { ready.add(usage(command)); return; }
            if (note.length() < Blacklists.REASON_MIN || note.length() > Blacklists.REASON_MAX) { ready.add(StatsService.CHAT_PREFIX + "§cThe reason needs " + Blacklists.REASON_MIN + " to " + Blacklists.REASON_MAX + " characters."); return; }
        }
        if (online != null && online.version() != 4 && online.version() != 2) {
            ready.add(StatsService.CHAT_PREFIX + color + name + " §7is §enicked§7" + (command.equals(CHECK) ? ", so the blacklists cannot be asked." : command.equals(NOTE) ? ", so a note would not find them again." : command.equals(ADD) ? ", so the real account is unknown. Nothing was added." : ".")); return;
        }
        for (Running other : running) if (other.command.equals(command) && other.typed.equalsIgnoreCase(name)) { if (!command.equals(ADD)) other.note = note; return; }
        if (running.size() >= MAX_RUNNING) { ready.add(StatsService.CHAT_PREFIX + "§ePlease wait for the other lookups first."); return; }
        final Running lookup = new Running(command, name, service.now() + TIMEOUT_MILLIS); lookup.note = note;
        running.add(lookup);
        if (online != null && online.version() == 4) { lookup.color = color; lookup.uuid = online; return; }
        Thread thread = new Thread(() -> resolve(lookup), "BedwarsTab-Lookup");
        thread.setDaemon(true); thread.start();
    }
    private void resolve(Running lookup) {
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

    private void add(final Running lookup) {
        final String name = lookup.color + lookup.name, reason = lookup.note;
        Thread thread = new Thread(() -> {
            try { lookup.answer = service.addToBlacklist(lookup.uuid, name, reason); }
            catch (RuntimeException e) { lookup.answer = "§cThe player could not be added (?)."; }
        }, "BedwarsTab-Add");
        thread.setDaemon(true); thread.start();
    }
    /** Saves, removes ("-") or shows a note. */
    private String note(Running lookup) {
        PlayerNotes notes = service.notes(); String name = lookup.color + lookup.name, saved = notes.get(lookup.uuid);
        if (lookup.note == null) return saved == null ? StatsService.CHAT_PREFIX + "§7No note about " + name + "§7. Add one: §f" + NOTE + " " + lookup.name + " <note>" : noteLine(name, saved);
        boolean remove = lookup.note.trim().equals("-");
        try { notes.put(lookup.uuid, remove ? "" : lookup.note); }
        catch (java.io.IOException e) { return StatsService.CHAT_PREFIX + "§cThe note could not be saved."; }
        saved = notes.get(lookup.uuid);
        return saved == null ? StatsService.CHAT_PREFIX + "§7Note about " + name + " §7removed." : StatsService.CHAT_PREFIX + "§aNote saved: " + name + " §8– §f" + saved;
    }
    static String noteLine(String coloredName, String note) { return StatsService.CHAT_PREFIX + "§7Note: " + coloredName + " §8– §f" + note; }

    /** Chat lines that are finished since the last call. */
    List<String> poll() {
        for (Iterator<Running> iterator = running.iterator(); iterator.hasNext();) {
            Running lookup = iterator.next();
            boolean late = service.now() >= lookup.deadline;
            if (lookup.problem != null) { ready.add(StatsService.CHAT_PREFIX + lookup.problem); iterator.remove(); continue; }
            if (lookup.answer != null) { ready.add(StatsService.CHAT_PREFIX + lookup.answer); iterator.remove(); continue; }
            if (lookup.uuid == null) {
                if (late) { ready.add(StatsService.CHAT_PREFIX + "§cThe name lookup took too long. Try again in a moment."); iterator.remove(); }
                continue;
            }
            if (lookup.command.equals(NOTE)) { ready.add(note(lookup)); iterator.remove(); continue; }
            if (lookup.command.equals(ADD)) {
                if (!lookup.requested) { lookup.requested = true; lookup.deadline = service.now() + TIMEOUT_MILLIS; add(lookup); }
                else if (late) { ready.add(StatsService.CHAT_PREFIX + "§eNo answer from Stain. Look with §f/check §ewhether it worked before you try again."); iterator.remove(); }
                continue;
            }
            service.requestLookup(lookup.uuid, !lookup.requested);
            lookup.requested = true;
            String name = lookup.color + lookup.name;
            List<String> lines = lookup.command.equals(CHECK) ? service.checkLines(lookup.uuid, name, late) : service.lookupLines(lookup.uuid, name, late);
            if (lines != null) { ready.addAll(lines); iterator.remove(); }
        }
        if (ready.isEmpty()) return Collections.emptyList();
        List<String> result = new ArrayList<String>(ready); ready.clear(); return result;
    }
}
