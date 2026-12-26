/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.i18n;

import com.gummer.launcher.util.UTF8Control;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.AbstractButton;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.text.JTextComponent;
import java.awt.Component;
import java.awt.Container;
import java.awt.Dialog;
import java.awt.Frame;
import java.awt.Menu;
import java.awt.MenuItem;
import java.awt.SystemTray;
import java.awt.TrayIcon;
import java.awt.Window;
import java.text.MessageFormat;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.MissingResourceException;
import java.util.ResourceBundle;

/**
 * 25.12.2026 (гаммер: «Якшо переключити мову на українську сповіщення лишаються англійською ... ПЕРЕМИКАННЯ МОВИ має її
 * перемикати ВСЮДИ»): готовий текст лаунчера, складений попередньою мовою, мовою, яка ввімкнена зараз.
 * <p>
 * Головне вікно при перемиканні будується заново, а те, що його переживає, тримає вже готові рядки: історія сповіщень,
 * картки на екрані, консоль гри, значок біля годинника. Тут рядок шукається серед шаблонів іншої мови, з нього беруться
 * назви та ніки, і він складається знову. Не знайдено (текст гравця, а не лаунчера): лишається як був.
 */
public final class Relang {

    /** Шаблон однієї мови: незмінні шматки і номери того, що між ними. */
    private static final class Form {
        final String key;
        final String[] lit;
        final int[] arg;
        /** скільки в шаблоні своїх літер: чим більше, тим певніший збіг */
        final int weight;

        Form(String key, String[] lit, int[] arg) {
            this.key = key;
            this.lit = lit;
            this.arg = arg;
            int n = 0;
            for (String s : lit) for (int i = 0; i < s.length(); i++) if (Character.isLetter(s.charAt(i))) n++;
            this.weight = n;
        }

        /** Те, що стоїть на місці {0}, {1}...; null: це не він. */
        String[] args(String t) {
            if (arg.length == 0) return t.equals(lit[0]) ? new String[0] : null;
            int last = lit.length - 1;
            if (!t.startsWith(lit[0]) || !t.endsWith(lit[last])) return null;
            int max = -1;
            for (int a : arg) max = Math.max(max, a);
            String[] out = new String[max + 1];
            int at = lit[0].length(), end = t.length() - lit[last].length();
            if (end < at) return null;
            for (int i = 0; i < arg.length; i++) {
                boolean tail = i + 1 == last;
                int to = tail ? end : t.indexOf(lit[i + 1], at);
                if (to < at || to > end) return null;
                String v = t.substring(at, to);
                if (v.indexOf(10) >= 0 || out[arg[i]] != null && !out[arg[i]].equals(v)) return null; // кожен рядок шукається окремо
                out[arg[i]] = v;
                at = tail ? to : to + lit[i + 1].length();
            }
            return out;
        }
    }

    /** Усі тексти однієї мови. */
    private static final class Book {
        final Map<String, List<String>> plain = new HashMap<String, List<String>>();
        final List<Form> forms = new ArrayList<Form>();
        final Map<String, Form> byKey = new HashMap<String, Form>();

        Book(ResourceBundle b) {
            for (String key : b.keySet()) {
                String raw = b.getString(key);
                Form f = raw.indexOf('{') < 0 && raw.indexOf('\'') < 0 ? new Form(key, new String[]{raw}, new int[0]) : form(key, raw);
                if (f != null) byKey.put(key, f);
                if (f != null && f.arg.length > 0) {
                    forms.add(f);
                    continue;
                }
                put(raw, key);
                if (f != null && !f.lit[0].equals(raw)) put(f.lit[0], key); // «''» у тексті без {0}
            }
        }

        private void put(String text, String key) {
            List<String> keys = plain.get(text);
            if (keys == null) plain.put(text, keys = new ArrayList<String>(1));
            keys.add(key);
        }
    }

    private static final Map<String, Book> BOOKS = new HashMap<String, Book>();
    /** Дописане в кінець чужого тексту: «нік: слова (і ще 2 нових)». */
    private static final String[] TAILS = {"notify.commentMore", "notify.supportOverlay", "notify.supportLater", "community.party.noGame"};

