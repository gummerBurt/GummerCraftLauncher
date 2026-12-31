/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.manage.HostApi;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.ServerMaker;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.UnsupportedEncodingException;
import java.net.URLEncoder;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Collections;
import java.util.Date;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * 25.12.2026: розділи вікна «Мій сервер» ({@link HostWindow}). Що є в розділі (дії, налаштування, поради Помічника), каже
 * сервіс, тут лише вигляд ({@link HostSkin}). «Головна»: {@link HostHome}, конфіги: {@link HostConfigs}. Рідкісне (версія гри, ролі) і те, про що ця
 * версія лаунчера ще не знає, відкривається на сайті, одразу в потрібному місці.
 */
final class HostPages {

    /** Властивість поля: за нею курсор повертається після перемальовування. */
    static final String FIELD = "gc.hostField";
    /** Замість ніка: усі, хто зараз на сервері. */
    static final String ALL = "*";
    private static final int LINES = 500;

    private final HostWindow w;
    /** Дані, з яких складено показану сторінку. */
    private final Set<String> used = new HashSet<String>();
    /** Обрана вкладка сторінки. */
    private final Map<String, String> tabs = new HashMap<String, String>();
    private final Map<String, Look> looks = new HashMap<String, Look>();
    private String target, card;
    private boolean rare;
    private Timer typing;

    final HostHome home;
    final HostConfigs conf;
    final HostSetup setup;
    private JTextArea term;
    private JComponent termPane;
    private JsonNode termOf;

    HostPages(HostWindow w) {
        this.w = w;
        home = new HostHome(w, this);
        conf = new HostConfigs(w, this);
        setup = new HostSetup(w);
    }

    private static String tr(String key, Object... args) {
        return HostWindow.tr(key, args);
    }

    /** Що шукають у каталозі. */
    static final class Look {
        String q = "", cat = "pick", sort = "";
        boolean solo;
        int pages = 1;
        /** Попередні результати: лишаються, доки не прийдуть нові. */
        List<JsonNode> was;
    }

    // ------------------------------------------------------------------ для вікна

    boolean uses(String key) {
        return used.contains(key);
    }

    /** Перейшли на інший розділ. */
    void left() {
        card = null;
        rare = false;
        conf.close();
        setup.left();
        used.clear();
        if (typing != null) typing.stop();
    }

    String version() {
        String core = w.st.path("core").asText();
        return w.ui.path("cores").path(core).asText(core) + " " + w.st.path("mc").asText();
    }

    /**
     * Сервера ще немає. З 30.12.2026 тут лише той, хто вже замовив: сервер створюється або не створився. Решта бачить
     * {@link HostShow}, тому «У тебе ще немає сервера» показуємо, лише коли справді нема про що сказати.
     */
    void empty(JPanel body) {
        used.clear();
        List<JsonNode> blanks = HostWindow.blanks(w.me);
        if (!blanks.isEmpty() && (setup.on() || HostWindow.making(w.me).isEmpty())) {
            setup.draw(body, blanks.get(0));
            return;
        }
        body.add(new HostScene(HostScene.Mood.DAY, Collections.<String>emptyList()), "h 196!");
        Color ground = HostScene.Mood.DAY.ground();
        HostSkin.Fill g = new HostSkin.Fill(Mig.of("insets 12 16 14 16, wrap 1, gap 0 2, fillx", "[0:0:,grow,fill]", ""), ground, null, true);
        List<JsonNode> making = HostWindow.making(w.me);
        for (JsonNode m : making) {
            String name = m.path("name").asText();
            JsonNode say = w.ui.path("make"); // про невдачу каже сам сервіс, тими ж словами, що й на сайті
            boolean fail = m.path("state").asText().equals("fail");
            JTextArea t = HostSkin.bold(fail ? text(say, "fail").replace("%s", name) + "." : tr("making", name), 16f);
            t.setForeground(Color.WHITE);
            g.add(t, "wmin 0");
            JButton[] again = fail ? setup.retry(m) : new JButton[0];
            if (fail) g.add(HostSkin.text(text(again.length > 0 ? w.ui.path("setup") : say, "failHint"), 13.5f, HostSkin.soft(ground, 225)), "wmin 0");
            if (again.length > 0) {
                HostSkin.Flow row = new HostSkin.Flow(0, 8, 8);
                for (JButton b : again) row.add(b);
                g.add(row, "gaptop 8");
            }
        }
        if (making.isEmpty()) {
            g.add(HostSkin.label(tr("emptyTitle"), 19f, true, Color.WHITE), "wmin 0");
            g.add(HostSkin.text(tr("emptyText"), 13.5f, HostSkin.soft(ground, 225)), "wmin 0");
        }
        JButton b = new HostSkin.Block(tr("make"), HostSkin.Kind.MAIN, true);
        b.addActionListener(e -> w.makeMenu(b));
        if (ServerMaker.mayMake()) g.add(b, "growx 0, gaptop 10");
        body.add(g);
    }

    /** Наповнює {@code body}; своя складова на весь центр (консоль) повертається замість прокрутки. */
    JComponent build(String page, JPanel body) {
        used.clear();
        JsonNode is = page(page);
        if (!page.equals(HostWindow.HOME)) {
            List<JComponent> own = new ArrayList<JComponent>();
            for (JsonNode b : home.described("page:" + page)) own.add(home.button(b, false, true));
            body.add(top(HostWindow.named("page." + page, text(is, "name")), 21f, own.toArray(new JComponent[0])), "gapbottom 4");
            if (is.path("explain").asBoolean() && card == null) body.add(words(text(is, "about"), true), "wmin 0, gapbottom 4");
        }
        switch (page) {
            case "players":
                players(body);
                return null;
            case "admin":
                admin(body);
                return null;
            case "plugins":
                return addons(body, "plugin");
            case "mods":
                return addons(body, "mod");
            case "helper":
                helper(body);
                return null;
            case "settings":
                settings(body);
                return null;
            case "copies":
                copies(body);
                return null;
            case "history":
                history(body);
                return null;
            case "console":
                return console(body);
            case HostWindow.HOME:
                home.draw(body);
                return null;
            default: // сторінка, про яку ця версія лаунчера ще не знає
                elsewhere(body, page);
                return null;
        }
    }

    JComponent foot(String page) {
        if (page.equals("console")) return command();
        if (conf.open()) return conf.foot();
        return page.equals("settings") && !w.draft.isEmpty() ? saveBar() : null;
    }

    /** Назва розділу для сторінки, яка займає весь центр. */
    JComponent name(String page) {
        return HostSkin.label(HostWindow.named("page." + page, text(page(page), "name")), 21f, true, HostSkin.INK);
    }

    private JsonNode page(String id) {
        for (JsonNode p : w.ui.path("pages")) if (text(p, "id").equals(id)) return p;
        return w.ui.path("none");
    }

    /** Цього в лаунчері немає: кнопка веде рівно в це місце сайту. */
    private void elsewhere(JPanel body, String place) {
        body.add(note(HostSkin.FACE, "classic", tr("onSite"), null, w.site(place)), "gaptop 12");
    }

    /** Обрати вкладку сторінки {@code page} до того, як її відкриють. */
    void tab(String page, String id) {
        tabs.put(page.equals("plugins") ? "addons:plugin" : page.equals("mods") ? "addons:mod" : page, id);
    }

    // ------------------------------------------------------------------ складові

    static JTextArea words(String text, boolean dim) {
        return HostSkin.text(text, dim ? 12.5f : 13.5f, dim ? HostSkin.SOFT : HostSkin.INK);
    }

    static JTextArea lines(String text) {
        return HostSkin.text(text, 13.5f, HostSkin.INK);
    }

    JsonNode get(String key) {
        used.add(key);
        return w.data(key);
    }

    /** Дані є: true. Інакше на сторінці крапки або причина відмови. */
    boolean ready(JPanel body, String... keys) {
        boolean all = true;
        String wrong = null, which = null;
        for (String k : keys) {
            if (get(k) != null) continue;
            all = false;
            if (w.bad(k) != null) {
                wrong = w.bad(k);
                which = k;
            }
        }
        if (all) return true;
        if (wrong == null) {
            body.add(new DockUi.Dots(tr("loading")), "h 160!");
            return false;
        }
        final String key = which;
        body.add(words(wrong, false), "wmin 0, gaptop 12");
        body.add(w.button(tr("again"), true, () -> w.read(key)), "growx 0, gaptop 8");
        return false;
    }

    private static void heading(JPanel body, String text) {
        body.add(HostSkin.label(text, 15.5f, true, HostSkin.INK), "wmin 0, gaptop 18, gapbottom 2");
    }

    /** Назва ліворуч, кнопки праворуч. */
    static JPanel top(String text, float size, JComponent... right) {
        StringBuilder cols = new StringBuilder("[0:0:,grow,fill]");
        for (int i = 0; i < right.length; i++) cols.append("[]");
        JPanel r = new JPanel(Mig.of("insets 0, gap 10 0, fillx", cols.toString(), ""));
        r.setOpaque(false);
        r.add(HostSkin.label(text, size, true, HostSkin.INK), "wmin 0");
        for (JComponent b : right) r.add(b);
        return r;
    }

    /** Розділ сторінки: лінія над ним, як на сайті, і заголовок. */
    static void section(JPanel body, String text, JComponent... right) {
        body.add(HostSkin.line(1), "gaptop 18, h 1!");
        body.add(top(text, 15.5f, right), "gaptop 14");
    }

    /** Дрібний підпис, під ним головне великим, праворуч кнопки. */
    static JPanel pair(String label, String big, String small, List<JComponent> right) {
        StringBuilder cols = new StringBuilder("[0:0:,grow,fill]");
        for (int i = 0; i < right.size(); i++) cols.append("[]");
        JPanel r = new JPanel(Mig.of("insets 0, gap 10 0, fillx", cols.toString(), ""));
        r.setOpaque(false);
        JPanel t = new JPanel(Mig.of("insets 0, wrap 1, gap 0 0, fillx", "[0:0:,grow,fill]", ""));
        t.setOpaque(false);
        t.add(HostSkin.label(label, 12.5f, false, HostSkin.SOFT), "wmin 0");
        t.add(HostSkin.label(big, 15f, true, HostSkin.INK), "wmin 0");
        if (!small.isEmpty()) t.add(words(small, true), "wmin 0");
        r.add(t, "wmin 0");
        for (JComponent b : right) r.add(b);
        return r;
    }

    /** Текст ліворуч (може бути порожнім) і кнопки. */
    static JPanel line(String text, List<JComponent> right) {
        StringBuilder cols = new StringBuilder(text.isEmpty() ? "" : "[0:0:,grow,fill]");
        for (int i = 0; i < right.size(); i++) cols.append("[]");
        JPanel r = new JPanel(Mig.of("insets 0, gap 10 0" + (text.isEmpty() ? "" : ", fillx"), cols.toString(), ""));
        r.setOpaque(false);
        if (!text.isEmpty()) r.add(words(text, false), "wmin 0");
        for (JComponent b : right) r.add(b);
        return r;
    }

