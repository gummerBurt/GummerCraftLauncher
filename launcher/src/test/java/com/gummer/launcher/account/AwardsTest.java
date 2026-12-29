/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.Test;

import java.io.IOException;

import static org.junit.Assert.assertArrayEquals;

/** 23.12.2026: значки «Переможець дракона» і «Повелитель візерів» зі статистики світу. */
public class AwardsTest {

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
}
