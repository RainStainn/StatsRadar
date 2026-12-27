package local.bedwarstab.core;

import java.util.regex.*;

/** Finds who wrote a chat line, and the stats shown in front of it. Java 8 compatible: shared with the Forge mod. */
final class ChatStats {
    /** Channel ("Party > "), any number of brackets (stars, team, SHOUT, rank), the name, a guild tag, then the message. */
    private static final Pattern LINE = Pattern.compile(
        "^(?:(?:Party|Guild|Officer|Co-op|G|P|O) > |From )?(?:\\[[^\\]]{1,20}\\] ?|[^\\w\\s\\[\\]:]{1,3} )*([A-Za-z0-9_]{1,16})(?: \\[[^\\]]{1,12}\\])?: \\S.*", Pattern.DOTALL);
    /** How long a line waits for stats that are still loading. */
    static final long WAIT_MILLIS = 8000;
    private ChatStats() { }
    /** The writer's name, or null for system messages. The caller still checks that such a player is in the Tab list. */
    static String speaker(String text) {
        String plain = text == null ? "" : text.replaceAll("§.", "");
        Matcher match = LINE.matcher(plain);
        return !plain.startsWith("[StatsRadar]") && match.matches() ? match.group(1) : null;
    }
    /** "[123✫] 4.56 " in the Tab list's colours. */
    static String prefix(StatsService.AlertStats stats) {
        return Prestige.format(stats.stars()) + " " + StatsService.fkdrColor(stats.finalKills(), stats.finalDeaths()) + stats.fkdr() + " §r";
    }
}