    /** Повідомлення на кольоровому тлі: значок, що сталось, пояснення і кнопки. */
    static JPanel note(Color fill, String icon, String title, String about, JButton... right) {
        StringBuilder cols = new StringBuilder(icon == null ? "" : "[]").append("[0:0:,grow,fill]");
        for (int i = 0; i < right.length; i++) cols.append("[]");
        HostSkin.Fill r = new HostSkin.Fill(Mig.of("insets 12 14 12 14, gap 12 0, fillx", cols.toString(), ""), fill, null, false);
        if (icon != null) r.add(HostSkin.picture(icon, 28));
        JPanel t = new JPanel(Mig.of("insets 0, wrap 1, gap 0 2, fillx", "[0:0:,grow,fill]", ""));
        t.setOpaque(false);
        t.add(about == null ? words(title, false) : HostSkin.bold(title, 13.5f), "wmin 0");
        if (about != null && !about.isEmpty()) t.add(HostSkin.text(about, 12.5f, HostSkin.INK), "wmin 0");
        r.add(t, "wmin 0");
        for (JButton b : right) r.add(b);
        return r;
    }

    /** Рядок списку: значок, назва, підпис, кнопки праворуч; під ним тонка лінія. */
    static JPanel item(JComponent icon, String title, String sub, String more, JComponent... right) {
        return itemWith(icon, title, sub, more, null, right);
    }

    /** {@code under}: дрібне посилання під текстом або null. */
    private static JPanel itemWith(JComponent icon, String title, String sub, String more, JComponent under, JComponent... right) {
        StringBuilder cols = new StringBuilder(icon == null ? "" : "[]").append("[0:0:,grow,fill]");
        for (int i = 0; i < right.length; i++) cols.append("[]");
        JPanel r = new JPanel(Mig.of("insets 10 0 10 0, gap 12 2, fillx, hidemode 3", cols.toString(), ""));
        r.setOpaque(false);
        r.setBorder(BorderFactory.createMatteBorder(0, 0, 1, 0, HostSkin.LINE));
        JPanel t = new JPanel(Mig.of("insets 0, wrap 1, gap 0 2, fillx", "[0:0:,grow,fill]", ""));
        t.setOpaque(false);
        t.add(HostSkin.bold(title, 13.5f), "wmin 0");
        if (sub != null && !sub.isEmpty()) t.add(words(sub, true), "wmin 0");
        if (more != null && !more.isEmpty()) t.add(words(more, true), "wmin 0");
        if (under != null) t.add(under, under instanceof JButton ? "wmin 0, growx 0" : "wmin 0");
        if (icon != null) r.add(icon, "aligny center");
        r.add(t, "wmin 0, aligny center");
        for (JComponent b : right) r.add(b, "aligny center");
        return r;
    }

    private static JComponent face(String nick) {
        return new JLabel(new HostSkin.Face(nick, 36));
    }

    static JComponent picture(JsonNode a) {
        final String url = a.path("icon").asText("");
        BufferedImage known = url.isEmpty() ? null : ModrinthBrowse.cachedIcon(url);
        final ModrinthPage.PackIcon p = new ModrinthPage.PackIcon(known, a.path("title").asText());
        p.setPreferredSize(new Dimension(44, 44));
        p.setMinimumSize(new Dimension(44, 44));
        if (known == null && !url.isEmpty()) ModrinthBrowse.POOL.submit(() -> {
            BufferedImage i = ModrinthBrowse.icon(url);
            if (i != null) SwingUtilities.invokeLater(() -> p.set(i));
        });
        return p;
    }

    /** Обличчя гравців плитками; {@code picked}: обраний. */
    JPanel faces(List<String> who, String picked, final Consumer<String> on) {
        HostSkin.Flow f = new HostSkin.Flow(104, 8, 8);
        for (final String n : who) {
            boolean all = n.equals(ALL);
            HostSkin.Tile t = new HostSkin.Tile(all ? new HostSkin.Pixel("players", 48) : new HostSkin.Face(n, 48),
                    all ? w.ui.path("admin").path("all").asText() : n, null, n.equals(picked) ? HostSkin.Kind.PICKED : HostSkin.Kind.FACE, true);
            t.addActionListener(e -> on.accept(n));
            f.add(t);
        }
        return f;
    }

    /** Картка гравця з будь-якої сторінки. */
    void open(String nick) {
        tabs.put("players", "list");
        w.go("players");
        card = nick;
        w.draw();
    }

    /** Великі кнопки частих дій: значок над назвою. */
    JPanel commands(List<JsonNode> list) {
        HostSkin.Flow f = new HostSkin.Flow(118, 8, 8);
        for (final JsonNode a : list) {
            HostSkin.Tile t = new HostSkin.Tile(sign(a), a.path("name").asText(), null, a.path("danger").asBoolean() ? HostSkin.Kind.DANGER : HostSkin.Kind.FACE, true);
            t.addActionListener(e -> act(a, null));
            f.add(t);
        }
        return f;
    }

    private static Icon sign(JsonNode a) {
        return new HostSkin.Pixel(text(a, "icon").isEmpty() ? "bolt" : text(a, "icon"), 48);
    }

    String core(String id) {
        return w.ui.path("cores").path(id).asText(id);
    }

    /** Поле, написане в якому переживає перемальовування. */
    JTextField field(final String key, String hint, final Runnable changed) {
        final JTextField f = HostSkin.field(new JTextField(w.typed.containsKey(key) ? w.typed.get(key) : ""));
        f.putClientProperty(FIELD, key);
        f.putClientProperty("JTextField.placeholderText", hint);
        f.getAccessibleContext().setAccessibleName(hint);
        watch(f, s -> {
            w.typed.put(key, s);
            if (changed != null) changed.run();
        });
        return f;
    }

    private static void watch(final JTextField f, final Consumer<String> on) {
        f.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                on.accept(f.getText());
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                on.accept(f.getText());
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
    }

    String typed(String key) {
        String s = w.typed.get(key);
        return s == null ? "" : s.trim();
    }

    static JPanel flow(String cols) {
        JPanel p = new JPanel(Mig.of("insets 0, gap 8 8, fillx, hidemode 3", cols, ""));
        p.setOpaque(false);
        return p;
    }

    static JComboBox<String> combo(List<String> names, int at) {
        JComboBox<String> c = new JComboBox<String>(names.toArray(new String[0]));
        ListCellRenderer<? super String> r = c.getRenderer();
        if (r instanceof JComponent) HostWindow.plain((JComponent) r);
        c.setSelectedIndex(at);
        return HostSkin.field(c);
    }

    /** Вкладки сторінки; {@code count}: скільки всього на вкладці з цим id. */
    private JPanel tabs(final String page, JsonNode list, String now, Map<String, Integer> count) {
        JPanel all = new JPanel(Mig.of("insets 0, wrap 1, gap 0 0, fillx", "[0:0:,grow,fill]", ""));
        all.setOpaque(false);
        all.add(row(list, now, count, false, id -> {
            if (!conf.leave()) return;
            conf.close();
            tabs.put(page, id);
            w.draw();
        }), "wmin 0");
        all.add(HostSkin.line(2), "h 2!, wmin 0");
        return all;
    }

    private static HostSkin.Flow row(Iterable<JsonNode> list, String now, Map<String, Integer> count, boolean flat, final Consumer<String> on) {
        HostSkin.Flow f = new HostSkin.Flow(0, flat ? 2 : 4, 2);
        for (JsonNode x : list) {
            final String id = x.path("id").asText();
            Integer n = count == null ? null : count.get(id);
            HostSkin.Tab t = new HostSkin.Tab(x.path("name").asText(), n == null ? 0 : n, id.equals(now), flat);
            if (!id.equals(now)) t.addActionListener(e -> on.accept(id));
            f.add(t);
        }
        return f;
    }

    /** Вкладка, про яку ця версія лаунчера ще не знає, відкривається на сайті. */
    private static boolean known(String tab, String... ids) {
        return java.util.Arrays.asList(ids).contains(tab);
    }

    static String size(long b) {
        if (b > 0 && b < (1L << 30) / 10) return tr("mb", Math.max(1, Math.round(b / (double) (1L << 20))));
        return tr("gb", String.format(Locale.getDefault(), "%.1f", b / (double) (1L << 30)));
    }

