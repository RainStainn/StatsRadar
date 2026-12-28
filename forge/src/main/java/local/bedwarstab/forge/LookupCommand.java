package local.bedwarstab.forge;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.BlockPos;

/** /statsbw, /check and /denick lookups in the chat. Handled locally, never sent to the server. */
final class LookupCommand extends CommandBase {
    private final String name;
    private final MatchWatcher watcher;
    LookupCommand(String name, MatchWatcher watcher) { this.name = name; this.watcher = watcher; }

    @Override public String getCommandName() { return name; }
    @Override public String getCommandUsage(ICommandSender sender) { return name.equals("denick") ? "/denick <nick> [filter value]" : "/" + name + " <player name>"; }
    @Override public boolean canCommandSenderUseCommand(ICommandSender sender) { return true; }
    /** A missing or impossible name is answered with the usage line. */
    @Override public void processCommand(ICommandSender sender, String[] args) {
        String input = name.equals("denick") && (args.length == 1 || args.length == 3) ? String.join(" ", args)
            : args.length == 1 ? args[0] : "";
        watcher.lookup("/" + name, input);
    }

    /** Tab completes the names of the players in the lobby. */
    @Override public List<String> addTabCompletionOptions(ICommandSender sender, String[] args, BlockPos pos) {
        List<String> names = new ArrayList<String>();
        if (args.length == 1 && Minecraft.getMinecraft().getNetHandler() != null)
            for (NetworkPlayerInfo info : Minecraft.getMinecraft().getNetHandler().getPlayerInfoMap())
                if (info.getGameProfile().getName() != null) names.add(info.getGameProfile().getName());
        return getListOfStringsMatchingLastWord(args, names.toArray(new String[0]));
    }
}
