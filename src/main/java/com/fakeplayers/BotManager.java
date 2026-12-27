package com.fakeplayers;

import io.netty.buffer.Unpooled;
import net.minecraft.entity.player.EntityPlayer;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.nbt.NBTTagCompound;
import net.minecraft.nbt.NBTTagList;
import net.minecraft.network.PacketBuffer;
import net.minecraft.network.play.server.SPacketPlayerListItem;
import net.minecraft.server.MinecraftServer;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.text.TextComponentString;
import net.minecraft.util.text.TextComponentTranslation;
import net.minecraft.util.text.TextFormatting;
import net.minecraft.world.WorldServer;
import net.minecraftforge.common.ForgeChunkManager;
import net.minecraftforge.fml.common.FMLCommonHandler;

import java.io.IOException;
import java.util.*;

public class BotManager {
    private static final String KEY = "fakeplayers_bots";
    private static final Random RAND = new Random();
    private static final String[] NAMES = {"xLucas_", "Mateo2009", "ElPanaJuan", "Sofi_mc", "DarkTomi",
            "NachoPvP", "valen_uwu", "Rodri_GG", "CamiCraft", "TheJuampi", "Dieguito77", "Luchi_xd"};

    public static class Bot {
        String name;
        UUID uuid;
        boolean online;
        int timer;                 // ticks hasta reconectar, desconectar o reaparecer
        NBTTagCompound state;      // posición, vida e inventario
        EntityBot entity;
        ForgeChunkManager.Ticket ticket;
        ChunkPos loaded;
    }

    private static class Message {
        int delay;
        final Bot bot;
        final String text;
        Message(Bot b, String t, int d) { bot = b; text = t; delay = d; }
    }

    private static final Map<String, Bot> BOTS = new LinkedHashMap<>();
    private static final List<Message> QUEUE = new ArrayList<>();
    private static BotData data;
    private static int ticks;

    private static MinecraftServer server() { return FMLCommonHandler.instance().getMinecraftServerInstance(); }

    public static void registerChunkLoading(Object mod) {
        // Los tickets viejos se descartan: se piden de nuevo al reconectar.
        ForgeChunkManager.setForcedChunkLoadingCallback(mod, (tickets, world) -> {
            for (ForgeChunkManager.Ticket t : tickets) ForgeChunkManager.releaseTicket(t);
        });
    }

    public static void start() {
        BOTS.clear();
        QUEUE.clear();
        WorldServer w = server().getWorld(0);
        data = (BotData) w.getMapStorage().getOrLoadData(BotData.class, KEY);
        if (data == null) {
            data = new BotData(KEY);
            w.getMapStorage().setData(KEY, data);
        }
        for (int i = 0; i < data.bots.tagCount(); i++) {
            NBTTagCompound t = data.bots.getCompoundTagAt(i);
            Bot b = new Bot();
            b.name = t.getString("name");
            b.uuid = t.getUniqueId("uuid");
            b.state = t.hasKey("state") ? t.getCompoundTag("state") : null;
            b.timer = 100 + RAND.nextInt(600);
            BOTS.put(b.name.toLowerCase(Locale.ROOT), b);
        }
    }

    public static void stop() {
        save();
        for (Bot b : BOTS.values()) release(b);
        BOTS.clear();
        QUEUE.clear();
        data = null;
    }

    private static void save() {
        if (data == null) return;
        NBTTagList list = new NBTTagList();
        for (Bot b : BOTS.values()) {
            snapshot(b);
            NBTTagCompound t = new NBTTagCompound();
            t.setString("name", b.name);
            t.setUniqueId("uuid", b.uuid);
            if (b.state != null) t.setTag("state", b.state);
            list.appendTag(t);
        }
        data.bots = list;
        data.markDirty();
    }

    private static void snapshot(Bot b) {
        if (b.entity != null && b.entity.getHealth() > 0) b.state = b.entity.writeToNBT(new NBTTagCompound());
    }

    public static String add(String name, BlockPos near) {
        if (BOTS.size() >= BotConfig.maximoBots) return "Se alcanzó el máximo de bots.";
        if (name == null) {
            List<String> free = new ArrayList<>();
            for (String n : NAMES) if (!BOTS.containsKey(n.toLowerCase(Locale.ROOT))) free.add(n);
            name = free.isEmpty() ? "Player" + RAND.nextInt(9999) : free.get(RAND.nextInt(free.size()));
        }
        if (!name.matches("[A-Za-z0-9_]{3,16}")) return "Nombre inválido (3-16 letras, números o _).";
        if (BOTS.containsKey(name.toLowerCase(Locale.ROOT)) || server().getPlayerList().getPlayerByUsername(name) != null)
            return "Ese nombre ya está en uso.";
        Bot b = new Bot();
        b.name = name;
        b.uuid = UUID.randomUUID();
        BOTS.put(name.toLowerCase(Locale.ROOT), b);
        connect(b, near);
        save();
        return name + " se unió.";
    }

