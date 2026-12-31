package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.manage.HostApi;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Map;

/**
 * 31.12.2026 (гаммер: «В лаунчері має бути дві глобальні опції: Поставити мою збірку на сервер та Почати з нуля»): гравцю видали
 * чистий сервер, і він обирає, що на ньому буде. Збірка йде через {@link ServerMakeDialog}, «з нуля» питає версію, ядро, назву
 * та адресу тут.
 *
 * <p>Тексти дає сервіс ({@code setup} і {@code trial.make} в ui.json), тими ж словами, що і на сайті.</p>
 */
final class HostSetup {
    private static final String PACK = "pack", ZERO = "zero";

    private final HostWindow w;
    /** Сервер, для якого зараз вибір, або порожньо. */
    private String ref = "", way = "";

    // «Почати з нуля»: введене переживає перемальовування сторінки
    private JsonNode cores;
    private boolean asking, sending;
    private String trouble, kind = "", core = "", mc = "";
    private Boolean open;
    private boolean eula;
    private JTextField name;
    private HostAddress at;
    /** «ядро версія» -> чи є для них вхід з паролем. */
    private final Map<String, Boolean> guards = new HashMap<String, Boolean>();

    HostSetup(HostWindow w) {
        this.w = w;
    }

    private static String text(JsonNode n, String key) {
        return n.path(key).asText();
    }

    private JsonNode say() {
        return w.ui.path("setup");
    }

    private JsonNode slot() {
        for (JsonNode b : HostWindow.blanks(w.me)) if (text(b, "ref").equals(ref)) return b;
        return null;
    }

    /** Гравець зараз обирає, хоч у нього вже є й інший сервер. */
    boolean on() {
        return !ref.isEmpty() && slot() != null;
    }

    void left() {
        ref = way = "";
        trouble = null;
        name = null;
        at = null;
    }

    private void open(JsonNode slot) {
        left();
        ref = text(slot, "ref");
        w.draw();
        w.top();
    }

    private void way(String to) {
        way = to;
        trouble = null;
        w.draw();
        w.top();
    }

    // ------------------------------------------------------------------ нагадування

    /** Сервери, які створюються, не створились або чекають на вибір: над «Головною» того, який вже є. */
    void cards(JPanel body) {
        for (JsonNode m : HostWindow.making(w.me)) {
            boolean fail = text(m, "state").equals("fail");
            JsonNode t = w.ui.path("make");
            body.add(HostPages.note(fail ? HostSkin.RED_BG : HostSkin.CARD, fail ? "alert" : "box", text(t, fail ? "fail" : "wait").replace("%s", text(m, "name")),
                    text(fail && !text(m, "slot").isEmpty() ? say() : t, fail ? "failHint" : "waitHint"), fail ? retry(m) : new JButton[0]), "gapbottom 10");
        }
        for (final JsonNode b : HostWindow.blanks(w.me)) {
            String name = text(b, "name");
            body.add(HostPages.note(HostSkin.CARD, "box", name.isEmpty() ? text(say(), "card") : text(say(), "named").replace("%s", name), text(say(), "cardHint"),
                    w.button(text(say(), "open"), true, () -> open(b))), "gapbottom 10");
        }
    }

    /** «Обрати інше» і «Спробувати ще раз»: лише для сервера, який видали цьому гравцю. */
    JButton[] retry(JsonNode making) {
        final String slot = text(making, "slot");
        if (slot.isEmpty()) return new JButton[0];
        return new JButton[]{w.button(text(say(), "other"), false, () -> send("reset", slot)), w.button(text(w.ui.path("make"), "again"), true, () -> send("again", slot))};
    }

    private void send(String action, String slot) {
        if (sending) return;
        sending = true;
        CommunityDock.background(() -> HostApi.post("/api/make", HostWindow.q().put("action", action).put("ref", slot)), n -> {
            sending = false;
            w.fresh();
        }, this::refused);
    }

    private void refused(Throwable e) {
        sending = false;
        if (w.d.isDisplayable()) w.say(HostWindow.failText(e), true);
    }

    // ------------------------------------------------------------------ вибір

    /** {@code first}: інших серверів у гравця немає, тож вибір і є цією сторінкою. */
    void draw(JPanel body, JsonNode first) {
        if (first != null && !on()) {
            left();
            ref = text(first, "ref");
        }
        JsonNode s = slot();
        if (s == null) return;
        if (way.equals(PACK)) builds(body, s);
        else if (way.equals(ZERO)) zero(body);
        else ways(body, s);
    }

