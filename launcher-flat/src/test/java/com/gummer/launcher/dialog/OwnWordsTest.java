/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import org.junit.Test;

import static org.junit.Assert.*;

/** 28.12.2026 (тікети #725, #742): звіт Помічника «проблем немає» без жодного слова гравця не надсилається. */
public class OwnWordsTest {

    private static final String REPORT = "Звіт помічника, збірка «Fabric 1.21.11»\nМодлоадер: Fabric Loader 0.20.1, увімкнених модів: 0";

    @Test
    public void bareReportNeedsWords() {
        assertFalse(SupportDialog.hasOwnWords(REPORT, REPORT));
        assertFalse(SupportDialog.hasOwnWords("\n\n" + REPORT, REPORT));
        assertFalse(SupportDialog.hasOwnWords("?? \n" + REPORT, REPORT));
    }

    @Test
    public void wordsBeforeOrAfterTheReport() {
        assertTrue(SupportDialog.hasOwnWords("Гра не заходить на сервер\n" + REPORT, REPORT));
        assertTrue(SupportDialog.hasOwnWords(REPORT + "\nНе працює мікрофон", REPORT));
    }

    @Test
    public void otherLettersGoAsBefore() {
        assertTrue(SupportDialog.hasOwnWords("текст", null));
        assertTrue("звіт стерто, написано своє", SupportDialog.hasOwnWords("Не можу зайти в гру", REPORT));
    }
}
