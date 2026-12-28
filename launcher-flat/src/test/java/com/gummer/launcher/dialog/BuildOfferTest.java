/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 28.12.2026: кому показати «Створимо збірку?». */
public class BuildOfferTest {

    @Test
    public void onlyWithoutBuildsAndNotWithTheFirstRun() {
        assertTrue("закрив майстер, збірок досі немає", BuildOffer.wanted(false, false, 0));
        assertTrue(BuildOffer.wanted(false, false, 1));
        assertFalse("два рази, і досить", BuildOffer.wanted(false, false, 2));
        assertFalse("відповів", BuildOffer.wanted(false, false, 99));
        assertFalse("збірка вже є", BuildOffer.wanted(true, false, 0));
        assertFalse("у цьому запуску питає майстер", BuildOffer.wanted(false, true, 0));
    }
}
