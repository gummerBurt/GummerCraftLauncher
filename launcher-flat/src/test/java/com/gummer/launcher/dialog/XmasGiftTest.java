/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import org.junit.Test;

import java.io.InputStream;
import java.util.List;
import java.util.Properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 24.12.2026: коли з'являється різдвяний подарунок і чи кожну прикрасу, що може випасти, лаунчер вміє назвати. */
public class XmasGiftTest {

    @Test
    public void fromTheEveToTheEndOfJanuary3InKyiv() {
        // 24.12.2026 00:00 за Києвом = 23.12.2026 22:00 UTC; кінець 04.01.2027 00:00
        long from = 1798063200000L, to = from + 11 * 24 * 3600000L;
        assertFalse(XmasGift.season(from - 1000));
        assertTrue(XmasGift.season(from));
        assertTrue("New Year's night", XmasGift.season(from + 8 * 24 * 3600000L));
        assertTrue(XmasGift.season(to - 1000));
        assertFalse(XmasGift.season(to));
    }

    @Test
    public void guestSeesItByTheClockAndPlayerByTheServer() {
        assertTrue(XmasGift.due(false, null, true));
        assertFalse(XmasGift.due(false, null, false));
        assertFalse("server has not answered yet", XmasGift.due(true, null, true));
    }

    @Test
    public void boxUnderTheTree() {
        assertEquals("guest", XmasGift.WAITS, XmasGift.box(false, null, true, false, XmasGift.NONE));
        assertEquals("server has not answered yet", XmasGift.NONE, XmasGift.box(true, null, true, false, XmasGift.NONE));
        assertEquals("opened now: a snowman instead", XmasGift.MAN, XmasGift.box(true, null, true, true, XmasGift.WAITS));
        assertEquals("the snowman stays after the holiday", XmasGift.MAN, XmasGift.box(true, null, false, false, XmasGift.MAN));
        assertEquals("a gift nobody opened is over", XmasGift.MAN, XmasGift.box(false, null, false, false, XmasGift.WAITS));
        assertEquals("no holiday", XmasGift.NONE, XmasGift.box(false, null, false, false, XmasGift.NONE));
    }

    @Test
    public void lastBoxIsShownBeforeTheServerAnswers() {
        assertEquals(XmasGift.WAITS, XmasGift.known("steve:2026:1", "Steve", 2026));
        assertEquals(XmasGift.MAN, XmasGift.known("steve:2026:2", "Steve", 2026));
        assertEquals("another account", XmasGift.NONE, XmasGift.known("alex:2026:2", "Steve", 2026));
        assertEquals("last winter", XmasGift.NONE, XmasGift.known("steve:2026:2", "Steve", 2027));
        assertEquals("nothing saved", XmasGift.NONE, XmasGift.known("", "Steve", 2026));
        long eve = 1798063200000L;
        assertEquals("one winter in December and January", XmasGift.winter(eve), XmasGift.winter(eve + 9 * 24 * 3600000L));
        assertEquals("the remembered gift waits for the server", XmasGift.WAITS, XmasGift.box(true, null, true, false, XmasGift.WAITS));
        assertEquals("the remembered snowman too", XmasGift.MAN, XmasGift.box(true, null, true, false, XmasGift.MAN));
    }

    @Test
    public void hiddenWindowIsDressedToo() {
        javax.swing.JPanel page = new javax.swing.JPanel(), button = new javax.swing.JPanel();
        page.add(button);
        assertFalse("no window at all", XmasGift.there(button));
    }

    @Test
    public void treeStandsBetweenButtons() {
        int[] name = {300, 620, 0}, help = {650, 780, 1}, manage = {788, 914, 1}, play = {928, 1160, 1};
        org.junit.Assert.assertArrayEquals(new int[]{450, 650}, XmasGift.widest(java.util.Arrays.asList(new int[]{300, 450, 0}, help, manage, play), 300, 1172));
        assertEquals("no room next to a long name", null, XmasGift.widest(java.util.Arrays.asList(name, help, manage, play), 264, 1172));
        org.junit.Assert.assertArrayEquals(new int[]{264, 650}, XmasGift.widest(java.util.Arrays.asList(help, manage, play), 264, 1172));
    }

    @Test
    public void everyItemHasNameAndSlot() throws Exception {
        List<String> all = Trinkets.all();
        assertEquals("same number of items as LC_ITEMS on the server", 70, all.size());
        for (String lang : new String[]{"uk_ua", "en_us"}) {
            Properties p = new Properties();
            try (InputStream in = new java.io.FileInputStream("../launcher/src/main/resources/com/gummer/launcher/lang/Launcher_" + lang + ".properties")) {
                p.load(new java.io.InputStreamReader(in, "UTF-8"));
            }
            for (String id : all) {
                assertTrue(lang + " " + id, p.containsKey("cos.item." + id));
                assertTrue(lang + " " + id, p.containsKey("cos.slot." + Trinkets.slot(id)));
            }
        }
    }

    /** 24.12.2026 (гаммер: «Лаймовий колір ніку» нехай пише): назва прикраси завжди разом з тим, що це. */
    @Test
    public void giftNameSaysWhatItIs() {
        com.skcraft.launcher.util.SharedLocale.loadBundle("com.gummer.launcher.lang.Launcher_uk_ua", new java.util.Locale("uk", "UA"));
        assertEquals("Лаймовий колір ніку", XmasGift.full("nk_lime", "nick"));
        assertEquals("Синій колір повідомлень", XmasGift.full("bb_blue", "bubble"));
        assertEquals("Плащ „Кріпер“", XmasGift.full("cp_creeper", "cape"));
        assertEquals("Золота рамка аватарки", XmasGift.full("gold", "frame"));
        assertEquals("Рамка аватарки „Полум'я“", XmasGift.full("fr_fire", "frame"));
        assertEquals("Зоряна шапка", XmasGift.full("wizard", "hat"));
        assertEquals("Шапка чарівника", XmasGift.full("ht_sage", "hat"));
        assertEquals("Фон сторінки „Зорепад“", XmasGift.full("bg_stars", "bg"));
        assertEquals("Широкий фон сторінки „Підводні руїни“", XmasGift.full("wd_deep", Trinkets.slot("wd_deep")));
        String[][] kinds = {{"рамка аватарки", "frame"}, {"шапка", "hat"}, {"фон сторінки", "bg"}, {"колір ніку", "nick"}, {"колір повідомлень", "bubble"}, {"плащ", "cape"}};
        for (String id : Trinkets.all()) {
            String slot = Trinkets.slot(id), name = XmasGift.full(id, slot);
            boolean said = false;
            for (String[] k : kinds) said |= k[1].equals(slot) && name.toLowerCase(java.util.Locale.ROOT).contains(k[0]);
            assertTrue(id + " " + name, said && !name.contains("{") && !name.contains("$"));
        }
    }
}
