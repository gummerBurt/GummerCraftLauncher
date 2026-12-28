/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.prefs.LauncherPrefs;
import lombok.extern.java.Log;
import net.miginfocom.swing.MigLayout;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.logging.Level;

/**
 * 29.11.2026: сповіщення лаунчера поверх усіх вікон, також поверх гри (власник: «Сповіщення поверх гри від лаунчера?
 * З текстом. Навіть коли гравець в грі, він побачить флажок зі сповіщенням та звук сповіщення»).
 *
 * <p>Картка в правому нижньому куті екрана, над панеллю задач, до трьох одна над одною. Не забирає фокус у гри
 * ({@code setFocusableWindowState(false)}), тож гравець не вилітає з гри і клавіші далі йдуть у гру. Звук: короткий
 * дзвіночок, згенерований на місці (без файлу), вимикається ключем {@value #SOUND} у налаштуваннях лаунчера.</p>
 *
 * <p>Чесно: поверх гри в режимі «на весь екран» (виключний повний екран Windows) вікно може бути не видно, лише
 * звук; у вікні і в «вікні без рамки» видно завжди.</p>
 */
@Log
public final class Toasts {

    public static final String SOUND = "notify.sound";
    static final int WIDTH = 360;
    private static final int GAP = 10, MAX = 3;
    private static final List<JWindow> shown = new ArrayList<JWindow>();

    private Toasts() {
    }

    /*
     * 21.12.2026 (гаммер: «Стан не турбувати ок, але з тех підтримки ходити має все одно»; «Історію сповіщень додай,
     * точно»): кожне сповіщення (крім помилок дій) потрапляє в історію (дзвіночок на смузі «Спільноти», 50 останніх, і
     * після перезапуску лаунчера). З «Не турбувати» звичайні картки не спливають і без звуку, лише в історію. Відповідь
     * підтримки і картки з кнопками (друг проситься в гру) приходять завжди.
     */
    public static final String DND = "notify.dnd";
    private static final String HISTORY = "notify.history";
    private static final int HISTORY_MAX = 50;

    /** Запис історії сповіщень. {@code click}: що робити по кліку (після перезапуску лаунчера немає). */
    static final class Note {
        final FunIcon.Kind icon;
        /** Мовою {@link #lang}: після перемикання мови лаунчера складаються заново ({@link #relang}). */
        String title, text;
        /** 25.12.2026: якою мовою складено; порожньо: запис зі старої версії, мова невідома. */
        String lang = com.gummer.launcher.i18n.Relang.lang();
        /** Перекладене з чужих слів у цьому сповіщенні: {показане, оригінал, вид}. */
        List<String[]> said = new ArrayList<String[]>();
        final long at;
        final Runnable click;
        /** 22.12.2026: куди веде («dm:нік», «pub:номер», {@link NoteAct}); живе і після перезапуску лаунчера. */
        final String act;
        /** 24.12.2026: те, про що воно, гравець вже відкрив чи відповів: без цифри і без підсвітки. */
        boolean seen;

        Note(FunIcon.Kind icon, String title, String text, long at, Runnable click, String act) {
            this.icon = icon;
            this.title = title == null ? "" : title;
            this.text = text == null ? "" : text;
            this.at = at;
            this.click = click;
            this.act = act == null ? "" : act;
        }
    }

    private static final List<Note> history = new ArrayList<Note>();
    /** Чию історію прочитано (null: ще нічию). */
    private static String historyOf;
    private static final List<Runnable> historyListeners = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();

    static boolean dnd() {
        return LauncherPrefs.getBoolean(DND, false);
    }

    static void dnd(boolean on) {
        LauncherPrefs.set(DND, on);
        fire();
    }

    static void onHistory(Runnable r) {
        historyListeners.add(r);
    }

    /** Нові вгорі. */
    static synchronized List<Note> history() {
        readHistory();
        relang();
        return new ArrayList<Note>(history);
    }

    /** Скільки сповіщень прийшло після останнього перегляду історії. */
    static synchronized int unseen() {
        readHistory();
        long seen = seenAt();
        int n = 0;
        for (Note x : history) if (!x.seen && x.at > seen) n++;
        return n;
    }