    private Relang() {
    }

    /** Мова лаунчера зараз, як її позначають збережені тексти. */
    public static String lang() {
        return SharedLocale.getLocale().getLanguage();
    }

    /** Рядок лаунчера мовою, що зараз. {@code from}: якою мовою складено; порожньо чи null: невідомо. */
    public static String say(String text, String from) {
        return say(text, from, false);
    }

    /**
     * @param foreign у рядку слова гравців (лист, чат, коментар): збіг шукається лише серед сповіщень, щоб чужа фраза
     *                випадково не стала текстом якоїсь кнопки
     */
    public static synchronized String say(String text, String from, boolean foreign) {
        String to = lang();
        if (text == null || text.trim().isEmpty() || to.equals(from)) return text;
        Book now = book(to);
        if (now == null) return text;
        for (Lang l : Lang.values()) {
            String id = l.getLocale().getLanguage();
            if (id.equals(to) || from != null && !from.isEmpty() && !from.equals(id)) continue;
            Book old = book(id);
            String s = old == null ? null : lines(text, old, now, foreign);
            if (s != null) return s;
        }
        return text;
    }

    private static String lines(String text, Book old, Book now, boolean foreign) {
        String s = whole(text, old, now, foreign);
        if (s != null || text.indexOf('\n') < 0) return s;
        List<String> out = new ArrayList<String>(); // «Поки тебе не було»: кожен рядок окремо
        boolean any = false;
        for (String line : text.split("\n", -1)) {
            String x = whole(line, old, now, foreign);
            any |= x != null;
            out.add(x == null ? line : x);
        }
        return any ? String.join("\n", out) : null;
    }

    private static String whole(String text, Book old, Book now, boolean foreign) {
        String key = pick(old.plain.get(text), foreign);
        if (key != null) return text(key, new String[0]);
        Form best = find(text, old, foreign), here = find(text, now, foreign);
        if (best != null && (here == null || best.weight > here.weight)) {
            String[] args = best.args(text);
            for (int i = 0; i < args.length; i++) {
                String s = args[i] == null ? null : badges(args[i], old);
                if (s != null) args[i] = s;
            }
            return text(best.key, args);
        }
        if (here != null) return null; // вже цією мовою
        String names = badges(text, old);
        if (names != null) return names;
        for (String tail : TAILS) {
            Form f = old.byKey.get(tail);
            int at = f == null || f.lit[0].isEmpty() ? -1 : text.lastIndexOf(f.lit[0]);
            String[] args = at <= 0 ? null : f.args(text.substring(at));
            if (args != null) return text.substring(0, at) + text(tail, args);
        }
        return null;
    }

    private static Form find(String text, Book b, boolean foreign) {
        Form best = null;
        for (Form f : b.forms) {
            boolean own = f.key.startsWith("notify.");
            if (f.weight < 4 || foreign && !own || best != null && (f.weight < best.weight || f.weight == best.weight && !own)) continue;
            if (f.args(text) != null) best = f;
        }
        return best;
    }

    private static String pick(List<String> keys, boolean foreign) {
        if (keys == null) return null;
        String best = null;
        for (String k : keys) {
            if (k.startsWith("notify.")) return k;
            if (!foreign && (best == null || k.compareTo(best) < 0)) best = k;
        }
        return best;
    }

    /** Назви бейджів через кому: «Архітектор», «Дизайнер». */
    private static String badges(String text, Book old) {
        if (text.length() < 3 || !text.startsWith("«") || !text.endsWith("»")) return null;
        List<String> out = new ArrayList<String>();
        for (String s : text.substring(1, text.length() - 1).split("», «")) {
            String key = null;
            List<String> keys = old.plain.get(s);
            if (keys != null) for (String k : keys) if (k.startsWith("community.badge.")) key = k;
            if (key == null) return null;
            out.add("«" + text(key, new String[0]) + "»");
        }
        return String.join(", ", out);
    }

