/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.manage.HostApi;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.SwingHelper;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 25.12.2026 (гаммер: «забезпечити синхрон для майбутніх оновлень, щоб кнопки з'являлись і на сайті гк хост, і в лаунчері»):
 * «Головна» вікна «Мій сервер» за описом сервісу. Кнопки ({@code buttons}), стани і порядок блоків ({@code home}) спільні з
 * сайтом: додане там з'являється і тут. Чого ця версія лаунчера ще не вміє, те відкривається на сайті, одразу в потрібному місці.
 */
final class HostHome {

    private static final String STEPS = "myServer.steps.";

    private final HostWindow w;
    private final HostPages p;
    private boolean load;
    private final HostSkin.Bar[] bars = new HostSkin.Bar[3];
    private final JLabel[] facts = new JLabel[3];
    private JLabel mood, moodIcon;
    private String moodIs = "";

    // «Напиши, що хочеш»
    private JsonNode found;
    private String asked = "", refused;
    private boolean asking, wrong;
    private final Map<String, Runnable> done = new HashMap<String, Runnable>();
    private Timer typing;

    HostHome(HostWindow w, HostPages p) {
        this.w = w;
        this.p = p;
    }

    private static String tr(String key, Object... args) {
        return HostWindow.tr(key, args);
    }

    private static String text(JsonNode n, String key) {
        return HostPages.text(n, key);
    }

    /** Інший сервер: пошук починається спочатку. */
    void forget() {
        found = null;
        asked = "";
        refused = null;
        asking = wrong = false;
        done.clear();
        if (typing != null) typing.stop();
    }

    // ------------------------------------------------------------------ кнопки за описом

    static boolean listed(JsonNode list, String what) {
        return !list.isArray() || HostPages.has(list, what);
    }

    /** Чи показувати цю кнопку зараз: ті самі умови, що й у {@code described()} на сайті. */
    static boolean shown(JsonNode b, String at, JsonNode st, JsonNode ui, boolean staff) {
        if (!text(b, "at").equals(at) || text(b, "only").equals("site")) return false;
        if (!listed(b.path("state"), text(st, "state"))) return false;
        if (b.has("asleep") && b.path("asleep").asBoolean() != st.path("asleep").asBoolean()) return false;
        if (b.has("type") && !HostPages.has(st.path("types"), text(b, "type"))) return false;
        if (b.path("staff").asBoolean() && !staff) return false;
        JsonNode need = ui.path(text(b, "needs").isEmpty() ? "version" : text(b, "needs"));
        return text(b, "needs").isEmpty() || !need.isMissingNode() && !need.isNull() && !(need.isBoolean() && !need.asBoolean());
    }

    List<JsonNode> described(String at) {
        List<JsonNode> out = new ArrayList<JsonNode>();
        if (w.ui != null && w.st != null) for (JsonNode b : w.ui.path("buttons")) if (shown(b, at, w.st, w.ui, w.me.path("staff").asBoolean())) out.add(b);
        return out;
    }

    /** Документи та відмова від договору: рядок посилань у самому низу сторінки, як підвал сайту. null: сервіс їх ще не дає. */
    JComponent papers() {
        List<JsonNode> all = described("foot");
        if (all.isEmpty()) return null;
        HostSkin.Flow row = new HostSkin.Flow(0, 8, 0);
        for (JsonNode b : all) {
            JButton x = button(b, false, false);
            x.setFont(x.getFont().deriveFont(12.5f));
            x.setHorizontalAlignment(javax.swing.SwingConstants.LEFT);
            x.setToolTipText(text(b, "hint").isEmpty() ? null : text(b, "hint"));
            row.add(x);
        }
        return row;
    }

    String name(JsonNode b) {
        String own = text(b, "name");
        String as = text(b, "as").isEmpty() ? text(b, "id") : text(b, "as"); // та сама дія ще в одному місці
        return HostWindow.named("b." + as, own.isEmpty() ? w.ui.path("actions").path(as).asText(as) : own);
    }

    /** Кнопка з опису. {@code ground}: стоїть на землі під картиною. */
    JButton button(final JsonNode b, boolean ground, boolean main) {
        String look = text(b, "look"), what = text(b, "do");
        boolean big = look.equals("big"), red = look.equals("danger");
        HostSkin.Kind kind = look.equals("red") ? HostSkin.Kind.RED : look.equals("link") ? HostSkin.Kind.LINK : main && (big || look.equals("main")) ? HostSkin.Kind.MAIN
                : ground ? red ? HostSkin.Kind.GROUND_RED : HostSkin.Kind.GROUND : red ? HostSkin.Kind.DANGER : HostSkin.Kind.FACE;
        JButton x = new HostSkin.Block(name(b), kind, big);
        if (!text(b, "icon").isEmpty() && !ground) x.setIcon(new HostSkin.Pixel(text(b, "icon"), 20));
        boolean power = what.startsWith("boot:") || what.startsWith("power:") && !what.equals("power:kill");
        // on: за яких станів її можна натиснути, а видно її завжди (кнопки консолі)
        x.setEnabled(!(power && (w.busy() || w.waiting())) && (!b.has("on") || HostPages.has(b.path("on"), text(w.st, "state"))));
        x.addActionListener(e -> does(b, x));
        return x;
    }

    /** Що робить кнопка. Незнайома дія відкриває сайт на тій самій сторінці. */
    void does(final JsonNode b, JComponent at) {
        String[] d = text(b, "do").split(":", 2);
        String what = d.length > 1 ? d[1] : "";
        if (!text(b, "ask").isEmpty()) {
            boolean red = text(b, "look").equals("danger") || text(b, "do").equals("power:kill");
            String yes = text(b, "yes").isEmpty() ? name(b) : text(b, "yes");
            if (w.ask(HostWindow.named("b." + text(b, "id") + ".ask", text(b, "ask")), null, red, yes) != 0) return;
        }
        switch (d[0]) {
            case "boot":
                w.boot(what, "now");
                break;
            case "power":
                w.power(what, "now");
                break;
            case "act":
                for (JsonNode a : w.ui.path("worldActs")) if (text(a, "id").equals(what)) p.act(a, null);
                break;
            case "go":
                String[] to = what.split("/");
                if (to.length > 1) p.tab(to[0], to[1]);
                w.go(to[0]);
                break;
            case "post":
                w.send(what, b.path("body"), n -> {
                    if (!text(b, "done").isEmpty()) w.say(text(b, "done"), false);
                });
                break;
            case "invite":
                invite();
                break;
            case "copy":
                SwingHelper.setClipboard(text(w.st, "address"));
                w.say(tr("copied"), false);
                break;
            case "rename":
                rename();
                break;
            case "support":
                w.go(HostWindow.CHAT);
                break;
            case "classic":
                w.classic(at);
                break;
            case "link": // адреса приходить із сервісу: лише звичайні сторінки
                if (what.startsWith("https://")) SwingHelper.openURL(what, w.d);
                break;
            default: // чого ця версія лаунчера ще не знає
                w.site(at, w.page);
        }
    }

    private void invite() {
        final JsonNode t = w.ui.path("home").path("invite");
        final String id = w.sid;
        // 26.12.2026: посилання замість адреси: друг встановить ту саму збірку і зайде
        w.run(() -> HostApi.get("/api/servers/" + id + "/invite"), n -> {
            String url = text(n, "url");
            HostGuest.own(url);
            SwingHelper.setClipboard(HostWindow.named("inviteLetter", text(t, "letter")).replace("%s", url));
            w.say(HostWindow.named("invited", text(t, "done")), false);
        });
    }

    private void rename() {
        JsonNode t = w.ui.path("home").path("rename");
        JPanel r = new JPanel(Mig.of("insets 0, wrap 1, gap 4 8, fillx", "[grow,fill]", ""));
        r.setOpaque(false);
        final HostAddress at = new HostAddress(w.ui.path("letters"), w.ui.path("tail").asText(), text(w.st, "label"), w.sid,
                new HostAddress.Look(HostSkin.INK, HostSkin.SOFT, HostSkin.GREEN_INK, HostSkin.RED_INK));
        r.add(HostSkin.field(at.field), "h 36!");
        r.add(at.live, "wmin 0");
        r.add(DockUi.fixed(HostSkin.text(HostWindow.named("rename.note", text(t, "note")), 12.5f, HostSkin.SOFT), 400), "wmin 0");
        if (w.ask(HostWindow.named("rename.title", text(t, "title")), r, false, tr("save")) != 0) return;
        String now = at.sent();
        if (!now.isEmpty() && !now.equals(text(w.st, "label"))) w.send("/address", HostWindow.q().put("name", now), n -> w.say(tr("saved"), false));
    }

    // ------------------------------------------------------------------ сторінка

    void draw(JPanel body) {
        final JsonNode st = w.st, t = w.ui.path("home");
        String s = text(st, "state"), key = st.path("asleep").asBoolean() ? "asleep" : s, crash = text(st, "crash");
        boolean run = s.equals("running"), off = s.equals("offline");
        List<String> on = new ArrayList<String>();
        for (JsonNode x : st.path("online")) on.add(x.asText());
        JsonNode now = t.path("states").path(key);
        HostScene.Mood mood = HostScene.mood(text(now, "mood").isEmpty() ? off ? "night" : run ? "day" : "dawn" : text(now, "mood"), !crash.isEmpty());

        body.add(new HostScene(mood, run ? on : Collections.<String>emptyList()), "h 196!");
        HostSkin.Fill ground = new HostSkin.Fill(Mig.of("insets 12 16 14 16, wrap 1, gap 0 2, fillx", "[0:0:,grow,fill]", ""), mood.ground(), null, true);
        ground.add(HostSkin.label(HostWindow.named("now." + key, text(now, "title")), 19f, true, Color.WHITE), "wmin 0");
        String say = w.waiting() ? tr("playWait") : run && on.size() > 0 ? HostWindow.ukrainian() && !text(now, "online").isEmpty() ? text(now, "online").replace("%s", count(on.size(), t.path("count"))) : tr("say.online", on.size())
                : HostWindow.named("say." + key, text(now, "text"));
        ground.add(HostSkin.text(say, 13.5f, HostSkin.soft(mood.ground(), 225)), "wmin 0");
        HostSkin.Flow row = new HostSkin.Flow(0, 8, 8);
        boolean play = w.ui.path("open").asBoolean(true) && (run || off);
        if (play) {
            final JButton b = new HostSkin.Block(tr("play"), HostSkin.Kind.MAIN, true);
            b.addActionListener(e -> w.play(b));
            b.setEnabled(!w.waiting() && (run || !w.busy()));
            row.add(b);
        }
        for (JsonNode b : described("home")) row.add(button(b, true, !play));
        if (row.getComponentCount() > 0) ground.add(row, "gaptop 10");
        body.add(ground);

        address(body, t);
        trouble(body, crash, t);

        for (JsonNode b : t.path("blocks")) {
            if (text(b, "only").equals("site")) continue;
            String name = text(b, "name");
            switch (text(b, "id")) {
                case "want":
                    want(body);
                    break;
                case "steps":
                    steps(body, t.path("steps"));
                    break;
                case "online":
                    if (!on.isEmpty()) {
                        HostPages.section(body, HostWindow.named("online", name));
                        body.add(p.faces(on, null, n -> p.open(n)), "gaptop 8");
                    }
                    break;
                case "quick":
                    if (run) quick(body, HostWindow.named("quick", name));
                    break;
                case "about":
                    about(body);
                    break;
                case "shelf":
                    shelf(body);
                    break;
                case "load":
                    if (!off) load(body, t.path("load"));
                    break;
                default: // блок, про який ця версія лаунчера ще не знає; без назви він лише для сайту
                    if (name.isEmpty() || !listed(b.path("state"), s)) break;
                    HostPages.section(body, name);
                    body.add(HostPages.item(text(b, "icon").isEmpty() ? null : HostSkin.picture(text(b, "icon"), 32), tr("onSite"), null, null, w.site(HostWindow.HOME)));
            }
        }
    }

    /** «3 гравці» словами сервісу. */
    static String count(int n, JsonNode forms) {
        int f = !HostWindow.ukrainian() ? n == 1 ? 0 : 2 : n % 10 == 1 && n % 100 != 11 ? 0 : n % 10 > 1 && n % 10 < 5 && (n % 100 < 10 || n % 100 > 20) ? 1 : 2;
        return n + " " + forms.path(f).asText();
    }

    private void address(JPanel body, JsonNode t) {
        List<JComponent> right = new ArrayList<JComponent>();
        for (JsonNode b : described("address")) if (!text(b, "do").equals("copy")) right.add(button(b, false, true));
        // 28.12.2026 (гаммер: «адреса має бути окремим блоком, котрий копіюється на "клац" по ньому»)
        JButton all = new HostSkin.Address(HostWindow.named("address", text(t, "address").replace("%s", p.version()), p.version()), text(w.st, "address"), tr("copy"));
        all.addActionListener(e -> {
            SwingHelper.setClipboard(text(w.st, "address"));
            w.say(tr("copied"), false);
        });
        body.add(all, "gaptop 14");
        body.add(HostPages.line(w.ui.path("open").asBoolean(true) ? "" : text(t, "soon"), right), "gaptop 8");
        Instance in = w.build();
        final JButton other = new HostSkin.Block(tr(in == null ? "buildPick" : "buildOther"), HostSkin.Kind.LINK, false);
        other.addActionListener(e -> w.buildMenu(other, false));
        body.add(HostPages.pair(tr("build"), in == null ? tr("buildNone") : in.getTitle(), "", Collections.<JComponent>singletonList(other)), "gaptop 10");
    }

    private void trouble(JPanel body, String crash, JsonNode t) {
        JsonNode h = p.get("helper"), lost = null, guilty = null;
        boolean stop = false;
        if (h != null) for (JsonNode i : h.path("items")) {
            if (text(i, "kind").equals("lost")) lost = i;
            if (text(i, "kind").startsWith("guilty") && guilty == null) guilty = i;
            stop |= text(i, "level").equals("stop");
        }
        if (crash.isEmpty()) {
            if (stop) body.add(HostPages.note(HostSkin.SUN_BG, "wrench", HostWindow.named("willNotStart", text(w.ui.path("helper").path("home"), "text")), null,
                    w.button(tr("look"), true, () -> w.go("helper"))), "gaptop 14");
            return;
        }
        String why = lost != null ? p.finding(lost)[0] : guilty != null ? p.finding(guilty)[0] : crash;
        JButton[] b = crash.contains("правила Minecraft") || crash.contains("Minecraft rules") ? new JButton[]{w.button(HostWindow.named("eula", text(t, "eula")), true, p::eula)}
                : new JButton[]{w.button(tr("findOut"), true, () -> w.go("helper")), w.button(HostWindow.named("write", text(t, "write")), false, () -> w.go(HostWindow.CHAT))};
        body.add(HostPages.note(HostSkin.RED_BG, "alert", HostWindow.named("crash", text(t, "crash")), why, b), "gaptop 14");
    }

    private void quick(JPanel body, String name) {
        List<JComponent> right = new ArrayList<JComponent>();
        for (JsonNode b : described("quick")) right.add(button(b, false, true));
        HostPages.section(body, name, right.toArray(new JComponent[0]));
        List<JsonNode> l = new ArrayList<JsonNode>();
        for (JsonNode id : w.ui.path("admin").path("home")) for (JsonNode a : w.ui.path("worldActs")) if (a.path("id").equals(id)) l.add(a);
        body.add(p.commands(l), "gaptop 8");
    }

    /** Полиця збірок: кожна зі своїм світом, і повертається однією кнопкою. Доки вона порожня, на «Головній» її немає. */
    private void shelf(JPanel body) {
        JsonNode d = p.get("copies"), s = d == null ? null : d.path("shelf"), t = w.ui.path("shelf");
        if (s == null || s.path("items").size() == 0) return;
        HostPages.section(body, HostWindow.named("shelf.title", text(t, "title")));
        boolean full = s.path("items").size() >= s.path("max").asInt();
        body.add(HostPages.words(HostWindow.named("shelf.about", text(t, "about")) + " " + HostWindow.named(full ? "shelf.full" : "shelf.room", t.path("room").path(full ? 1 : 0).asText()), true), "wmin 0, gaptop 4");
        String core = p.core(text(w.st, "core")) + " " + text(w.st, "mc");
        final String now = text(s, "now").isEmpty() ? core : text(s, "now");
        body.add(HostPages.item(HostSkin.picture("home", 32), now, (now.equals(core) ? "" : core + ", ") + HostWindow.named("shelf.now", text(t, "now")), null));
        for (final JsonNode i : s.path("items")) {
            String kind = p.core(text(i, "core")) + " " + text(i, "mc");
            final String name = text(i, "name").isEmpty() ? kind : text(i, "name");
            StringBuilder about = new StringBuilder(name.equals(kind) ? "" : kind + ", ");
            for (String k : new String[]{"mods", "plugins"}) if (i.path(k).asInt() > 0) about.append(HostWindow.named("shelf." + k, text(t, k).replace("%s", text(i, k)), text(i, k))).append(", ");
            about.append(HostPages.size(i.path("size").asLong())).append(", ").append(since(text(t, "since"), i.path("ts").asLong()));
            JButton back = w.button(HostWindow.named("shelf.back", text(t, "back")), true, () -> move(i, "swap", HostWindow.named("shelf.backAsk", text(t, "backAsk").replace("%s", name), name),
                    HostWindow.named("shelf.backAbout", text(t, "backAbout").replace("%s", now), now), HostWindow.named("shelf.back", text(t, "back")), false));
            JButton off = w.button(HostWindow.named("shelf.off", text(t, "off")), false, () -> move(i, "off", HostWindow.named("shelf.offAsk", text(t, "offAsk").replace("%s", name), name),
                    HostWindow.named("shelf.offAbout", text(t, "offAbout")), HostWindow.named("shelf.off", text(t, "off")), true));
            back.setEnabled(w.jobs.isEmpty());
            off.setEnabled(w.jobs.isEmpty());
            body.add(HostPages.item(HostSkin.picture("box", 32), name, about.toString(), null, back, off));
        }
    }

    /** «На полиці з 26 грудня»: мовою лаунчера, як і решта рядка. */
    private static String since(String own, long ts) {
        String day = new java.text.SimpleDateFormat("d MMMM", com.skcraft.launcher.util.SharedLocale.getLocale()).format(new java.util.Date(ts));
        return HostWindow.named("shelf.since", own.replace("%s", day), day);
    }

    private void move(JsonNode i, String to, String title, String about, String yes, boolean danger) {
        if (w.ask(title, DockUi.fixed(HostPages.words(about, true), 430), danger, yes) == 0) w.send("/copies/" + to, HostWindow.q().put("copy", i.path("id").asLong()), null);
    }

    /** Плитка «Про сервер»: значок, назва і під нею значення. */
    static JPanel fact(String icon, String name, String value) {
        JPanel one = new HostSkin.Fill(Mig.of("insets 9 12 10 12, gap 12 0, wrap 2, fillx", "[][0:0:,grow,fill]", ""), HostSkin.CARD, HostSkin.LINE, false);
        one.add(HostSkin.picture(icon, 28), "spany 2, aligny center");
        one.add(HostSkin.label(name, 12.5f, false, HostSkin.SOFT), "wmin 0");
        one.add(HostSkin.label(value, 15f, true, HostSkin.INK), "wmin 0");
        return one;
    }

    private void about(JPanel body) {
        JsonNode t = w.ui.path("core"), f = t.path("facts"), l = w.st.path("limits"), d = p.get("core");
        HostPages.section(body, HostWindow.named("about", text(t, "title")));
        HostSkin.Flow row = new HostSkin.Flow(200, 10, 10);
        String core = text(w.st, "core"), build = text(w.st, "build");
        boolean numbered = core.matches("paper|purpur|mohist|youer");
        String made = build.isEmpty() || build.equals("-") ? "" : numbered ? text(t, "builds").replace("%s", build) : build;
        JsonNode z = w.ui.path("sleep");
        int after = w.st.path("sleeps").asInt();
        String sleep = !w.ui.path("open").asBoolean() || !w.ui.path("gate").asBoolean() ? ""
                : after > 0 ? HostWindow.named("sleepAfter", text(z, "after").replace("%s", "" + after), after) : HostWindow.named("sleepNever", text(z, "never"));
        String[][] all = {{"globe", "mc", text(w.st, "mc")}, {"box", "core", p.core(core)}, {"wrench", "build", made},
                {"gauge", "mem", l.path("mem").asLong() > 0 ? HostPages.size(l.path("mem").asLong()) : ""},
                {"chest", "disk", l.path("disk").asLong() > 0 ? HostPages.size(l.path("disk").asLong()) : ""}, {"moon", "sleep", sleep}};
        for (String[] x : all) {
            if (x[2].isEmpty()) continue;
            row.add(fact(x[0], HostWindow.named("fact." + x[1], x[1].equals("sleep") ? text(z, "fact") : text(f, x[1])), x[2]));
        }
        body.add(row, "gaptop 8");
        String next = d == null ? "" : text(d, "next"), fresh = d == null ? "" : text(d, "fresh");
        String news = !next.isEmpty() ? HostWindow.named("coreNext", text(t, "next").replace("%s", next), next)
                : !fresh.isEmpty() ? HostWindow.named("coreFresh", text(t, "fresh").replace("%s", numbered ? text(t, "builds").replace("%s", fresh) : fresh), fresh) : "";
        // своя збірка переноситься тут, а інше ядро чи версія обираються на сайті: там видно, що станеться з плагінами і світом
        List<JComponent> right = new ArrayList<JComponent>();
        final JButton b = new HostSkin.Block(HostWindow.named("coreChange", text(t, "change")), news.isEmpty() ? HostSkin.Kind.FACE : HostSkin.Kind.LINK, false);
        b.addActionListener(e -> w.rebuildMenu(b));
        if (!news.isEmpty()) {
            final JButton up = new HostSkin.Block(!next.isEmpty() ? HostWindow.named("coreTo", text(t, "updateTo").replace("%s", next), next) : HostWindow.named("coreUpdate", text(t, "updateCore")), HostSkin.Kind.MAIN, false);
            up.addActionListener(e -> w.site(up, HostWindow.HOME));
            right.add(up);
        }
        right.add(b);
        body.add(HostPages.line(news, right), "gaptop 10");
    }

    // ------------------------------------------------------------------ перші кроки

    private void steps(JPanel body, JsonNode t) {
        if (t.path("items").size() == 0 || LauncherPrefs.getString(STEPS + w.sid, "").equals("off")) return;
        boolean any = w.st.path("types").size() > 0;
        final String type = HostPages.has(w.st.path("types"), "plugin") ? "plugin" : "mod";
        JsonNode have = any ? p.get("addons:" + type) : null, players = p.get("players"), copies = p.get("copies");
        if (any && have == null || players == null || copies == null) return;
        Set<String> ok = new HashSet<String>();
        if (text(w.st, "state").equals("running") || w.st.path("asleep").asBoolean() || w.st.path("booted").asBoolean()) ok.add("start");
        // вхід з паролем додає сервіс, а не гравець
        boolean own = false;
        if (any) for (JsonNode x : have.path("items")) own |= !text(x, "title").matches("(?i)(authme|easyauth).*");
        if (!any || own) Collections.addAll(ok, "plugin", "mod");
        if (players.path("items").size() > 1) ok.add("invite");
        if (copies.path("items").size() > 0) ok.add("copy");
        List<JsonNode> list = new ArrayList<JsonNode>();
        int ready = 0;
        for (JsonNode x : t.path("items")) {
            if (x.has("type") && !text(x, "type").equals(type)) continue;
            list.add(x);
            if (ok.contains(text(x, "id"))) ready++;
        }
        if (ready == list.size()) return;
        final String id = w.sid;
        JButton hide = new HostSkin.Block(HostWindow.named("steps.hide", text(t, "hide")), HostSkin.Kind.LINK, false);
        hide.addActionListener(e -> {
            LauncherPrefs.set(STEPS + id, "off");
            w.draw();
        });
        HostPages.section(body, HostWindow.named("steps.title", text(t, "title")), HostSkin.label(tr("of", ready, list.size()), 12.5f, false, HostSkin.SOFT), hide);
        body.add(new HostSkin.Bar(6, ready / (double) list.size()), "gaptop 8, h 6!");
        boolean first = true;
        for (final JsonNode x : list) {
            String sid = text(x, "id"), name = HostWindow.named("step." + sid, text(x, "name"));
            boolean is = ok.contains(sid), now = !is && first;
            if (now) first = false;
            HostSkin.Fill r = new HostSkin.Fill(Mig.of("insets 8 10 8 10, gap 10 0, fillx", "[]10[0:0:,grow,fill][]", ""), now ? HostSkin.GREEN_BG : null, null, false);
            r.add(HostSkin.picture(is ? "check" : text(x, "icon"), 24));
            JPanel n = new JPanel(Mig.of("insets 0, wrap 1, gap 0 1, fillx", "[0:0:,grow,fill]", ""));
            n.setOpaque(false);
            n.add(is ? HostSkin.text(name, 13.5f, HostSkin.SOFT) : HostSkin.bold(name, 13.5f), "wmin 0");
            if (!is) n.add(HostSkin.text(HostWindow.named("step." + sid + ".about", text(x, "about")), 12.5f, HostSkin.SOFT), "wmin 0");
            r.add(n, "wmin 0");
            Runnable run = sid.equals("invite") ? this::invite : sid.equals("copy") ? () -> w.send("/copies/make", null, null)
                    : sid.equals("plugin") ? () -> p.starter("plugin", "friends") : sid.equals("mod") ? () -> p.starter("mod", null) : null;
            if (!is && run != null && x.has("button")) {
                String action = text(x, "button");
                JButton b = w.button(HostWindow.named("step." + sid + ".do", w.ui.path("actions").path(action).asText(action)), now, run);
                b.setEnabled(w.jobs.isEmpty());
                r.add(b);
            }
            body.add(r, "gaptop " + (now ? 6 : 2));
        }
    }

    // ------------------------------------------------------------------ навантаження

    private void load(JPanel body, JsonNode t) {
        body.add(HostSkin.line(1), "gaptop 18, h 1!");
        JPanel r = new JPanel(Mig.of("insets 0, gap 10, fillx", "[][0:0:,grow,fill][]", ""));
        r.setOpaque(false);
        r.add(moodIcon = new JLabel());
        r.add(mood = HostSkin.label(" ", 13.5f, true, HostSkin.INK), "wmin 0");
        moodIs = "";
        JButton more = new HostSkin.Block(tr(load ? "less" : "details"), HostSkin.Kind.LINK, false);
        more.addActionListener(e -> {
            load = !load;
            w.draw();
        });
        r.add(more);
        body.add(r, "gaptop 12");
        for (int i = 0; i < 3; i++) bars[i] = null;
        if (load) {
            JPanel m = HostPages.flow("[0:0:,grow,fill,sg m]18[0:0:,grow,fill,sg m]18[0:0:,grow,fill,sg m]");
            String[] k = {"mem", "cpu", "disk"};
            for (int i = 0; i < 3; i++) {
                JPanel one = new JPanel(Mig.of("insets 0, wrap 1, gap 0 4, fillx", "[0:0:,grow,fill]", ""));
                one.setOpaque(false);
                one.add(HostSkin.text(HostWindow.named(k[i], text(t.path("facts").path(k[i]), "name")), 12.5f, HostSkin.SOFT), "wmin 0");
                one.add(facts[i] = HostSkin.label(" ", 14f, true, HostSkin.INK), "wmin 0");
                one.add(bars[i] = new HostSkin.Bar(10, 0), "h 10!");
                one.add(HostSkin.text(HostWindow.named("hint." + k[i], text(t.path("facts").path(k[i]), "hint")), 12f, HostSkin.SOFT), "wmin 0");
                m.add(one, "wmin 0, aligny top");
            }
            body.add(m, "gaptop 10");
        }
        stats();
    }

    /** Нові числа без перемальовування сторінки. */
    void stats() {
        if (mood == null || !mood.isShowing() && mood.getParent() == null || w.st == null) return;
        JsonNode v = w.st.path("stats"), l = w.st.path("limits"), t = w.ui.path("home").path("load");
        String[] k = {"mem", "cpu", "disk"};
        double[] part = new double[3];
        for (int i = 0; i < 3; i++) part[i] = v.path(k[i]).asDouble() / Math.max(1, l.path(k[i]).asDouble());
        String is = part[2] > .9 ? "disk" : part[1] > .9 ? "cpu" : "good";
        if (!is.equals(moodIs)) {
            moodIs = is;
            mood.setText(HostWindow.named("load." + is, text(t.path(is), "text")));
            moodIcon.setIcon(new HostSkin.Pixel(text(t.path(is), "icon"), 24));
        }
        for (int i = 0; i < 3; i++) {
            if (bars[i] == null) continue;
            String s = i == 1 ? Math.round(100 * Math.min(1, part[i])) + "%" : tr("of", HostPages.size(v.path(k[i]).asLong()), HostPages.size(l.path(k[i]).asLong()));
            bars[i].part(part[i]);
            if (!s.equals(facts[i].getText())) facts[i].setText(s);
        }
    }

    // ------------------------------------------------------------------ «Напиши, що хочеш»

    /** Один крок бажання: що станеться і чим це зробити; {@code run} null: лише пояснення. */
    private static final class Step {
        String title = "", icon = "wand", note = "", button = "";
        Runnable run;
        /** Дія сама скаже, коли вийшло: до того кнопка лишається. */
        boolean later;
    }

    private void want(JPanel body) {
        final JsonNode t = w.ui.path("wish");
        if (!t.isObject()) return;
        HostPages.section(body, HostWindow.named("want", text(t, "title")));
        JTextField f = p.field("want", text(t, "place"), () -> {
            if (typing != null) typing.stop();
            typing = new Timer(400, e -> ask(p.typed("want"), false));
            typing.setRepeats(false);
            typing.start();
        });
        f.addActionListener(e -> ask(p.typed("want"), false));
        f.setFont(HostSkin.font(14.5f, false));
        body.add(f, "h 44!, gaptop 8");
        if (p.typed("want").length() < 2) {
            HostSkin.Flow tries = new HostSkin.Flow(0, 10, 0);
            String type = w.st.path("types").path(0).asText("none");
            for (final JsonNode x : t.path("tries").path(type)) {
                HostSkin.Block b = new HostSkin.Block(x.asText(), HostSkin.Kind.LINK, false); b.setHorizontalAlignment(SwingConstants.LEFT);
                b.setFont(HostSkin.font(12.5f, false));
                b.addActionListener(e -> {
                    w.typed.put("want", x.asText());
                    ask(x.asText(), false);
                    w.draw();
                });
                tries.add(b);
            }
            body.add(tries, "gaptop 6");
            return;
        }
        if (refused != null) {
            body.add(HostSkin.text(refused, 13f, HostSkin.SOFT), "wmin 0, gaptop 10");
            return;
        }
        if (found == null) {
            if (asking) body.add(HostSkin.text(tr("searching"), 13f, HostSkin.SOFT), "wmin 0, gaptop 10");
            return;
        }
        JsonNode cards = found.path("cards");
        if (cards.size() == 0 || wrong) {
            List<JButton> b = new ArrayList<JButton>();
            if (w.st.path("types").size() > 0) b.add(w.button(text(t, "find").replace("%s", asked), false, () -> {
                if (!wrong) said("none");
                p.search(asked, "");
            }));
            b.add(w.button(text(t, "ask"), false, () -> {
                if (!wrong) said("none");
                w.go(HostWindow.CHAT);
            }));
            body.add(HostPages.note(HostSkin.FACE, "wand", text(t, "none"), text(t, "noneHint"), b.toArray(new JButton[0])), "gaptop 12");
            return;
        }
        boolean many = found.path("many").asBoolean(), sure = found.path("sure").asBoolean();
        if (!sure && !many) body.add(HostSkin.label(text(t, "guess"), 13.5f, true, HostSkin.INK), "gaptop 12");
        int n = 0;
        for (JsonNode c : cards) {
            boolean best = many || sure && n == 0;
            if (n == 1 && sure && !many) body.add(HostSkin.label(text(t, "more"), 12.5f, false, HostSkin.SOFT), "gaptop 12");
            card(body, c, best);
            n++;
        }
        JButton no = new HostSkin.Block(text(t, "wrong"), HostSkin.Kind.LINK, false);
        no.addActionListener(e -> {
            said("none");
            wrong = true;
            w.say(text(t, "thanks"), false);
            w.draw();
        });
        body.add(no, "growx 0, alignx right, gaptop 8");
    }

    private void ask(final String text, final boolean keep) {
        if (typing != null) typing.stop();
        if (text.length() < 2) {
            asked = "";
            found = null;
            refused = null;
            w.draw();
            return;
        }
        if (text.equals(asked) && !keep) return;
        asked = text;
        asking = true;
        final String id = w.sid;
        CommunityDock.background(() -> HostApi.post("/api/servers/" + id + "/wish", HostWindow.q().put("text", text)), n -> got(id, text, n, null, keep),
                e -> got(id, text, null, HostWindow.failText(e), keep));
    }

    private void got(String id, String text, JsonNode n, String bad, boolean keep) {
        if (!id.equals(w.sid) || !text.equals(asked)) return;
        asking = wrong = false;
        found = n;
        refused = bad;
        if (!keep) done.clear();
        if (w.page.equals(HostWindow.HOME)) w.draw();
    }

    /** Що підійшло, а що ні: за цим видно, чого бракує словнику. */
    private void said(String got) {
        final String id = w.sid, text = asked;
        CommunityDock.background(() -> HostApi.post("/api/servers/" + id + "/wish", HostWindow.q().put("text", text).put("got", got)), n -> {
        }, e -> {
        });
    }

    private void card(JPanel body, final JsonNode c, boolean best) {
        List<Step> steps = new ArrayList<Step>();
        List<String> keys = new ArrayList<String>();
        int i = 0;
        for (JsonNode s : c.path("steps")) {
            String key = text(c, "id") + text(s, "value") + i++;
            Step v = step(s, c, key);
            if (v == null) continue;
            steps.add(v);
            keys.add(key);
        }
        if (steps.isEmpty()) return;
        Step one = steps.get(0);
        String title = text(c, "say").isEmpty() ? one.title : text(c, "say");
        String note = !text(c, "text").isEmpty() ? text(c, "text").replace("%address%", text(w.st, "address")).replace("%version%", text(w.st, "mc")).replace("%core%", p.core(text(w.st, "core")))
                : steps.size() == 1 ? one.note : "";
        List<JComponent> right = new ArrayList<JComponent>();
        for (int k = 0; k < steps.size(); k++) {
            final Step v = steps.get(k);
            final String key = keys.get(k);
            if (done.containsKey(key)) {
                right.add(HostSkin.label(tr("ready"), 12.5f, true, HostSkin.GREEN_INK));
                final Runnable back = done.get(key);
                if (back != null) {
                    JButton b = new HostSkin.Block(text(w.ui.path("wish"), "undo"), HostSkin.Kind.LINK, false);
                    b.addActionListener(e -> back.run());
                    right.add(b);
                }
            } else if (v.run != null) right.add(w.button(v.button, k == 0 && best, () -> {
                v.run.run();
                if (!v.later) {
                    said(text(c, "id"));
                    if (w.page.equals(HostWindow.HOME)) finished(key, null);
                }
            }));
        }
        HostSkin.Fill r = new HostSkin.Fill(Mig.of("insets 10 12 10 12, gap 12 0, fillx", "[][0:0:,grow,fill][]", ""), best ? HostSkin.GREEN_BG : null, null, false);
        r.add(HostSkin.picture(one.icon.isEmpty() ? "wand" : one.icon, 32));
        JPanel m = new JPanel(Mig.of("insets 0, wrap 1, gap 0 1, fillx", "[0:0:,grow,fill]", ""));
        m.setOpaque(false);
        m.add(HostSkin.bold(title, 13.5f), "wmin 0");
        if (!note.isEmpty()) m.add(HostSkin.text(note, 12.5f, HostSkin.SOFT), "wmin 0");
        r.add(m, "wmin 0");
        JPanel row = new JPanel(Mig.of("insets 0, gap 6", "", ""));
        row.setOpaque(false);
        for (JComponent b : right) row.add(b);
        r.add(row);
        body.add(r, "gaptop 8");
    }

    private void finished(String key, Runnable back) {
        done.put(key, back);
        w.draw();
    }

    private JsonNode of(String list, String id) {
        for (JsonNode x : w.ui.path(list)) if (text(x, "id").equals(id) || text(x, "key").equals(id)) return x;
        return null;
    }

    private Step step(final JsonNode s, final JsonNode c, final String key) {
        final JsonNode t = w.ui.path("wish"), names = t.path("names");
        final Step v = new Step();
        v.title = text(c, "say");
        v.button = text(t, "do");
        final String state = text(w.st, "state"), what = text(s, "do"), to = text(s, "to");
        switch (what) {
            case "set": {
                final JsonNode d = of("settings", text(s, "key"));
                if (d == null) return null;
                v.title = text(d, "name");
                v.icon = text(d, "icon");
                v.note = text(d, "hint");
                if (s.path("hidden").asBoolean()) {
                    v.note = text(t, state.equals("running") ? "hidden" : "offRule");
                    if (state.equals("offline")) start(v);
                    return v;
                }
                if (!s.has("value")) {
                    v.button = text(t, "change");
                    v.later = true;
                    v.run = () -> {
                        w.typed.put("setting", text(d, "name"));
                        w.go("settings");
                    };
                    return v;
                }
                String value = text(s, "value");
                boolean bool = text(d, "type").equals("bool");
                if (bool) v.title += ": " + HostPages.said(d, value);
                if (s.path("already").asBoolean()) {
                    v.note = text(t, "already") + ": " + HostPages.said(d, value);
                    return v;
                }
                if (!bool) v.note = HostPages.said(d, text(s, "was")) + " → " + HostPages.said(d, value);
                v.button = bool ? w.ui.path("actions").path(value.equals("true") ? "on" : "off").asText() : text(t, "set");
                v.later = true;
                v.run = () -> {
                    if (!text(d, "confirm").isEmpty() && w.ask(text(d, "confirm"), null, false, tr("understood")) != 0) return;
                    store(text(s, "key"), value, () -> {
                        said(text(c, "id"));
                        finished(key, () -> store(text(s, "key"), text(s, "was"), () -> {
                            done.remove(key);
                            ask(asked, true);
                        }));
                    });
                };
                return v;
            }
            case "act":
            case "world": {
                final JsonNode a = of(what.equals("act") ? "playerActs" : "worldActs", text(s, "id"));
                if (a == null) return null;
                String value = text(s, "value"), shown = value.isEmpty() ? "" : p.shown(a, s), who = text(s, "nick").equals(HostPages.ALL) ? text(w.ui.path("admin"), "all") : text(s, "nick");
                StringBuilder b = new StringBuilder(shown);
                if (s.path("count").asInt() > 1) b.append(b.length() > 0 ? ", " : "").append(s.path("count").asInt()).append(" ").append(tr("pieces"));
                if (!who.isEmpty()) b.append(b.length() > 0 ? ", " : "").append(who);
                v.title = text(a, "name") + (b.length() > 0 ? " - " + b : "");
                v.icon = text(a, "icon");
                JsonNode need = s.path("needs");
                if (need.isObject()) return needs(v, need, c, key);
                if (!state.equals("running")) {
                    v.note = text(t, "off");
                    if (state.equals("offline")) start(v);
                    return v;
                }
                v.later = true;
                v.run = () -> {
                    String nick = what.equals("world") ? null : text(s, "nick").isEmpty() ? p.who(a) : text(s, "nick");
                    if (nick == null && !what.equals("world")) return;
                    p.act(a, nick, s, () -> {
                        said(text(c, "id"));
                        finished(key, null);
                    });
                };
                return v;
            }
            case "addon": {
                String type = text(s, "type");
                v.title = text(s, "name");
                v.icon = type.equals("mod") ? "mods" : "plugins";
                v.note = text(c, "text");
                v.later = true;
                if (s.path("have").asBoolean()) {
                    v.note = text(t, "installed");
                    v.button = text(t, "open");
                    v.run = () -> {
                        p.tab(type + "s", "have");
                        w.go(type + "s");
                    };
                } else if (s.path("core").asBoolean()) {
                    v.note = text(t, "core");
                    v.button = text(names, "core");
                    v.run = () -> w.site(null, HostWindow.HOME);
                } else {
                    final ObjectNode q = HostWindow.q().put("type", type).put("source", "modrinth").put("project", text(s, "project")).put("title", text(s, "name")).put("when", "later");
                    v.button = tr("install");
                    v.run = () -> w.send("/addons/install", q, n -> {
                        said(text(c, "id"));
                        finished(key, null);
                    });
                }
                return v;
            }
            case "preset": {
                JsonNode x = of("presets", to);
                if (x == null) return null;
                v.title = text(x, "name");
                v.icon = text(x, "icon");
                v.note = text(x, "hint");
                v.button = text(t, "open");
                v.later = true;
                v.run = () -> p.preset(x);
                return v;
            }
            case "page": {
                String[] at = to.split("/");
                String type = w.st.path("types").path(0).asText();
                if (at[0].equals("home") || at[0].equals("addons") && type.isEmpty()) return null;
                final String page = at[0].equals("addons") ? type + "s" : at[0], tab = at[0].equals("addons") ? "have" : at.length > 1 ? at[1] : null;
                for (JsonNode x : w.ui.path("pages")) if (text(x, "id").equals(page)) v.icon = text(x, "icon");
                v.button = names.path("page:" + to).asText(text(t, "open"));
                v.later = true;
                v.run = () -> {
                    if (tab != null) p.tab(page, tab);
                    w.go(page);
                };
                return v;
            }
            case "power": {
                boolean off = state.equals("offline");
                v.icon = to.equals("start") ? "play" : to.equals("stop") ? "stop" : "again";
                v.button = names.path("power:" + to).asText();
                if (to.equals("start") != off) return v;
                v.run = () -> {
                    if (to.equals("stop")) w.power("stop", "now");
                    else w.boot(to, "now");
                };
                return v;
            }
            case "pack":
                v.icon = w.st.path("types").path(0).asText("plugin") + "s";
                v.button = w.ui.path("actions").path(v.icon.equals("mods") ? "pickMods" : "pick").asText();
                v.later = true;
                v.run = () -> p.starter(w.st.path("types").path(0).asText("plugin"), to);
                return v;
            case "find":
                if (w.st.path("types").size() == 0) return null;
                v.icon = "plugins";
                v.button = text(names, "find");
                if (v.title.isEmpty()) v.title = text(s, "instead").isEmpty() ? text(t, "find").replace("%s", text(s, "q")) : text(t, "alike");
                if (!text(s, "instead").isEmpty()) v.note = text(t, "instead").replace("%s", text(s, "instead"));
                v.later = true;
                v.run = () -> p.search(text(s, "q"), text(s, "cat"));
                return v;
            case "invite":
            case "copy":
            case "rename":
            case "support":
                v.icon = what.equals("invite") ? "invite" : what.equals("copy") ? "backup" : what.equals("rename") ? "pencil" : "talk";
                v.button = text(names, what);
                v.later = what.equals("rename") || what.equals("support");
                v.run = what.equals("invite") ? this::invite : what.equals("copy") ? () -> w.send("/copies/make", null, null) : what.equals("rename") ? this::rename : () -> w.go(HostWindow.CHAT);
                return v;
            case "conf": {
                JsonNode d = s.path("def"), need = s.path("needs");
                v.title = text(d, "name");
                v.icon = "settings";
                v.note = text(t.path("conf"), "plugin").replace("%s", text(s, "plugin"));
                if (need.isObject()) return needs(v, need, c, key);
                v.button = tr("site");
                v.later = true;
                v.run = () -> w.site(null, (text(s, "file").startsWith("plugins/") ? "plugins" : "mods") + "/conf");
                return v;
            }
            default: // версія, класична панель; незнайоме цій версії лаунчера відкриває сайт
                if (what.isEmpty() || v.title.isEmpty()) return null;
                v.icon = what.equals("core") ? "again" : "classic";
                v.button = names.path(what).asText(tr("site"));
                v.later = true;
                v.run = what.equals("classic") ? () -> w.classic(null) : () -> w.site(null, HostWindow.HOME);
                return v;
        }
    }

    /** Дії бракує плагіна: кнопка встановлює його, а назва лишається від самого бажання. */
    private Step needs(Step v, JsonNode need, JsonNode c, String key) {
        JsonNode t = w.ui.path("wish");
        if (need.path("gone").asBoolean()) {
            v.note = text(t, "gone").replace("%s", text(need, "name"));
            return v;
        }
        if (text(need, "name").isEmpty()) return null;
        Step o = step(need, c, key);
        if (o == null) return null;
        o.title = v.title;
        o.note = text(t, "needs").replace("%s", text(need, "name")) + (need.path("core").asBoolean() ? ". " + text(t, "core") : "");
        return o;
    }

    private void start(Step v) {
        v.button = tr("start");
        v.later = true;
        v.run = () -> w.boot("start", "now");
    }

    /** Одне налаштування, не чіпаючи незбережених змін на сторінці. Щойно змінені кимось перечитуються, і запис повторюється. */
    private void store(final String key, final String value, final Runnable ok) {
        final String id = w.sid, at = "/api/servers/" + id + "/settings";
        w.run(() -> {
            for (int i = 0; ; i++) {
                ObjectNode q = HostWindow.q();
                q.set("rev", HostApi.get(at).path("rev"));
                q.putObject("values").put(key, value);
                try {
                    return HostApi.post(at, q);
                } catch (ServerMaker.Refused e) {
                    if (e.code != 409 || i > 0) throw e;
                }
            }
        }, n -> {
            if (!id.equals(w.sid)) return;
            w.data.put("settings", n);
            boolean later = false;
            for (JsonNode i : n.path("items")) later |= text(i, "key").equals(key) && i.path("waits").asBoolean();
            w.say(tr(later ? "savedLater" : "saved"), false);
            ok.run();
        });
    }
}
