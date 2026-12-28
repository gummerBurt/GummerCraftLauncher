/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.prefs.LauncherPrefs;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 28.12.2026: клік по сповіщенню веде до того, про що воно. */
public class NoteFollowTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    @Before
    public void clean() {
        LauncherPrefs.init(dir.getRoot());
        Toasts.clearHistory();
    }

    private static void note(String title, String act) {
        Toasts.remember(FunIcon.Kind.CHAT, title, "text", null, act);
    }

    @Test
    public void kindIsTheWordBeforeTheNumber() {
        assertEquals("chat", NoteAct.kind("chat:380"));
        assertEquals("chat", NoteAct.kind("chat")); // записи до 1.48.6
        assertEquals("said", NoteAct.kind("said:shot:7"));
        assertEquals("", NoteAct.kind(""));
        assertEquals("", NoteAct.kind(null));
    }

    /** Відкрили скріншот чи публікацію: переглянуто і сповіщення про коментар до них. */
    @Test
    public void openedPlaceClearsNotesAboutItsComments() {
        note("a", "said:shot:7");
        note("b", "said:pub:7");
        note("c", "likes:shot:7");
        Toasts.visited("shot:7");
        assertEquals(1, Toasts.unseen());
        Toasts.visited("pub:7");
        assertEquals(0, Toasts.unseen());
    }

    /** Дві різні новини одного лобі не стирають одна одну, а два запитання поспіль це один рядок. */
    @Test
    public void lobbyQuestionsShareOneRow() {
        note("Вася питає", "said:lobby:l3");
        note("Вася питає", "said:lobby:l3");
        note("Петро питає", "said:lobby:l3");
        assertEquals(2, Toasts.history().size());
    }

    @Test
    public void playersWordsAreNotLauncherText() {
        for (String s : new String[]{"said:pub:1", "chat:5", "dm:Vasya", "support", "host"}) assertTrue(s, NoteAct.words(s));
        for (String s : new String[]{"req:Vasya", "party:1", "calls:Vasya", "news"}) assertFalse(s, NoteAct.words(s));
    }

    /** Доки картинки скріншота їдуть, замість коментарів крапки: до останнього коментаря прокрутити ще нікуди. */
    @Test
    public void scrollWaitsForTheRows() throws Exception {
        final DockFlow[] f = new DockFlow[1];
        final int[] ran = {0, 0};
        SwingUtilities.invokeAndWait(() -> {
            f[0] = new DockFlow(100000, 10, 12);
            f[0].whenOpen(() -> ran[0]++);
            f[0].await(() -> false);
            f[0].whenOpen(() -> ran[1]++);
            assertTrue(f[0].gated());
            assertEquals("рядки вже є: одразу", 1, ran[0]);
            assertEquals("ще крапки", 0, ran[1]);
        });
        for (int i = 0; i < 100 && ran[1] == 0; i++) {
            Thread.sleep(20);
            SwingUtilities.invokeAndWait(() -> { });
        }
        SwingUtilities.invokeAndWait(() -> {
            assertFalse(f[0].gated());
            f[0].show(java.util.Collections.singletonList(new JLabel("рядок")));
            assertEquals("рівно один раз", 1, ran[1]);
        });
    }
}
