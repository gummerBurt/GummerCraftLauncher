/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;

/** 29.12.2026: два слоти під значки, кожен може бути порожнім. */
public class BadgeSlotsTest {

    private static String[] slots(String... badges) {
        return ProfileBadges.slots(Arrays.asList(badges));
    }

    @Test
    public void notChosenYetOrChosenBeforeSlots() {
        assertArrayEquals(new String[]{"tester", "gc"}, slots("tester", "gc", "dragon"));
        assertArrayEquals("старий вибір з одного значка доповнюється, як раніше", new String[]{"dragon", "tester"}, slots("tester", "c:pick:dragon", "dragon"));
        assertArrayEquals(new String[]{"tester", null}, slots("tester"));
    }

    @Test
    public void emptySlotsStayEmpty() {
        assertArrayEquals(new String[]{null, null}, slots("tester", "c:pick:-+-", "dragon"));
        assertArrayEquals(new String[]{null, "dragon"}, slots("tester", "c:pick:-+dragon", "dragon"));
        assertArrayEquals(new String[]{"dragon", null}, slots("tester", "c:pick:dragon+-", "dragon"));
        assertArrayEquals("значок забрали: слот порожній", new String[]{null, null}, slots("tester", "c:pick:patron+-"));
        assertEquals(0, ProfileBadges.picked(Arrays.asList("tester", "c:pick:-+-")).size());
    }

    @Test
    public void nothingForOthersAndAWayBackForMe() {
        assertNull(ProfileBadges.chips(Arrays.asList("tester", "dragon", "c:pick:-+-")));
        assertNotNull(ProfileBadges.chips(Arrays.asList("tester", "dragon", "c:pick:-+-"), () -> { }));
        assertNull(ProfileBadges.chips(Collections.<String>emptyList(), () -> { }));
    }
}
