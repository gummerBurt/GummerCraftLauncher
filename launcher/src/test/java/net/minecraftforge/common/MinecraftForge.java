package net.minecraftforge.common;

import net.minecraft.client.Minecraft;

public class MinecraftForge {
    public interface Bus {
        void start();
    }

    public static final Bus EVENT_BUS = new Bus() {
        @Override
        public void start() {
            Minecraft.STEPS.add("events on");
        }
    };
}