    private static String text(String key, String[] args) {
        return args.length == 0 ? SharedLocale.tr(key) : SharedLocale.tr(key, (Object[]) args);
    }

    private static Book book(String lang) {
        Book b = BOOKS.get(lang);
        if (b != null) return b;
        for (Lang l : Lang.values()) {
            if (!l.getLocale().getLanguage().equals(lang)) continue;
            try {
                b = new Book(ResourceBundle.getBundle("com.gummer.launcher.lang.Launcher_" + l.getId(), l.getLocale(),
                        Relang.class.getClassLoader(), new UTF8Control()));
                BOOKS.put(lang, b);
                return b;
            } catch (MissingResourceException e) {
                return null;
            }
        }
        return null;
    }

    /** Шаблон з шматків; null: такий не розкласти (просто текст зі знаками MessageFormat). */
    private static Form form(String key, String raw) {
        String s;
        try {
            Object[] marks = new Object[10];
            for (int i = 0; i < marks.length; i++) marks[i] = String.valueOf((char) (0xE000 + i));
            s = new MessageFormat(raw, Locale.ROOT).format(marks);
        } catch (IllegalArgumentException e) {
            return null;
        }
        List<String> lit = new ArrayList<String>();
        List<Integer> arg = new ArrayList<Integer>();
        int from = 0;
        for (int i = 0; i < s.length(); i++) {
            int a = s.charAt(i) - 0xE000;
            if (a < 0 || a > 9) continue;
            if (!arg.isEmpty() && i == from) return null; // {0}{1} поруч: межі не видно
            lit.add(s.substring(from, i));
            arg.add(a);
            from = i + 1;
        }
        lit.add(s.substring(from));
        int[] n = new int[arg.size()];
        for (int i = 0; i < n.length; i++) n[i] = arg.get(i);
        return new Form(key, lit.toArray(new String[0]), n);
    }

    // ------------------------------------------------------------------ вікна, які пережили перемикання

    /** Підписи у вікні: заголовок, написи, кнопки, підказки. Поля вводу і журнал гри не чіпаються. */
    public static void window(Window w, String from) {
        if (w instanceof Frame) ((Frame) w).setTitle(say(((Frame) w).getTitle(), from));
        else if (w instanceof Dialog) ((Dialog) w).setTitle(say(((Dialog) w).getTitle(), from));
        inside(w, from);
    }

    private static void inside(Container c, String from) {
        for (Component x : c.getComponents()) {
            if (x instanceof JTextComponent) {
                JTextComponent t = (JTextComponent) x;
                if (t.isEditable() || t.getDocument().getLength() > 1000) continue;
                String s = say(t.getText(), from);
                if (s != null && !s.equals(t.getText())) t.setText(s);
                continue;
            }
            if (x instanceof JLabel) {
                String t = ((JLabel) x).getText(), s = say(t, from);
                if (s != null && !s.equals(t)) ((JLabel) x).setText(s);
            } else if (x instanceof AbstractButton) {
                String t = ((AbstractButton) x).getText(), s = say(t, from);
                if (s != null && !s.equals(t)) ((AbstractButton) x).setText(s);
            }
            if (x instanceof JComponent) {
                String t = ((JComponent) x).getToolTipText(), s = say(t, from);
                if (s != null && !s.equals(t)) ((JComponent) x).setToolTipText(s);
            }
            if (x instanceof Container) inside((Container) x, from);
        }
    }

    /** Значки лаунчера біля годинника: підказка і меню. */
    public static void tray(String from) {
        if (!SystemTray.isSupported()) return;
        for (TrayIcon t : SystemTray.getSystemTray().getTrayIcons()) {
            t.setToolTip(say(t.getToolTip(), from));
            if (t.getPopupMenu() != null) menu(t.getPopupMenu(), from);
        }
    }

    private static void menu(Menu m, String from) {
        for (int i = 0; i < m.getItemCount(); i++) {
            MenuItem x = m.getItem(i);
            x.setLabel(say(x.getLabel(), from));
            if (x instanceof Menu) menu((Menu) x, from);
        }
    }
}