    private void ways(JPanel body, JsonNode s) {
        body.add(new HostScene(HostScene.Mood.DAY, Collections.<String>emptyList()), "h 150!");
        Color ground = HostScene.Mood.DAY.ground();
        HostSkin.Fill g = new HostSkin.Fill(Mig.of("insets 12 16 14 16, wrap 1, gap 0 2, fillx", "[0:0:,grow,fill]", ""), ground, null, true);
        g.add(HostSkin.label(text(say(), "title"), 19f, true, Color.WHITE), "wmin 0");
        g.add(HostSkin.text(text(say(), "text"), 13.5f, HostSkin.soft(ground, 225)), "wmin 0");
        g.add(HostSkin.text(text(say(), "mem").replace("%s", String.valueOf(s.path("mem").asInt() / 1024)), 12.5f, HostSkin.soft(ground, 190)), "wmin 0");
        body.add(g);
        HostSkin.Flow two = new HostSkin.Flow(280, 12, 12);
        two.add(way(PACK, "box"));
        two.add(way(ZERO, "plus"));
        body.add(two, "wmin 0, gaptop 14");
    }

    private JButton way(final String id, String icon) {
        JsonNode t = say().path(id);
        JButton b = new HostSkin.Tile(new HostSkin.Pixel(icon, 40), text(t, "name"), text(t, "about"), id.equals(PACK) ? HostSkin.Kind.PICKED : HostSkin.Kind.FACE, false);
        b.setFont(HostSkin.font(16f, true));
        b.addActionListener(e -> way(id));
        return b;
    }

    private void back(JPanel body) {
        JButton b = new HostSkin.Block(text(say(), "back"), HostSkin.Kind.LINK, false);
        b.addActionListener(e -> way(""));
        body.add(b, "growx 0, gapbottom 4");
    }

    private void builds(JPanel body, final JsonNode s) {
        back(body);
        body.add(HostSkin.bold(text(say().path(PACK), "pick"), 19f), "wmin 0");
        List<Instance> l = w.makeable();
        if (l.isEmpty()) {
            body.add(HostPages.words(HostWindow.tr("makeNone"), false), "wmin 0, gaptop 8");
            return;
        }
        body.add(HostPages.words(text(say().path(PACK), "about"), true), "wmin 0, gaptop 4");
        HostSkin.Flow all = new HostSkin.Flow(230, 10, 10);
        for (final Instance i : l) {
            JButton b = new HostSkin.Tile(LaunchBar.iconOf(i), i.getTitle(), HostWindow.packVersion(i), HostSkin.Kind.FACE, false);
            b.addActionListener(e -> ServerMakeDialog.open(w.d, HostTalk.launcher(), i, s));
            all.add(b);
        }
        body.add(all, "wmin 0, gaptop 12");
    }

    // ------------------------------------------------------------------ з нуля

