/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.manage.HostApi;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

import static com.gummer.launcher.manage.ServerMaker.Refused;

/**
 * 31.12.2026 (гаммер: «Чому конфіги плагінів правити в лаунчері не можна?»): вкладка «Конфіги» розділів «Плагіни» і «Моди»
 * у вікні «Мій сервер». Поля, назви і підказки складає сервіс, як і для сайту, тут три вигляди того самого файлу: прості
 * поля, всі поля і текст.
 */
final class HostConfigs {

    /** Скільки рядків малюємо одразу: у великих конфігів полів сотні. */
    private static final int PORTION = 60;

    private final HostWindow w;
    private final HostPages p;

    /** Відкритий конфіг: чий він, його файли і обраний файл. path null: показано список. */
    private String type, title, path;
    private List<String> files;
    /** «easy», «all» або «text»; null: як вирішить сам файл. */
    private String mode;
    /** Змінені поля. */
    private final Map<String, String> values = new LinkedHashMap<String, String>();
    /** Змінений текст або null, і версія файлу, з якої його почали міняти. */
    private String text;
    private JsonNode rev;
    private final Set<String> wide = new HashSet<String>();
    private int most = PORTION;
    private boolean saving;

    private JComponent page;
    private JTextArea area;
    private String areaOf;
    private JLabel count;

    HostConfigs(HostWindow w, HostPages p) {
        this.w = w;
        this.p = p;
    }

    private static String tr(String key, Object... args) {
        return HostWindow.tr(key, args);
    }

    private static String text(JsonNode n, String key) {
        return n.path(key).asText("");
    }

    // ------------------------------------------------------------------ для вікна

    boolean changed() {
        return path != null && (text != null || !values.isEmpty());
    }

    /** Незбережене не зникає мовчки. true: можна йти. */
    boolean leave() {
        return !changed() || w.ask(tr("unsaved"), null, false, tr("unsavedGo")) == 0;
    }

    void close() {
        path = null;
        page = null;
        area = null;
        areaOf = null;
        pick(null, null);
        most = PORTION;
    }

    boolean open() {
        return path != null;
    }

    private void pick(String file, String how) {
        path = file;
        mode = how;
        values.clear();
        text = null;
        rev = null;
        wide.clear();
        most = PORTION;
        w.typed.remove("confField");
    }

    // ------------------------------------------------------------------ чиї це файли

    /** Файли доповнення {@code a}: шляхи, порожньо: своїх конфігів немає або список ще в дорозі. */
    static List<String> of(JsonNode configs, JsonNode a) {
        List<String> out = new ArrayList<String>();
        if (configs == null) return out;
        JsonNode l = configs.path("items").path(text(a, "file"));
        if (l.isMissingNode()) l = configs.path("items").path(text(a, "file") + ".disabled");
        for (JsonNode f : l) out.add(text(f, "path"));
        return out;
    }

    /** Один власник конфігів: плагін, мод або тека, про яку нічого не відомо. */
    static final class Owner {
        final String title;
        final JsonNode addon;
        final List<String> files;

        Owner(String title, JsonNode addon, List<String> files) {
            this.title = title;
            this.addon = addon;
            this.files = files;
        }

        boolean fits(String q) {
            if (title.toLowerCase().contains(q)) return true;
            for (String f : files) if (f.toLowerCase().contains(q)) return true;
            return false;
        }
    }

    /** Спершу встановлене, далі файли без власника, зібрані за текою. */
    static List<Owner> owners(JsonNode configs, JsonNode addons) {
        List<Owner> out = new ArrayList<Owner>();
        for (JsonNode a : addons.path("items")) {
            List<String> l = of(configs, a);
            if (!l.isEmpty()) out.add(new Owner(text(a, "title"), a, l));
        }
        Map<String, List<String>> rest = new LinkedHashMap<String, List<String>>();
        for (JsonNode f : configs.path("other")) {
            String[] s = text(f, "path").split("/");
            if (s.length < 2) continue;
            String name = s.length == 2 ? s[1].replaceFirst("[.][^.]+$", "") : s[1];
            List<String> l = rest.get(name);
            if (l == null) rest.put(name, l = new ArrayList<String>());
            l.add(text(f, "path"));
        }
        for (Map.Entry<String, List<String>> e : rest.entrySet()) out.add(new Owner(e.getKey(), HostWindow.q().put("title", e.getKey()), e.getValue()));
        return out;
    }

    private static String shorter(String file) {
        return file.substring(file.indexOf('/') + 1);
    }