    /** «Сьогодні, 09:59» зрозуміліше, ніж дата. */
    static String when(long ts) {
        Calendar c = Calendar.getInstance(), n = Calendar.getInstance();
        c.setTimeInMillis(ts);
        String time = new SimpleDateFormat("HH:mm").format(new Date(ts));
        for (int i = 0; i < 2; i++) {
            if (c.get(Calendar.YEAR) == n.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR)) return tr(i == 0 ? "today" : "yesterday", time);
            n.add(Calendar.DAY_OF_YEAR, -1);
        }
        return new SimpleDateFormat("dd.MM.yyyy").format(new Date(ts)) + ", " + time;
    }

    /** {@code {0}}, {@code {1}} у словах сервісу. */
    static String filled(String text, JsonNode args) {
        String s = text;
        for (int i = 0; i < 10; i++) s = s.replace("{" + i + "}", args.path(i).asText(""));
        return s;
    }

    static boolean has(JsonNode list, String what) {
        for (JsonNode x : list) if (x.asText().equals(what)) return true;
        return false;
    }

    static String text(JsonNode n, String key) {
        JsonNode v = n.path(key);
        return v.isMissingNode() || v.isNull() ? "" : v.asText();
    }

    boolean eula() {
        JButton read = new HostSkin.Block(tr("eulaRead"), HostSkin.Kind.LINK, false);
        read.addActionListener(e -> SwingHelper.openURL("https://www.minecraft.net/eula", w.d));
        if (w.ask(tr("eulaAsk"), read, false, tr("eulaYes")) != 0) return false;
        final String id = w.sid;
        w.run(() -> {
            HostApi.post("/api/servers/" + id + "/eula", HostWindow.q().put("accept", true));
            return HostApi.post("/api/servers/" + id + "/power", HostWindow.q().put("action", "start"));
        }, n -> {
        });
        return true;
    }

    /** Нові числа без перемальовування сторінки. */
    void stats() {
        if (w.page.equals(HostWindow.HOME)) home.stats();
    }

    // ------------------------------------------------------------------ дії з гравцями і світом

    private boolean fits(JsonNode a, JsonNode player) {
        String plugin = text(a, "plugin"), when = text(a, "when");
        JsonNode p = get("players");
        if (!plugin.isEmpty() && (p == null || !has(p.path("plugins"), plugin))) return false;
        if (when.isEmpty()) return true;
        return when.startsWith("!") ? !player.path(when.substring(1)).asBoolean() : player.path(when).asBoolean();
    }

    /** Дії з гравцем плитками: значок збоку, назва поруч. */
    private JPanel buttons(List<JsonNode> list, final String nick, boolean can) {
        HostSkin.Flow p = new HostSkin.Flow(196, 8, 8);
        for (final JsonNode a : list) {
            HostSkin.Tile b = new HostSkin.Tile(new HostSkin.Pixel(text(a, "icon").isEmpty() ? "bolt" : text(a, "icon"), 24), a.path("name").asText(), null,
                    a.path("danger").asBoolean() ? HostSkin.Kind.DANGER : HostSkin.Kind.FACE, false);
            b.addActionListener(e -> act(a, nick));
            b.setEnabled(can);
            p.add(b);
        }
        return p;
    }

    /** Ті самі кнопки, розкладені за групами. */
    private void groups(JPanel body, List<JsonNode> list, String nick, boolean can) {
        Map<String, List<JsonNode>> by = new LinkedHashMap<String, List<JsonNode>>();
        for (JsonNode a : list) {
            String g = text(a, "group");
            if (!by.containsKey(g)) by.put(g, new ArrayList<JsonNode>());
            by.get(g).add(a);
        }
        for (Map.Entry<String, List<JsonNode>> e : by.entrySet()) {
            body.add(HostSkin.label(e.getKey(), 13f, true, HostSkin.INK), "wmin 0, gaptop 14");
            body.add(buttons(e.getValue(), nick, can), "gaptop 6");
        }
    }

    /** Дія може спитати значення: предмет, текст, гравця. {@code nick} null: дія зі світом. */
    void act(JsonNode a, String nick) {
        act(a, nick, w.ui.path("none"), null);
    }

    /** Назва вже відомого значення: предмет, набір чи текст. */
    String shown(JsonNode a, JsonNode preset) {
        String v = text(preset, "value"), named = text(a.path("arg").path("values"), v);
        if (!text(preset, "title").isEmpty()) return text(preset, "title");
        if (a.path("arg").path("type").asText().equals("kit")) named = text(w.ui.path("kits").path(v), "name");
        return named.isEmpty() ? v : named;
    }

    /** Кому: відомі гравці списком, а для дій поза грою можна вписати і нового. null: передумали. */
    String who(JsonNode a) {
        boolean game = a.path("online").asBoolean();
        List<String> who = new ArrayList<String>();
        for (JsonNode x : w.st.path("online")) who.add(x.asText());
        JsonNode d = get("players");
        if (!game && d != null) for (JsonNode x : d.path("items")) if (!who.contains(text(x, "nick"))) who.add(text(x, "nick"));
        if (game && who.isEmpty()) {
            w.say(tr("say.nobody"), true);
            return null;
        }
        List<String> names = new ArrayList<String>(who);
        if (game && a.path("all").asBoolean() && who.size() > 1) {
            who.add(0, ALL);
            names.add(0, w.ui.path("admin").path("all").asText());
        }
        JComboBox<String> box = combo(names, names.isEmpty() ? -1 : 0);
        box.setEditable(!game);
        box.getAccessibleContext().setAccessibleName(tr("nick"));
        if (w.ask(text(a, "name"), box, false, tr("pick")) != 0) return null;
        String n = String.valueOf(game ? who.get(box.getSelectedIndex()) : box.getEditor().getItem()).trim();
        if (n.equals(ALL) || n.matches("[.*]?[A-Za-z0-9_]{2,16}")) return n;
        w.say(tr("badNick"), true);
        return null;
    }

    /** {@code preset}: значення, вже відомі з «Напиши, що хочеш»; {@code done}: коли сервер виконав. */
    void act(final JsonNode a, final String nick, final JsonNode preset, final Runnable done) {
        final boolean all = ALL.equals(nick);
        final String who = all ? w.ui.path("admin").path("all").asText() : nick, name = a.path("name").asText();
        String value = text(preset, "value"), shown = value.isEmpty() ? "" : shown(a, preset);
        int count = Math.max(1, preset.path("count").asInt(1));
        JsonNode d = a.path("arg");
        if (d.isObject() && !preset.has("value")) {
            String type = d.path("type").asText();
            final List<String> ids = new ArrayList<String>(), names = new ArrayList<String>();
            JsonNode from = type.equals("kit") ? w.ui.path("kits") : d.path("values");
            for (Iterator<Map.Entry<String, JsonNode>> i = from.fields(); i.hasNext(); ) {
                Map.Entry<String, JsonNode> e = i.next();
                ids.add(e.getKey());
                names.add(type.equals("kit") ? e.getValue().path("name").asText() : e.getValue().asText());
            }
            if (type.equals("player")) for (JsonNode x : w.st.path("online")) if (!x.asText().equals(nick)) {
                ids.add(x.asText());
                names.add(x.asText());
            }
            if (type.equals("player") && ids.isEmpty()) {
                w.say(tr("noOthers"), true);
                return;
            }
            boolean pick = type.equals("choice") || type.equals("kit") || type.equals("player"), item = type.equals("item");
            JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 4, fillx", "[0:0:,grow,fill]", ""));
            p.setOpaque(false);
            p.add(words(d.path("name").asText() + (d.path("empty").asBoolean() ? " " + tr("optional") : ""), true), "wmin 0");
            JComboBox<String> box = pick || item ? combo(names, names.isEmpty() ? -1 : 0) : null;
            JTextField f = box == null ? HostSkin.field(new JTextField(text(d, "value"))) : null;
            if (item) box.setEditable(true); // предмет можна написати і англійською назвою з гри
            p.add(box == null ? f : box, "h 34!");
            JTextField amount = null;
            if (a.path("count").asBoolean() || a.path("count").isTextual()) {
                p.add(words(a.path("count").isTextual() ? a.path("count").asText() : tr("amount"), true), "wmin 0, gaptop 6");
                p.add(amount = HostSkin.field(new JTextField(String.valueOf(count))), "h 34!");
            }
            if (w.ask(name + (nick == null ? "" : " - " + who), p, a.path("danger").asBoolean(), name) != 0) return;
            if (box == null) shown = value = f.getText().trim();
            else {
                shown = String.valueOf(item ? box.getEditor().getItem() : box.getSelectedItem()).trim();
                int at = -1;
                for (int i = 0; i < names.size(); i++) if (names.get(i).equalsIgnoreCase(shown)) at = i;
                value = at >= 0 ? ids.get(at) : shown.toLowerCase(Locale.ROOT);
            }
            if (amount != null) try {
                count = Math.max(1, Integer.parseInt(amount.getText().trim()));
            } catch (NumberFormatException e) {
                w.say(tr("needNumber"), true);
                return;
            }
        }
        if (!text(a, "confirm").isEmpty() && w.ask(text(a, "confirm"), null, a.path("danger").asBoolean(), name) != 0) return;
        ObjectNode q = HostWindow.q().put("action", a.path("id").asText()).put("value", value).put("count", count);
        if (nick != null) q.put("nick", nick);
        final String said = shown;
        final int many = count;
        w.send(nick == null ? "/world" : "/players", q, n -> {
            String answer = text(n, "answer"), t = text(a, "text");
            if (a.path("answer").asBoolean()) {
                String none = text(a, "none");
                t = answer.isEmpty() ? none.isEmpty() ? tr("noAnswer") : none : t.replace("{r}", answer);
            } else if (all) t = name + " - " + who;
            w.say(t.replace("{n}", nick == null ? "" : who).replace("{c}", String.valueOf(many)).replace("{v}", said), false);
            if (done != null) done.run();
        });
    }

    private JsonNode player(String nick) {
        JsonNode p = get("players");
        if (p != null) for (JsonNode x : p.path("items")) if (x.path("nick").asText().equalsIgnoreCase(nick)) return x;
        return HostWindow.q().put("nick", nick).put("online", has(w.st.path("online"), nick));
    }

    private static String about(JsonNode p) {
        List<String> l = new ArrayList<String>();
        if (p.path("online").asBoolean()) l.add(tr("p.online"));
        if (p.path("op").asBoolean()) l.add(tr("p.op"));
        if (p.path("allowed").asBoolean()) l.add(tr("p.allowed"));
        if (p.path("banned").asBoolean()) l.add(tr("p.banned"));
        return String.join(", ", l);
    }

    private void players(JPanel body) {
        if (!ready(body, "players")) return;
        final JsonNode d = get("players");
        final boolean can = d.path("canChange").asBoolean();
        if (card != null) {
            player(body, d, can);
            return;
        }
        ArrayNode list = HostWindow.q().putArray("x");
        String tab = "list";
        for (JsonNode t : w.ui.path("players").path("tabs")) {
            if (t.has("needs") && !has(w.st.path("types"), text(t, "needs"))) continue;
            list.add(t);
            if (text(t, "id").equals(tabs.get("players"))) tab = text(t, "id");
        }
        body.add(tabs("players", list, tab, null));
        if (!known(tab, "list", "bans")) {
            elsewhere(body, "players/" + tab);
            return;
        }
        if (!can) body.add(words(tr("needRun"), true), "wmin 0, gaptop 10");
        if (tab.equals("bans")) {
            bans(body, d, can);
            return;
        }
        JPanel add = flow("[240!,fill][]");
        final JTextField nick = field("nick", tr("nick"), null);
        Runnable go = () -> {
            if (typed("nick").isEmpty()) return;
            w.send("/players", HostWindow.q().put("action", "allow").put("nick", typed("nick")), n -> {
                w.typed.remove("nick");
                nick.setText("");
            });
        };
        nick.addActionListener(e -> go.run());
        JButton b = w.button(tr("allow"), true, go);
        b.setEnabled(can);
        add.add(nick, "h 34!");
        add.add(b, "h 34!");
        body.add(add, "growx 0, gaptop 12");
        JsonNode set = get("settings");
        if (set != null) for (JsonNode i : set.path("items")) {
            if (i.path("key").asText().equals("white-list") && i.path("value").asText().equals("false")) body.add(words(tr("whiteOff"), true), "wmin 0, gaptop 6");
        }
        List<JsonNode> all = new ArrayList<JsonNode>();
        for (JsonNode x : d.path("items")) all.add(x);
        Collections.sort(all, (x, y) -> Integer.compare(order(x), order(y)));
        if (all.isEmpty()) body.add(words(tr("noPlayers"), true), "wmin 0, gaptop 10");
        List<JsonNode> now = new ArrayList<JsonNode>(), rest = new ArrayList<JsonNode>();
        for (JsonNode p : all) (p.path("online").asBoolean() ? now : rest).add(p);
        people(body, tr("online"), now);
        people(body, tr("notHere"), rest);
    }

    /** Гравці плитками: обличчя, нік і що про нього відомо. */
    private void people(JPanel body, String name, List<JsonNode> list) {
        if (list.isEmpty()) return;
        section(body, name);
        HostSkin.Flow f = new HostSkin.Flow(224, 10, 10);
        for (JsonNode p : list) {
            final String n = p.path("nick").asText();
            HostSkin.Tile t = new HostSkin.Tile(new HostSkin.Face(n, 40), n, about(p), HostSkin.Kind.FACE, false);
            t.addActionListener(e -> {
                card = n;
                w.draw();
            });
            f.add(t);
        }
        body.add(f, "gaptop 8");
    }

    private static int order(JsonNode p) {
        return p.path("online").asBoolean() ? 0 : p.path("op").asBoolean() ? 1 : p.path("allowed").asBoolean() ? 2 : p.path("banned").asBoolean() ? 4 : 3;
    }

    private void player(JPanel body, JsonNode d, boolean can) {
        JsonNode p = player(card);
        boolean on = p.path("online").asBoolean();
        JButton back = new HostSkin.Block(tr("back"), HostSkin.Kind.LINK, false);
        back.addActionListener(e -> {
            card = null;
            w.draw();
        });
        body.add(back, "growx 0");
        body.add(item(face(card), card, about(p), null), "gaptop 6");
        if (!can || !on) body.add(words(tr(can ? "restOnline" : "needRun"), true), "wmin 0, gaptop 10");
        List<JsonNode> l = new ArrayList<JsonNode>();
        for (JsonNode a : w.ui.path("playerActs")) {
            String tab = text(a, "tab");
            if ((tab.isEmpty() || tab.equals("access") || tab.equals("bans")) && fits(a, p) && (on || !a.path("online").asBoolean())) l.add(a);
        }
        groups(body, l, card, can);
    }

    private void bans(JPanel body, JsonNode d, boolean can) {
        for (JsonNode t : w.ui.path("players").path("tabs")) if (t.path("id").asText().equals("bans")) body.add(words(text(t, "about"), true), "wmin 0, gaptop 8");
        if (can) anyone(body, d, "bans", false);
        JsonNode unban = null;
        for (JsonNode a : w.ui.path("playerActs")) if (a.path("id").asText().equals("unban")) unban = a;
        heading(body, tr("banned"));
        boolean none = true;
        for (final JsonNode p : d.path("items")) {
            if (!p.path("banned").asBoolean()) continue;
            none = false;
            long until = p.path("until").asLong();
            String why = text(p, "why");
            final JsonNode a = unban;
            JButton b = w.button(unban == null ? "" : unban.path("name").asText(), false, () -> act(a, p.path("nick").asText()));
            b.setEnabled(can);
            body.add(item(face(p.path("nick").asText()), p.path("nick").asText(), until > 0 ? tr("until", when(until)) : tr("forever"), why, unban == null ? new JComponent[0] : new JComponent[]{b}));
        }
        if (none) body.add(words(tr("noBanned"), true), "wmin 0");
    }

    /** Обрати можна і того, хто зараз не грає: відомі гравці та поле для ніка; нижче дії цієї вкладки. */
    private void anyone(JPanel body, JsonNode d, String tab, boolean withAll) {
        List<JsonNode> acts = new ArrayList<JsonNode>();
        boolean all = false;
        for (JsonNode a : w.ui.path("playerActs")) if (tab.equals(text(a, "tab"))) {
            acts.add(a);
            all |= a.path("all").asBoolean();
        }
        if (acts.isEmpty()) return;
        List<String> who = new ArrayList<String>();
        for (JsonNode x : w.st.path("online")) who.add(x.asText());
        if (withAll && all && who.size() > 1) who.add(0, ALL);
        for (JsonNode p : d.path("items")) if (!who.contains(p.path("nick").asText()) && who.size() < 12) who.add(p.path("nick").asText());
        if (ALL.equals(target) && !who.contains(ALL)) target = null;
        if (target == null) { // спершу хтось інший, щоб випадково не забанити себе
            for (String n : who) if (target == null && !n.equalsIgnoreCase(w.me.path("nick").asText())) target = n;
        }
        if (target != null && !who.contains(target)) who.add(target);
        targets(body, who);
        JPanel r = flow("[240!,fill][]");
        final JTextField f = field("who", tr("otherNick"), null);
        Runnable go = () -> {
            String n = typed("who");
            if (!n.matches("[.*]?[A-Za-z0-9_]{2,16}")) {
                w.say(tr("badNick"), true);
                return;
            }
            target = n;
            w.typed.remove("who");
            w.draw();
        };
        f.addActionListener(e -> go.run());
        r.add(f, "h 34!");
        r.add(w.button(tr("pick"), false, go), "h 34!");
        body.add(r, "growx 0, gaptop 8");
        if (target != null) todo(body, acts);
    }

    private void targets(JPanel body, List<String> who) {
        heading(body, w.ui.path("admin").path("who").asText());
        body.add(faces(who, target, n -> {
            target = n;
            w.draw();
        }), "gaptop 6");
    }

    /** Дії для обраного гравця. Те, що працює лише в грі, для відсутнього не показуємо. */
    private void todo(JPanel body, List<JsonNode> acts) {
        boolean all = ALL.equals(target);
        JsonNode p = all ? HostWindow.q() : player(target);
        List<JsonNode> now = new ArrayList<JsonNode>();
        int can = 0;
        for (JsonNode a : acts) {
            if (all && !a.path("all").asBoolean() || !fits(a, p)) continue;
            can++;
            if (all || p.path("online").asBoolean() || !a.path("online").asBoolean()) now.add(a);
        }
        if (!now.isEmpty()) section(body, tr("todo", all ? w.ui.path("admin").path("all").asText() : target));
        groups(body, now, target, true);
        if (now.size() < can) body.add(words(tr("restOnline"), true), "wmin 0, gaptop 10");
    }

    private void admin(JPanel body) {
        if (!w.st.path("state").asText().equals("running")) {
            body.add(words(tr("actsRun"), false), "wmin 0, gaptop 12");
            startButton(body);
            return;
        }
        if (!ready(body, "players")) return;
        JsonNode d = get("players");
        List<JsonNode> list = new ArrayList<JsonNode>(), own = plugins();
        for (JsonNode t : w.ui.path("admin").path("tabs")) list.add(t);
        list.addAll(own);
        String tab = tabs.get("admin");
        JsonNode is = null;
        for (JsonNode t : list) if (t.path("id").asText().equals(tab)) is = t;
        if (is == null) {
            tab = w.st.path("online").size() > 0 ? "people" : "world";
            for (JsonNode t : list) if (t.path("id").asText().equals(tab)) is = t;
            tabs.put("admin", tab); // щоб вкладка не перестрибнула, коли хтось зайде чи вийде
        }
        Map<String, Integer> count = Collections.singletonMap("people", w.st.path("online").size());
        body.add(tabs("admin", w.ui.path("admin").path("tabs"), tab, count));
        if (!own.isEmpty()) {
            JPanel mine = flow("[][0:0:,grow,fill]");
            mine.add(HostSkin.label(text(w.ui.path("admin"), "mine"), 12.5f, false, HostSkin.SOFT));
            mine.add(row(own, tab, null, true, id -> {
                tabs.put("admin", id);
                w.draw();
            }), "wmin 0");
            body.add(mine, "gaptop 8");
        }
        if (is != null) body.add(words(text(is, "about"), true), "wmin 0, gaptop 8");
        if (tab.equals("people")) {
            List<String> who = new ArrayList<String>();
            for (JsonNode x : w.st.path("online")) who.add(x.asText());
            if (who.isEmpty()) {
                body.add(words(tr("say.nobody"), false), "wmin 0, gaptop 12");
                return;
            }
            if (who.size() > 1) who.add(0, ALL);
            if (target == null || !who.contains(target)) target = who.get(0);
            targets(body, who);
            List<JsonNode> acts = new ArrayList<JsonNode>();
            for (JsonNode a : w.ui.path("playerActs")) if (text(a, "tab").isEmpty()) acts.add(a);
            todo(body, acts);
            return;
        }
        List<JsonNode> whole = new ArrayList<JsonNode>();
        boolean world = tab.equals("world"), any = false;
        for (JsonNode a : w.ui.path("worldActs")) if (text(a, "tab").equals(world ? "" : tab)) whole.add(a);
        for (JsonNode a : w.ui.path("playerActs")) any |= text(a, "tab").equals(tab);
        if (!world) {
            if (whole.isEmpty() && !any) elsewhere(body, "admin/" + tab);
            anyone(body, d, tab, true);
            groups(body, whole, null, true);
            return;
        }
        Map<String, List<JsonNode>> by = new LinkedHashMap<String, List<JsonNode>>();
        for (JsonNode a : whole) {
            if (!by.containsKey(text(a, "group"))) by.put(text(a, "group"), new ArrayList<JsonNode>());
            by.get(text(a, "group")).add(a);
        }
        HostSkin.Flow two = new HostSkin.Flow(320, 22, 16);
        for (Map.Entry<String, List<JsonNode>> e : by.entrySet()) {
            HostSkin.Stack g = new HostSkin.Stack(null, 0, 8);
            g.add(HostSkin.label(e.getKey(), 15.5f, true, HostSkin.INK));
            g.add(commands(e.getValue()));
            two.add(g);
        }
        body.add(two, "gaptop 12");
        String rules = text(w.ui.path("admin"), "rules");
        if (!rules.isEmpty()) body.add(note(HostSkin.FACE, null, rules, null, w.button(text(w.ui.path("admin"), "rulesGo"), false, () -> w.go("settings"))), "gaptop 18");
    }

    /** Вкладки встановлених плагінів, котрим є що показати кнопками. */
    List<JsonNode> plugins() {
        List<JsonNode> out = new ArrayList<JsonNode>();
        JsonNode d = w.data.get("players");
        if (d != null) for (JsonNode t : w.ui.path("admin").path("plugins")) if (has(d.path("plugins"), t.path("id").asText())) out.add(t);
        return out;
    }

    /** Обрана вкладка «Команд»: її ж показує меню. */
    String adminTab() {
        return tabs.get("admin");
    }

    private void startButton(JPanel body) {
        if (!w.st.path("state").asText().equals("offline")) return;
        JButton b = new HostSkin.Block(tr("start"), HostSkin.Kind.MAIN, true);
        b.addActionListener(e -> w.boot("start", "now"));
        b.setEnabled(!w.busy());
        body.add(b, "growx 0, gaptop 10");
    }

    // ------------------------------------------------------------------ плагіни і моди

    private Look look(String type) {
        Look l = looks.get(type);
        if (l == null) looks.put(type, l = new Look());
        return l;
    }

    /** Сторінка на весь центр (текст конфігу) або null. */
    private JComponent addons(JPanel body, String type) {
        if (!ready(body, "addons:" + type)) return null;
        JsonNode d = get("addons:" + type);
        String key = "addons:" + type, tab = tabs.get(key);
        if (tab == null) tab = d.path("items").size() == 0 ? "find" : "have";
        if (conf.open()) tab = "conf";
        Map<String, Integer> count = new HashMap<String, Integer>();
        count.put("have", d.path("items").size());
        JsonNode c = get("configs:" + type);
        if (c != null) count.put("conf", HostConfigs.owners(c, d).size());
        JPanel tabs = tabs(key, w.ui.path("tabs"), tab, count);
        body.add(tabs);
        if (conf.open()) return conf.draw(body, tabs);
        if (tab.equals("have")) have(body, type, d);
        else if (tab.equals("find")) find(body, type, d);
        else if (tab.equals("conf")) conf.list(body, type);
        else elsewhere(body, type + "s/" + tab);
        return null;
    }

    /** Конфіг {@code file} з будь-якої сторінки; його власника ще треба знайти. */
    void config(final String file) {
        final String type = file.startsWith("plugins/") ? "plugin" : "mod", page = type + "s", sid = w.sid;
        w.run(() -> new JsonNode[]{HostApi.get(HostWindow.url(sid, "addons:" + type)), HostApi.get(HostWindow.url(sid, "configs:" + type))}, r -> {
            if (!sid.equals(w.sid)) return;
            w.data.put("addons:" + type, r[0]);
            w.data.put("configs:" + type, r[1]);
            tab(page, "conf");
            w.go(page);
            if (!w.page.equals(page) || conf.open()) return; // гравець лишився через незбережене
            for (HostConfigs.Owner o : HostConfigs.owners(r[1], r[0])) if (o.files.contains(file)) conf.show(type, o.title, o.files, file);
        });
    }

    private JButton queueButton(final String ref, String name, boolean main, Runnable run) {
        JsonNode j = w.queued(ref);
        JButton b = w.button(j == null ? name : tr(j.path("state").asText().equals("run") ? "working" : "queued"), main && j == null, run);
        b.setEnabled(j == null);
        return b;
    }

    private JButton install(final String type, final JsonNode a, String name) {
        final String source = text(a, "source"), project = text(a, "project");
        return queueButton(source + ":" + project, name, true, () -> w.send("/addons/install", HostWindow.q().put("type", type).put("source", source)
                .put("project", project).put("title", text(a, "title")).put("when", "later"), null));
    }

    private static String chips(JsonNode a, boolean installed) {
        List<String> l = new ArrayList<String>();
        if (installed) {
            String v = text(a, "version");
            l.add(v.isEmpty() ? text(a, "name") : v);
            if (!a.path("on").asBoolean()) l.add(tr("off"));
            if (a.path("waits").asBoolean()) l.add(tr("waits"));
        }
        if (a.path("client").asBoolean()) l.add(tr("client"));
        return String.join(", ", l);
    }

    private void have(JPanel body, final String type, JsonNode d) {
        JsonNode names = w.ui.path("addons").path(type);
        if (d.path("items").size() == 0) {
            body.add(words(text(names, "none"), false), "wmin 0, gaptop 12");
            body.add(w.button(text(names, "find"), true, () -> {
                tabs.put("addons:" + type, "find");
                w.draw();
            }), "growx 0, gaptop 8");
            return;
        }
        String k = "have:" + type;
        if (d.path("items").size() > 6) body.add(field(k, text(names, "sieve"), w::draw), "h 34!, gaptop 10");
        String q = typed(k).toLowerCase();
        int shown = 0;
        for (final JsonNode a : d.path("items")) {
            if (!(text(a, "title") + " " + text(a, "name") + " " + text(a, "plugin")).toLowerCase().contains(q)) continue;
            shown++;
            final JButton more = w.button(tr("more"), false, null);
            more.addActionListener(e -> itemMenu(more, a));
            final List<String> files = HostConfigs.of(get("configs:" + type), a);
            List<JComponent> right = new ArrayList<JComponent>();
            if (!text(a, "update").isEmpty()) right.add(install(type, a, tr("update")));
            if (!files.isEmpty()) right.add(w.button(conf.config(), false, () -> conf.show(type, text(a, "title"), files, files.get(0))));
            right.add(more);
            body.add(itemWith(picture(a), text(a, "title"), chips(a, true), text(a, "about"), hurry(type, a), right.toArray(new JComponent[0])));
        }
        if (shown == 0) body.add(words(tr("nothing"), true), "wmin 0, gaptop 10");
    }

    /** Описи, які гравець попросив перекласти вже, а вони ще в черзі. */
    private final Set<String> hurried = new HashSet<String>();

    /** Опис ще англійською: «Перекласти вже» ставить його першим, решта перекладів іде, як ішла. Готове прийде подією. */
    private JComponent hurry(final String type, JsonNode a) {
        if (!a.path("later").asBoolean()) return null;
        final JsonNode say = w.ui.path("actions");
        final String project = text(a, "project"), source = text(a, "source");
        if (hurried.contains(project)) return words(HostWindow.named("first", text(say, "first")), true);
        final JButton b = new HostSkin.Block(HostWindow.named("now", text(say, "now")), HostSkin.Kind.LINK, false);
        b.addActionListener(e -> {
            b.setEnabled(false);
            w.send("/translate", HostWindow.q().put("type", type).put("source", source).put("project", project).put("short", true), n -> {
                if (n.path("left").asInt() > 0) hurried.add(project);
                w.draw();
            });
        });
        return b;
    }

    private void itemMenu(JComponent at, final JsonNode a) {
        final String file = text(a, "file");
        boolean queued = w.queued("file:" + file) != null;
        JPopupMenu m = DockUi.menu();
        String url = page(a);
        if (url != null) DockUi.item(m, (Icon) null, tr("page"), () -> SwingHelper.openURL(url, w.d));
        DockUi.item(m, (Icon) null, tr(a.path("on").asBoolean() ? "turnOff" : "turnOn"), queued ? null : () -> w.send("/addons/toggle", HostWindow.q().put("file", file), null));
        DockUi.item(m, (Icon) null, tr("remove"), queued ? null : () -> w.send("/addons/remove", HostWindow.q().put("file", file), null));
        DockUi.showInside(m, at, 0, at.getHeight() + 2);
    }

    /** Сторінка проєкту на його сайті; null: файл додано вручну. */
    static String page(JsonNode a) {
        String p = text(a, "project"), s = text(a, "source");
        if (!p.matches("[A-Za-z0-9_.!@$()`+,\"\\-']{2,64}(/[A-Za-z0-9_.\\-]{1,64})?")) return null;
        return s.equals("hangar") ? "https://hangar.papermc.io/" + (p.contains("/") ? p : "projects/" + p) : s.equals("modrinth") ? "https://modrinth.com/project/" + p
                : s.equals("curseforge") && p.matches("cf-[0-9]+") ? "https://www.curseforge.com/projects/" + p.substring(3) : null;
    }

    /** Каталог з готовим запитом чи категорією. */
    void search(String q, String cat) {
        String type = w.st.path("types").path(0).asText();
        if (type.isEmpty()) return;
        Look l = look(type);
        l.q = q;
        l.cat = cat;
        l.pages = 1;
        w.typed.put("q:" + type, q);
        tabs.put("addons:" + type, "find");
        w.go(type + "s");
    }

    /** Готовий набір за назвою ({@code id} null: перший з порад). */
    void starter(final String type, final String id) {
        final String sid = w.sid;
        w.run(() -> new JsonNode[]{HostApi.get(HostWindow.url(sid, "picks:" + type)), HostApi.get(HostWindow.url(sid, "addons:" + type)), HostApi.get(HostWindow.url(sid, "settings"))}, r -> {
            if (!sid.equals(w.sid)) return;
            w.data.put("settings", r[2]);
            Set<String> have = new HashSet<String>();
            for (JsonNode a : r[1].path("items")) have.add(text(a, "project"));
            for (JsonNode p : r[0].path("packs")) if (id == null || text(p, "id").equals(id)) {
                pack(r[0], p, have);
                return;
            }
            search("", "pick");
        });
    }

    static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    static String key(String type, Look l, int page) {
        // «Радимо»: перша порція наша, далі популярне з каталогу (31.12.2026, гаммер: «Чому там немає кнопки "Показати ще"?»)
        if (l.cat.equals("pick") && l.q.isEmpty() && page-- == 0) return "picks:" + type;
        boolean advice = l.cat.equals("pick") && l.q.isEmpty();
        String cat = l.cat.equals("pick") ? "" : l.cat, sort = advice || l.sort.isEmpty() && l.q.isEmpty() ? "popular" : l.sort;
        return "search:type=" + type + "&q=" + enc(l.q) + "&cat=" + enc(cat) + "&sort=" + sort + "&source=&solo=" + (l.solo && !advice ? "1" : "") + "&page=" + page;
    }

    private void find(JPanel body, final String type, JsonNode here) {
        final Look l = look(type);
        final String k = "q:" + type;
        body.add(field(k, tr("findHint"), () -> {
            if (typing != null) typing.stop();
            typing = new Timer(400, e -> {
                if (typed(k).equals(l.q)) return;
                l.q = typed(k);
                l.pages = 1;
                w.draw();
            });
            typing.setRepeats(false);
            typing.start();
        }), "h 36!, gaptop 10");
        final boolean advice = l.cat.equals("pick") && l.q.isEmpty();
        List<JsonNode> cats = new ArrayList<JsonNode>();
        Consumer<String> to = id -> {
            l.cat = id;
            l.pages = 1;
            if (id.equals("pick")) {
                l.q = "";
                w.typed.remove(k);
            }
            w.draw();
        };
        boolean plugins = type.equals("plugin") && has(w.st.path("types"), "plugin");
        for (JsonNode c : w.ui.path("categories")) {
            String id = c.path("id").asText();
            if (id.equals("pick") || id.isEmpty() || c.has("modrinth") || plugins) cats.add(c);
        }
        body.add(row(cats, advice ? "pick" : l.cat.equals("pick") ? "" : l.cat, null, true, to), "gaptop 8");
        if (!advice) {
            JPanel r = flow("");
            final List<String> ids = new ArrayList<String>(), names = new ArrayList<String>();
            for (Iterator<Map.Entry<String, JsonNode>> i = w.ui.path("sorts").fields(); i.hasNext(); ) {
                Map.Entry<String, JsonNode> e = i.next();
                if (e.getKey().isEmpty() && l.q.isEmpty()) continue;
                ids.add(e.getKey());
                names.add(e.getValue().asText());
            }
            final JComboBox<String> sort = combo(names, Math.max(0, ids.indexOf(l.sort)));
            sort.addActionListener(e -> {
                l.sort = ids.get(sort.getSelectedIndex());
                l.pages = 1;
                w.draw();
            });
            r.add(sort, "h 32!");
            if (type.equals("mod")) {
                final JCheckBox solo = new HostSkin.Switch(l.solo);
                solo.getAccessibleContext().setAccessibleName(tr("solo"));
                solo.addActionListener(e -> {
                    l.solo = solo.isSelected();
                    l.pages = 1;
                    w.draw();
                });
                r.add(solo);
                r.add(words(tr("solo"), false));
            }
            body.add(r, "growx 0, gaptop 8");
        }
        List<JsonNode> got = new ArrayList<JsonNode>();
        String wrong = null, first = key(type, l, 0);
        boolean wait = false;
        for (int i = 0; i < l.pages; i++) {
            String key = key(type, l, i);
            JsonNode n = get(key);
            if (n != null) got.add(n);
            else if (w.bad(key) != null) wrong = w.bad(key);
            else wait = true;
        }
        if (wait && got.isEmpty() && l.was != null) got = l.was; // старі результати на місці, доки не прийдуть нові
        else if (!got.isEmpty()) l.was = got;
        if (wrong != null) {
            body.add(words(wrong, false), "wmin 0, gaptop 12");
            body.add(w.button(tr("again"), true, () -> w.read(first)), "growx 0, gaptop 8");
            return;
        }
        if (got.isEmpty()) {
            body.add(new DockUi.Dots(tr("loading")), "h 160!");
            return;
        }
        if (wait && l.pages == 1) body.add(words(tr("searching"), true), "wmin 0, gaptop 8");
        Set<String> have = new HashSet<String>(), seen = new HashSet<String>();
        for (JsonNode a : here.path("items")) have.add(text(a, "project"));
        if (advice) packs(body, type, got.get(0), have);
        for (JsonNode n : got) for (final JsonNode a : n.path("items")) {
            if (!seen.add(text(a, "project"))) continue;
            JButton about = w.button(tr("page"), false, () -> {
                if (page(a) != null) SwingHelper.openURL(page(a), w.d);
            });
            JButton in = install(type, a, tr("install"));
            if (have.contains(text(a, "project"))) {
                in = w.button(tr("installed"), false, null);
                in.setEnabled(false);
            }
            body.add(itemWith(picture(a), text(a, "title"), chips(a, false), text(a, "about"), hurry(type, a), about, in));
        }
        if (seen.isEmpty()) body.add(words(tr("nothingFor", version()), false), "wmin 0, gaptop 12");
        else if (wait && l.pages > 1) body.add(words(tr("searching"), true), "wmin 0, gaptop 10"); // наступна порція прийде під цим рядком
        else if (!wait && (advice && l.pages == 1 || got.get(got.size() - 1).path("more").asBoolean())) body.add(w.button(tr("showMore"), false, () -> {
            l.pages++;
            w.draw();
        }), "growx 0, gaptop 10");
    }

    private void packs(JPanel body, final String type, final JsonNode d, final Set<String> have) {
        if (d.path("packs").size() == 0) return;
        get("settings"); // чи вхід лише з ліцензією: від цього залежить, що радити в наборі
        HostSkin.Flow all = new HostSkin.Flow(230, 10, 10);
        for (final JsonNode p : d.path("packs")) {
            boolean left = false;
            for (JsonNode i : p.path("items")) left |= !have.contains(i.asText());
            JButton b = queueButton("pack:" + text(p, "id"), tr(left ? "packPick" : "installed"), true, () -> pack(d, p, have));
            if (!left) b.setEnabled(false);
            HostSkin.Stack s = new HostSkin.Stack(HostSkin.GREEN_BG, 14, 8);
            s.add(HostSkin.bold(text(p, "name"), 13.5f));
            s.add(words(text(p, "about"), true));
            s.add(b);
            all.add(s);
        }
        body.add(all, "gaptop 12");
        section(body, text(w.ui.path("addons").path(type), "advice"));
    }

    /** Набір з галочками: можна залишити лише потрібне. */
    private void pack(JsonNode d, final JsonNode p, Set<String> have) {
        boolean open = false;
        JsonNode set = w.data.get("settings");
        if (set != null) for (JsonNode i : set.path("items")) open |= i.path("key").asText().equals("online-mode") && i.path("value").asText().equals("false");
        JPanel list = new JPanel(Mig.of("insets 0, wrap 1, gap 0 2, fillx", "[0:0:,grow,fill]", ""));
        list.setOpaque(false);
        Map<String, JCheckBox> boxes = new LinkedHashMap<String, JCheckBox>();
        for (JsonNode id : p.path("items")) for (JsonNode a : d.path("items")) {
            if (!text(a, "project").equals(id.asText()) || have.contains(id.asText())) continue;
            JCheckBox c = HostWindow.plain(new JCheckBox(LookUi.plainText(text(a, "title")), open || !has(p.path("off"), id.asText())));
            c.setOpaque(false);
            boxes.put(id.asText(), c);
            list.add(c);
            String why = text(a, "about") + (a.path("client").asBoolean() ? ". " + tr("client") : "");
            list.add(DockUi.fixed(words(why, true), 400), "gapleft 24, wmin 0");
        }
        if (w.ask(text(p, "name"), list, false, tr("install")) != 0) return;
        ObjectNode q = HostWindow.q().put("pack", text(p, "id")).put("when", "later");
        ArrayNode items = q.putArray("items");
        for (Map.Entry<String, JCheckBox> e : boxes.entrySet()) if (e.getValue().isSelected()) items.add(e.getKey());
        if (items.size() > 0) w.send("/addons/pack", q, null);
    }

    // ------------------------------------------------------------------ Помічник

    /** Що не так і чому, словами сервісу. */
    String[] finding(JsonNode i) {
        JsonNode t = w.ui.path("helper").path("find").path(i.path("kind").asText());
        if (t.isMissingNode()) w.words(); // сервіс оновився, доки вікно відкрите
        String title = filled(t.path(0).asText(tr("loading")), i.path("args"));
        return new String[]{title, filled(t.path(1).asText(""), i.path("args"))};
    }

    /** Те, що вже сталось. Решту Помічник знайшов ще до запуску. */
    private static final java.util.Set<String> FELL = new java.util.HashSet<String>(java.util.Arrays.asList(
            "crash", "lost", "guilty", "guiltyClient", "world", "engine", "fell", "toml", "packs", "asleep", "tick", "tickBlock", "modded", "freshTo"));

    /** Перевірити все наново, а якщо з сервером усе гаразд, одразу запустити. */
    private void check(JPanel body, JsonNode t, boolean good, boolean stop) {
        // Сервіс ще не вміє перевіряти за кнопкою.
        if (text(t, "check").isEmpty()) return;
        JPanel r = flow("");
        final JButton b = w.button(text(t, "check"), good, null);
        final String id = w.sid;
        b.addActionListener(e -> {
            b.setEnabled(false);
            CommunityDock.background(() -> HostApi.get("/api/servers/" + id + "/helper?wait=1"), n -> {
                if (!w.d.isDisplayable() || !id.equals(w.sid)) return;
                if (!n.path("busy").asBoolean()) w.say(text(t, "checked"), false);
                w.read("helper");
                b.setEnabled(true);
            }, x -> {
                b.setEnabled(true);
                if (w.d.isDisplayable()) w.say(HostWindow.failText(x), true);
            });
        });
        r.add(b, "h 32!");
        if (!stop && w.st != null && text(w.st, "state").equals("offline")) r.add(w.button(text(t, "start"), false, () -> w.boot("start", null)), "h 32!");
        body.add(r, "growx 0, gaptop 10");
    }

    private void helper(JPanel body) {
        if (!ready(body, "helper")) return;
        final JsonNode d = get("helper"), t = w.ui.path("helper");
        if (d.path("busy").asBoolean()) body.add(words(text(t, "busy"), true), "wmin 0, gaptop 10");
        if (!text(d, "failed").isEmpty() && !text(d, "failed").equals("false")) {
            body.add(words(text(t, "failed"), false), "wmin 0, gaptop 12");
            body.add(w.button(tr("again"), true, () -> w.read("helper")), "growx 0, gaptop 8");
            return;
        }
        int auto = 0;
        boolean help = false, stop = false;
        Map<String, List<JsonNode>> by = new LinkedHashMap<String, List<JsonNode>>();
        for (String l : new String[]{"fell", "stop", "warn", "tip"}) by.put(l, new ArrayList<JsonNode>());
        for (JsonNode i : d.path("items")) {
            String kind = i.path("kind").asText(), level = i.path("level").asText();
            boolean fell = FELL.contains(kind);
            List<JsonNode> l = by.get(fell ? "fell" : level);
            if (l != null) l.add(i);
            stop |= level.equals("stop");
            if (i.path("auto").asBoolean() && !level.equals("tip")) auto++;
            help |= !text(i, "help").isEmpty() && !text(i, "help").equals("false");
        }
        if (d.path("items").size() == 0 && !d.path("busy").asBoolean()) {
            body.add(item(HostSkin.picture("check", 40), text(t, "good"), d.path("files").asInt() > 0 ? text(t, "goodText").replace("{0}", text(d, "files")) : text(t, "goodEmpty"), null), "gaptop 6");
        }
        if (!d.path("busy").asBoolean()) check(body, t, d.path("items").size() == 0, stop);
        if (d.path("clients").asBoolean()) {
            final boolean off = w.st != null && text(w.st, "state").equals("offline");
            body.add(queueButton("helper:clients", text(t, off ? "clientsStart" : "clients"), true,
                    () -> w.send("/helper", HostWindow.q().put("action", "clients").put("then", off ? "start" : ""), null)), "growx 0, gaptop 10");
        }
        if (auto > 1) {
            body.add(queueButton("helper:all", text(t, "all"), true, () -> w.send("/helper", HostWindow.q().put("action", "all"), null)), "growx 0, gaptop 10");
            body.add(words(text(t, "allText"), true), "wmin 0, gaptop 4");
        }
        for (Map.Entry<String, List<JsonNode>> e : by.entrySet()) {
            if (e.getValue().isEmpty()) continue;
            heading(body, text(t.path("levels"), e.getKey()));
            for (JsonNode i : e.getValue()) finding(body, i);
        }
        if (d.path("unread").asInt() > 0) body.add(words(text(t, "unread").replace("{0}", text(d, "unread")), true), "wmin 0, gaptop 10");
        if (d.path("hidden").asInt() > 0) {
            body.add(w.button(text(t, "show").replace("{0}", text(d, "hidden")), false, () -> w.send("/helper", HostWindow.q().put("action", "show"), n -> w.read("helper"))), "growx 0, gaptop 10");
        }
        if (!help) {
            JsonNode s = t.path("send");
            boolean sent = d.path("sent").asBoolean();
            heading(body, text(s, "title"));
            body.add(words(sent ? text(s, "sent") : text(s, "text") + " " + text(s, "what"), false), "wmin 0");
            body.add(sent ? w.button(tr("chatOpen"), false, () -> w.go(HostWindow.CHAT)) : report(""), "growx 0, gaptop 8");
        }
    }

    /** Стан сервера одразу в розмову з підтримкою. */
    private JButton report(final String find) {
        final JButton b = w.button(text(w.ui.path("helper").path("send"), "button"), false, null);
        final String id = w.sid;
        b.addActionListener(e -> {
            b.setEnabled(false);
            CommunityDock.background(() -> HostApi.post("/api/servers/" + id + "/report", HostWindow.q().put("find", find)), n -> {
                if (!w.d.isDisplayable()) return;
                b.setEnabled(true);
                JsonNode s = w.ui.path("helper").path("send");
                boolean ok = n.path("sent").asBoolean();
                w.say(ok ? text(s, "done") : text(s, "lost").replace("{0}", text(n, "id")), !ok);
                if (!ok || !id.equals(w.sid)) return;
                w.read("helper");
                w.go(HostWindow.CHAT);
            }, x -> {
                b.setEnabled(true);
                if (w.d.isDisplayable()) w.say(HostWindow.failText(x), true);
            });
        });
        return b;
    }

    private void finding(JPanel body, final JsonNode i) {
        JsonNode t = w.ui.path("helper");
        String[] f = finding(i);
        final String id = text(i, "id"), ref = "helper:" + id;
        boolean help = !text(i, "help").isEmpty() && !text(i, "help").equals("false"), sent = i.path("sent").asBoolean();
        String level = text(i, "level");
        JComponent icon = text(i, "icon").isEmpty() ? HostSkin.picture(level.equals("stop") ? "alert" : level.equals("tip") ? "talk" : "wrench", 32) : picture(i);
        body.add(item(icon, f[0], sent && i.path("kind").asText().equals("lost") ? "" : f[1], i.path("none").asBoolean() ? text(t, "none") : null), "gaptop 4");
        JPanel r = flow("");
        int n = 0;
        for (final JsonNode fix : i.path("fixes")) {
            if (n > 0 && w.queued(ref) != null) break;
            final String name = filled(t.path("fix").path(fix.asText()).asText(fix.asText()), i.path("args")), sure = filled(t.path("fixAsk").path(fix.asText()).asText(""), i.path("args"));
            r.add(queueButton(ref, name, n++ == 0 && i.path("auto").asBoolean() && !help, () -> {
                // Те, що помітять усі гравці, випадковим натисканням не робимо.
                if (sure.isEmpty() || w.ask(sure, null, false, name) == 0) w.send("/helper", HostWindow.q().put("action", "fix").put("id", id).put("fix", fix.asText()), null);
            }), "h 32!");
        }
        final String open = text(i, "open");
        if (!open.isEmpty()) r.add(w.button(t.path("open").path(open).asText(tr("openIt")), false, () -> w.go(open)), "h 32!");
        final String path = text(i, "path");
        if (!path.isEmpty()) r.add(w.button(t.path("open").path("config").asText(tr("openIt")), false, () -> config(path)), "h 32!");
        if (help) r.add(sent ? w.button(tr("chatOpen"), false, () -> w.go(HostWindow.CHAT)) : report(id), "h 32!");
        if (i.path("hide").asBoolean()) r.add(w.button(text(t, "hide"), false, () -> w.send("/helper", HostWindow.q().put("action", "hide").put("id", id), x -> w.read("helper"))), "h 32!");
        if (r.getComponentCount() > 0) body.add(r, "growx 0, gaptop 6, gapbottom 6");
    }

    // ------------------------------------------------------------------ налаштування

    private void settings(JPanel body) {
        if (!ready(body, "settings")) return;
        JsonNode d = get("settings");
        if (!d.path("ready").asBoolean()) {
            body.add(words(tr("setLater"), false), "wmin 0, gaptop 12");
            startButton(body);
            return;
        }
        Map<String, JsonNode> items = new HashMap<String, JsonNode>();
        for (JsonNode i : d.path("items")) items.put(i.path("key").asText(), i);
        body.add(field("setting", tr("setFind"), w::draw), "h 34!");
        String q = typed("setting").toLowerCase();
        if (!q.isEmpty()) {
            boolean none = true;
            for (JsonNode t : w.ui.path("settingTabs")) {
                boolean first = true;
                for (JsonNode s : w.ui.path("settings")) {
                    JsonNode i = items.get(s.path("key").asText());
                    if (i == null || !text(s, "group").equals(text(t, "name"))) continue;
                    if (!(text(s, "name") + " " + text(s, "hint") + " " + text(s, "group") + " " + text(i, "name")).toLowerCase().contains(q)) continue;
                    if (first) heading(body, text(t, "name"));
                    first = none = false;
                    setting(body, s, i);
                }
            }
            if (none) body.add(words(tr("setNone"), false), "wmin 0, gaptop 12");
            return;
        }
        String tab = tabs.containsKey("settings") ? tabs.get("settings") : "quick";
        JsonNode t = w.ui.path("settingTabs").path(0);
        for (JsonNode x : w.ui.path("settingTabs")) if (x.path("id").asText().equals(tab)) t = x;
        body.add(tabs("settings", w.ui.path("settingTabs"), text(t, "id"), null), "gaptop 8");
        body.add(words(text(t, "about"), true), "wmin 0, gaptop 8");
        boolean quick = t.path("quick").asBoolean();
        if (quick) presets(body, items);
        List<JsonNode> later = new ArrayList<JsonNode>();
        for (JsonNode s : w.ui.path("settings")) {
            JsonNode i = items.get(s.path("key").asText());
            if (i == null || !(quick ? s.path("top").asBoolean() : text(s, "group").equals(text(t, "name")))) continue;
            if (!quick && s.path("more").asBoolean()) later.add(s);
            else setting(body, s, i);
        }
        if (rare) for (JsonNode s : later) setting(body, s, items.get(s.path("key").asText()));
        if (!later.isEmpty()) body.add(w.button(rare ? tr("rareHide") : tr("rareShow", later.size()), false, () -> {
            rare = !rare;
            w.draw();
        }), "growx 0, gaptop 10");
        if (d.path("unread").asBoolean() && !w.st.path("state").asText().equals("running")) body.add(words(tr("setRest"), true), "wmin 0, gaptop 10");
    }

    /** Готовий варіант лише заповнює форму: видно, що зміниться, а зберегти чи скасувати вирішує гравець. */
    private void presets(JPanel body, final Map<String, JsonNode> items) {
        heading(body, tr("presets"));
        HostSkin.Flow f = new HostSkin.Flow(300, 10, 10);
        for (final JsonNode p : w.ui.path("presets")) {
            HostSkin.Tile b = new HostSkin.Tile(new HostSkin.Pixel(text(p, "icon"), 36), text(p, "name"), text(p, "hint"), HostSkin.Kind.FACE, false);
            b.addActionListener(e -> {
                fill(p, items);
                w.draw();
            });
            f.add(b);
        }
        body.add(f, "gaptop 8");
        if (!w.draft.isEmpty()) {
            StringBuilder b = new StringBuilder(tr("willChange"));
            for (JsonNode s : w.ui.path("settings")) {
                String v = w.draft.get(s.path("key").asText());
                if (v != null) b.append("\n• ").append(text(s, "name")).append(" - ").append(said(s, v));
            }
            body.add(lines(b.toString()), "wmin 0, gaptop 10");
        }
        heading(body, tr("mainOnes"));
    }

    private void fill(JsonNode p, Map<String, JsonNode> items) {
        boolean any = false;
        for (Iterator<Map.Entry<String, JsonNode>> i = p.path("set").fields(); i.hasNext(); ) {
            Map.Entry<String, JsonNode> e = i.next();
            JsonNode is = items.get(e.getKey());
            if (is == null) continue;
            if (text(is, "value").equals(e.getValue().asText())) w.draft.remove(e.getKey());
            else {
                w.draft.put(e.getKey(), e.getValue().asText());
                any = true;
            }
        }
        if (!any) w.say(tr("presetSame"), false);
    }

    /** Готовий варіант з «Напиши, що хочеш»: відкриває налаштування з заповненою формою. */
    void preset(final JsonNode p) {
        final String id = w.sid;
        w.run(() -> HostApi.get(HostWindow.url(id, "settings")), d -> {
            if (!id.equals(w.sid)) return;
            w.data.put("settings", d);
            Map<String, JsonNode> items = new HashMap<String, JsonNode>();
            for (JsonNode i : d.path("items")) items.put(text(i, "key"), i);
            tabs.put("settings", "quick");
            w.typed.remove("setting");
            w.go("settings");
            fill(p, items);
            w.draw();
        });
    }

    static String said(JsonNode s, String v) {
        if (s.path("type").asText().equals("bool")) return tr(v.equals("true") ? "yes" : "no");
        return v.isEmpty() ? tr("emptyValue") : s.path("values").path(v).asText(v);
    }

    private void put(JsonNode s, JsonNode i, String v) {
        boolean had = w.draft.isEmpty();
        String key = s.path("key").asText();
        if (v.equals(text(i, "value"))) w.draft.remove(key);
        else w.draft.put(key, v);
        if (had != w.draft.isEmpty() || saveCount == null) w.foot(foot("settings"));
        else saveCount.setText(tr("unsavedCount", w.draft.size()));
    }

    /** Застереження сервісу до цього налаштування; false: гравець передумав. */
    private boolean sure(JsonNode s, JsonNode i, String v) {
        return text(s, "confirm").isEmpty() || v.equals(text(i, "value")) || w.ask(text(s, "confirm"), null, false, tr("understood")) == 0;
    }

    private void setting(JPanel body, final JsonNode s, final JsonNode i) {
        final String key = s.path("key").asText(), type = s.path("type").asText();
        String now = w.draft.containsKey(key) ? w.draft.get(key) : text(i, "value");
        JComponent c;
        if (type.equals("bool")) {
            final JCheckBox b = new HostSkin.Switch(now.equals("true"));
            b.addActionListener(e -> {
                String v = String.valueOf(b.isSelected());
                if (sure(s, i, v)) put(s, i, v);
                else {
                    b.setSelected(!b.isSelected());
                    put(s, i, text(i, "value"));
                }
            });
            c = b;
        } else if (type.equals("choice")) {
            final List<String> ids = new ArrayList<String>(), names = new ArrayList<String>();
            for (Iterator<Map.Entry<String, JsonNode>> it = s.path("values").fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                ids.add(e.getKey());
                names.add(e.getValue().asText());
            }
            if (!ids.contains(now)) { // значення, вписане у файл руками, теж має бути видно
                ids.add(now);
                names.add(tr("own", now));
            }
            final JComboBox<String> b = combo(names, ids.indexOf(now));
            final boolean[] quiet = {false};
            b.addActionListener(e -> {
                if (quiet[0]) return;
                String v = ids.get(b.getSelectedIndex());
                if (sure(s, i, v)) {
                    put(s, i, v);
                    return;
                }
                quiet[0] = true;
                b.setSelectedIndex(Math.max(0, ids.indexOf(text(i, "value"))));
                quiet[0] = false;
                put(s, i, text(i, "value"));
            });
            c = b;
        } else {
            final JTextField f = HostSkin.field(new JTextField(now, type.equals("int") ? 5 : 18));
            f.putClientProperty(FIELD, "set:" + key);
            f.putClientProperty("JTextField.placeholderText", text(s, "empty"));
            watch(f, v -> put(s, i, v));
            c = f;
        }
        c.getAccessibleContext().setAccessibleName(text(s, "name"));
        body.add(item(null, text(s, "name"), text(s, "hint"), i.path("waits").asBoolean() ? tr("afterRestart") : null, c));
    }

    private JLabel saveCount;

    private JComponent saveBar() {
        JPanel p = flow("[0:0:,grow,fill][][]");
        p.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        saveCount = new JLabel(tr("unsavedCount", w.draft.size()));
        saveCount.setForeground(HostSkin.SUN);
        p.add(saveCount, "wmin 0");
        p.add(w.button(tr("cancel"), false, () -> {
            w.draft.clear();
            w.draw();
        }), "h 34!");
        final JButton save = w.button(tr("save"), true, null);
        save.addActionListener(e -> save(save));
        p.add(save, "h 34!");
        return p;
    }

    private void save(final JButton b) {
        final JsonNode d = w.data.get("settings");
        if (d == null) return;
        final String id = w.sid;
        final Map<String, String> mine = new LinkedHashMap<String, String>(w.draft);
        ObjectNode q = HostWindow.q();
        q.set("rev", d.path("rev"));
        ObjectNode v = q.putObject("values");
        for (Map.Entry<String, String> e : mine.entrySet()) v.put(e.getKey(), e.getValue());
        b.setEnabled(false);
        CommunityDock.background(() -> HostApi.post("/api/servers/" + id + "/settings", q), n -> {
            if (!w.d.isDisplayable() || !id.equals(w.sid)) return;
            for (Map.Entry<String, String> e : mine.entrySet()) w.draft.remove(e.getKey(), e.getValue()); // змінене, поки зберігалось, лишається
            w.data.put("settings", n);
            boolean later = false;
            for (JsonNode i : n.path("items")) later |= i.path("waits").asBoolean() && mine.containsKey(i.path("key").asText());
            w.say(tr(later ? "savedLater" : "saved"), false);
            if (w.page.equals("settings")) w.draw();
        }, e -> {
            if (!w.d.isDisplayable() || !id.equals(w.sid)) return;
            b.setEnabled(true);
            w.say(HostWindow.failText(e), true);
            if (e instanceof ServerMaker.Refused && ((ServerMaker.Refused) e).code == 409) w.read("settings"); // хтось змінив їх раніше
        });
    }

    // ------------------------------------------------------------------ бекапи

    private void copies(JPanel body) {
        if (!ready(body, "copies")) return;
        JsonNode d = get("copies");
        boolean busy = !w.jobs.isEmpty();
        int mine = 0, most = d.path("manual").asInt();
        for (JsonNode c : d.path("items")) if (c.path("kind").asText().equals("manual")) mine++;
        if (!text(d, "failed").isEmpty()) body.add(note(HostSkin.RED_BG, "alert", tr("copyFailed", text(d, "failed")), null), "gaptop 6");
        JButton make = new HostSkin.Block(tr("copyMake"), HostSkin.Kind.MAIN, true);
        make.addActionListener(e -> w.send("/copies/make", null, null));
        make.setEnabled(!busy && mine < most);
        JPanel row = flow("[]16[0:0:,grow,fill]");
        JPanel about2 = flow("[0:0:,grow,fill]");
        about2.add(HostSkin.label(tr("copyCount", mine, most), 13.5f, true, HostSkin.INK), "wmin 0, wrap");
        about2.add(words(tr("copyAuto", d.path("auto").asInt()), true), "wmin 0, gaptop -6");
        row.add(make);
        row.add(about2, "wmin 0");
        body.add(row, "gaptop 6");
        body.add(HostSkin.line(1), "gaptop 14, h 1!");
        if (d.path("items").size() == 0) body.add(words(tr("copyNone"), true), "wmin 0, gaptop 10");
        for (final JsonNode c : d.path("items")) {
            String core = text(c, "core"), about = w.ui.path("copies").path(text(c, "kind")).asText() + ", " + size(c.path("size").asLong());
            if (moved(c)) about += ", " + w.ui.path("cores").path(core).asText(core) + " " + text(c, "mc");
            JButton back = w.button(tr("copyBack"), false, () -> restore(c));
            JButton del = w.button(tr("remove"), false, () -> {
                if (w.ask(tr("copyDelAsk", when(c.path("ts").asLong())), null, true, tr("remove")) == 0) w.send("/copies/remove", HostWindow.q().put("copy", text(c, "id")), null);
            });
            back.setEnabled(!busy);
            del.setEnabled(!busy);
            String kind = text(c, "kind");
            body.add(item(HostSkin.picture(kind.equals("auto") ? "moon" : kind.equals("manual") ? "star" : "again", 32), when(c.path("ts").asLong()), about, null, back, del));
        }
        // 30.12.2026: архів у кілька гігабайтів завантажує браузер, тому кнопка веде на ту саму сторінку сайту
        String whole = text(w.ui.path("actions"), "downloadAll");
        if (d.path("items").size() > 0 && !whole.isEmpty()) body.add(w.button(whole, false, () -> w.site(null, "copies")), "growx 0, gaptop 14");
    }

    private boolean moved(JsonNode c) {
        return !text(c, "core").equals(text(w.st, "core")) || !text(c, "mc").equals(text(w.st, "mc"));
    }

    static boolean older(String a, String b) {
        String[] x = a.split("[.]"), y = b.split("[.]");
        for (int i = 0; i < 3; i++) {
            int p = number(x, i), q = number(y, i);
            if (p != q) return p < q;
        }
        return false;
    }

    private static int number(String[] s, int i) {
        return i < s.length && s[i].matches("[0-9]{1,6}") ? Integer.parseInt(s[i]) : 0;
    }

    private void restore(JsonNode c) {
        String core = text(c, "core");
        String all = moved(c) ? tr("copyAllMoved", w.ui.path("cores").path(core).asText(core) + " " + text(c, "mc")) : tr("copyAll");
        // світ з новішої версії старша не відкриє, тому окремо його тоді не повернути
        String[] ways = older(text(w.st, "mc"), text(c, "mc")) ? new String[]{all} : new String[]{all, tr("copyWorld")};
        int v = w.ask(tr("copyAsk", when(c.path("ts").asLong())), null, true, ways);
        if (v >= 0) w.send("/copies/restore", HostWindow.q().put("copy", text(c, "id")).put("all", v == 0), null);
    }

    // ------------------------------------------------------------------ історія і консоль

    private void history(JPanel body) {
        if (!ready(body, "history")) return;
        JsonNode d = get("history");
        if (d.size() == 0) body.add(words(tr("histNone"), true), "wmin 0, gaptop 10");
        for (final JsonNode h : d) {
            String src = text(h, "src"), who = text(h, "who"), change = text(h, "change");
            JComponent[] right = {};
            if (!change.isEmpty()) {
                boolean undone = h.path("undone").asBoolean();
                JButton b = w.button(tr(undone ? "undone" : "undo"), false, () -> {
                    ObjectNode q = HostWindow.q();
                    q.set("change", h.path("change"));
                    w.send("/undo", q, null);
                });
                b.setEnabled(!undone && w.jobs.isEmpty());
                right = new JComponent[]{b};
            }
            body.add(item(src.equals("auto") ? HostSkin.picture("gear", 36) : face(who), text(h, "text"), when(h.path("ts").asLong()) + ", " + who + (src.equals("auto") ? "" : ", " + w.ui.path("sources").path(src).asText(src)), null, right));
        }
    }

    private JComponent console(JPanel body) {
        if (!ready(body, "console")) return null;
        JsonNode d = get("console");
        if (termPane != null && termOf == d) {
            termPane.remove(((BorderLayout) termPane.getLayout()).getLayoutComponent(BorderLayout.NORTH));
            termPane.add(power(), BorderLayout.NORTH);
            return termPane;
        }
        termOf = d;
        term = new JTextArea();
        term.setEditable(false);
        term.setLineWrap(true);
        term.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        term.setForeground(HostSkin.INK);
        term.setBackground(HostSkin.TERM);
        term.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        term.getAccessibleContext().setAccessibleName(tr("console"));
        StringBuilder b = new StringBuilder();
        for (JsonNode x : d) b.append(x.asText()).append('\n');
        term.setText(b.toString());
        JScrollPane sp = new JScrollPane(term);
        final JScrollBar bar = sp.getVerticalScrollBar();
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum())));
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(power(), BorderLayout.NORTH);
        p.add(sp);
        return termPane = p;
    }

    /** Консоль займає весь центр замість сторінки, тому заголовок і кнопки сторінки стоять над нею. Щоразу нові: від стану сервера. */
    private JComponent power() {
        List<JComponent> own = new ArrayList<JComponent>();
        for (JsonNode b : home.described("page:console")) own.add(home.button(b, false, true));
        JPanel t = top(HostWindow.named("page.console", text(page("console"), "name")), 21f, own.toArray(new JComponent[0]));
        t.setBorder(BorderFactory.createEmptyBorder(8, 0, 10, 0));
        return t;
    }

    /** Новий рядок консолі: дописується, прокрутка йде за ним, лише якщо видно кінець. */
    void line(String s) {
        if (term == null || !term.isShowing()) {
            termPane = null; // складеться наново, коли консоль відкриють
            return;
        }
        JScrollBar bar = ((JScrollPane) SwingUtilities.getAncestorOfClass(JScrollPane.class, term)).getVerticalScrollBar();
        boolean end = bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 60;
        term.append(s + "\n");
        if (term.getLineCount() > LINES + 1) try {
            term.replaceRange("", 0, term.getLineEndOffset(term.getLineCount() - LINES - 2));
        } catch (javax.swing.text.BadLocationException ignored) {
            // рядків уже менше
        }
        if (end) SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum()));
    }

    private JComponent command() {
        if (w.data.get("console") == null) return null;
        JPanel p = flow("[0:0:,grow,fill][]");
        p.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        final JTextField f = field("cmd", tr("cmdHint"), null);
        final Runnable go = () -> {
            final String text = typed("cmd");
            if (text.isEmpty()) return;
            w.send("/console", HostWindow.q().put("text", text), n -> {
                if (f.getText().trim().equals(text)) f.setText("");
            });
        };
        f.addActionListener(e -> go.run());
        JButton b = w.button(tr("send"), true, go);
        b.setEnabled(!w.st.path("state").asText().equals("offline"));
        p.add(f, "h 34!");
        p.add(b, "h 34!");
        return p;
    }
}
