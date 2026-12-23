/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Collections;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

/** 23.12.2026: значки «Переможець дракона» і «Повелитель візерів» зі статистики світу. */
public class AwardsTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private static int[] kills(String json) throws IOException {
        return Awards.kills(new ObjectMapper().readTree(json));
    }

    @Test
    public void newFormat() throws IOException {
        assertArrayEquals(new int[]{2, 3}, kills("{\"stats\":{\"minecraft:killed\":{\"minecraft:ender_dragon\":2,\"minecraft:wither\":3,\"minecraft:wither_skeleton\":40}},\"DataVersion\":3955}"));
        assertArrayEquals(new int[]{0, 0}, kills("{\"stats\":{\"minecraft:killed_by\":{\"minecraft:ender_dragon\":9}},\"DataVersion\":3955}"));
    }

    @Test
    public void oldFormats() throws IOException {
        assertArrayEquals(new int[]{1, 4}, kills("{\"stat.killEntity.EnderDragon\":1,\"stat.killEntity.WitherBoss\":4,\"stat.entityKilledBy.EnderDragon\":7,\"stat.killEntity.WitherSkeleton\":5}"));
        assertArrayEquals(new int[]{1, 2}, kills("{\"stat.killEntity.ender_dragon\":1,\"stat.killEntity.wither\":2,\"stat.killEntity.wither_skeleton\":5}"));
        assertArrayEquals(new int[]{0, 0}, kills("{\"achievement.killWither\":1,\"stat.leaveGame\":3}"));
    }

    @Test
    public void onlyMineInSharedWorld() throws IOException {
        File dir = tmp.getRoot();
        File stats = new File(dir, "stats");
        Files.createDirectories(stats.toPath());
        write(new File(stats, "11111111-2222-3333-4444-555555555555.json"), 1);
        assertEquals("одна людина у світі", 1, Awards.world(dir, Collections.<String>emptySet())[0]);
        write(new File(stats, "aaaaaaaa-2222-3333-4444-555555555555.json"), 5);
        assertEquals("двоє, і жоден не я", 0, Awards.world(dir, Collections.<String>emptySet())[0]);
        assertEquals(5, Awards.world(dir, Collections.singleton("aaaaaaaa222233334444555555555555"))[0]);
        Files.write(new File(stats, "aaaaaaaa-2222-3333-4444-555555555555.json").toPath(), "{\"stats\":".getBytes(StandardCharsets.UTF_8));
        assertEquals(0, Awards.world(dir, Collections.singleton("aaaaaaaa222233334444555555555555"))[0]);
    }

    private static void write(File f, int n) throws IOException {
        Files.write(f.toPath(), ("{\"stats\":{\"minecraft:killed\":{\"minecraft:ender_dragon\":" + n + "}}}").getBytes(StandardCharsets.UTF_8));
    }
}