    /** Як звати плагін цього файлу для перезавантаження без зупинки сервера; порожньо: потрібен перезапуск сервера. */
    static String soft(JsonNode ui, String file) {
        String[] s = file.split("/");
        return s.length > 1 && s[0].equals("plugins") ? ui.path("reloads").path(s[1]).asText("") : "";
    }

    // ------------------------------------------------------------------ список

    void list(JPanel body, final String type) {
        if (!p.ready(body, "configs:" + type)) return;
        List<Owner> all = owners(p.get("configs:" + type), p.get("addons:" + type));
        if (all.isEmpty()) {
            body.add(HostPages.words(tr("confNone"), false), "wmin 0, gaptop 12");
            return;
        }
        body.add(HostPages.words(text(w.ui.path("addons").path(type), "conf"), true), "wmin 0, gaptop 10");
        final String k = "conf:" + type;
        if (all.size() > 6) body.add(p.field(k, tr("confSieve"), () -> {
            most = PORTION;
            w.draw();
        }), "h 34!, gaptop 6");
        final String q = p.typed(k).toLowerCase();
        int shown = 0;
        for (final Owner o : all) {
            if (!o.fits(q)) continue;
            if (++shown > most) break;
            JButton b = w.button(config(), false, () -> {
                String at = o.files.get(0);
                // шукали назву файлу, а не плагіна: відкриваємо саме той файл
                if (!q.isEmpty() && !o.title.toLowerCase().contains(q)) for (String f : o.files) if (f.toLowerCase().contains(q)) {
                    at = f;
                    break;
                }
                show(type, o.title, o.files, at);
            });
            body.add(HostPages.item(HostPages.picture(o.addon), o.title, o.files.size() == 1 ? shorter(o.files.get(0)) : tr("confFiles", o.files.size()), null, b));
        }
        if (shown == 0) body.add(HostPages.words(tr("nothing"), true), "wmin 0, gaptop 10");
        else if (shown > most) more(body);
    }

    private void more(JPanel body) {
        body.add(w.button(tr("showMore"), false, () -> {
            most += PORTION;
            w.draw();
        }), "growx 0, gaptop 10");
    }

    /** «Налаштувати» словами сервісу. */
    String config() {
        return HostWindow.named("confOpen", text(w.ui.path("actions"), "config"));
    }

    /** Відкрити конфіг {@code file} на вкладці «Конфіги». Сторінка плагінів чи модів уже показана. */
    void show(String type, String title, List<String> files, String file) {
        this.type = type;
        this.title = title;
        this.files = files;
        pick(file, null);
        p.tab(type + "s", "conf");
        w.draw();
        w.top();
    }

    // ------------------------------------------------------------------ один конфіг

    /** Поля в {@code body}; текст файлу повертається сторінкою на весь центр: у нього своя прокрутка. */
    JComponent draw(JPanel body, JComponent tabs) {
        String key = "config:" + path;
        JsonNode c = p.get(key);
        if (c == null) {
            head(body, null, "");
            p.ready(body, key);
            return null;
        }
        boolean form = c.path("items").size() > 0 && text(c, "error").isEmpty();
        String how = !form ? "text" : mode != null ? mode : c.path("easy").size() > 0 ? "easy" : "all";
        if (how.equals("text")) return raw(c, form, tabs);
        head(body, form ? c : null, how);
        if (how.equals("easy")) {
            if (c.path("guess").asBoolean()) body.add(HostPages.words(tr("confGuess"), true), "wmin 0, gaptop 10");
            for (JsonNode d : c.path("easy")) one(body, d, text(d, "name"), "");
        } else full(body, c);
        return null;
    }

