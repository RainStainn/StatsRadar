package local.bedwarstab.forge;

import java.util.*;
import local.bedwarstab.core.ModStats;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.ChatLine;
import net.minecraft.client.gui.GuiNewChat;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.IChatComponent;
import net.minecraftforge.fml.relauncher.ReflectionHelper;

/** Puts stats in front of messages in the chat window; same behaviour as ChatLines in the Badlion version. */
final class ChatDecorator {
    private static final int MAX_WAITING = 50;
    private static final class Waiting {
        final ChatLine line; final String name; final long deadline; UUID uuid;
        Waiting(ChatLine line, String name, long deadline) { this.line = line; this.name = name; this.deadline = deadline; }
    }
    private final Minecraft mc = Minecraft.getMinecraft();
    private final ModStats stats;
    private final List<Waiting> waiting = new ArrayList<Waiting>();
    private ChatLine newest;
    private boolean failed;
    ChatDecorator(ModStats stats) { this.stats = stats; }

    void tick(boolean active) {
        if (failed || mc.ingameGUI == null) return;
        try { update(mc.ingameGUI.getChatGUI(), active && stats.chatStatsEnabled()); }
        catch (RuntimeException e) { failed = true; waiting.clear(); StatsRadarMod.LOG.warn("Stats in chat stopped: {}", e.getClass().getSimpleName()); }
    }
    private void update(GuiNewChat chat, boolean active) {
        List<ChatLine> lines = ReflectionHelper.getPrivateValue(GuiNewChat.class, chat, "chatLines", "field_146252_h");
        if (!active) { waiting.clear(); newest = lines.isEmpty() ? null : lines.get(0); return; }
        for (int i = 0; i < lines.size() && i < MAX_WAITING && lines.get(i) != newest; i++) {
            String name = ModStats.speaker(lines.get(i).getChatComponent().getUnformattedText());
            if (name != null && waiting.size() < MAX_WAITING) waiting.add(new Waiting(lines.get(i), name, System.currentTimeMillis() + ModStats.CHAT_WAIT_MILLIS));
        }
        boolean rebuilt = false;
        for (Iterator<Waiting> iterator = waiting.iterator(); iterator.hasNext();) {
            Waiting next = iterator.next();
            if (next.uuid == null) next.uuid = inTab(next.name);
            // Not a player here (or a nick, who has no stats): leave the line alone.
            if (next.uuid == null || next.uuid.version() != 4 || System.currentTimeMillis() >= next.deadline) { iterator.remove(); continue; }
            stats.requestAlertStats(next.uuid);
            String prefix = stats.chatPrefix(next.uuid);
            if (prefix == null) { if (!"pending".equals(stats.alertState(next.uuid))) iterator.remove(); continue; }
            iterator.remove();
            for (int i = 0; i < lines.size(); i++) if (lines.get(i) == next.line) {
                IChatComponent decorated = new ChatComponentText(prefix).appendSibling(next.line.getChatComponent());
                lines.set(i, new ChatLine(next.line.getUpdatedCounter(), decorated, next.line.getChatLineID()));
                rebuilt = true; break;
            }
        }
        if (rebuilt) {
            int position = ReflectionHelper.<Integer, GuiNewChat>getPrivateValue(GuiNewChat.class, chat, "scrollPos", "field_146250_j");
            chat.refreshChat();
            if (position > 0) chat.scroll(position); // refreshing jumps to the newest line
        }
        newest = lines.isEmpty() ? null : lines.get(0);
    }
    private UUID inTab(String name) {
        if (mc.getNetHandler() != null) for (NetworkPlayerInfo info : mc.getNetHandler().getPlayerInfoMap())
            if (name.equalsIgnoreCase(info.getGameProfile().getName())) return info.getGameProfile().getId();
        return null;
    }
}
