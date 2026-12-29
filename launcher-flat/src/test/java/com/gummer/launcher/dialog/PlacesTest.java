/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.skcraft.launcher.util.SharedLocale;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.ResourceBundle;
import java.util.Set;

import static org.junit.Assert.*;

/** 29.12.2026: місця лаунчера в пошуку і посилання {@code #місце} у чаті ({@link Places}). */
public class PlacesTest {

    private static final String LANG = "com.gummer.launcher.lang.Launcher";
    private static final Set<String> SECTIONS = new HashSet<String>(java.util.Arrays.asList(
            "chat", "people", "party", "lobby", "hub", "forum", "news", "shop", "cosmetics"));
    private Locale was;

    @Before
    public void uk() {
        was = SharedLocale.getLocale();
        SharedLocale.loadBundle(LANG + "_uk_ua", Locale.forLanguageTag("uk-UA")); // у jar назва файлу з малих літер
    }

    @After
    public void back() {
        SharedLocale.loadBundle(LANG + "_uk_ua", was);
    }

    private static QuickAccess.Item item(String key) {
        return new QuickAccess.Item(FunIcon.Kind.BOX, key, "", () -> {
        });
    }

    @Test
    public void everyPlaceHasTextsInBothLanguages() {
        for (String lang : new String[]{"_uk_ua", "_en_us"}) {
            ResourceBundle b = ResourceBundle.getBundle(LANG + lang, Locale.ROOT);
            for (String k : Places.keys()) {
                if (SECTIONS.contains(k)) continue;
                assertTrue(lang + " " + k, b.containsKey("quick.go." + k));
                assertTrue(lang + " " + k + ".words", b.containsKey("quick.go." + k + ".words"));
            }
        }
    }

    @Test
    public void everyTagIsALinkInChatAndOpensItsPlace() {
        Set<String> seen = new HashSet<String>();
        for (String k : Places.keys()) {
            String tag = Places.tag(k);
            assertTrue("двічі " + tag, seen.add(tag));
            assertEquals(k, Places.keyOf(tag.substring(1)));
            List<ChatLinks.Hit> l = ChatLinks.find("Натисни " + tag + ", і все.");
            assertEquals(tag, 1, l.size());
            assertEquals(tag, l.get(0).url);
        }
    }

    @Test
    public void onlyKnownPlacesAreLinks() {
        assertEquals(1, ChatLinks.find("(#Нова-Збірка)").size());
        assertEquals("англійською теж", 1, ChatLinks.find("press #new-build").size());
        assertEquals(0, ChatLinks.find("#щось #1 # тікет #705").size());
        assertEquals("усередині слова", 0, ChatLinks.find("а#моди").size());
        assertEquals("частина адреси", 1, ChatLinks.find("https://a.ua/x#моди").size());
        assertEquals(2, ChatLinks.find("#моди та #шейдери").size());
    }

    @Test
    public void hintsStartAtTheHash() {
        assertEquals(0, TagHints.hash("#", 1));
        assertEquals(5, TagHints.hash("клац #нова-зб", 13));
        assertEquals("курсор перед решіткою", -1, TagHints.hash("клац #нова", 5));
        assertEquals("слово вже закінчено", -1, TagHints.hash("#моди ", 6));
        assertEquals("усередині слова", -1, TagHints.hash("а#мо", 4));
        assertEquals(-1, TagHints.hash("", 0));
    }

    @Test
    public void searchUnderstandsQuestions() {
        assertTrue(item("mods").match("як встановити мод"));
        assertTrue(item("mods").match("де моди"));
        assertTrue(item("shaders").match("як додати шейдери"));
        assertTrue(item("memory").match("пам'ять"));
        assertTrue(item("memory").match("память"));
        assertTrue(item("memory").match("Пам’ять"));
        assertTrue(item("perf").match("фпс"));
        assertTrue(item("helper").match("не запускається"));
        assertFalse(item("memory").match("шейдери"));
    }
}