    private void zero(JPanel body) {
        final JsonNode t = w.ui.path("trial").path("make");
        back(body);
        body.add(HostSkin.bold(text(t, "title"), 19f), "wmin 0");
        if (cores == null && trouble == null) {
            ask();
            body.add(new DockUi.Dots(HostWindow.tr("loading")), "h 160!");
            return;
        }
        List<String> all = names(cores);
        if (all.isEmpty()) {
            body.add(HostPages.words(trouble == null ? text(t, "lost") : trouble, false), "wmin 0, gaptop 8");
            body.add(w.button(HostWindow.tr("again"), true, () -> {
                cores = null;
                way(ZERO);
            }), "growx 0, gaptop 10");
            return;
        }
        body.add(HostPages.words(text(t, "text"), true), "wmin 0, gaptop 2");
        settle(t.path("kinds"), all);

        title(body, text(t, "kind"));
        HostSkin.Flow kinds = new HostSkin.Flow(250, 10, 10);
        for (final JsonNode k : t.path("kinds")) {
            final String its = text(k, "core");
            if (!its.isEmpty() && !all.contains(its)) continue;
            kinds.add(tile(text(k, "id").equals(kind), k, () -> {
                kind = text(k, "id");
                if (!its.isEmpty()) core = its;
            }));
        }
        body.add(kinds, "wmin 0, gaptop 8");

        HostSkin.Flow pair = new HostSkin.Flow(250, 14, 10);
        if (kind.equals("own")) {
            List<String> shown = new ArrayList<String>();
            for (String c : all) shown.add(w.ui.path("cores").path(c).asText(c));
            pair.add(choice(text(t, "core"), shown, all, core, x -> core = x));
        }
        List<String> versions = new ArrayList<String>();
        for (JsonNode v : cores.path(core)) versions.add(v.asText());
        pair.add(choice(text(t, "mc"), versions, versions, mc, x -> mc = x));
        body.add(pair, "wmin 0, gaptop 14");
        body.add(HostPages.words(text(t, "mcHint"), true), "wmin 0, gaptop 4");
        String about = kind.equals("own") ? w.ui.path("core").path("about").path(core).asText() : "";
        if (!about.isEmpty()) body.add(HostPages.words(about, true), "wmin 0, gaptop 4");

        final JButton go = new HostSkin.Block(text(t, "go"), HostSkin.Kind.MAIN, true);
        final Runnable ready = () -> go.setEnabled(!sending && eula && open != null && name.getText().trim().length() >= 3);
        fields();
        title(body, text(t, "name"));
        body.add(name, "h 36!, gaptop 6");
        body.add(HostPages.words(text(t, "nameHint"), true), "wmin 0, gaptop 4");
        if (at != null) {
            title(body, SharedLocale.tr("myServer.addr.label"));
            body.add(at.field, "h 36!, gaptop 6");
            body.add(at.live, "wmin 0, gaptop 4");
        }
        name.putClientProperty(READY, ready);

        title(body, text(t, "paid"));
        HostSkin.Flow paid = new HostSkin.Flow(250, 10, 10);
        paid.add(paid(t, false, "paidYes", "shield"));
        paid.add(paid(t, true, "paidNo", "players"));
        body.add(paid, "wmin 0, gaptop 8");
        if (Boolean.TRUE.equals(open)) body.add(guard(t.path("guard")), "wmin 0, gaptop 6");

        JPanel rules = HostPages.flow("[][0:0:,grow,fill][]");
        final HostSkin.Switch agree = new HostSkin.Switch(eula);
        agree.getAccessibleContext().setAccessibleName(text(t, "eula"));
        agree.addActionListener(e -> {
            eula = agree.isSelected();
            ready.run();
        });
        rules.add(agree);
        rules.add(HostPages.words(text(t, "eula"), false), "wmin 0");
        JButton read = new HostSkin.Block(text(t, "eulaLink"), HostSkin.Kind.LINK, false);
        read.addActionListener(e -> SwingHelper.openURL("https://www.minecraft.net/eula", w.d));
        rules.add(read);
        body.add(rules, "wmin 0, gaptop 16");
        go.addActionListener(e -> make(go));
        ready.run();
        body.add(go, "growx 0, gaptop 14");
    }

    private static final String READY = "gc.hostReady";

    private void title(JPanel body, String s) {
        body.add(HostSkin.bold(s, 14f), "wmin 0, gaptop 16");
    }

    private static List<String> names(JsonNode cores) {
        List<String> l = new ArrayList<String>();
        if (cores != null) for (Iterator<String> i = cores.fieldNames(); i.hasNext(); ) {
            String c = i.next();
            if (cores.path(c).size() > 0) l.add(c);
        }
        return l;
    }

    /** Обране мусить бути серед того, що сервіс зараз може встановити. */
    private void settle(JsonNode kinds, List<String> all) {
        if (kind.isEmpty()) for (JsonNode k : kinds) {
            if (!text(k, "core").isEmpty() && !all.contains(text(k, "core"))) continue;
            kind = text(k, "id");
            core = text(k, "core");
            break;
        }
        if (!all.contains(core)) core = all.get(0);
        mc = version(cores.path(core), mc);
    }

    /** Та сама версія, якщо це ядро її має, інакше найновіша. */
    static String version(JsonNode versions, String now) {
        for (JsonNode v : versions) if (v.asText().equals(now)) return now;
        return versions.path(0).asText();
    }

