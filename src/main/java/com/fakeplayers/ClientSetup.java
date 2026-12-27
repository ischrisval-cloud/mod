package com.fakeplayers;

import net.minecraftforge.client.event.ModelRegistryEvent;
import net.minecraftforge.fml.client.registry.RenderingRegistry;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.common.eventhandler.SubscribeEvent;
import net.minecraftforge.fml.relauncher.Side;

@Mod.EventBusSubscriber(modid = FakePlayersMod.MODID, value = Side.CLIENT)
public class ClientSetup {
    @SubscribeEvent
    public static void models(ModelRegistryEvent e) {
        RenderingRegistry.registerEntityRenderingHandler(EntityBot.class, RenderBot::new);
    }
}