    public static boolean remove(String name) {
        Bot b = BOTS.remove(name.toLowerCase(Locale.ROOT));
        if (b == null) return false;
        if (b.online) disconnect(b);
        save();
        return true;
    }

    public static List<String> names() {
        List<String> out = new ArrayList<>();
        for (Bot b : BOTS.values()) out.add(b.name);
        return out;
    }

    public static EntityBot entity(String name) {
        Bot b = BOTS.get(name.toLowerCase(Locale.ROOT));
        return b == null ? null : b.entity;
    }

    private static void connect(Bot b, BlockPos near) {
        b.online = true;
        b.timer = 24000 + RAND.nextInt(48000);
        broadcast(translated("multiplayer.player.joined", b.name));
        server().getPlayerList().sendPacketToAllPlayers(tabPacket(SPacketPlayerListItem.Action.ADD_PLAYER, b));
        spawn(b, near);
        if (RAND.nextInt(3) != 0) say(b.entity, pick("holaa", "buenas", "q onda", "hola gente"), 60);
    }

    private static void disconnect(Bot b) {
        snapshot(b);
        if (b.entity != null) b.entity.setDead();
        b.entity = null;
        b.online = false;
        release(b);
        server().getPlayerList().sendPacketToAllPlayers(tabPacket(SPacketPlayerListItem.Action.REMOVE_PLAYER, b));
        broadcast(translated("multiplayer.player.left", b.name));
    }

    private static TextComponentTranslation translated(String key, String name) {
        TextComponentTranslation c = new TextComponentTranslation(key, name);
        c.getStyle().setColor(TextFormatting.YELLOW);
        return c;
    }

    private static void broadcast(net.minecraft.util.text.ITextComponent c) {
        server().getPlayerList().sendMessage(c);
    }

    private static void spawn(Bot b, BlockPos near) {
        WorldServer w = server().getWorld(0);
        EntityBot e = new EntityBot(w);
        BlockPos pos;
        if (b.state != null && b.state.hasKey("Pos") && near == null) {
            e.readFromNBT(b.state);
            pos = e.getPosition();
        } else {
            if (b.state != null) e.readFromNBT(b.state);
            BlockPos base = near != null ? near : w.getSpawnPoint();
            pos = w.getTopSolidOrLiquidBlock(base.add(RAND.nextInt(9) - 4, 0, RAND.nextInt(9) - 4));
            e.setLocationAndAngles(pos.getX() + 0.5, pos.getY(), pos.getZ() + 0.5, RAND.nextFloat() * 360, 0);
        }
        e.setUniqueId(b.uuid);
        e.setCustomNameTag(b.name);
        w.getChunkFromBlockCoords(pos);
        w.spawnEntity(e);
        b.entity = e;
    }

    public static void onDeath(EntityBot e) {
        for (Bot b : BOTS.values()) {
            if (b.entity != e) continue;
            b.entity = null;
            b.state = null;       // reaparece en el spawn, sin inventario
            b.timer = 100 + RAND.nextInt(100);
            if (BotConfig.chat) QUEUE.add(new Message(b, pick("noooo", "F", "mis cosas :(", "lag!!", "nah"), 40));
            if (e.world.getGameRules().getBoolean("keepInventory")) b.state = e.writeInventory(new NBTTagCompound());
        }
    }

    public static void tick() {
        if (data == null) return;
        ticks++;
        for (Bot b : BOTS.values()) {
            b.timer--;
            if (!b.online) {
                if (b.timer <= 0) connect(b, null);
            } else if (b.entity == null) {
                if (b.timer <= 0) {
                    spawn(b, server().getWorld(0).getSpawnPoint());
                    b.timer = 24000 + RAND.nextInt(48000);
                }
            } else if (BotConfig.sesiones && b.timer <= 0) {
                if (BotConfig.chat) broadcastChat(b.name, pick("me voy, chau", "ahora vengo", "a comer, bye"));
                disconnect(b);
                b.timer = 1200 + RAND.nextInt(6000);
            } else {
                // Si el chunk se descargó, se vuelve a crear cuando cargue.
                if ((b.entity.isDead || !b.entity.isAddedToWorld())
                        && b.entity.world.isBlockLoaded(b.entity.getPosition())) {
                    snapshot(b);
                    b.entity.setDead();
                    spawn(b, null);
                }
                if (ticks % 20 == 0) keepLoaded(b);
            }
        }
        for (Iterator<Message> it = QUEUE.iterator(); it.hasNext(); ) {
            Message m = it.next();
            if (--m.delay <= 0) {
                if (m.bot.online) broadcastChat(m.bot.name, m.text);
                it.remove();
            }
        }
        if (ticks % 200 == 0) save();
    }

