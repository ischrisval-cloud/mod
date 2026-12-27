package com.fakeplayers;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.command.WrongUsageException;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.text.TextComponentString;

import java.util.List;

public class CommandBot extends CommandBase {
    @Override
    public String getName() { return "bot"; }

    @Override
    public String getUsage(ICommandSender s) { return "/bot add [nombre] | remove <nombre|all> | list | tp <nombre>"; }

    @Override
    public int getRequiredPermissionLevel() { return 2; }

    @Override
    public void execute(MinecraftServer server, ICommandSender sender, String[] args) throws CommandException {
        if (args.length == 0) throw new WrongUsageException(getUsage(sender));
        String reply;
        if (args[0].equals("add")) {
            BlockPos near = sender.getEntityWorld().provider.getDimension() == 0 && sender.getCommandSenderEntity() != null
                    ? sender.getPosition() : sender.getServer().getWorld(0).getSpawnPoint();
            reply = BotManager.add(args.length > 1 ? args[1] : null, near);
        } else if (args[0].equals("list")) {
            reply = "Bots: " + String.join(", ", BotManager.names());
        } else if (args[0].equals("remove") && args.length > 1) {
            if (args[1].equals("all")) {
                for (String n : BotManager.names()) BotManager.remove(n);
                reply = "Todos eliminados.";
            } else reply = BotManager.remove(args[1]) ? "Eliminado." : "No existe.";
        } else if (args[0].equals("tp") && args.length > 1) {
            EntityBot bot = BotManager.entity(args[1]);
            if (bot == null || sender.getEntityWorld().provider.getDimension() != 0) reply = "No disponible.";
            else {
                BlockPos p = sender.getPosition();
                bot.setPositionAndUpdate(p.getX() + 0.5, p.getY(), p.getZ() + 0.5);
                reply = "Teletransportado.";
            }
        } else throw new WrongUsageException(getUsage(sender));
        sender.sendMessage(new TextComponentString(reply));
    }

    @Override
    public List<String> getTabCompletions(MinecraftServer server, ICommandSender sender, String[] args, BlockPos pos) {
        return args.length == 1 ? getListOfStringsMatchingLastWord(args, "add", "remove", "list", "tp")
                : getListOfStringsMatchingLastWord(args, BotManager.names());
    }
}