    /*
     * 24.12.2026 (гаммер: «якщо я вже переглянув те через що прийшло сповіщення (додав друга скажімо) то видаляй цифру про
     * таке сповіщення і позначай його переглянутим»): цифра зникала, лише коли відкрити сам дзвіночок. Тепер і тоді, коли
     * гравець клацнув по картці, відповів кнопкою, відкрив те саме місце інакше чи відповідати вже нема на що.
     */
    /** Ці сповіщення переглянуто. */
    static synchronized void seen(java.util.function.Predicate<Note> which) {
        readHistory();
        long old = seenAt();
        boolean any = false;
        for (Note x : history) {
            if (x.seen || x.at <= old || !which.test(x)) continue;
            x.seen = any = true;
        }
        if (!any) return;
        save();
        fire();
    }

    /** Відкрито місце, куди ведуть сповіщення {@code act} (лайки до публікації ведуть туди ж, куди коментарі). */
    static void visited(String act) {
        seen(x -> act.equalsIgnoreCase(x.act) || ("likes:" + act).equalsIgnoreCase(x.act) || ("said:" + act).equalsIgnoreCase(x.act));
    }

    private static final String NOTE = "gc.note";

    private static void seen(JWindow w) {
        Object n = w == null ? null : w.getRootPane().getClientProperty(NOTE);
        if (n != null) seen(x -> x == n);
    }

    /** Відповідати вже нема на що: картку прибрати, сповіщення переглянуто. */
    static void settled(JWindow w) {
        seen(w);
        close(w);
    }

    /** Коли історію переглядали востаннє: новіше підсвічується. */
    static synchronized long seenAt() {
        return Long.parseLong(LauncherPrefs.getString(ServerAccount.own(HISTORY + ".seen"), "0"));
    }

    /** Прибрати одне сповіщення (на нього вже відповіли). */
    static synchronized void forget(Note n) {
        readHistory();
        if (history.remove(n)) save();
        fire();
    }

    static synchronized void historySeen() {
        LauncherPrefs.set(ServerAccount.own(HISTORY + ".seen"), String.valueOf(System.currentTimeMillis()));
        fire();
    }

    static synchronized void clearHistory() {
        readHistory();
        history.clear();
        LauncherPrefs.set(ServerAccount.own(HISTORY), "[]");
        fire();
    }

    private static void fire() {
        for (Runnable r : historyListeners) SwingUtilities.invokeLater(r);
    }

    static void remember(FunIcon.Kind icon, String title, String text, Runnable click) {
        remember(icon, title, text, click, null);
    }

    static synchronized Note remember(FunIcon.Kind icon, String title, String text, Runnable click, String act) {
        readHistory();
        relang();
        // те саме місце ще раз (три повідомлення від одного друга): один рядок з останнім текстом
        if (act != null && NoteAct.single(act)) {
            // 23.12.2026: в одного лоббі різні новини (хоче зайти, питає): запитання не має стирати прохання, збігатись має і заголовок
            boolean sameTitle = act.startsWith("lobby:") || act.startsWith("said:lobby:");
            for (int i = history.size() - 1; i >= 0; i--) if (act.equals(history.get(i).act) && (!sameTitle || title.equals(history.get(i).title))) history.remove(i);
        }
        Note n = new Note(icon, title, text, System.currentTimeMillis(), click, act);
        n.seen = NoteAct.onScreen(n.act);
        n.said = com.gummer.launcher.look.Say.origins(n.title, n.text);
        history.add(0, n);
        while (history.size() > HISTORY_MAX) history.remove(history.size() - 1);
        save();
        fire();
        return n;
    }

    /**
     * 25.12.2026 (гаммер: «Якшо переключити мову на українську сповіщення лишаються англійською»): історія зберігає готовий
     * текст, тож після перемикання мови кожне сповіщення складається заново новою мовою. Слова гравців лишаються їхніми,
     * а перекладене з них знову береться з оригіналу.
     */
    private static void relang() {
        String now = com.gummer.launcher.i18n.Relang.lang();
        boolean any = false;
        for (Note x : history) {
            if (now.equals(x.lang)) continue;
            for (String[] s : x.said) {
                String fresh = com.gummer.launcher.look.Say.again(s[1], s[2]);
                x.title = x.title.replace(s[0], fresh);
                x.text = x.text.replace(s[0], fresh);
                s[0] = fresh;
            }
            x.title = com.gummer.launcher.i18n.Relang.say(x.title, x.lang);
            x.text = com.gummer.launcher.i18n.Relang.say(x.text, x.lang, NoteAct.words(x.act));
            x.lang = now;
            any = true;
        }
        if (any) save();
    }