    private void ask() {
        if (asking) return;
        asking = true;
        CommunityDock.background(() -> HostApi.get("/api/make"), n -> {
            asking = false;
            cores = n.path("cores");
            if (w.d.isDisplayable() && way.equals(ZERO)) w.draw();
        }, e -> {
            asking = false;
            trouble = HostWindow.failText(e);
            if (w.d.isDisplayable() && way.equals(ZERO)) w.draw();
        });
    }

    private JButton tile(boolean on, JsonNode k, final Runnable pick) {
        JButton b = new HostSkin.Tile(new HostSkin.Pixel(text(k, "icon"), 30), text(k, "name"), text(k, "about"), on ? HostSkin.Kind.PICKED : HostSkin.Kind.FACE, false);
        b.addActionListener(e -> {
            pick.run();
            w.draw();
        });
        return b;
    }

    private JButton paid(JsonNode t, final boolean free, String key, String icon) {
        ObjectNode k = HostWindow.q().put("icon", icon).put("name", text(t, key)).put("about", text(t, key + "About"));
        return tile(open != null && open == free, k, () -> open = free);
    }

    /** Підпис і список під ним. */
    private JComponent choice(String title, List<String> shown, final List<String> ids, String now, final java.util.function.Consumer<String> pick) {
        HostSkin.Stack s = new HostSkin.Stack(null, 0, 6);
        s.add(HostSkin.bold(title, 14f));
        final JComboBox<String> c = HostPages.combo(shown, Math.max(0, ids.indexOf(now)));
        c.getAccessibleContext().setAccessibleName(title);
        c.addActionListener(e -> {
            int i = c.getSelectedIndex();
            if (i < 0 || ids.get(i).equals(now)) return;
            pick.accept(ids.get(i));
            SwingUtilities.invokeLater(w::draw); // список ще закривається
        });
        s.add(c);
        return s;
    }

    private void fields() {
        if (name != null) return;
        name = HostSkin.field(new JTextField());
        name.putClientProperty(HostPages.FIELD, "setup.name");
        name.getAccessibleContext().setAccessibleName(text(w.ui.path("trial").path("make"), "name"));
        ((AbstractDocument) name.getDocument()).setDocumentFilter(new CommunityDock.Limit(32));
        final JTextField mine = name;
        name.getDocument().addDocumentListener(new DocumentListener() {
            private void typed() {
                Object r = mine.getClientProperty(READY);
                if (r instanceof Runnable) ((Runnable) r).run();
            }

            @Override
            public void insertUpdate(DocumentEvent e) {
                typed();
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                typed();
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        JsonNode letters = w.ui.path("letters");
        if (letters.size() == 0) return;
        at = new HostAddress(letters, w.ui.path("tail").asText(), null, "", new HostAddress.Look(HostSkin.INK, HostSkin.SOFT, HostSkin.GREEN_INK, HostSkin.RED_INK));
        HostSkin.field(at.field).putClientProperty(HostPages.FIELD, "setup.address");
        at.follow(name);
    }

    /** Як сервер без ліцензії захистить вхід: залежить від ядра і версії. */
    private JTextArea guard(final JsonNode t) {
        final String key = core + " " + mc;
        Boolean has = guards.get(key);
        final JTextArea a = HostPages.words(text(t, has == null ? "load" : has ? "login" : "list"), true);
        if (has == null) CommunityDock.background(() -> HostApi.get("/api/login?core=" + HostPages.enc(core) + "&mc=" + HostPages.enc(mc)), n -> {
            guards.put(key, !n.path("way").isNull() && !n.path("way").asText().isEmpty());
            if (w.d.isDisplayable() && way.equals(ZERO)) w.draw();
        }, e -> a.setText(text(t, "login")));
        return a;
    }

    private void make(final JButton go) {
        if (sending) return;
        if (at != null && at.wrong() != null) {
            w.say(at.wrong(), true);
            at.field.requestFocusInWindow();
            return;
        }
        sending = true;
        go.setEnabled(false);
        final ObjectNode q = HostWindow.q().put("action", "fill").put("ref", ref).put("name", name.getText().trim()).put("core", core).put("mc", mc)
                .put("open", Boolean.TRUE.equals(open)).put("eula", eula).put("address", at == null ? "" : at.sent());
        CommunityDock.background(() -> HostApi.post("/api/make", q), n -> {
            sending = false;
            left();
            w.fresh();
        }, e -> {
            refused(e);
            if (w.d.isDisplayable()) w.draw();
        });
    }
}