    private void head(JPanel body, JsonNode c, String how) {
        JButton back = w.button(tr("confAll"), false, () -> {
            if (!leave()) return;
            close();
            w.draw();
            w.top();
        });
        body.add(HostPages.top(title, 17f, back), "gaptop 12");
        JPanel r = HostPages.flow("[0:0:,grow,fill][]2[]2[]");
        if (files.size() > 1) {
            List<String> names = new ArrayList<String>();
            for (String f : files) names.add(shorter(f));
            final JComboBox<String> b = HostPages.combo(names, Math.max(0, files.indexOf(path)));
            b.getAccessibleContext().setAccessibleName(tr("confFile"));
            b.addActionListener(e -> {
                String to = files.get(b.getSelectedIndex());
                if (to.equals(path)) return;
                if (leave()) {
                    pick(to, null);
                    w.draw();
                    w.top();
                } else b.setSelectedIndex(Math.max(0, files.indexOf(path)));
            });
            r.add(b, "wmin 0, h 34!");
        } else r.add(HostSkin.label(shorter(path), 12.5f, false, HostSkin.SOFT), "wmin 0");
        if (c != null) {
            for (final String m : c.path("easy").size() > 0 ? Arrays.asList("easy", "all", "text") : Arrays.asList("all", "text")) {
                HostSkin.Tab t = new HostSkin.Tab(tr("confMode." + m), 0, m.equals(how), true);
                if (!m.equals(how)) t.addActionListener(e -> {
                    if (!leave()) return;
                    pick(path, m);
                    w.draw();
                });
                r.add(t, "wmin pref");
            }
        }
        body.add(r, "wmin 0, gaptop 4");
        String plugin = soft(w.ui, path);
        JsonNode now = w.data.get("config:" + path);
        if (!plugin.isEmpty() && now != null && now.path("waits").asBoolean() && w.st.path("state").asText().equals("running")) {
            body.add(HostPages.note(HostSkin.FACE, null, tr("reloadNote"), null, reload(plugin, text(w.ui.path("actions"), "reload"))), "gaptop 8");
        }
    }

    /** Кнопка перезавантажує лише цей плагін, гравці залишаються в грі. */
    JButton reload(final String plugin, String name) {
        JButton b = w.button(HostWindow.named("confReload", name), true, () -> w.send("/addons/reload", HostWindow.q().put("plugin", plugin), null));
        b.setEnabled(!w.busy());
        return b;
    }

    // ------------------------------------------------------------------ поля

    /** Розділ файлу словами: «drops / mobs» -> «Здобич / Моби», якщо сервіс знає переклад. */
    static String place(JsonNode c, String group) {
        StringBuilder b = new StringBuilder();
        for (String s : group.split(" / ")) b.append(b.length() == 0 ? "" : " / ").append(c.path("places").path(s).asText(s));
        return b.toString();
    }

    static boolean fits(JsonNode c, JsonNode i, String q) {
        String g = text(i, "group");
        return q.isEmpty() || (text(i, "key") + " " + text(i, "name") + " " + place(c, g) + " " + g + " " + text(i, "hint")).toLowerCase().contains(q);
    }

    private void full(JPanel body, JsonNode c) {
        JsonNode items = c.path("items");
        if (items.size() > 12) body.add(p.field("confField", tr("confFind"), () -> {
            most = PORTION;
            w.draw();
        }), "h 34!, gaptop 10");
        if (c.path("left").asInt() > 0) body.add(HostPages.words(tr(c.path("tired").asBoolean() ? "confLeft" : "confWorks"), true), "wmin 0, gaptop 6");
        String q = items.size() > 12 ? p.typed("confField").toLowerCase() : "";
        Map<String, List<JsonNode>> groups = new LinkedHashMap<String, List<JsonNode>>();
        for (JsonNode i : items) {
            if (!fits(c, i, q)) continue;
            List<JsonNode> l = groups.get(text(i, "group"));
            if (l == null) groups.put(text(i, "group"), l = new ArrayList<JsonNode>());
            l.add(i);
        }
        if (groups.isEmpty()) {
            body.add(HostPages.words(tr("nothing"), true), "wmin 0, gaptop 10");
            return;
        }
        // великий конфіг: розділи згорнуто, як і на сайті
        boolean all = items.size() <= PORTION || !q.isEmpty();
        int shown = 0;
        for (Map.Entry<String, List<JsonNode>> e : groups.entrySet()) {
            final String g = e.getKey();
            boolean open = all || g.isEmpty() || wide.contains(g);
            if (!g.isEmpty()) {
                if (all) HostPages.section(body, place(c, g));
                else {
                    JButton b = w.button(tr(open ? "confHide" : "confShow", e.getValue().size()), false, () -> {
                        if (!wide.remove(g)) wide.add(g);
                        w.draw();
                    });
                    b.getAccessibleContext().setAccessibleName(place(c, g) + ". " + b.getText());
                    HostPages.section(body, place(c, g), b);
                }
            }
            if (open) for (JsonNode i : e.getValue()) {
                if (++shown > most) {
                    more(body);
                    return;
                }
                String name = text(i, "name");
                one(body, i, name.isEmpty() ? text(i, "key") : name, name.isEmpty() ? "" : text(i, "key"));
            }
        }
    }

