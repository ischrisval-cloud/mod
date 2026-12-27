package com.fakeplayers;

import net.minecraft.entity.EntityCreature;
import net.minecraft.entity.ai.EntityAINearestAttackableTarget;
import net.minecraft.entity.monster.EntityEnderman;
import net.minecraft.entity.monster.EntityMob;
import net.minecraft.entity.monster.EntityPigZombie;
import net.minecraft.entity.player.EntityPlayerMP;
import net.minecraft.util.ResourceLocation;
import net.minecraftforge.common.MinecraftForge;
import net.minecraftforge.event.ServerChatEvent;
import net.minecraftforge.event.entity.EntityJoinWorldEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.event.*;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.common.gameevent.PlayerEvent;
import net.minecraftforge.fml.common.gameevent.TickEvent;
import net.minecraftforge.fml.common.registry.EntityRegistry;

@Mod(modid = FakePlayersMod.MODID, name = "Jugadores Falsos", version = "1.0", acceptedMinecraftVersions = "[1.12.2]")
public class FakePlayersMod {
    public static final String MODID = "fakeplayers";

    @Mod.Instance(MODID)
    public static FakePlayersMod instance;

    @Mod.EventHandler
    public void preInit(FMLPreInitializationEvent e) {
        EntityRegistry.registerModEntity(new ResourceLocation(MODID, "bot"), EntityBot.class,
                MODID + ".bot", 1, this, 128, 2, true);
        MinecraftForge.EVENT_BUS.register(this);
        BotManager.registerChunkLoading(this);
    }

    @Mod.EventHandler
    public void serverStarting(FMLServerStartingEvent e) {
        e.registerServerCommand(new CommandBot());
    }

    @Mod.EventHandler
    public void serverStarted(FMLServerStartedEvent e) {
        BotManager.start();
    }

    @Mod.EventHandler
    public void serverStopping(FMLServerStoppingEvent e) {
        BotManager.stop();
    }

    @SubscribeEvent
    public void onTick(TickEvent.ServerTickEvent e) {
        if (e.phase == TickEvent.Phase.END) BotManager.tick();
    }

    @SubscribeEvent
    public void onChat(ServerChatEvent e) {
        BotManager.onChat(e.getPlayer(), e.getMessage());
    }

    @SubscribeEvent
    public void onLogin(PlayerEvent.PlayerLoggedInEvent e) {
        if (e.player instanceof EntityPlayerMP) BotManager.sendTabList((EntityPlayerMP) e.player);
    }

    /** Los monstruos atacan a los bots igual que a un jugador. */
    @SubscribeEvent
    public void onJoin(EntityJoinWorldEvent e) {
        if (e.getWorld().isRemote || !(e.getEntity() instanceof EntityMob)) return;
        if (e.getEntity() instanceof EntityPigZombie || e.getEntity() instanceof EntityEnderman) return;
        EntityMob mob = (EntityMob) e.getEntity();
        mob.targetTasks.addTask(3, new EntityAINearestAttackableTarget<>((EntityCreature) mob, EntityBot.class, true));
    }
}
