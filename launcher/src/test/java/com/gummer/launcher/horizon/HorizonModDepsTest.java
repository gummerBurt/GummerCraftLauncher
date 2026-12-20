/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.horizon;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashSet;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 16.12.2026 (тікет #453): залежності мода Horizon з його horizon-mod.toml. */
public class HorizonModDepsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    @Test
    public void oceansDelightNeedsFarmersDelight() {
        String toml = "# port\nid = \"oceansdelight\"\nversion = \"1.0.2-horizon.3\"\ncapabilities = [\"registries\"]\n\n"
                + "[dependencies]\nfarmersdelight = { version = \"^0.5\", reason = \"Recipes run on it, not optional = true.\" }\n";
        assertEquals(Collections.singleton("farmersdelight"), HorizonMods.required(toml));
    }

    @Test
    public void optionalAndServerOnlyAreSkipped() {
        String toml = "id = \"a\"\n[dependencies]\nb = \"^1\"\nc = { version = \"*\", optional = true }\nd = { version = \"*\", side = \"server\" }\n"
                + "[dependencies.e]\nversion = \"*\"\n[dependencies.f]\nversion = \"*\"\noptional = true\n[incompatible]\ng = \"*\"\n";
        assertEquals(new HashSet<String>(Arrays.asList("b", "e")), HorizonMods.required(toml));
        assertTrue(HorizonMods.required("id = \"a\"\nversion = \"1\"\n").isEmpty());
    }

    @Test
    public void modPutByHandCounts() throws Exception {
        File dir = tmp.newFolder("horizon-mods");
        assertFalse(HorizonMods.present(tmp.getRoot(), "farmersdelight"));
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(new File(dir, "my file.hmod")))) {
            z.putNextEntry(new ZipEntry("horizon-mod.toml"));
            z.write("id = \"farmersdelight\"\n".getBytes(StandardCharsets.UTF_8));
        }
        assertTrue(HorizonMods.present(tmp.getRoot(), "farmersdelight"));
    }
}