    private void one(JPanel body, final JsonNode d, String name, String key) {
        final String id = text(d, "id"), was = text(d, "value"), now = values.containsKey(id) ? values.get(id) : was;
        boolean list = text(d, "type").equals("list");
        String hint = text(d, "hint");
        if (list) hint = (hint.isEmpty() ? "" : hint + "\n") + tr("confLines");
        JComponent c = control(d, now, was, v -> put(id, v, was));
        c.getAccessibleContext().setAccessibleName(name);
        if (!(c instanceof JCheckBox)) c.putClientProperty(HostPages.FIELD, "cfg:" + id);
        if (!list) {
            body.add(HostPages.item(null, name, key, hint, c));
            return;
        }
        body.add(HostPages.item(null, name, key, hint));
        JScrollPane s = new JScrollPane(c);
        s.setBorder(BorderFactory.createLineBorder(HostSkin.LINE));
        body.add(s, "wmin 0, h " + Math.min(170, c.getPreferredSize().height + 6) + "!, gaptop 6");
    }

    private static JComponent control(JsonNode d, String now, String was, final Consumer<String> put) {
        String type = text(d, "type");
        if (type.equals("bool")) {
            final JCheckBox b = new HostSkin.Switch(now.equals("true"));
            b.addActionListener(e -> put.accept(String.valueOf(b.isSelected())));
            return b;
        }
        if (d.path("values").size() > 0) {
            final Map<String, String> v = choice(d.path("values"), was);
            final List<String> ids = new ArrayList<String>(v.keySet());
            final JComboBox<String> b = HostPages.combo(new ArrayList<String>(v.values()), Math.max(0, ids.indexOf(now)));
            b.addActionListener(e -> put.accept(ids.get(b.getSelectedIndex())));
            return b;
        }
        if (type.equals("list")) {
            JTextArea t = area(now, true);
            t.setRows(Math.min(8, now.split("\n", -1).length + 1));
            watch(t, put);
            return t;
        }
        JTextField f = HostSkin.field(new JTextField(now, type.equals("int") || type.equals("num") ? 7 : 20));
        f.setCaretPosition(0);
        watch(f, put);
        return f;
    }

    /** Варіанти: з назвами ({@code easy}) чи просто переліком. Значення, вписане у файл руками, теж має бути видно. */
    static Map<String, String> choice(JsonNode values, String was) {
        Map<String, String> out = new LinkedHashMap<String, String>();
        if (values.isArray()) for (JsonNode v : values) out.put(v.asText(), v.asText());
        else for (Iterator<Map.Entry<String, JsonNode>> i = values.fields(); i.hasNext(); ) {
            Map.Entry<String, JsonNode> e = i.next();
            out.put(e.getKey(), e.getValue().asText());
        }
        if (out.containsKey(was)) return out;
        Map<String, String> own = new LinkedHashMap<String, String>();
        own.put(was, was);
        own.putAll(out);
        return own;
    }

    /** Поле тримає переноси лише як {@code \n}: з файлом із Windows порівнюємо так само. */
    static String lf(String s) {
        return s.replace("\r\n", "\n");
    }

    private static JTextArea area(String s, boolean wrap) {
        JTextArea t = new JTextArea(s);
        t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
        t.setLineWrap(wrap);
        t.setTabSize(4);
        t.setForeground(HostSkin.INK);
        t.setCaretColor(HostSkin.INK);
        t.setBackground(HostSkin.TERM);
        t.setBorder(BorderFactory.createEmptyBorder(8, 10, 8, 10));
        return t;
    }

    private static void watch(final JTextComponent t, final Consumer<String> on) {
        t.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                on.accept(t.getText());
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                on.accept(t.getText());
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
    }

    private void put(String id, String v, String was) {
        boolean had = changed();
        if (v.equals(was)) values.remove(id);
        else values.put(id, v);
        bar(had);
    }

    // ------------------------------------------------------------------ текст

    private JComponent raw(final JsonNode c, boolean form, JComponent tabs) {
        final String was = lf(text(c, "text")), of = path + "|" + was;
        // почате редагування не стирається, навіть коли файл тим часом змінився: про це скаже сервіс під час збереження
        if (area == null || page == null || !(text != null || of.equals(areaOf)) || !path.equals(area.getName())) {
            area = area(text != null ? text : was, false);
            area.setName(path);
            area.getAccessibleContext().setAccessibleName(tr("confMode.text"));
            area.setCaretPosition(0);
            watch(area, s -> {
                boolean had = changed();
                JsonNode now = w.data.get("config:" + path);
                if (text == null) rev = now == null ? null : now.path("rev");
                text = now != null && s.equals(lf(text(now, "text"))) ? null : s;
                bar(had);
            });
            page = new JPanel(new BorderLayout());
            page.setOpaque(false);
            JScrollPane s = new JScrollPane(area);
            s.setBorder(BorderFactory.createLineBorder(HostSkin.LINE));
            page.add(s);
        }
        areaOf = of;
        Component old = ((BorderLayout) page.getLayout()).getLayoutComponent(BorderLayout.NORTH);
        if (old != null) page.remove(old);
        JPanel top = new JPanel(com.gummer.launcher.swing.Mig.of("insets 8 0 10 0, wrap 1, gap 0 0, fillx", "[0:0:,grow,fill]", ""));
        top.setOpaque(false);
        top.add(p.name(type + "s"), "gapbottom 4");
        top.add(tabs);
        head(top, form ? c : null, "text");
        if (!text(c, "error").isEmpty()) top.add(HostPages.note(HostSkin.RED_BG, "alert", tr("confBroken", text(c, "error")), null), "gaptop 8");
        page.add(top, BorderLayout.NORTH);
        return page;
    }

