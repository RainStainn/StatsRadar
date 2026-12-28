package local.bedwarstab.core;

import java.io.IOException;
import java.nio.file.Path;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import local.bedwarstab.config.DisplaySettings;
import local.bedwarstab.config.DisplaySettings.Category;

/**
 * Public entry to the stats logic the desktop app and the Badlion agent already use. The shared classes stay
 * package-private; this facade lives in their package inside the Forge mod so the mod reuses them unchanged.
 */
public final class ModStats implements AutoCloseable {
    private final StatsService service;
    private final StatsLookup lookups;

    public ModStats(Path dataRoot, Consumer<String> log) throws IOException {
        StatsService.logger = log;
        service = new StatsService(dataRoot);
        lookups = new StatsLookup(service);
    }

    public DisplaySettings displaySettings() { return service.displaySettings(); }
    public void applyDisplaySettings(DisplaySettings settings) { service.applyDisplaySettings(settings); }
    /** One cell per requested column; never waits on the network. */
    public String[] tableCells(UUID uuid, List<Category> columns) { return service.tableCells(uuid, columns); }
    /** Stars and FKDR for the line under the nametag; null while loading. */
    public String nametagLine(UUID uuid) { return service.nametagStats(uuid); }

    public void requestAlertStats(UUID uuid) { service.requestAlertStats(uuid); }
    /** Null while loading or when the player has no profile; see {@link #alertState}. */
    public Alert alert(UUID uuid) {
        StatsService.AlertStats stats = service.alertStats(uuid);
        return stats == null ? null : new Alert(stats.stars(), stats.fkdr(), stats.coloredText(), stats.qualifies());
    }
    /** Neighbor teams, chat stats, notes and the key reminder; see the shared classes of the same name. */
    public static int extraCount() { return StatsService.extraCount(); }
    public String extraLabel(int index) { return service.extraLabel(index); }
    public void toggleExtra(int index) throws IOException { service.toggleExtra(index); }
    public String keyNotice() { return service.keyNotice(); }
    public boolean hasNotes() { return !service.notes().isEmpty(); }
    /** The chat line with your note about this player, or null. */
    public String noteLine(UUID uuid, String coloredName) { String note = service.notes().get(uuid); return note == null ? null : StatsLookup.noteLine(coloredName, note); }
    public boolean chatStatsEnabled() { return service.chatStatsEnabled(); }
    public static final long CHAT_WAIT_MILLIS = ChatStats.WAIT_MILLIS;
    public static String speaker(String text) { return ChatStats.speaker(text); }
    /** Stars and FKDR for the front of a chat line; null while loading. */
    public String chatPrefix(UUID uuid) { StatsService.AlertStats stats = service.alertStats(uuid); return stats == null ? null : ChatStats.prefix(stats); }
    private final Neighbors neighbors = new Neighbors();
    private List<Neighbors.Player> neighborPlayers = new java.util.ArrayList<Neighbors.Player>();
    public void neighborsStart(long now) { if (service.neighborsEnabled()) neighbors.start(now); }
    public void neighborsClear() { neighbors.clear(); }
    /** Collect the Tab list with {@link #neighborPlayer}, then ask for the finished lines. */
    public void neighborPlayer(UUID uuid, String name, String color) { neighborPlayers.add(new Neighbors.Player(uuid, name, color)); }
    public List<String> neighborLines(long now, List<String> sidebar, UUID self) {
        List<Neighbors.Player> players = neighborPlayers; neighborPlayers = new java.util.ArrayList<Neighbors.Player>();
        return neighbors.poll(now, sidebar, self, players, service);
    }
    /** Chat line for a player blacklisted for cheating; null while unknown, "" when there is nothing to report. */
    public String cheaterLine(UUID uuid, String coloredName) { return service.cheaterLine(uuid, coloredName); }
    /** "/statsbw NAME" or "/check NAME" (command: with the slash), see StatsLookup: start on the game thread, then print what {@link #lookupLines} returns. */
    public void startLookup(String command, String name, UUID online, String color) { lookups.start(command, name, online, color); }
    public void startLookup(String command, String name, String raw, UUID online, String color) { lookups.start(command, name, raw, online, color); }
    public static String lookupName(String rawCommand) { return StatsLookup.nameIn(rawCommand); }
    public List<String> lookupLines() { return lookups.poll(); }
    /** "pending", "npc", "nick_or_unavailable" or an error state. */
    public String alertState(UUID uuid) { return service.alertState(uuid); }
    /** Lobby alert limits as typed in /config ("400", "5"). */
    public String alertText(boolean stars) { return stars ? service.alertStarsText() : service.alertFkdrText(); }
    /** Saves a typed limit when it is valid; false (nothing changed) otherwise. */
    public boolean setAlertThreshold(boolean stars, String input) throws IOException { return service.setAlertThreshold(stars, input); }

    /** Blacklists and keys in /config, see StatsService; a saved key is never returned. */
    public static int listCount() { return StatsService.listCount(); }
    public String listLabel(int index) { return service.listLabel(index); }
    public void toggleList(int index) throws IOException { service.toggleList(index); }
    public static int credentialCount() { return StatsService.credentialCount(); }
    public String credentialLabel(int which) { return service.credentialLabel(which); }
    /** The problem with the input, or null when it was saved. */
    public String saveCredential(int which, String input) throws IOException { return service.saveCredential(which, input); }
    public String credentialSaved(int which) { return service.credentialSaved(which); }

    /** Order of the Tab columns, see StatsService. */
    public List<String> visibleColumns() { return service.visibleColumns(); }
    public boolean moveColumn(String column, int step) throws IOException { return service.moveColumn(column, step); }

    public static String prestige(long stars) { return Prestige.format(stars); }
    /** "[StatsRadar] " in front of every chat line of the mod. */
    public static final String CHAT_PREFIX = StatsService.CHAT_PREFIX;
    /** A player's Tab name colour from the team's registered name and prefix. */
    public static String teamColor(String registeredName, String prefix) { return StatsService.teamColor(registeredName, prefix); }

    @Override public void close() { service.close(); }

    public static final class Alert {
        public final long stars; public final String fkdr; public final boolean qualifies;
        /** FKDR and stars in the Tab list's colours, ready for the chat line. */
        public final String text;
        Alert(long stars, String fkdr, String text, boolean qualifies) { this.stars = stars; this.fkdr = fkdr; this.text = text; this.qualifies = qualifies; }
    }

    /** Detects the start of a Bed Wars round from the sidebar, exactly like the Badlion version. */
    public static final class Rounds {
        private final RoundStartTracker tracker = new RoundStartTracker();
        /** True once per round, shortly after the sidebar switches from the waiting lobby to the match. */
        public boolean started(Object world, boolean hypixel, String title, List<String> lines, long nowMillis) {
            return tracker.observe(world, hypixel, RoundStartTracker.phase(title, lines), nowMillis);
        }
        public static boolean waiting(String title, List<String> lines) {
            return RoundStartTracker.phase(title, lines) == RoundStartTracker.Phase.WAITING;
        }
    }
}