    private static void keepLoaded(Bot b) {
        if (!BotConfig.cargarChunks) return;
        ChunkPos c = new ChunkPos(b.entity.getPosition());
        if (c.equals(b.loaded)) return;
        if (b.ticket == null)
            b.ticket = ForgeChunkManager.requestTicket(FakePlayersMod.instance, b.entity.world, ForgeChunkManager.Type.NORMAL);
        if (b.ticket == null) return;
        for (ChunkPos old : b.ticket.getChunkList()) ForgeChunkManager.unforceChunk(b.ticket, old);
        for (int x = -1; x <= 1; x++)
            for (int z = -1; z <= 1; z++) ForgeChunkManager.forceChunk(b.ticket, new ChunkPos(c.x + x, c.z + z));
        b.loaded = c;
    }

    private static void release(Bot b) {
        if (b.ticket != null) ForgeChunkManager.releaseTicket(b.ticket);
        b.ticket = null;
        b.loaded = null;
    }

    public static void sendTabList(EntityPlayerMP p) {
        for (Bot b : BOTS.values())
            if (b.online) p.connection.sendPacket(tabPacket(SPacketPlayerListItem.Action.ADD_PLAYER, b));
    }

    /** Arma el paquete a mano para no depender de campos privados. */
    private static SPacketPlayerListItem tabPacket(SPacketPlayerListItem.Action action, Bot b) {
        PacketBuffer buf = new PacketBuffer(Unpooled.buffer());
        buf.writeEnumValue(action);
        buf.writeVarInt(1);
        buf.writeUniqueId(b.uuid);
        if (action == SPacketPlayerListItem.Action.ADD_PLAYER) {
            buf.writeString(b.name);
            buf.writeVarInt(0);                      // propiedades (skin)
            buf.writeVarInt(0);                      // supervivencia
            buf.writeVarInt(30 + RAND.nextInt(120)); // ping
            buf.writeBoolean(false);
        }
        SPacketPlayerListItem packet = new SPacketPlayerListItem();
        try {
            packet.readPacketData(buf);
        } catch (IOException ex) {
            throw new IllegalStateException(ex);
        } finally {
            buf.release();
        }
        return packet;
    }

    static String pick(String... options) { return options[RAND.nextInt(options.length)]; }

    private static void broadcastChat(String name, String text) {
        broadcast(new TextComponentTranslation("chat.type.text", new TextComponentString(name), text));
    }

    /** Responde con una demora, como si estuviera escribiendo. */
    public static void say(EntityBot e, String text, int delay) {
        if (!BotConfig.chat || e == null) return;
        for (Bot b : BOTS.values())
            if (b.entity == e) QUEUE.add(new Message(b, text, delay + text.length() * 2 + RAND.nextInt(20)));
    }

    public static void onChat(EntityPlayer player, String raw) {
        String msg = raw.toLowerCase(Locale.ROOT).replace('á', 'a').replace('é', 'e').replace('í', 'i')
                .replace('ó', 'o').replace('ú', 'u');
        boolean greeting = msg.matches(".*\\b(hola|holaa|buenas|hey)\\b.*");
        for (Bot b : BOTS.values()) {
            if (b.entity == null) continue;
            boolean named = msg.contains(b.name.toLowerCase(Locale.ROOT)) || msg.matches(".*\\b(todos|bots)\\b.*");
            if (!named) {
                if (greeting && RAND.nextBoolean()) say(b.entity, pick("hola", "holaa " + player.getName(), "buenas"), 30);
                continue;
            }
            if (msg.matches(".*\\b(sigueme|seguime|ven|veni|follow)\\b.*")) {
                b.entity.follow(player);
                say(b.entity, pick("voy", "dale", "ok ahi voy"), 20);
            } else if (msg.matches(".*\\b(para|quedate|espera|stop)\\b.*")) {
                b.entity.stay();
                say(b.entity, pick("ok", "te espero", "dale"), 20);
            } else if (msg.matches(".*\\b(libre|anda|vete)\\b.*")) {
                b.entity.free();
                say(b.entity, pick("bueno", "voy a farmear", "dale, nos vemos"), 20);
            } else if (msg.contains("haces")) {
                say(b.entity, b.entity.describe(), 30);
            } else if (msg.contains("donde")) {
                BlockPos p = b.entity.getPosition();
                say(b.entity, "en " + p.getX() + " " + p.getY() + " " + p.getZ(), 30);
            } else if (greeting) {
                say(b.entity, pick("hola!", "q onda " + player.getName()), 25);
            } else {
                say(b.entity, pick("?", "jaja", "q?", "no se", "sisi"), 35);
            }
        }
    }
}
