/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.forge;

import org.junit.Test;

import java.nio.charset.StandardCharsets;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 01.01.2027: списки версій для найпершого старту лежать у jar і в них є те, що радить майстер. */
public class BundledListTest {

    @Test
    public void listsAreInTheJar() {
        String forge = text("forge_versions.xml"), neo = text("neoforge_versions.xml");
        for (String mc : new String[]{"1.20.1", "1.19.2", "1.18.2", "1.16.5", "1.12.2"}) assertTrue(mc, forge.contains("<version>" + mc + "-"));
        for (String v : new String[]{"21.1.", "21.4."}) assertTrue(v, neo.contains("<version>" + v));
        assertNull("promotions чекаємо завжди: він швидкий", ForgeVersions.bundled("forge_promotions.json"));
    }

    private static String text(String name) {
        byte[] b = ForgeVersions.bundled(name);
        assertNotNull(name, b);
        return new String(b, StandardCharsets.UTF_8);
    }
}
