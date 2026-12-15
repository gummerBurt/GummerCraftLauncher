package com.gummer.launcher.manage;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 15.12.2026, аудит наборів: Embeddium дає id «rubidium», і «несумісний з Rubidium» знаходило його самого. */
public class ConflictSelfTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static void mod(File jar, String... ids) throws IOException {
        StringBuilder toml = new StringBuilder("modLoader=\"javafml\"\nloaderVersion=\"[47,)\"\n");
        for (String id : ids) toml.append("[[mods]]\nmodId=\"").append(id).append("\"\nversion=\"1\"\n");
        try (ZipOutputStream z = new ZipOutputStream(Files.newOutputStream(jar.toPath()))) {
            z.putNextEntry(new ZipEntry("META-INF/mods.toml"));
            z.write(toml.toString().getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
        }
    }

    @Test
    public void modIsNotInConflictWithItself() throws IOException {
        File mods = tmp.newFolder("mods");
        mod(new File(mods, "embeddium-0.3.31.jar"), "embeddium", "rubidium");
        assertTrue(ModrinthBrowse.looksInstalled(mods, null, "rubidium"));
        assertFalse(ModrinthBrowse.conflictInstalled(mods, null, "rubidium", Collections.<String>emptySet(),
                Collections.singletonList("embeddium-0.3.31.jar")));
    }

    @Test
    public void realConflictIsStillFound() throws IOException {
        File mods = tmp.newFolder("mods");
        mod(new File(mods, "embeddium-0.3.31.jar"), "embeddium", "rubidium");
        mod(new File(mods, "renderer.jar"), "rubidium");
        assertTrue(ModrinthBrowse.conflictInstalled(mods, null, "rubidium", Collections.<String>emptySet(),
                Collections.singletonList("embeddium-0.3.31.jar")));
    }
}
