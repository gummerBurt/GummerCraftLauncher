/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import org.junit.Test;

import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 29.12.2026: моя реакція видна одразу, а не після відповіді сервера. */
public class ReactionsTest {

    @Test
    public void putAndTakeBack() {
        Map<String, Community.Reaction> was = new HashMap<String, Community.Reaction>();
        was.put("up", new Community.Reaction(3, 1, Arrays.asList("a", "b")));
        Map<String, Community.Reaction> on = Community.with(was, "up", true, "me");
        assertEquals(4, on.get("up").count);
        assertEquals(1, on.get("up").fromDiscord);
        assertTrue(on.get("up").who.contains("me"));
        assertEquals(4, Community.with(on, "up", true, "ME").get("up").count); // вдруге не рахується
        assertEquals(3, Community.with(on, "up", false, "me").get("up").count);
        Map<String, Community.Reaction> one = Community.with(Collections.<String, Community.Reaction>emptyMap(), "heart", true, "me");
        assertEquals(1, one.get("heart").count);
        assertFalse(Community.with(one, "heart", false, "me").containsKey("heart"));
    }
}
