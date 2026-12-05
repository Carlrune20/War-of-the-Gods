package com.warofthegods.command;

import static com.warofthegods.command.CommandRts.requireOp;
import static com.warofthegods.command.CommandRts.send;

import java.lang.management.GarbageCollectorMXBean;
import java.lang.management.ManagementFactory;

import net.minecraft.command.CommandBase;
import net.minecraft.command.CommandException;
import net.minecraft.command.ICommandSender;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.event.ClickEvent;
import net.minecraft.util.ChatComponentText;
import net.minecraft.util.EnumChatFormatting;

import com.warofthegods.Config;
import com.warofthegods.game.Game;
import com.warofthegods.game.GameManager;
import com.warofthegods.game.Perf;
import com.warofthegods.game.Team;
import com.warofthegods.web.Viewer;
import com.warofthegods.web.WebServer;

/**
 * /rts memory, perf and web: how the server is doing, and the web map.
 */
final class RtsServerCommands {

    private RtsServerCommands() {}

    /**
     * Shows how full the server's memory is and how much time the garbage collector has spent, with how big the
     * current game is, so ops can judge whether to change the heap size or the map settings.
     */
    static void memory(ICommandSender sender) {
        requireOp(sender);
        Runtime runtime = Runtime.getRuntime();
        long mb = 1024L * 1024L;
        send(sender, EnumChatFormatting.GOLD + "Server memory");
        send(
            sender,
            "Heap: " + (runtime.totalMemory() - runtime.freeMemory()) / mb
                + " MB used (includes garbage not yet"
                + " collected), "
                + runtime.totalMemory() / mb
                + " MB committed, "
                + runtime.maxMemory() / mb
                + " MB maximum");
        long collections = 0;
        long collectionMillis = 0;
        for (GarbageCollectorMXBean collector : ManagementFactory.getGarbageCollectorMXBeans()) {
            collections += Math.max(0, collector.getCollectionCount());
            collectionMillis += Math.max(0, collector.getCollectionTime());
        }
        send(sender, "Garbage collections so far: " + collections + ", " + collectionMillis + " ms in total");
        Game game = GameManager.getGame();
        if (game == null) {
            send(sender, "No game is running");
            return;
        }
        int units = 0;
        for (Team team : game.getTeams()) {
            units += game.countUnits(team);
        }
        send(
            sender,
            "Game #" + game.getNumber()
                + ": "
                + units
                + " units, "
                + game.getBuildings()
                    .size()
                + " buildings, "
                + game.getTrees()
                    .size()
                + " trees");
    }

    /** For testing: lifts the fog of war for everyone, or brings it back. */
    /** Shows where the server's tick time has gone since the last reset; with reset, starts counting afresh. */
    static void perf(ICommandSender sender, String[] args) {
        requireOp(sender);
        if (args.length > 0 && args[0].equalsIgnoreCase("reset")) {
            Perf.reset();
            send(sender, "Tick timings reset");
            return;
        }
        send(sender, EnumChatFormatting.GOLD + "Server tick time");
        for (String line : Perf.report()) {
            send(sender, line);
        }
    }

    /**
     * Makes a one-time login link to the web map. A player gets one for themselves; an op can send one to another
     * player, or get an observer link that belongs to no team. The server console gets an observer link by default.
     */
    static void web(ICommandSender sender, String[] args) {
        WebServer server = WebServer.get();
        if (server == null) {
            throw new CommandException("The web map is not running. Check the web section of config/warofthegods.cfg");
        }
        boolean console = !(sender instanceof EntityPlayer);
        boolean observer = args.length == 0 ? console : args[0].equalsIgnoreCase("observer");
        if (observer) {
            requireOp(sender);
            String url = webLink(server, Viewer.observer());
            String message = "Web map observer link, valid once for " + Config.webLinkMinutes + " minutes:";
            if (console) {
                send(sender, message + " " + url);
            } else {
                send(sender, EnumChatFormatting.GOLD + message);
                sendLink((EntityPlayer) sender, url);
            }
            return;
        }
        EntityPlayerMP player = args.length > 0 ? CommandBase.getPlayer(sender, args[0])
            : CommandBase.getCommandSenderAsPlayer(sender);
        if (player != sender) {
            requireOp(sender);
        }
        String url = webLink(server, Viewer.player(player.getUniqueID(), player.getCommandSenderName()));
        send(
            player,
            EnumChatFormatting.GOLD + "Your web map link works once and for "
                + Config.webLinkMinutes
                + " minutes. Do not share it:");
        sendLink(player, url);
        if (player != sender) {
            send(sender, "Sent a web map link to " + player.getCommandSenderName());
        }
    }

    private static void sendLink(EntityPlayer player, String url) {
        ChatComponentText link = new ChatComponentText(url);
        link.getChatStyle()
            .setColor(EnumChatFormatting.AQUA)
            .setUnderlined(true)
            .setChatClickEvent(new ClickEvent(ClickEvent.Action.OPEN_URL, url));
        player.addChatMessage(link);
    }

    private static String webLink(WebServer server, Viewer viewer) {
        return WebServer.publicUrl() + "/?token="
            + server.getSessions()
                .createLinkToken(viewer);
    }
}
