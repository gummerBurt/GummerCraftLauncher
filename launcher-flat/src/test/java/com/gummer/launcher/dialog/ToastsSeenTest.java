/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.prefs.LauncherPrefs;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 24.12.2026: цифра на дзвіночку зникає, коли гравець вже переглянув те, про що сповіщення. */
public class ToastsSeenTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    @Before
    public void clean() {
        LauncherPrefs.init(dir.getRoot());
        Toasts.clearHistory();
    }

    private static void note(String act) {
        Toasts.remember(FunIcon.Kind.CHAT, "title " + act, "text", null, act);
    }

    private static Friends.State state(String json) throws Exception {
        Method m = Friends.class.getDeclaredMethod("parse", com.fasterxml.jackson.databind.JsonNode.class);
        m.setAccessible(true);
        return (Friends.State) m.invoke(null, new ObjectMapper().readTree(json));
    }

    @Test
    public void openedPlaceClearsOnlyItsNotes() {
        note("pub:ab12");
        note("likes:pub:ab12");
        note("shot:77");
        note(null);
        assertEquals(4, Toasts.unseen());
        Toasts.visited("pub:AB12");
        assertEquals(2, Toasts.unseen());
        Toasts.visited("pub:zz");
        assertEquals(2, Toasts.unseen());
        for (Toasts.Note n : Toasts.history()) assertEquals(n.act, n.act.endsWith("pub:ab12"), n.seen);
    }

    @Test
    public void seenSurvivesRestart() throws Exception {
        note("topic:5");
        note("topic:6");
        Toasts.visited("topic:5");
        Field of = Toasts.class.getDeclaredField("historyOf");
        of.setAccessible(true);
        of.set(null, null); // як після перезапуску: історія читається з диска
        assertEquals(1, Toasts.unseen());
        assertEquals("topic:6", Toasts.history().get(0).act);
        assertTrue(Toasts.history().get(1).seen);
    }

    /** Нове повідомлення від того самого друга знову рахується. */
    @Test
    public void newMessageCountsAgain() {
        note("dm:Vasya");
        Toasts.visited("dm:vasya");
        assertEquals(0, Toasts.unseen());
        note("dm:Vasya");
        assertEquals(1, Toasts.unseen());
        assertEquals(1, Toasts.history().size());
    }

    @Test
    public void answeredRequestAndReadMessageAreOver() throws Exception {
        Friends.State waits = state("{\"me\":\"me\",\"friends\":[{\"nick\":\"Olia\",\"unread\":2}],\"incoming\":[{\"nick\":\"Petro\"}]}");
        Friends.State done = state("{\"me\":\"me\",\"friends\":[{\"nick\":\"Olia\",\"unread\":0},{\"nick\":\"Petro\"}],\"incoming\":[]}");
        assertEquals(1, waits.incoming.size());
        assertEquals(2, waits.unreadMessages());
        for (String act : new String[]{"req:Petro", "dm:olia", "people", "dm:"}) {
            assertFalse(act, NoteAct.over(act, waits));
            assertTrue(act, NoteAct.over(act, done));
        }
        // про це стан друзів нічого не каже: чекає, доки гравець відкриє
        for (String act : new String[]{"pub:1", "topic:2", "lobby:3", "news", "", "dm:Nobody", "want:Olia"}) assertFalse(act, NoteAct.over(act, done));

        note("req:Petro");
        note("dm:Olia");
        note("news");
        NoteAct.settle(waits);
        assertEquals(3, Toasts.unseen());
        NoteAct.settle(done);
        assertEquals(1, Toasts.unseen());
    }

    /** Плащ на фігурці: малюнок ззовні, ззаду його видно, спереду за тілом ні. */
    @Test
    public void capeIsBehindTheBody() {
        assertNull(Trinkets.capeSkin(null));
        assertNull(Trinkets.capeSkin("no_such_cape"));
        int n = 0;
        for (String id : Trinkets.all()) {
            if (!id.startsWith("cp_")) continue;
            n++;
            int[] c = Trinkets.capeSkin(id);
            for (int y = 1; y <= 16; y++) for (int x = 1; x <= 10; x++) assertEquals(id, 255, c[y * SkinModel.S + x] >>> 24);
        }
        assertEquals(11, n);

        int body = 0xFF102030, mark = 0xFFFF00FF;
        int[] skin = new int[SkinModel.N], cape = new int[SkinModel.N];
        java.util.Arrays.fill(skin, body);
        java.util.Arrays.fill(cape, mark);
        cape[SkinModel.S + 1] = 0xFF00FF00; // лівий верхній кут малюнка
        SkinModel.Look l = new SkinModel.Look();
        l.over = false;
        l.cape = cape;
        SkinModel.View v = new SkinModel.View().fit(200, 350);
        v.pitch = 0;
        int[] out = new int[200 * 350];
        v.yaw = 0;
        SkinModel.render(out, 200, 350, skin, v, l);
        assertEquals(body, out[150 * 200 + 100]);
        v.yaw = Math.PI;
        SkinModel.render(out, 200, 350, skin, v, l);
        assertEquals(mark, out[150 * 200 + 100]);
        int green = -1;
        for (int i = 0; i < out.length && green < 0; i++) if ((out[i] & 0xFFFFFF) == 0x00FF00) green = i % 200;
        assertTrue("малюнок ззаду не дзеркальний: " + green, green > 0 && green < 100);
        l.cape = null;
        SkinModel.render(out, 200, 350, skin, v, l);
        assertEquals(body, out[150 * 200 + 100]);
    }
}
