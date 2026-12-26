package com.gummer.launcher.i18n;

import com.skcraft.launcher.util.SharedLocale;
import org.junit.After;
import org.junit.Test;

import java.util.Enumeration;
import java.util.ResourceBundle;

import static com.skcraft.launcher.util.SharedLocale.tr;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** 25.12.2026: готовий текст сповіщення після перемикання мови складається новою мовою. */
public class RelangTest {

    private static void lang(Lang l) {
        SharedLocale.loadBundle("com.gummer.launcher.lang.Launcher_" + l.getId(), l.getLocale());
    }

    @After
    public void back() {
        lang(Lang.UKRAINIAN);
    }

    /** Складено англійською, показано українською, і назад. */
    private static void both(String key, Object... args) {
        lang(Lang.ENGLISH);
        String en = args.length == 0 ? tr(key) : tr(key, args);
        lang(Lang.UKRAINIAN);
        String uk = args.length == 0 ? tr(key) : tr(key, args);
        assertEquals(uk, Relang.say(en, "en"));
        assertEquals(uk, Relang.say(en, "")); // запис зі старої версії: мова невідома
        assertEquals("вже українською", uk, Relang.say(uk, ""));
        lang(Lang.ENGLISH);
        assertEquals(en, Relang.say(uk, "uk"));
    }

    @Test
    public void notices() {
        both("notify.requestTitle");
        both("notify.request", "Vemchik");
        both("notify.invite", "Better MC [FORGE]: 5");
        both("notify.likesPub", "Мій дім", 12);
        both("notify.lobbySaidTitle", "Steve", "Замок \"Ніч\"");
        both("notify.joinNoWorldTitle", "O'Neil");
        both("notify.joinFarLan", "Steve", "Create");
        both("friends.want.whereMain");
        both("wait.ask.setup", "Steve");
    }

    /** Кожне сповіщення: переклад туди збігається з тим, що лаунчер склав би одразу. */
    @Test
    public void everyNotice() {
        lang(Lang.UKRAINIAN);
        ResourceBundle b = SharedLocale.getBundle();
        int n = 0;
        StringBuilder bad = new StringBuilder();
        for (Enumeration<String> e = b.getKeys(); e.hasMoreElements(); ) {
            String key = e.nextElement();
            if (!key.startsWith("notify.")) continue;
            Object[] a = {"Steve", "Create 5", "7"};
            boolean has = b.getString(key).contains("{0}");
            lang(Lang.ENGLISH);
            String en = has ? tr(key, a) : tr(key);
            lang(Lang.UKRAINIAN);
            String uk = has ? tr(key, a) : tr(key), got = Relang.say(en, "en");
            if (!uk.equals(got)) bad.append(key).append(": ").append(got).append(" / ").append(uk).append('\n');
            n++;
        }
        assertTrue(n > 60);
        assertEquals("", bad.toString());
    }

    @Test
    public void composed() {
        lang(Lang.ENGLISH);
        String away = tr("notify.awayRequests", 2) + "\n" + tr("notify.awayMessages", 5);
        String more = "Alex: nice house " + tr("notify.commentMore", 3), award = tr("notify.awardTitle", "«" + tr("community.badge.architect") + "»");
        String two = "«" + tr("community.badge.architect") + "», «" + tr("community.badge.photo") + "»", game = "Friday: " + tr("community.party.noGame");
        lang(Lang.UKRAINIAN);
        assertEquals(tr("notify.awayRequests", 2) + "\n" + tr("notify.awayMessages", 5), Relang.say(away, "en"));
        assertEquals("Alex: nice house " + tr("notify.commentMore", 3), Relang.say(more, "en", true));
        assertEquals(tr("notify.awardTitle", "«" + tr("community.badge.architect") + "»"), Relang.say(award, "en"));
        assertEquals("«" + tr("community.badge.architect") + "», «" + tr("community.badge.photo") + "»", Relang.say(two, "en"));
        assertEquals("Friday: " + tr("community.party.noGame"), Relang.say(game, "en"));
    }

    /** Слова гравця лишаються його словами, навіть якщо збіглись з написом на кнопці. */
    @Test
    public void words() {
        lang(Lang.UKRAINIAN);
        for (String s : new String[]{"Close", "hi, wanna play?", "Alex: Cancel", "привіт", ""}) assertEquals(s, Relang.say(s, "en", true));
        assertEquals(null, Relang.say(null, "en"));
    }
}
