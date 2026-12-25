package com.gummer.launcher.look;

import com.gummer.launcher.manage.DescTranslate;

import net.miginfocom.swing.MigLayout;

import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.Timer;
import java.awt.Color;
import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.Collection;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026 (гаммер: «Для тих в кого лаунчер укр - все укр, в кого англ - все англ»): слова гравців мовою лаунчера. Усе
 * в потоці інтерфейсу.
 *
 * <p>Порядок такий: {@link #ready} перед тим, як малювати; переклад уже є чи не потрібен, то {@code true}, інакше запит
 * і {@code then}, щойно він прийде (чекає не довше, ніж сказано, далі оригінал). Тож текст не міняється на очах. Далі
 * {@link #now} дає те, що показати, а {@link #note} рядок «Машинний переклад / Показати оригінал».
 *
 * <p>Приватне не перекладається, доки гравець сам не натисне «Перекласти» ({@link #ask}).
 */
public final class Say {

    /** Тексти, оригінал яких гравець попросив показати; до закриття лаунчера. */
    private static final Set<String> ORIGINAL = new HashSet<String>();

    /** Приватні, які гравець попросив перекласти. */
    private static final Set<String> ASKED = new HashSet<String>();
    /** Тексти, на переклад яких уже чекають: до якого часу. Пізніше показується оригінал. */
    private static final java.util.Map<String, Long> WAIT = new java.util.HashMap<String, Long>();

    private Say() {
    }

    /** {@code true}: можна малювати зараз. {@code false}: {@code then} покличеться, коли буде що показати. */
    public static boolean ready(Collection<String> texts, String kind, int maxMs, final Runnable then) {
        final java.util.List<String> need = new java.util.ArrayList<String>();
        long now = System.currentTimeMillis();
        for (String t : texts) {
            if (!DescTranslate.missing(t, kind)) continue;
            Long till = WAIT.get(t);
            if (till == null) WAIT.put(t, till = now + maxMs);
            if (now < till) need.add(t);
        }
        if (need.isEmpty()) return true;
        final Timer limit = new Timer(maxMs, e -> then.run());
        limit.setRepeats(false);
        limit.start();
        DescTranslate.requestAll(need, kind, () -> {
            limit.stop();
            WAIT.keySet().removeAll(need);
            then.run(); // і тоді, коли оригінал уже показано: краще пізно, ніж чужою мовою до перезапуску
        });
        return false;
    }

    /** Чат: тексти, переклад яких зараз у дорозі. */
    private static final Set<String> ASKING = new HashSet<String>();
    /** Чат: доки замість тексту крапки. Лишається і після відповіді: показане раз крапками вже не стане. */
    private static final java.util.Map<String, Long> DOTS = new java.util.LinkedHashMap<String, Long>() {
        @Override
        protected boolean removeEldestEntry(java.util.Map.Entry<String, Long> eldest) {
            return size() > 5000;
        }
    };
    private static final Set<Runnable> SOON = new java.util.LinkedHashSet<Runnable>();

    private static String talk(String text) {
        return (DescTranslate.ukrainian() ? "u" : "e") + text;
    }

    /**
     * 25.12.2026 (гаммер: «чат відвалиться якщо відвалиться перекладач»): переклад для чату, який ніколи не чекає весь.
     * Малювати можна одразу; {@link #waiting} каже, де замість тексту крапки, не довше {@code maxMs} від появи саме цього
     * тексту. {@code changed} кличеться, коли є що перемалювати. Нове (в кінці) перекладається першим.
     *
     * <p>Якщо перекладач уже з кимось не встиг, наступні тексти крапок не мають: одразу оригінал, доки він не оживе.
     */
    public static void fetch(java.util.List<String> texts, String kind, int maxMs, final Runnable changed) {
        long now = System.currentTimeMillis();
        boolean late = false, dots = false;
        for (String k : ASKING) {
            Long till = DOTS.get(k);
            late |= till != null && till <= now;
        }
        for (int i = texts.size() - 1; i >= 0; i--) {
            final String t = texts.get(i), k = talk(t);
            if (ASKING.contains(k) || !DescTranslate.missing(t, kind)) continue;
            ASKING.add(k);
            if (!DOTS.containsKey(k)) {
                DOTS.put(k, late ? now : now + maxMs);
                dots |= !late;
            }
            DescTranslate.requestAll(Collections.singletonList(t), kind, () -> {
                ASKING.remove(k);
                soon(changed);
            });
        }
        if (!dots) return;
        Timer limit = new Timer(maxMs + 20, e -> soon(changed));
        limit.setRepeats(false);
        limit.start();
    }

    /** Відповідь несе кілька десятків перекладів одразу: перемалювати раз. */
    private static void soon(Runnable changed) {
        if (SOON.add(changed) && SOON.size() == 1) javax.swing.SwingUtilities.invokeLater(() -> {
            java.util.List<Runnable> l = new java.util.ArrayList<Runnable>(SOON);
            SOON.clear();
            for (Runnable r : l) r.run();
        });
    }

    /** Переклад у дорозі: під текстом лишається місце для позначки «переклад». */
    public static boolean asking(String text) {
        return ASKING.contains(talk(text));
    }

    /** Замість тексту зараз крапки. */
    public static boolean waiting(String text) {
        if (!asking(text)) return false;
        Long till = DOTS.get(talk(text));
        return till != null && System.currentTimeMillis() < till;
    }

    /** Що показати: переклад, якщо він є і гравець не просив оригінал. */
    public static String now(String text, String kind) {
        String s = ORIGINAL.contains(text) ? null : DescTranslate.cachedAll(text, kind);
        return s == null ? text : s;
    }

    /**
     * 25.12.2026 (гаммер: «На англійську ще нехай перекладаються назви в спільноті - англомовний чувак має взагалі не
     * подумати, шо все написано українською»): назви публікацій, лоббі, збірок і теги. Лише в англійському лаунчері: в
     * українському назва лишається такою, як її дав автор. Своя назва завжди своя.
     */
    public static String title(String text, boolean mine) {
        return mine || DescTranslate.ukrainian() ? text : now(text, DescTranslate.POST);
    }

    /** Назви, які {@link #title} показав би перекладеними: для {@link #ready} разом з іншими текстами. */
    public static java.util.List<String> titles(String... texts) {
        return DescTranslate.ukrainian() ? new java.util.ArrayList<String>() : new java.util.ArrayList<String>(java.util.Arrays.asList(texts));
    }

    /** Тег гравця: малими літерами, як його пишуть. */
    public static String tag(String t) {
        String s = title(t, false);
        return s.equals(t) ? t : s.toLowerCase(java.util.Locale.ROOT);
    }

    /** {@link #ready} для того, що показується раз (сповіщення, картка): {@code show} покличеться рівно один раз. */
    public static void once(Collection<String> texts, final Runnable show) {
        final boolean[] did = new boolean[1];
        final Runnable one = () -> {
            if (did[0]) return;
            did[0] = true;
            show.run();
        };
        if (ready(texts, DescTranslate.POST, 2500, one)) one.run();
    }

    /** {@link #note} під публікацією: перемикає опис, а в англійському лаунчері і назву. */
    public static JPanel noteTitled(final Runnable changed, String title, String about) {
        if (DescTranslate.ukrainian()) return about.isEmpty() ? null : note(DescTranslate.POST, changed, about);
        return about.isEmpty() ? note(DescTranslate.POST, changed, title) : note(DescTranslate.POST, changed, title, about);
    }

    /** Показано переклад. */
    public static boolean translated(String text, String kind) {
        return !ORIGINAL.contains(text) && has(text, kind);
    }

    /** Переклад є (показано його чи оригінал). */
    public static boolean has(String text, String kind) {
        return DescTranslate.cachedAll(text, kind) != null;
    }

    /** Оригінал замість перекладу і назад. */
    public static void flip(String... texts) {
        boolean back = ORIGINAL.contains(texts[0]);
        for (String t : texts) {
            if (back) ORIGINAL.remove(t);
            else ORIGINAL.add(t);
        }
    }

    /** Перекласти приватне повідомлення на прохання гравця; {@code then}, коли сервер відповів. */
    public static void ask(final String text, final Runnable then) {
        ASKED.add(text);
        DescTranslate.requestAll(Collections.singletonList(text), DescTranslate.PRIVATE, then);
    }

    /** Приватне повідомлення: переклад лише після {@link #ask}. */
    public static String secret(String text) {
        return ASKED.contains(text) ? now(text, DescTranslate.PRIVATE) : text;
    }

    /** Чи є що перекладати для «Перекласти» в меню приватного. */
    public static boolean canAsk(String text) {
        return DescTranslate.can(text, DescTranslate.PRIVATE) && !(ASKED.contains(text) && has(text, DescTranslate.PRIVATE));
    }

    /** Приватне вже перекладене на прохання: можна показати оригінал чи знову переклад. */
    public static boolean asked(String text) {
        return ASKED.contains(text) && has(text, DescTranslate.PRIVATE);
    }

    public static boolean original(String text) {
        return ORIGINAL.contains(text);
    }

    /** Рядок під текстом; {@code texts}: усе, що він перемикає (назва теми і допис). null: перекладу немає. */
    public static JPanel note(String kind, final Runnable changed, final String... texts) {
        boolean any = false;
        for (String t : texts) any |= has(t, kind);
        if (!any) return null;
        LookTheme.Palette p = LookTheme.palette();
        JPanel r = new JPanel(new MigLayout("insets 0, gap 6, hidemode 3", "[][]", "[]"));
        r.setOpaque(false);
        boolean original = ORIGINAL.contains(texts[0]);
        if (!original) r.add(label(tr("desc.auto"), p.text3)); // над оригіналом примітка була б неправдою
        JLabel link = label(tr(original ? "desc.showTranslation" : "desc.showOriginal"), p.accentText);
        link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        link.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                flip(texts);
                changed.run();
            }
        });
        r.add(link);
        return r;
    }

    private static JLabel label(String s, Color c) {
        JLabel l = new JLabel(s) {
            @Override
            public java.awt.FontMetrics getFontMetrics(java.awt.Font f) { // при дробовому масштабі остання літера зрізалась
                return ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration());
            }
        };
        l.setFont(l.getFont().deriveFont(11.5f));
        l.setForeground(c);
        return l;
    }
}
