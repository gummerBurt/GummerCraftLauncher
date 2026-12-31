/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.vanilla.VanillaDefaults;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.manage.WorldImport;
import com.gummer.launcher.manage.WorldToServer;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.SavedSession;
import com.skcraft.launcher.auth.UserType;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.List;

import static com.gummer.launcher.dialog.KidUi.*;

/**
 * 24.12.2026 (гаммер: «на будь-якій збірці гравець в два кліка робить сервер. Прямо з лаунчера»): вікно «Сервер зі
 * збірки». Усе вже заповнено, залишається «Створити сервер». Робота йде в {@link ServerMaker.Job} і без цього вікна,
 * тож його можна закрити і відкрити знову з меню збірки.
 *
 * <p>26.12.2026 (гаммер: «він має могти можливість зробити сервер зі збірки. Не новий, а саме в цей один слот»): збірку
 * можна перенести на сервер, який вже є.</p>
 */
public final class ServerMakeDialog {

    private final Launcher launcher;
    private final Instance instance;
    private final JDialog d;
    private final JPanel root = new JPanel(new BorderLayout());
    private final LookTheme.Palette pal = LookTheme.palette();
    /** Сервер, зі сторінки якого відкрито вікно, або порожньо. */
    private final String only;
    /** Чистий сервер, на який стане збірка: тариф у нього вже є. null: створюється новий. */
    private final com.fasterxml.jackson.databind.JsonNode slot;
    /** Світи цієї збірки, які можна взяти на сервер. */
    private List<WorldToServer.World> worlds = java.util.Collections.emptyList();
    private List<String> newer = java.util.Collections.emptyList();
    private Runnable onJob;
    private ServerMaker.Job watched;

    private static String tr(String key, Object... args) {
        // без аргументів рядок не йде через MessageFormat, і апострофи в ньому звичайні
        return args.length == 0 ? SharedLocale.tr("myServer." + key) : SharedLocale.tr("myServer." + key, args);
    }

    /**
     * Пункт меню збірки. З 31.12.2026 його бачать і ті, хто сервера ще не має: клік відкриває «Мій сервер» ({@link HostShow}),
     * де видно, що це і скільки коштує. Немає пункту, лише якщо зі збірки сервера не зробити.
     */
    static void menu(final Window owner, final Launcher launcher, JPopupMenu m, final Instance in, Icon icon) {
        if (!in.isInstalled() || FriendPlay.availability(in) == FriendPlay.Availability.LOCKED) return;
        JMenuItem it = new JMenuItem(tr(ServerMaker.available(in) && !ServerMaker.mayMake() ? "reMenu" : "menu"), icon);
        it.addActionListener(e -> {
            if (ServerMaker.available(in)) open(owner, launcher, in);
            else HostShow.openAny(owner);
        });
        m.add(it);
    }

    static void open(Window owner, Launcher launcher, Instance in) {
        open(owner, launcher, in, "");
    }

    /** 31.12.2026: збірка на чистий сервер, який гравцю видали. {@code slot}: один зі {@link ServerMaker#slots}. */
    static void open(Window owner, Launcher launcher, Instance in, com.fasterxml.jackson.databind.JsonNode slot) {
        new ServerMakeDialog(owner, launcher, in, "", slot).show();
    }

    /** @param server перезібрати саме цей сервер, або порожньо: вибір у вікні */
    static void open(Window owner, Launcher launcher, Instance in, String server) {
        new ServerMakeDialog(owner, launcher, in, server).show();
    }

    ServerMakeDialog(Window owner, Launcher launcher, Instance in) {
        this(owner, launcher, in, "");
    }

    ServerMakeDialog(Window owner, Launcher launcher, Instance in, String server) {
        this(owner, launcher, in, server, null);
    }

