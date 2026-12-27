package local.bedwarstab.core;

import java.lang.reflect.*;
import java.util.*;
import java.util.function.Function;

/**
 * Puts stats in front of messages that are already in Minecraft's chat window. Only the text of single lines is
 * exchanged, the way the game itself keeps them; no object of the client is replaced. When the client keeps its chat
 * differently, nothing happens. Names used here: avt GuiNewChat (h all lines, newest first; j scroll position; b()
 * wraps all lines again; b(int) scrolls), ava ChatLine (time, text, id), eu text component (c() plain text, a(eu) append), fa plain text.
 */
final class ChatLines {
    private static final int MAX_WAITING = 50;
    private static final class Waiting {
        final Object line; final String name; final long deadline; UUID uuid;
        Waiting(Object line, String name, long deadline) { this.line = line; this.name = name; this.deadline = deadline; }
    }
    private final StatsService stats;
    private final Field all, scroll;
    private final Class<?> lineType;
    private final Constructor<?> line, text;
    private final Method component, time, id, plain, append, wrap, scrollBy;
    private final List<Waiting> waiting = new ArrayList<>();
    private Object newest;
    private boolean failed;
    private long seen, changed;
    private volatile String state = "ready";

    static ChatLines create(ClassLoader loader, Class<?> chat, StatsService stats) {
        try { return new ChatLines(loader, chat, stats); }
        catch (ReflectiveOperationException | RuntimeException | LinkageError e) { Agent.log("Stats in chat unavailable: " + e.getClass().getSimpleName()); return null; }
    }
    private ChatLines(ClassLoader loader, Class<?> chat, StatsService stats) throws ReflectiveOperationException {
        this.stats = stats;
        lineType = Class.forName("ava", false, loader);
        Class<?> textType = Class.forName("eu", false, loader);
        all = chat.getDeclaredField("h"); all.setAccessible(true);
        scroll = chat.getDeclaredField("j"); scroll.setAccessible(true);
        line = lineType.getConstructor(int.class, textType, int.class);
        component = lineType.getMethod("a"); time = lineType.getMethod("b"); id = lineType.getMethod("c");
        text = Class.forName("fa", false, loader).getConstructor(String.class);
        plain = textType.getMethod("c"); append = textType.getMethod("a", textType);
        wrap = chat.getMethod("b"); scrollBy = chat.getMethod("b", int.class);
    }
    String state() { return state; }
    void fail(Exception e) {
        waiting.clear();
        if (!failed) { failed = true; state = "error:" + e.getClass().getSimpleName(); Agent.log("Stats in chat stopped: " + e.getClass().getSimpleName()); }
    }
    /** Switched off or not on Hypixel: messages from this time stay as they are. */
    void skip(Object chat) throws ReflectiveOperationException {
        if (failed) return;
        waiting.clear(); List<?> lines = (List<?>) all.get(chat); newest = lines.isEmpty() ? null : lines.get(0);
    }
    /** Every tick. inTab: a name's UUID when that player is in the Tab list, else null. */
    @SuppressWarnings("unchecked")
    void update(Object chat, Function<String, UUID> inTab) throws ReflectiveOperationException {
        if (failed) return;
        List<Object> lines = (List<Object>) all.get(chat);
        for (int i = 0; i < lines.size() && i < MAX_WAITING && lines.get(i) != newest; i++) {
            Object found = lines.get(i); seen++;
            if (found.getClass() != lineType) continue; // the client's own kind of line
            String name = ChatStats.speaker((String) plain.invoke(component.invoke(found)));
            if (name != null && waiting.size() < MAX_WAITING) waiting.add(new Waiting(found, name, stats.now() + ChatStats.WAIT_MILLIS));
        }
        boolean rebuilt = false;
        for (Iterator<Waiting> iterator = waiting.iterator(); iterator.hasNext();) {
            Waiting next = iterator.next();
            if (next.uuid == null) next.uuid = inTab.apply(next.name);
            // Not a player here (or a nick, who has no stats): leave the line alone.
            if (next.uuid == null || next.uuid.version() != 4 || stats.now() >= next.deadline) { iterator.remove(); continue; }
            stats.requestAlertStats(next.uuid);
            StatsService.AlertStats values = stats.alertStats(next.uuid);
            if (values == null) { if (!stats.alertState(next.uuid).equals("pending")) iterator.remove(); continue; }
            iterator.remove();
            for (int i = 0; i < lines.size(); i++) if (lines.get(i) == next.line) {
                Object decorated = text.newInstance(ChatStats.prefix(values)); append.invoke(decorated, component.invoke(next.line));
                lines.set(i, line.newInstance(time.invoke(next.line), decorated, id.invoke(next.line)));
                rebuilt = true; changed++; break;
            }
        }
        if (rebuilt) {
            int position = scroll.getInt(chat);
            wrap.invoke(chat);
            if (position > 0) scrollBy.invoke(chat, position); // wrapping jumps to the newest line
        }
        newest = lines.isEmpty() ? null : lines.get(0);
        state = "ready seen=" + seen + " changed=" + changed + " waiting=" + waiting.size();
    }
}
