package com.fakeplayers;

import net.minecraftforge.common.config.Config;

@Config(modid = FakePlayersMod.MODID)
public class BotConfig {
    @Config.Comment("Permite que los bots rompan y pongan bloques (también respeta mobGriefing)")
    public static boolean modificarMundo = true;

    @Config.Comment("Los bots hablan en el chat")
    public static boolean chat = true;

    @Config.Comment("Los bots se desconectan y vuelven solos")
    public static boolean sesiones = true;

    @Config.Comment("Mantener cargados los chunks alrededor de cada bot")
    public static boolean cargarChunks = true;

    @Config.RangeInt(min = 1, max = 50)
    public static int maximoBots = 10;
}