    // ------------------------------------------------------------------ збереження

    private void bar(boolean had) {
        if (had != changed() || count == null) w.foot(foot());
        else count.setText(said());
    }

    private String said() {
        return text != null ? tr("confTextChanged") : tr("unsavedCount", values.size());
    }

    JComponent foot() {
        if (!changed()) return null;
        JPanel f = HostPages.flow("[0:0:,grow,fill][][]");
        f.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        count = new JLabel(said());
        count.setForeground(HostSkin.SUN);
        f.add(count, "wmin 0");
        JButton no = w.button(tr("cancel"), false, () -> {
            again();
            w.draw();
        });
        f.add(no, "h 34!");
        JButton save = w.button(tr("save"), true, this::save);
        save.setEnabled(!saving);
        f.add(save, "h 34!");
        return f;
    }

    /** Забути зміни, лишившись у тому ж файлі. */
    private void again() {
        values.clear();
        text = null;
        rev = null;
        area = null;
    }

    private void save() {
        final String id = w.sid, file = path, key = "config:" + file, sent = text;
        final JsonNode c = w.data.get(key);
        if (c == null || saving) return;
        final Map<String, String> mine = new LinkedHashMap<String, String>(values);
        final ObjectNode q = HostWindow.q().put("file", file);
        if (sent != null) q.put("text", sent).set("rev", rev);
        else {
            q.set("rev", c.path("rev"));
            ObjectNode v = q.putObject("values");
            for (Map.Entry<String, String> e : mine.entrySet()) v.put(e.getKey(), e.getValue());
        }
        saving = true;
        w.foot(foot());
        CommunityDock.background(() -> HostApi.post("/api/servers/" + id + "/config", q), n -> {
            saving = false;
            if (!w.d.isDisplayable() || !id.equals(w.sid)) return;
            w.data.put(key, n);
            if (file.equals(path)) {
                // змінене, поки зберігалось, лишається
                for (Map.Entry<String, String> e : mine.entrySet()) values.remove(e.getKey(), e.getValue());
                if (sent != null && sent.equals(text)) text = null;
                else if (text != null) rev = n.path("rev");
                if (text == null && area != null && area.getText().equals(lf(text(n, "text")))) areaOf = path + "|" + area.getText(); // курсор лишається на місці
            }
            JsonNode t = w.ui.path("wish").path("conf");
            w.say(!n.path("waits").asBoolean() ? tr("saved") : soft(w.ui, file).isEmpty() ? tr("savedLater") : HostWindow.named("confSoft", text(t, "soft")), false);
            w.draw();
        }, e -> {
            saving = false;
            if (!w.d.isDisplayable() || !id.equals(w.sid)) return;
            boolean stale = e instanceof Refused && ((Refused) e).code == 409 && file.equals(path);
            w.foot(foot());
            if (!stale) {
                w.say(HostWindow.failText(e), true);
                return;
            }
            // файл змінили раніше: поля лишаються введеними, а текст або старий, або новий
            if (text == null) w.say(HostWindow.failText(e), true);
            else if (w.ask(tr("confNewer"), null, false, tr("confNewerShow")) == 0) again();
            else return;
            w.read(key);
        });
    }

    // ------------------------------------------------------------------ нагадування

    /** Плагіни, яким після зміни конфігу досить перезавантаження; порожньо: потрібен перезапуск сервера. */
    static Collection<String> reloads(JsonNode ui, JsonNode st) {
        Set<String> out = new java.util.LinkedHashSet<String>();
        for (JsonNode x : st.path("waits")) {
            String s = text(x, "type").equals("config") ? soft(ui, text(x, "path")) : "";
            if (s.isEmpty()) return new ArrayList<String>();
            out.add(s);
        }
        return out.size() < 4 ? out : new ArrayList<String>();
    }
}
