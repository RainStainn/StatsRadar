package local.bedwarstab.forge;

import java.util.ArrayList;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.network.NetworkPlayerInfo;
import net.minecraft.command.CommandBase;
import net.minecraft.command.ICommandSender;
import net.minecraft.util.BlockPos;

/** /statsbw, /check, /srnote, /sradd, /apikeycheck and /srhelp in the chat. Handled locally, never sent to the server. */
final class LookupCommand extends CommandBase {
    private final String name;
    private final MatchWatcher watcher;
    LookupCommand(String name, MatchWatcher watcher) { this.name = name; this.watcher = watcher; }

    @Override public String getCommandName() { return name; }
    @Override public String getCommandUsage(ICommandSender sender) { return name.equals("srhelp") || name.equals("apikeycheck") ? "/" + name : "/" + name + " <player name>" + (name.equals("sradd") ? " <reason>" : ""); }
    @Override public boolean canCommandSenderUseCommand(ICommandSender sender) { return true; }
    /** A missing or impossible name is answered with the usage line. */
    @Override public void processCommand(ICommandSender sender, String[] args) {
        boolean note = (name.equals("srnote") || name.equals("sradd")) && args.length > 1;
        watcher.lookup("/" + name, args.length == 1 || note ? args[0] : "", note ? String.join(" ", java.util.Arrays.asList(args).subList(1, args.length)) : null);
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
