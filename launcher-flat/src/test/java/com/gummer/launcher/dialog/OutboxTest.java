/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.prefs.LauncherPrefs;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import javax.swing.*;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 29.12.2026: повідомлення видно одразу після Enter, а на сервер воно йде у фоні ({@link Outbox}). */
public class OutboxTest {

    @Rule
    public final TemporaryFolder dir = new TemporaryFolder();

    private final List<String> sent = Collections.synchronizedList(new ArrayList<String>());
    /** Що відповість сервер: null приймає, інакше помилка. */
    private volatile IOException answer;

    @Before
    public void clean() {
        LauncherPrefs.init(dir.getRoot());
        LauncherPrefs.set("outbox.test", ""); // пам'ять спільна для всіх тестів одного JVM
        LauncherPrefs.set("serverAccountNick", "gummer");
        LauncherPrefs.set("serverAccountUuid", "00000000000000000000000000000001");
        LauncherPrefs.set("serverAccountToken", "test");
        LauncherPrefs.set("serverAccountExpires", String.valueOf(System.currentTimeMillis() / 1000 + 100000));
    }

    private Outbox box() throws Exception {
        return ui(() -> new Outbox("outbox.test", "gummer", i -> {
            sent.add(i.text);
            if (answer != null) throw answer;
            return 100 + sent.size();
        }));
    }

    private static <T> T ui(Callable<T> c) throws Exception {
        final List<T> r = new ArrayList<T>();
        SwingUtilities.invokeAndWait(() -> {
            try {
                r.add(c.call());
            } catch (Exception e) {
                throw new RuntimeException(e);
            }
        });
        return r.get(0);
    }

    private static void until(Callable<Boolean> c) throws Exception {
        for (int i = 0; i < 500 && !ui(c); i++) Thread.sleep(10);
        assertTrue(ui(c));
    }

    private static Outbox.Real real(long id, String text) {
        return new Outbox.Real(id, text, "");
    }

    @Test
    public void shownAtOnceAndSentInOrder() throws Exception {
        final Outbox o = box();
        assertEquals(3, (int) ui(() -> {
            for (String s : new String[]{"раз", "два", "три"}) o.add(s, 50, null);
            return o.items().size(); // ще нічого не надіслано, а в чаті вже видно
        }));
        until(() -> o.items().get(2).sent);
        assertEquals(Arrays.asList("раз", "два", "три"), sent);
        assertEquals("", LauncherPrefs.getString("outbox.test", ""));
    }

    /** Два однакові «ок»: справжнє одного не прибирає друге. */
    @Test
    public void twoEqualMessagesAreTwo() throws Exception {
        final Outbox o = box();
        ui(() -> o.add("ок", 50, null));
        ui(() -> o.add("ок", 50, null));
        until(() -> o.items().get(1).sent);
        ui(() -> o.settle(Collections.singletonList(real(101, "ок")), 101));
        assertEquals(1, o.items().size());
        ui(() -> o.settle(Arrays.asList(real(101, "ок"), real(102, "ок")), 102));
        assertEquals(0, o.items().size());
    }

    @Test
    public void failedStaysAndCanBeSentAgain() throws Exception {
        final Outbox o = box();
        answer = new IOException("no network");
        ui(() -> o.add("текст", 50, null));
        until(() -> o.items().get(0).failed != null);
        assertTrue(LauncherPrefs.getString("outbox.test", "").contains("текст"));
        // після перезапуску текст на місці, але сам не йде
        final Outbox again = box();
        assertEquals(1, again.items().size());
        assertNotNull(again.items().get(0).failed);
        Thread.sleep(100);
        assertEquals(1, sent.size());

        answer = null;
        ui(() -> {
            o.retry(o.items().get(0));
            return 0;
        });
        assertNull(o.items().get(0).failed);
        until(() -> o.items().get(0).sent);
        assertEquals(2, sent.size());
    }

    /** Сервер отримав, а відповідь обірвалась: справжнє в чаті забирає ненадіслане собі. */
    @Test
    public void lostAnswerDoesNotDouble() throws Exception {
        final Outbox o = box();
        answer = new IOException("reset");
        ui(() -> o.add("дійшло", 50, null));
        until(() -> o.items().get(0).failed != null);
        ui(() -> o.settle(Collections.singletonList(real(40, "дійшло")), 40)); // таке саме, але старе
        assertEquals(1, o.items().size());
        ui(() -> o.settle(Collections.singletonList(real(60, "дійшло")), 60));
        assertEquals(0, o.items().size());
        assertEquals("", LauncherPrefs.getString("outbox.test", ""));
    }

    @Test
    public void slowModeWaitsAndSendsItself() throws Exception {
        final Outbox o = box();
        ServerAccount.AccountException slow = new ServerAccount.AccountException("chat_slow", 0, null);
        slow.body = new ObjectMapper().readTree("{\"wait\":1}");
        answer = slow;
        ui(() -> o.add("повільно", 50, null));
        until(() -> sent.size() == 1);
        Thread.sleep(200); // помилка вже віддана черзі
        answer = null;
        assertNull(o.items().get(0).failed);
        until(() -> o.items().get(0).sent);
        assertEquals(2, sent.size());
    }

    /** Поки чекало, увійшли в інший акаунт: від його імені не йде. */
    @Test
    public void otherAccountNeverSendsIt() throws Exception {
        final Outbox o = box();
        LauncherPrefs.set("serverAccountNick", "other");
        ui(() -> o.add("моє", 50, null));
        until(() -> o.items().get(0).failed != null);
        assertTrue(sent.isEmpty());
        assertFalse(o.items().get(0).sent);
    }

    @Test
    public void emojiIsOneStep() {
        String joy = new String(Character.toChars(0x1F602)), heart = "\u2764\uFE0F";
        String s = "а" + joy + heart + "б";
        assertEquals(1, EmojiText.next(s, 0));
        assertEquals(3, EmojiText.next(s, 1));
        assertEquals(5, EmojiText.next(s, 3));
        assertEquals(6, EmojiText.next(s, 5));
        assertEquals(5, EmojiText.prev(s, 6));
        assertEquals(3, EmojiText.prev(s, 5));
        assertEquals(1, EmojiText.prev(s, 3));
        assertEquals(0, EmojiText.prev(s, 1));
        assertEquals(0, EmojiText.prev(s, 0));
        assertEquals(6, EmojiText.next(s, 6));
    }

    /** Емодзі не змінює ширину тексту поряд: раніше після нього весь рядок малювався інакше. */
    @Test
    public void emojiDoesNotShrinkText() throws Exception {
        ui(() -> {
            String joy = new String(Character.toChars(0x1F602));
            assertEquals(width("привіт ") + width(joy) + width("друже"), width("привіт " + joy + "друже"), 1.01);
            return 0;
        });
    }

    private static double width(String s) throws Exception {
        JTextArea a = new JTextArea(s) {
            @Override
            public void updateUI() {
                setUI(new EmojiText.AreaUI());
            }
        };
        a.setSize(1000, 100);
        return a.modelToView(s.length()).x - a.modelToView(0).x;
    }
}
