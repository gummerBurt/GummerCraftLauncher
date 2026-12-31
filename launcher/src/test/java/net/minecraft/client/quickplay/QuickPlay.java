package net.minecraft.client.quickplay;

import net.minecraft.client.Minecraft;
import net.minecraft.client.main.GameConfig;

public class QuickPlay {
    public static void connect(Minecraft game, GameConfig.QuickPlayData data, Object realms) {
        world(game, "Probe");
    }

    private static void world(Minecraft game, String name) {
        Minecraft.STEPS.add("world " + name);
    }
}