    /** Мову перемкнули: історія і картки, що зараз на екрані. Потік Swing. */
    public static void relang(String from) {
        synchronized (Toasts.class) {
            readHistory();
            relang();
        }
        List<JWindow> now;
        synchronized (shown) {
            now = new ArrayList<JWindow>(shown);
        }
        for (JWindow w : now) {
            com.gummer.launcher.i18n.Relang.window(w, from);
            Object n = w.getRootPane().getClientProperty(NOTE), a = w.getRootPane().getClientProperty(AREAS);
            if (a == null) continue;
            JTextArea[] areas = (JTextArea[]) a;
            if (n != null) {
                areas[0].setText(((Note) n).title);
                areas[1].setText(((Note) n).text);
            }
            for (JTextArea t : areas) t.setSize(TEXT_W, Short.MAX_VALUE);
            JPanel row = (JPanel) w.getRootPane().getClientProperty(ROW);
            if (row != null) buttons((JPanel) row.getParent(), row);
            w.pack();
        }
        layout();
        fire();
    }

    /** Текстові поля картки і ряд її кнопок: для {@link #relang(String)}. */
    private static final String AREAS = "gc.areas", ROW = "gc.row";

    /**
     * 25.12.2026 (Vemchik: «Не показува»): «Переглянути» і «Не показувати» разом ширші за текст, і край другої обрізало.
     * Тоді ряд займає і місце під значком, а якщо і цього мало, кнопки стають одна під одною.
     */
    private static void buttons(JPanel card, JPanel row) {
        Component[] all = row.getComponents();
        int need = 0;
        for (Component b : all) need += b.getPreferredSize().width + (need > 0 ? 8 : 0);
        boolean wide = need > TEXT_W, column = need > TEXT_W + ICON_W;
        MigLayout l = Mig.of("insets 6 0 0 0, gap 8" + (column ? ", wrap 1" : ""), wide ? "[grow,fill]" : "", "");
        row.removeAll(); // MigLayout знає лише те, що додали при ньому
        row.setLayout(l);
        for (Component b : all) row.add(b, "h 32!" + (column ? ", wmax " + (TEXT_W + ICON_W) : ""));
        MigLayout c = (MigLayout) card.getLayout();
        c.setComponentConstraints(card.getComponent(0), "spany " + (wide ? 2 : 3) + ", aligny top");
        c.setComponentConstraints(row, wide ? "span 2, growx, wmin 0" : "wmin 0");
    }

    private static void save() {
        try {
            com.fasterxml.jackson.databind.ObjectMapper m = new com.fasterxml.jackson.databind.ObjectMapper();
            com.fasterxml.jackson.databind.node.ArrayNode a = m.createArrayNode();
            for (Note x : history) {
                com.fasterxml.jackson.databind.node.ObjectNode o = a.addObject().put("i", x.icon.name()).put("t", x.title).put("x", x.text).put("at", x.at).put("a", x.act).put("s", x.seen).put("l", x.lang);
                if (!x.said.isEmpty()) o.set("o", m.valueToTree(x.said));
            }
            LauncherPrefs.set(ServerAccount.own(HISTORY), m.writeValueAsString(a));
        } catch (Exception e) {
            log.log(Level.INFO, "notify history", e);
        }
    }

    /*
     * 22.12.2026: дзвіночок рахував і власні дії («Збережено в колекцію», «Скаргу надіслано»). Відповідь на щойно
     * натиснуту кнопку: та сама картка, але коротша, без звуку, без історії і без лічильника.
     */
    /** Підтвердження власної дії гравця. */
    public static JWindow done(FunIcon.Kind icon, String title, String text) {
        return own(icon, title, text, 5000, null, null, null);
    }

