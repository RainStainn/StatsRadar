package local.bedwarstab.core;

import java.util.*;
import java.util.regex.*;

/**
 * Stats of the two teams next to yours, once per round. The islands stand in a circle in the order of the sidebar
 * (red, blue, green, yellow, aqua, white, pink, gray), so red's neighbors are blue and gray; with four teams they are
 * blue and yellow. Game thread only, never waits. Java 8 compatible: shared with the Forge mod.
 */
final class Neighbors {
    private static final String[] TEAMS = {"Red", "Blue", "Green", "Yellow", "Aqua", "White", "Pink", "Gray"};
    private static final String[] COLORS = {"§c", "§9", "§a", "§e", "§b", "§f", "§d", "§8"};
    private static final Pattern TEAM = Pattern.compile("^(?:\\S )?\\s*(red|blue|green|yellow|aqua|white|pink|gray)\\s*:.*?(you)?$");
    /** Teams are complete shortly after the start; after the longer time the answer is shown with what is there. */
    static final long SETTLE_MILLIS = 2000, TIMEOUT_MILLIS = 12000;

    static final class Player {
        final UUID uuid; final String name, color;
        Player(UUID uuid, String name, String color) { this.uuid = uuid; this.name = name; this.color = color; }
    }
    private long started = -1;
    void start(long now) { started = now; }
    void clear() { started = -1; }

    static int team(String color) {
        if ("§7".equals(color)) return 7;
        return Arrays.asList(COLORS).indexOf(color);
    }
    /** Neighbors of {@code own} on a map with these teams (indexes in circle order), the previous team first. */
    static List<Integer> next(int own, SortedSet<Integer> teams) {
        List<Integer> ring = new ArrayList<Integer>(teams), result = new ArrayList<Integer>();
        int at = ring.indexOf(own);
        if (at < 0) return result;
        for (int step : new int[]{ring.size() - 1, 1}) {
            int found = ring.get((at + step) % ring.size());
            if (found != own && !result.contains(found)) result.add(found);
        }
        return result;
    }
    /** Chat lines once per round, otherwise empty. sidebar: raw lines; self: your UUID; players: the Tab list without NPCs. */
    List<String> poll(long now, List<String> sidebar, UUID self, List<Player> players, StatsService stats) {
        if (started < 0 || now - started < SETTLE_MILLIS) return Collections.emptyList();
        boolean late = now - started >= TIMEOUT_MILLIS;
        SortedSet<Integer> teams = new TreeSet<Integer>(); int own = -1;
        for (String line : sidebar) {
            // Hypixel hides symbols inside the lines to keep them unique.
            Matcher match = TEAM.matcher(RoundStartTracker.clean(line).replaceAll("[^\\x20-\\x7e]", "").trim());
            if (!match.matches()) continue;
            for (int i = 0; i < TEAMS.length; i++) if (TEAMS[i].equalsIgnoreCase(match.group(1))) { teams.add(i); if (match.group(2) != null) own = i; }
        }
        boolean fromTab = teams.isEmpty();
        for (Player player : players) {
            int team = team(player.color);
            if (fromTab && team >= 0) teams.add(team);
            if (own < 0 && player.uuid.equals(self)) own = team;
        }
        List<Integer> neighbors = next(own, teams);
        if (neighbors.isEmpty()) { if (late) clear(); return Collections.emptyList(); }
        List<String> lines = new ArrayList<String>();
        StringBuilder title = new StringBuilder(StatsService.CHAT_PREFIX + "§7Neighbors: ");
        for (int i = 0; i < neighbors.size(); i++) title.append(i == 0 ? "" : " §7and ").append(COLORS[neighbors.get(i)]).append(TEAMS[neighbors.get(i)]);
        lines.add(title.toString());
        for (int team : neighbors) {
            boolean any = false;
            for (Player player : players) {
                if (team(player.color) != team) continue;
                any = true;
                stats.requestAlertStats(player.uuid);
                String state = stats.alertState(player.uuid);
                if (state.equals("pending") && !late) return Collections.emptyList();
                StatsService.AlertStats values = stats.alertStats(player.uuid);
                lines.add(StatsService.CHAT_PREFIX + COLORS[team] + player.name + " " + (values != null ? values.coloredText()
                    : state.equals("nick_or_unavailable") ? "§enicked" : "§8no stats"));
            }
            if (!any) lines.add(StatsService.CHAT_PREFIX + COLORS[team] + TEAMS[team] + " §8has no players");
        }
        clear();
        return lines;
    }
}
