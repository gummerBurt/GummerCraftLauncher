package com.gummer.launcher.forge;

import org.junit.Test;

import static org.junit.Assert.assertArrayEquals;

/** 19.12.2026 (тікет #516): NeoForge для Minecraft 1.20.1 лежить у maven під іншим артефактом. */
public class NeoForge1201Test {

    @Test
    public void neoForge1201FromModpack() {
        // модпак пише «47.1.106», у maven це net/neoforged/forge/1.20.1-47.1.106/
        assertArrayEquals(new String[]{"net/neoforged/forge/", "forge", "1.20.1-47.1.106"},
                ForgeVersions.installerCoords(ForgeVersions.Kind.NEOFORGE, "1.20.1", "47.1.106"));
        // вже з префіксом версії гри: не подвоювати
        assertArrayEquals(new String[]{"net/neoforged/forge/", "forge", "1.20.1-47.1.106"},
                ForgeVersions.installerCoords(ForgeVersions.Kind.NEOFORGE, "1.20.1", "1.20.1-47.1.106"));
    }

    @Test
    public void otherVersionsUnchanged() {
        assertArrayEquals(new String[]{"net/neoforged/neoforge/", "neoforge", "21.1.77"},
                ForgeVersions.installerCoords(ForgeVersions.Kind.NEOFORGE, "1.21.1", "21.1.77"));
        assertArrayEquals(new String[]{"net/minecraftforge/forge/", "forge", "1.20.1-47.2.0"},
                ForgeVersions.installerCoords(ForgeVersions.Kind.FORGE, "1.20.1", "1.20.1-47.2.0"));
    }
}