    private ServerMakeDialog(Window owner, Launcher launcher, Instance in, String server, com.fasterxml.jackson.databind.JsonNode slot) {
        // відкрили з меню збірки, а не зі сторінки сервера: виданий чистий сервер теж місце для неї
        java.util.List<com.fasterxml.jackson.databind.JsonNode> given = slot != null || !server.isEmpty() || ServerMaker.mayMake()
                ? java.util.Collections.<com.fasterxml.jackson.databind.JsonNode>emptyList() : ServerMaker.slots();
        this.slot = slot != null ? slot : given.isEmpty() ? null : given.get(0);
        this.launcher = launcher;
        this.instance = in;
        this.only = server;
        d = new com.gummer.launcher.look.SizedDialog(owner, tr("title"), Dialog.ModalityType.MODELESS); // 29.12.2026: сервер збирається довго, лаунчер поруч працює
        DockUi.single(d, tr("title"));
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                unwatch();
            }
        });
        ServerMaker.finished = j -> SwingUtilities.invokeLater(() -> tell(launcher, j));
        ServerMaker.Job j = ServerMaker.current();
        put(j != null ? jobPage(j) : loading());
        d.setContentPane(root);
        LookUi.decorate(d, owner);
        d.setMinimumSize(new Dimension(560, 10));
        refit(d);
        if (j == null) load();
    }

    void show() {
        d.setVisible(true);
    }

    /** Для проби вигляду. */
    JDialog dialog() {
        return d;
    }

    private void put(JPanel page) {
        root.removeAll();
        root.setOpaque(false);
        root.add(page);
    }

    private void go(JPanel page) {
        put(page);
        refit(d);
    }

    // ------------------------------------------------------------------ сторінки

    private JPanel loading() {
        JPanel p = column();
        p.add(header(FunIcon.Kind.ROCKET, tr("askTitle"), tr("loading")));
        JProgressBar b = new JProgressBar();
        b.setIndeterminate(true);
        p.add(b, "h 8!, gaptop 6");
        return p;
    }

    /** Моди рахуються з диска, а розпочате до перезапуску лаунчера питається в сервісу: обидва не в потоці вікна. */
    private void load() {
        new SwingWorker<Object[], Void>() {
            @Override
            protected Object[] doInBackground() throws Exception {
                ServerMaker.Job j = ServerMaker.resume();
                if (j != null) return new Object[]{j, null, null, null, null};
                ServerMaker.Fit fit = ServerMaker.fit(instance);
                return new Object[]{null, fit, fit.core == null ? null : ServerMaker.places(only), fit.core == null ? null : WorldToServer.list(instance, fit.mc),
                        fit.core == null ? null : WorldToServer.newer(instance, fit.mc)};
            }

            @Override
            protected void done() {
                Object[] r;
                try {
                    r = get();
                } catch (Exception e) {
                    if (d.isDisplayable()) go(offPage());
                    return;
                }
                if (!d.isDisplayable()) return;
                if (r[3] != null) worlds = worlds(r[3]);
                if (r[4] != null) newer = names(r[4]);
                if (r[0] != null) go(jobPage((ServerMaker.Job) r[0]));
                else go(askPage((ServerMaker.Fit) r[1], places(r[2])));
            }
        }.execute();
    }

    @SuppressWarnings("unchecked")
    private static List<ServerMaker.Place> places(Object o) {
        return o == null ? java.util.Collections.<ServerMaker.Place>emptyList() : (List<ServerMaker.Place>) o;
    }

    @SuppressWarnings("unchecked")
    private static List<WorldToServer.World> worlds(Object o) {
        return (List<WorldToServer.World>) o;
    }

    @SuppressWarnings("unchecked")
    private static List<String> names(Object o) {
        return (List<String>) o;
    }

    private void newerRow(JPanel p, String mc) {
        if (newer.isEmpty()) return;
        String all = newer.stream().limit(3).map(ServerMakeDialog::cut).collect(java.util.stream.Collectors.joining("», «", "«", "»")) + (newer.size() > 3 ? "..." : "");
        p.add(tipRow(FunIcon.Kind.CONFUSED, tr(newer.size() == 1 ? "worldNewer" : "worldsNewer", all, mc)));
    }

    private static String cut(String t) {
        return t.length() > 28 ? t.substring(0, 27).trim() + "..." : t;
    }

    private static String worldName(WorldToServer.World w) {
        return tr("worldMine", cut(w.title), HostPages.size(w.size));
    }

    /** Чи можна взяти цей світ просто зараз. Ні: каже чому і повертає false. */
    /** {@code top}: скільки дає найбільший з тарифів, які ще можна обрати, 0 коли обирати нема з чого. */
    private boolean ready(WorldToServer.World w, long room, long top) {
        if (w == null) return true;
        String why = WorldImport.isOpen(w.dir) ? tr("worldOpen") : w.size > room ? tr(top <= 0 ? "worldBigHere" : w.size > top ? "worldMax" : "worldBig", w.title, HostPages.size(w.size), HostPages.size(room)) : null;
        if (why == null) return true;
        com.gummer.launcher.look.Toast.showIn(d.getRootPane(), com.gummer.launcher.popup.Notification.Type.WARNING, why, null);
        return false;
    }

    /** Сервіс не відповів: без списку серверів вікно могло б створити новий там, де гравець хотів змінити свій. */
    private JPanel offPage() {
        JPanel p = column();
        p.add(header(FunIcon.Kind.CONFUSED, tr("askTitle"), tr("network")));
        JButton again = LookUi.primary(new JButton(tr("again")));
        again.addActionListener(e -> {
            go(loading());
            load();
        });
        p.add(buttons(null, again, close()), "gaptop 8");
        return p;
    }

    JPanel askPage(final ServerMaker.Fit fit, final List<ServerMaker.Place> places) {
        // 26.12.2026: пункт зветься «Створити сервер», тому спершу новий, а не перезбирання першого зі своїх.
        if (fit == null || fit.core == null || places.isEmpty() || anew()) return newPage(fit, places);
        return rebuildPage(fit, places, places.get(0), false, null);
    }

    /** Чи є куди поставити збірку, окрім своїх серверів: новий або щойно виданий. */
    private boolean anew() {
        return only.isEmpty() && (slot != null || ServerMaker.mayMake());
    }

    /** Куди: один зі своїх серверів або новий, якщо сервіс дозволяє його створити. */
    private JComboBox<String> where(final ServerMaker.Fit fit, final List<ServerMaker.Place> places, final int at) {
        final JComboBox<String> c = new JComboBox<String>();
        for (ServerMaker.Place s : places) c.addItem(tr("whereMine", s.name));
        if (anew()) c.addItem(tr("whereNew"));
        c.setSelectedIndex(at);
        c.addActionListener(e -> {
            int i = c.getSelectedIndex();
            if (i == at || i < 0) return;
            SwingUtilities.invokeLater(() -> go(i < places.size() ? rebuildPage(fit, places, places.get(i), false, null) : newPage(fit, places)));
        });
        return c;
    }

    /**
     * {@code fresh}: теперішній світ не залишиться. {@code mine}: замість нього світ з комп'ютера, або null, коли новий.
     * Пояснення залежать від цього вибору, тому сторінка перемальовується.
     */
    private JPanel rebuildPage(final ServerMaker.Fit fit, final List<ServerMaker.Place> places, final ServerMaker.Place to, boolean fresh, final WorldToServer.World mine) {
        final boolean keeps = to.keeps(fit), anew = !keeps || fresh, shelf = to.shelves(fit, anew);
        JPanel p = column();
        p.add(header(FunIcon.Kind.WRENCH, tr("reTitle"), tr(fit.mods == 0 ? "reAboutPlain" : shelf ? "reAboutShelf" : "reAbout")));
        JPanel f = LookUi.card("insets 12 14 12 14, gap 12 8, fillx", "[][grow,fill]", "");
        f.add(label(tr("build")));
        f.add(LookUi.title(facts(fit), 13.5f), "wmin 0, wrap");
        f.add(label(tr("where")));
        JComboBox<String> where = where(fit, places, places.indexOf(to));
        if (where.getItemCount() > 1) f.add(where, "h 32!, wrap");
        else f.add(LookUi.title(to.name, 13.5f), "wmin 0, wrap");
        f.add(label(tr("world")));
        final List<WorldToServer.World> own = to.room < 0 ? java.util.Collections.<WorldToServer.World>emptyList() : worlds;
        final JComboBox<String> world = new JComboBox<String>();
        if (keeps) world.addItem(tr("worldKeep"));
        world.addItem(tr("worldFresh"));
        for (WorldToServer.World w : own) world.addItem(worldName(w));
        if (world.getItemCount() > 1) {
            final int first = keeps ? 2 : 1, now = mine != null ? first + own.indexOf(mine) : anew ? first - 1 : 0;
            world.setSelectedIndex(now);
            world.addActionListener(e -> {
                final int i = world.getSelectedIndex();
                if (i >= 0 && i != now) SwingUtilities.invokeLater(() -> go(rebuildPage(fit, places, to, i >= first - 1, i < first ? null : own.get(i - first))));
            });
            f.add(world, "h 32!, wrap");
        } else f.add(LookUi.title(tr("worldOnly", fit.mc), 13.5f), "wmin 0, wrap");
        final List<String[]> full = shelf ? to.full() : java.util.Collections.<String[]>emptyList();
        final JComboBox<String> drop = new JComboBox<String>();
        for (String[] s : full) drop.addItem(s[1]);
        if (!full.isEmpty()) {
            drop.setSelectedIndex(full.size() - 1); // найдавніша, а не щойно прибрана з сервера
            f.add(label(tr("shelfDrop")));
            f.add(drop, "h 32!");
        }
        p.add(f, "gaptop 4");

        if (mine != null) p.add(tipRow(FunIcon.Kind.HOUSE, tr("worldNote")));
        if (!keeps && world.getItemCount() > 1) p.add(tipRow(FunIcon.Kind.CONFUSED, tr("worldOld", fit.mc)));
        newerRow(p, fit.mc);
        p.add(tipRow(FunIcon.Kind.SHIELD, tr(shelf ? "reShelf" : "reSafe")));
        if (!full.isEmpty()) p.add(tipRow(FunIcon.Kind.BOX, tr("shelfFull")));
        if (!anew && fit.mods > 0) p.add(tipRow(FunIcon.Kind.CONFUSED, tr("reBlocks")));
        if (!to.fits(fit)) p.add(tipRow(FunIcon.Kind.CONFUSED, fit.mem() > most() ? tr("needHuge", gb(most())) : tr("reMem", gb(to.mem), gb(fit.mem()))));
        if (to.online > 0) p.add(tipRow(FunIcon.Kind.FRIENDS, tr("reOnline", to.online)));
        p.add(rules("reEula"), "gaptop 2");

        final JButton make = iconButton(LookUi.primary(new JButton(tr("reGo"))), FunIcon.Kind.WRENCH);
        make.addActionListener(e -> {
            if (ready(mine, to.room, 0)) go(jobPage(ServerMaker.rebuild(launcher, instance, fit, to, anew, full.isEmpty() ? "" : full.get(Math.max(0, drop.getSelectedIndex()))[0], mine)));
        });
        p.add(buttons(only.isEmpty() ? mine() : null, make, close()), "gaptop 8");
        d.getRootPane().setDefaultButton(make);
        return p;
    }

    /** Пам'ять найбільшого тарифу, МБ: більше за неї не радимо, бо такого немає. */
    private static int most() {
        return java.util.Collections.max(ServerMaker.sizes().values());
    }

    /** Скільки пам'яті потрібно збірці і чи вистачить її на обраному тарифі. Гравець бачить це до того, як платити. */
    private static JPanel needRow(ServerMaker.Fit fit, String plan) {
        java.util.Map<String, Integer> sizes = ServerMaker.sizes();
        int need = fit.mem(), has = plan == null || !sizes.containsKey(plan) ? 0 : sizes.get(plan);
        if (need > most()) return tipRow(FunIcon.Kind.CONFUSED, tr("needHuge", gb(most())));
        if (has > 0 && has < need) return tipRow(FunIcon.Kind.CONFUSED, tr("needLess", gb(has), gb(need)));
        if (fit.mods == 0) return tipRow(FunIcon.Kind.CHECK, tr("needPlain", gb(need)));
        return tipRow(FunIcon.Kind.CHECK, tr(fit.server < fit.mods ? "needSome" : "needAll", gb(need), fit.server, fit.mods));
    }

    private static String gb(int mb) {
        return String.valueOf(Math.max(1, Math.round(mb / 1024f)));
    }

    private String facts(ServerMaker.Fit fit) {
        return fit.mods == 0 ? "Minecraft " + fit.mc : tr("facts", instance.getTitle(), fit.mc, fit.mods);
    }

    private JPanel rules(String key) {
        JPanel rules = new JPanel(Mig.of("insets 0, gap 8, fillx", "[grow,fill][]", "[center]"));
        rules.setOpaque(false);
        rules.add(text(tr(key), 12.5f, true), "wmin 0, w 380!");
        JButton read = LookUi.secondary(new JButton(tr("eulaRead")));
        read.addActionListener(e -> SwingHelper.openURL(ServerMaker.EULA, d));
        rules.add(read, "h 30!");
        return rules;
    }

    private JPanel newPage(final ServerMaker.Fit fit, final List<ServerMaker.Place> places) {
        JPanel p = column();
        if (fit == null || fit.core == null) {
            p.add(header(FunIcon.Kind.CONFUSED, tr("noneTitle"), tr("none", fit == null || fit.mc == null ? "" : fit.mc)));
            p.add(buttons(mine(), null, close()), "gaptop 8");
            return p;
        }
        p.add(header(FunIcon.Kind.ROCKET, tr("askTitle"), tr("about")));

        JPanel f = LookUi.card("insets 12 14 12 14, gap 12 8, fillx", "[][grow,fill]", "");
        f.add(label(tr("build")));
        f.add(LookUi.title(facts(fit), 13.5f), "wmin 0, wrap");
        if (!places.isEmpty()) {
            f.add(label(tr("where")));
            f.add(where(fit, places, places.size()), "h 32!, wrap");
        }
        f.add(label(tr("name")));
        final JTextField name = new JTextField(cleanName(slot == null || slot.path("name").asText().isEmpty() ? instance.getTitle() : slot.path("name").asText()));
        ((AbstractDocument) name.getDocument()).setDocumentFilter(new CommunityDock.Limit(32));
        f.add(name, "h 32!, wrap");
        final HostAddress at = ServerMaker.letters().size() == 0 ? null
                : new HostAddress(ServerMaker.letters(), ServerMaker.tail(), null, "", new HostAddress.Look(pal.text, pal.text3, pal.success, pal.danger));
        if (at != null) {
            f.add(label(tr("addr.label")));
            f.add(at.field, "h 32!, wrap");
            f.add(at.live, "span 2, wmin 0, wrap");
            at.follow(name);
        }
        f.add(label(tr("plan")));
        final List<String> ids = slot == null ? ServerMaker.plans() : java.util.Collections.singletonList(slot.path("plan").asText());
        final JComboBox<String> plan = new JComboBox<String>();
        for (String id : ids) plan.addItem(planName(id, slot == null && id.equals(fit.plan())));
        plan.setSelectedIndex(Math.min(Math.max(0, ids.indexOf(fit.plan())), ids.size() - 1));
        f.add(slot == null ? plan : LookUi.title(planName(ids.get(0), false), 13.5f), slot == null ? "h 32!, wrap" : "wmin 0, wrap");
        final JComboBox<String> world = new JComboBox<String>();
        world.addItem(tr("worldNew"));
        final boolean mine = !worlds.isEmpty() && !ids.isEmpty() && ServerMaker.room(ids.get(0)) >= 0;
        if (mine) for (WorldToServer.World w : worlds) world.addItem(worldName(w));
        f.add(label(tr("world")));
        f.add(mine ? world : LookUi.title(tr("worldNew"), 13.5f), mine ? "h 32!" : "wmin 0");
        p.add(f, "gaptop 4");
        final JPanel need = new JPanel(new BorderLayout());
        need.setOpaque(false);
        need.add(needRow(fit, ids.isEmpty() ? null : ids.get(plan.getSelectedIndex())));
        p.add(need);
        plan.addActionListener(e -> {
            need.removeAll();
            need.add(needRow(fit, ids.get(plan.getSelectedIndex())));
            refit(d);
        });
        final JPanel note = tipRow(FunIcon.Kind.HOUSE, tr("worldNote"));
        note.setVisible(false);
        p.add(note, "hidemode 3");
        newerRow(p, fit.mc);
        world.addActionListener(e -> {
            if (note.isVisible() == world.getSelectedIndex() > 0) return;
            note.setVisible(world.getSelectedIndex() > 0);
            refit(d);
        });

        final SavedSession s = launcher != null && launcher.getAccounts().getSize() > 0 ? launcher.getAccounts().getElementAt(0) : null;
        final JCheckBox open = new JCheckBox((String) null, s == null || s.getType() != UserType.MICROSOFT);
        p.add(toggleRow(FunIcon.Kind.UNLOCK, tr("open"), tr("openSub"), null, open));

        p.add(rules("eula"), "gaptop 2");

        final JButton make = iconButton(LookUi.primary(new JButton(tr("create"))), FunIcon.Kind.ROCKET);
        make.addActionListener(e -> {
            String n = name.getText().trim();
            if (!n.equals(cleanName(n)) || n.length() < 3) {
                com.gummer.launcher.look.Toast.showIn(d.getRootPane(), com.gummer.launcher.popup.Notification.Type.WARNING, tr("nameBad"), null);
                name.requestFocusInWindow();
                return;
            }
            if (at != null && at.wrong() != null) {
                com.gummer.launcher.look.Toast.showIn(d.getRootPane(), com.gummer.launcher.popup.Notification.Type.WARNING, at.wrong(), null);
                at.field.requestFocusInWindow();
                return;
            }
            String size = ids.get(plan.getSelectedIndex());
            WorldToServer.World w = world.getSelectedIndex() > 0 ? worlds.get(world.getSelectedIndex() - 1) : null;
            if (!ready(w, ServerMaker.room(size), ids.stream().mapToLong(ServerMaker::room).max().orElse(0))) return;
            go(jobPage(ServerMaker.make(launcher, instance, fit, n, at == null ? "" : at.sent(), size, open.isSelected(), s == null ? null : s.getUsername(), w, slot == null ? "" : slot.path("ref").asText())));
        });
        p.add(buttons(mine(), make, close()), "gaptop 8");
        d.getRootPane().setDefaultButton(make);
        return p;
    }

    private JPanel jobPage(final ServerMaker.Job j) {
        unwatch();
        if (j.state == ServerMaker.State.DONE) return donePage(j);
        if (j.state == ServerMaker.State.FAILED) return failPage(j);
        JPanel p = column();
        p.add(header(FunIcon.Kind.BOX, tr(j.place.isEmpty() ? "workTitle" : "reWork", j.name), null));
        final JProgressBar bar = new JProgressBar(0, 100);
        p.add(bar, "h 10!, gaptop 6");
        final JLabel step = new JLabel(" ");
        step.setFont(step.getFont().deriveFont(13.5f));
        step.setForeground(pal.text2);
        p.add(step, "wmin 0");
        final JTextArea note = text(tr("noteSend"), 13f, true);
        p.add(note, "w " + W + "!, wmin 0, gaptop 4");
        p.add(buttons(null, null, close()), "gaptop 8");
        final Runnable show = () -> {
            if (watched != j) return;
            if (!j.busy()) {
                go(jobPage(j));
                return;
            }
            boolean send = j.state == ServerMaker.State.SENDING;
            // встановлення ядра відсотків не має, а дрібні кроки до 3% виглядали б завислими
            bar.setIndeterminate(j.pct <= 0);
            bar.setValue(j.pct);
            String t = stepText(j) + (j.pct > 0 ? ", " + j.pct + "%" : "...");
            if (!t.equals(step.getText())) step.setText(t);
            String n = tr(send ? "noteSend" : j.place.isEmpty() ? "noteMake" : "reNote");
            if (!n.equals(note.getText())) {
                note.setText(n);
                // другий текст довший за перший: без цього останній рядок обрізало
                if (root.isAncestorOf(note)) refit(d);
            }
        };
        onJob = () -> SwingUtilities.invokeLater(show);
        watched = j;
        j.listen(onJob);
        show.run();
        return p;
    }

    /** Кроки сервісу лише українською, тому в англійському лаунчері загальна назва. */
    static String stepText(ServerMaker.Job j) {
        if ("install".equals(j.phase) && !j.step.isEmpty() && "uk".equals(tr("lang"))) return j.step;
        return tr("phase." + j.phase);
    }

    private JPanel donePage(final ServerMaker.Job j) {
        JPanel p = column();
        p.add(header(FunIcon.Kind.PARTY, tr("doneTitle", j.name), tr("doneSub")));
        JPanel a = LookUi.card("insets 12 14 12 14, gap 12 4, fillx", "[grow,fill][]", "[]2[]");
        a.add(label(tr("address")), "wrap");
        a.add(LookUi.title(j.address, 15f), "wmin 0");
        final JButton copy = iconButton(LookUi.secondary(new JButton(tr("copy"))), FunIcon.Kind.COPY);
        copy.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(j.address), null);
            copy.setText(tr("copied"));
        });
        a.add(copy, "h 32!");
        p.add(a, "gaptop 4");
        p.add(tipRow(FunIcon.Kind.FRIENDS, tr(j.password ? "friendsPass" : "friends")));
        if (!j.left.isEmpty()) {
            p.add(text(tr("left", j.left.size()), 13.5f, false), "w " + W + "!, wmin 0, gaptop 4");
            StringBuilder b = new StringBuilder();
            for (String[] l : j.left) b.append(b.length() == 0 ? "" : "\n").append(l[0]).append(" - ").append(l[1]);
            JScrollPane sp = new JScrollPane(said(b.toString(), 12.5f, true), ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.getVerticalScrollBar().setUnitIncrement(18);
            p.add(sp, "w " + W + "!, h " + Math.min(130, 18 * j.left.size() + 8) + "!");
            SwingUtilities.invokeLater(() -> sp.getViewport().setViewPosition(new Point(0, 0)));
        }
        JButton play = null;
        final Instance in = find(j.instance);
        if (in != null) {
            play = iconButton(LookUi.primary(new JButton(tr("play"))), FunIcon.Kind.PLAY);
            play.addActionListener(e -> {
                ServerMaker.forget();
                d.dispose();
                FriendJoin.joinOnNextLaunch(in.getName(), j.address);
                VanillaDefaults.addServer(in.getContentDir(), j.name, j.address);
                java.util.function.Consumer<Instance> go = UiHooks.launchInstance;
                if (go != null) go.accept(in);
            });
        }
        JButton close = LookUi.secondary(new JButton(tr("close")));
        close.addActionListener(e -> {
            ServerMaker.forget();
            d.dispose();
        });
        p.add(buttons(panel(j.server), play, close), "gaptop 8");
        return p;
    }

    private JPanel failPage(final ServerMaker.Job j) {
        JPanel p = column();
        p.add(header(FunIcon.Kind.CONFUSED, tr(j.place.isEmpty() ? "failTitle" : "reFail", j.name), j.error.isEmpty() ? tr("network") : j.error));
        final boolean made = !j.server.isEmpty();
        JButton again = LookUi.primary(new JButton(tr("again")));
        again.addActionListener(e -> {
            if (j.sent) {
                ServerMaker.again(j);
                go(jobPage(j));
            } else {
                ServerMaker.forget();
                go(loading());
                load();
            }
        });
        JButton close = LookUi.secondary(new JButton(tr("close")));
        close.addActionListener(e -> {
            ServerMaker.forget();
            d.dispose();
        });
        p.add(buttons(made ? panel(j.server) : null, again, close), "gaptop 8");
        return p;
    }

    // ------------------------------------------------------------------ дрібне

    private void unwatch() {
        if (watched != null) watched.quiet(onJob);
        watched = null;
    }

    private Instance find(String name) {
        if (instance != null && instance.getName().equals(name)) return instance;
        if (launcher == null) return null;
        for (int i = 0; i < launcher.getInstances().size(); i++) if (launcher.getInstances().get(i).getName().equals(name)) return launcher.getInstances().get(i);
        return null;
    }

    private JButton close() {
        JButton b = LookUi.secondary(new JButton(tr("close")));
        b.addActionListener(e -> d.dispose());
        return b;
    }

    private JButton mine() {
        return panelButton(tr("mine"), "");
    }

    private JButton panel(String server) {
        return panelButton(tr("panel"), server);
    }

    private JButton panelButton(String title, final String server) {
        final JButton b = iconButton(LookUi.secondary(new JButton(title)), FunIcon.Kind.COMPUTER);
        b.addActionListener(e -> {
            b.setEnabled(false);
            new SwingWorker<String, Void>() {
                @Override
                protected String doInBackground() {
                    return ServerMaker.panelUrl(server);
                }

                @Override
                protected void done() {
                    b.setEnabled(true);
                    try {
                        SwingHelper.openURL(get(), d);
                    } catch (Exception ex) {
                        SwingHelper.openURL(ServerMaker.SITE + "/panel", d);
                    }
                }
            }.execute();
        });
        return b;
    }

    private static JPanel buttons(JButton left, JButton main, JButton close) {
        JPanel row = new JPanel(Mig.of("insets 0, gap 8, hidemode 3", "[]push[][]", ""));
        row.setOpaque(false);
        row.add(left == null ? new Box.Filler(new Dimension(), new Dimension(), new Dimension()) : left, left == null ? "" : "h 34!");
        row.add(close, "h 34!" + (main == null ? ", skip 1" : ""));
        if (main != null) row.add(main, "h 34!");
        return row;
    }

    private JLabel label(String s) {
        JLabel l = new JLabel(s);
        l.setForeground(pal.text3);
        return l;
    }

    private static String planName(String id, boolean best) {
        String key = "myServer.plan." + id, s = SharedLocale.tr(key);
        if (s == null || s.startsWith("${") || s.equals(key)) s = id;
        return best ? tr("planBest", s) : s;
    }

    /** Назва, яку приймає сервіс: літери, цифри, пробіл і звичайні знаки, від 3 до 32. */
    static String cleanName(String s) {
        String n = (s == null ? "" : s).replaceAll("[^\\p{L}\\p{N} .,!'’_-]", " ").replaceAll(" {2,}", " ").trim();
        if (n.length() > 32) n = n.substring(0, 32).trim();
        return n.length() < 3 ? tr("title") : n;
    }

    /** Вікно закрито, а сервер готовий чи не вдався: сповіщення, клік відкриває вікно знову. */
    private static void tell(Launcher launcher, ServerMaker.Job j) {
        boolean ok = j.state == ServerMaker.State.DONE;
        Toasts.done(ok ? FunIcon.Kind.PARTY : FunIcon.Kind.CONFUSED, tr("title"), ok ? tr("toastDone", j.name) : tr(j.place.isEmpty() ? "toastFail" : "reToastFail", j.name), () -> {
            Window w = CommunityDock.mainWindow();
            if (w != null && ServerMaker.current() == j) open(w, launcher, null);
        });
    }
}