    static JWindow done(FunIcon.Kind icon, String title, String text, Runnable onClick) {
        return own(icon, title, text, 6000, onClick, null, null);
    }

    static JWindow done(FunIcon.Kind icon, String title, String text, int ms, String[] buttons, IntConsumer onButton) {
        return own(icon, title, text, ms, null, buttons, onButton);
    }

    /** 23.12.2026: підказка лаунчера поверх гри: без звуку, без історії, видно і з «Не турбувати». */
    static void hint(FunIcon.Kind icon, String title, String text, Runnable onClick) {
        own(icon, title, text, 7000, onClick, null, null);
    }

    private static boolean mine;

    private static JWindow own(FunIcon.Kind icon, String title, String text, int ms, Runnable onClick, String[] buttons, IntConsumer onButton) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> own(icon, title, text, ms, onClick, buttons, onButton));
            return null;
        }
        mine = true;
        try {
            return show(icon, title, text, ms, onClick, buttons, onButton, false);
        } finally {
            mine = false;
        }
    }

    private static String nextAct;

    /** Сповіщення про чуже, з дією {@link NoteAct}, яка працює і з історії. */
    static JWindow news(FunIcon.Kind icon, String title, String text, String act) {
        return news(icon, title, text, 8000, act, null, null);
    }

    static JWindow news(FunIcon.Kind icon, String title, String text, int ms, String act, String[] buttons, IntConsumer onButton) {
        return news(icon, title, text, ms, act, () -> NoteAct.open(act), buttons, onButton, true);
    }

    /** Те саме, а клік робить своє ({@code act} каже, де це переглянути). */
    static JWindow news(FunIcon.Kind icon, String title, String text, String act, Runnable onClick) {
        return news(icon, title, text, 8000, act, onClick, null, null, true);
    }

    /** {@link #quiet(FunIcon.Kind, String, String, Runnable)} з дією {@link NoteAct}. */
    static JWindow quietNews(FunIcon.Kind icon, String title, String text, String act) {
        return news(icon, title, text, 12000, act, () -> NoteAct.open(act), null, null, false);
    }

    private static JWindow news(FunIcon.Kind icon, String title, String text, int ms, String act, Runnable onClick, String[] buttons, IntConsumer onButton,
                                boolean sound) {
        if (!SwingUtilities.isEventDispatchThread()) {
            SwingUtilities.invokeLater(() -> news(icon, title, text, ms, act, onClick, buttons, onButton, sound));
            return null;
        }
        nextAct = act;
        try {
            return show(icon, title, text, ms, onClick, buttons, onButton, sound);
        } finally {
            nextAct = null;
        }
    }

    private static void readHistory() {
        // 23.12.2026: історія своя в кожного акаунта: на спільному ПК інший гравець бачив уривки чужих особистих повідомлень
        String me = ServerAccount.savedNick();
        if (me.equalsIgnoreCase(historyOf)) return;
        historyOf = me;
        history.clear();
        try {
            for (com.fasterxml.jackson.databind.JsonNode n : new com.fasterxml.jackson.databind.ObjectMapper().readTree(LauncherPrefs.getString(ServerAccount.own(HISTORY), "[]"))) {
                FunIcon.Kind k;
                try {
                    k = FunIcon.Kind.valueOf(n.path("i").asText("CHAT"));
                } catch (IllegalArgumentException e) {
                    k = FunIcon.Kind.CHAT;
                }
                Note x = new Note(k, n.path("t").asText(""), n.path("x").asText(""), n.path("at").asLong(0), null, n.path("a").asText(""));
                x.seen = n.path("s").asBoolean(false);
                x.lang = n.path("l").asText("");
                for (com.fasterxml.jackson.databind.JsonNode o : n.path("o")) x.said.add(new String[]{o.path(0).asText(""), o.path(1).asText(""), o.path(2).asText("")});
                history.add(x);
            }
        } catch (Exception e) {
            log.log(Level.INFO, "notify history", e);
        }
    }


    /** Звичайне сповіщення: зникає саме за 8 с, клік відкриває {@code onClick} (може бути null). */
    public static JWindow show(FunIcon.Kind icon, String title, String text, Runnable onClick) {
        return show(icon, title, text, 8000, onClick, null, null);
    }

    /**
     * 30.11.2026: та сама картка, але без дзвіночка (зведення «Поки тебе не було» на старті: власник «головне щоб його
     * не заспамило звуковими сповіщеннями»). Висить 12 с.
     */
    public static JWindow quiet(FunIcon.Kind icon, String title, String text, Runnable onClick) {
        return show(icon, title, text, 12000, onClick, null, null, false);
    }

    /** 02.12.2026: тиха картка з кнопками (пропозиція ярлика на старті, ShortcutOffer). */
    public static JWindow quiet(FunIcon.Kind icon, String title, String text, int ms, String[] buttons, IntConsumer onButton) {
        return show(icon, title, text, ms, null, buttons, onButton, false);
    }

    /**
     * @param ms       скільки висіти (0: поки не натиснуть)
     * @param buttons  кнопки під текстом (null: без кнопок), {@code onButton} отримує номер натиснутої
     */
    public static JWindow show(FunIcon.Kind icon, String title, String text, int ms, Runnable onClick, String[] buttons, IntConsumer onButton) {
        return show(icon, title, text, ms, onClick, buttons, onButton, true);
    }

    private static JWindow show(FunIcon.Kind icon, String title, String text, int ms, Runnable onClick, String[] buttons, IntConsumer onButton,
                                boolean sound) {
        if (!SwingUtilities.isEventDispatchThread()) {
            JWindow[] out = new JWindow[1];
            try {
                SwingUtilities.invokeAndWait(() -> out[0] = show(icon, title, text, ms, onClick, buttons, onButton, sound));
            } catch (Exception e) {
                log.log(Level.INFO, "Toast failed", e);
            }
            return out[0];
        }
        // 21.12.2026: історія і «Не турбувати» (помилки дій не зберігаються, відповіді на щойно натиснуту кнопку тихі)
        boolean support = title != null && title.equals(com.skcraft.launcher.util.SharedLocale.tr("notify.supportTitle"));
        Note note = icon != FunIcon.Kind.CONFUSED && !mine ? remember(icon, title, text, onClick, nextAct) : null;
        final JWindow w = new JWindow();
        w.getRootPane().putClientProperty(NOTE, note);
        if (dnd() && !mine && !support && buttons == null && icon != FunIcon.Kind.CONFUSED) return w; // не показується
        LookTheme.Palette p = LookTheme.palette();
        w.setType(Window.Type.POPUP); // без кнопки на панелі задач
        w.setAlwaysOnTop(true);
        w.setFocusableWindowState(false);
        final boolean[] onCross = {false};
        JPanel card = new JPanel(Mig.of("insets 12 14 12 14, gap 12 4, wrap 2", "[][" + TEXT_W + "!]", "")) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                com.gummer.launcher.look.Edge.pill(g2, 0, 0, getWidth(), getHeight(), 18, p.surface, p.accent, 1.6); // 23.12.2026: 1 піксель на кутах блід, і рамка здавалась обірваною
                // 28.12.2026: клік по картці тепер веде до місця, тож прибрати її без переходу можна хрестиком
                Rectangle x = cross(this);
                g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
                g2.setColor(onCross[0] ? p.text : p.text3);
                int cx = x.x + x.width / 2, cy = x.y + x.height / 2;
                g2.drawLine(cx - 4, cy - 4, cx + 4, cy + 4);
                g2.drawLine(cx - 4, cy + 4, cx + 4, cy - 4);
                g2.dispose();
            }
        };
        card.setOpaque(false);
        JPanel row = buttons == null ? null : new JPanel();
        if (buttons != null) {
            row.setOpaque(false);
            for (int i = 0; i < buttons.length; i++) {
                final int k = i;
                JButton b = i == 0 ? com.gummer.launcher.look.LookUi.primary(new JButton(buttons[i])) : com.gummer.launcher.look.LookUi.secondary(new JButton(buttons[i]));
                b.setFocusable(false);
                b.addActionListener(e -> {
                    settled(w);
                    if (onButton != null) onButton.accept(k);
                });
                row.add(b);
            }
        }
        card.add(FunIcon.label(icon, 40), "spany 2, aligny top");
        JTextArea headArea = wrapped(title, p.text, Font.BOLD, 14f), bodyArea = wrapped(text == null ? "" : text, p.text2, Font.PLAIN, 12.5f);
        card.add(headArea, "w " + TEXT_W + "!");
        card.add(bodyArea, "w " + TEXT_W + "!");
        if (buttons != null) {
            card.add(row);
            buttons(card, row);
        }
        w.getRootPane().putClientProperty(AREAS, new JTextArea[]{headArea, bodyArea});
        w.getRootPane().putClientProperty(ROW, row);
        final String act = nextAct;
        final boolean own = mine;
        MouseAdapter click = new MouseAdapter() {
            /** Де натиснули: 0 ніде, 1 на картці, 2 на хрестику. */
            private int down;

            private int at(MouseEvent e) {
                Point q = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), card);
                return cross(card).contains(q) ? 2 : card.contains(q) ? 1 : 0;
            }

            private void hover(boolean on) {
                if (onCross[0] == on) return;
                onCross[0] = on;
                card.repaint(cross(card));
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                hover(at(e) == 2);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover(false);
            }

            @Override
            public void mousePressed(MouseEvent e) {
                down = SwingUtilities.isLeftMouseButton(e) ? at(e) : 0;
            }

            // 28.12.2026: відпускання, а не mouseClicked: той губиться, якщо миша між натисканням і відпусканням зрушила
            @Override
            public void mouseReleased(MouseEvent e) {
                int was = down;
                down = 0;
                if (was == 0 || !SwingUtilities.isLeftMouseButton(e) || at(e) != was) return;
                if (was == 2) settled(w);
                else if (onClick != null) {
                    close(w);
                    if (own) onClick.run();
                    // показати ніде (йде гра, а оверлею немає): на дзвіночку лишається новим
                    else if (!CommunityDock.follow(act, onClick)) return;
                    seen(w);
                } else if (buttons == null) settled(w); // вести нікуди; картка з питанням чекає на кнопку
            }
        };
        Cursor cur = Cursor.getPredefinedCursor(onClick != null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR);
        for (JComponent c : new JComponent[]{card, headArea, bodyArea}) {
            c.addMouseListener(click); // текст ловить мишу сам, тож слухач і на ньому
            c.addMouseMotionListener(click);
            c.setCursor(cur);
        }
        w.setContentPane(Emoji.host(card)); // 21.12.2026: кольорові емодзі в тексті сповіщення
        // 23.12.2026 (гаммер: «зелена обводка обривається»): форма вікна ріже кути сходинками прямо по рамці.
        // Прозоре вікно лишає їх гладкими, форма лише там, де прозорих вікон немає
        boolean clear = false;
        try {
            if (w.getGraphicsConfiguration().getDevice().isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT)) {
                w.getRootPane().putClientProperty("Window.shadow", Boolean.FALSE); // Mac: без тіні навколо прозорого вікна
                w.getRootPane().setOpaque(false);
                ((JComponent) w.getContentPane()).setOpaque(false);
                // 25.12.2026 (Vemchik, Linux: білі куточки): фон до pack(), бо інакше Java на Linux створює вікно з білим,
                // і прозорий в усіх шарах: ним Swing стирає місце перед малюванням
                Color none = new Color(0, 0, 0, 0);
                w.setBackground(none);
                w.getRootPane().setBackground(none);
                w.getContentPane().setBackground(none);
                clear = true;
            }
        } catch (RuntimeException ignored) {
            // нижче: форма
        }
        if (!clear) { // без прозорості куточки кольору картки, а не білі
            w.setBackground(p.surface);
            w.getRootPane().setBackground(p.surface);
            w.getRootPane().setOpaque(true);
        }
        w.pack();
        try {
            if (!clear) w.setShape(new RoundRectangle2D.Double(0, 0, w.getWidth(), w.getHeight(), 18, 18));
        } catch (RuntimeException ignored) {
            // без форми: прямі кути
        }
        synchronized (shown) {
            while (shown.size() >= MAX) close(shown.get(0));
            shown.add(w);
        }
        layout();
        w.setVisible(true);
        if (ms > 0) {
            Timer t = new Timer(ms, e -> close(w));
            t.setRepeats(false);
            t.start();
        }
        if (sound) chime();
        return w;
    }

    /** Закрити картку (і зсунути решту вниз). */
    public static void close(JWindow w) {
        if (w == null) return;
        Runnable r = () -> {
            synchronized (shown) {
                shown.remove(w);
            }
            w.dispose();
            layout();
        };
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    /** Картки знизу вгору в правому нижньому куті робочої області: монітора з грою, а без гри основного. */
    private static void layout() {
        GraphicsConfiguration gc = GameOverlay.playing();
        if (gc == null) gc = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        Rectangle b = gc.getBounds();
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int right = b.x + b.width - in.right - 16;
        int y = b.y + b.height - in.bottom - 16;
        synchronized (shown) {
            for (int i = shown.size() - 1; i >= 0; i--) {
                JWindow w = shown.get(i);
                y -= w.getHeight();
                w.setLocation(right - w.getWidth(), y);
                y -= GAP;
            }
        }
    }

    /** Хрестик у правому верхньому куті картки: заголовок туди не дістає (його запас справа 16). */
    static Rectangle cross(JComponent card) {
        return new Rectangle(card.getWidth() - 30, 5, 25, 25);
    }

    static final int TEXT_W = WIDTH - 90;
    /** Значок картки з проміжком: 40 + 12. */
    private static final int ICON_W = 52;

    /** Текст з перенесенням рядків по словах (JLabel з html у вузькій колонці обрізав рядок). */
    private static JTextArea wrapped(String s, Color color, int style, float size) {
        JTextArea a = new JTextArea(s);
        a.setEditable(false);
        a.setFocusable(false);
        a.setOpaque(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        // 02.12.2026: запас справа для перенесення. При масштабі екрана 100% шрифт 12,5 малюється ширше, ніж його міряє
        // перенесення (до ~7%), і рядок, що за розрахунком ледве влазить, вилазив за край картки («лаунчер» обрізано)
        a.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 16));
        a.setForeground(color);
        a.setFont(Fonts.derive(UIManager.getFont("Label.font"), style, size));
        a.setSize(TEXT_W, Short.MAX_VALUE); // щоб висота порахувалась під цю ширину ще до pack
        return a;
    }

    // ------------------------------------------------------------------ звук

    private static volatile long lastChime;
    /** Для проб: без звуку. */
    static volatile boolean muted;

    /** Два м'які тони (~0,3 с), не частіше разу на 2 с; у фоні. */
    static void chime() {
        if (muted || !LauncherPrefs.getBoolean(SOUND, true)) return;
        long now = System.currentTimeMillis();
        if (now - lastChime < 2000) return;
        lastChime = now;
        Thread t = new Thread(() -> {
            float rate = 44100f;
            byte[] pcm = tones(rate, new double[]{880, 1318.5}, 0.15, 0.25);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(new AudioFormat(rate, 16, 1, true, false))) {
                line.open(new AudioFormat(rate, 16, 1, true, false), pcm.length);
                line.start();
                line.write(pcm, 0, pcm.length);
                line.drain();
            } catch (Exception | LinkageError e) {
                log.log(Level.FINE, "No notification sound", e);
            }
        }, "GummerCraft toast sound");
        t.setDaemon(true);
        t.start();
    }

    /** 16-біт моно: тони один за одним, кожен з м'яким наростанням і згасанням. */
    static byte[] tones(float rate, double[] freqs, double seconds, double volume) {
        int per = (int) (rate * seconds);
        byte[] out = new byte[per * freqs.length * 2];
        int k = 0;
        for (double f : freqs) {
            for (int i = 0; i < per; i++) {
                double env = Math.min(1.0, i / (rate * 0.01)) * Math.exp(-4.0 * i / per);
                short v = (short) (Math.sin(2 * Math.PI * f * i / rate) * env * volume * Short.MAX_VALUE);
                out[k++] = (byte) v;
                out[k++] = (byte) (v >> 8);
            }
        }
        return out;
    }
}
