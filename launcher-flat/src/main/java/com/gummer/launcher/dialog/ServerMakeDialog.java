/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.auth.SavedSession;
import com.skcraft.launcher.auth.UserType;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import net.miginfocom.swing.MigLayout;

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
 */
public final class ServerMakeDialog {

    private final Launcher launcher;
    private final Instance instance;
    private final JDialog d;
    private final JPanel root = new JPanel(new BorderLayout());
    private final LookTheme.Palette pal = LookTheme.palette();
    private Runnable onJob;
    private ServerMaker.Job watched;

    private static String tr(String key, Object... args) {
        // без аргументів рядок не йде через MessageFormat, і апострофи в ньому звичайні
        return args.length == 0 ? SharedLocale.tr("myServer." + key) : SharedLocale.tr("myServer." + key, args);
    }

    /** Пункт меню збірки. Немає, якщо сервіс цьому акаунту серверів ще не дає або зі збірки сервера не зробити. */
    static void menu(final Window owner, final Launcher launcher, JPopupMenu m, final Instance in, Icon icon) {
        if (!in.isInstalled() || !ServerMaker.available(in)) return;
        JMenuItem it = new JMenuItem(tr("menu"), icon);
        it.addActionListener(e -> open(owner, launcher, in));
        m.add(it);
    }

    static void open(Window owner, Launcher launcher, Instance in) {
        new ServerMakeDialog(owner, launcher, in).show();
    }

    ServerMakeDialog(Window owner, Launcher launcher, Instance in) {
        this.launcher = launcher;
        this.instance = in;
        d = new com.gummer.launcher.look.SizedDialog(owner, tr("title"), Dialog.ModalityType.DOCUMENT_MODAL);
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
            protected Object[] doInBackground() {
                ServerMaker.Job j = ServerMaker.resume();
                return new Object[]{j, j == null ? ServerMaker.fit(instance) : null};
            }

            @Override
            protected void done() {
                Object[] r;
                try {
                    r = get();
                } catch (Exception e) {
                    r = new Object[]{null, null};
                }
                if (!d.isDisplayable()) return;
                if (r[0] != null) go(jobPage((ServerMaker.Job) r[0]));
                else go(askPage((ServerMaker.Fit) r[1]));
            }
        }.execute();
    }

    JPanel askPage(final ServerMaker.Fit fit) {
        JPanel p = column();
        if (fit == null || fit.core == null) {
            p.add(header(FunIcon.Kind.CONFUSED, tr("noneTitle"), tr("none", fit == null || fit.mc == null ? "" : fit.mc)));
            p.add(buttons(mine(), null, close()), "gaptop 8");
            return p;
        }
        p.add(header(FunIcon.Kind.ROCKET, tr("askTitle"), tr("about")));

        JPanel f = LookUi.card("insets 12 14 12 14, gap 12 8, fillx", "[][grow,fill]", "");
        f.add(label(tr("build")));
        f.add(LookUi.title(fit.mods == 0 ? "Minecraft " + fit.mc : tr("facts", instance.getTitle(), fit.mc, fit.mods), 13.5f), "wmin 0, wrap");
        f.add(label(tr("name")));
        final JTextField name = new JTextField(cleanName(instance.getTitle()));
        ((AbstractDocument) name.getDocument()).setDocumentFilter(new CommunityDock.Limit(32));
        f.add(name, "h 32!, wrap");
        f.add(label(tr("plan")));
        final List<String> ids = ServerMaker.plans();
        final JComboBox<String> plan = new JComboBox<String>();
        for (String id : ids) plan.addItem(planName(id, id.equals(fit.plan())));
        plan.setSelectedIndex(Math.min(Math.max(0, ids.indexOf(fit.plan())), ids.size() - 1));
        f.add(plan, "h 32!");
        p.add(f, "gaptop 4");

        final SavedSession s = launcher != null && launcher.getAccounts().getSize() > 0 ? launcher.getAccounts().getElementAt(0) : null;
        final JCheckBox open = new JCheckBox((String) null, s == null || s.getType() != UserType.MICROSOFT);
        p.add(toggleRow(FunIcon.Kind.UNLOCK, tr("open"), tr("openSub"), null, open));

        JPanel rules = new JPanel(new MigLayout("insets 0, gap 8, fillx", "[grow,fill][]", "[center]"));
        rules.setOpaque(false);
        rules.add(text(tr("eula"), 12.5f, true), "wmin 0, w 380!");
        JButton read = LookUi.secondary(new JButton(tr("eulaRead")));
        read.addActionListener(e -> SwingHelper.openURL(ServerMaker.EULA, d));
        rules.add(read, "h 30!");
        p.add(rules, "gaptop 2");

        final JButton make = iconButton(LookUi.primary(new JButton(tr("create"))), FunIcon.Kind.ROCKET);
        make.addActionListener(e -> {
            String n = name.getText().trim();
            if (!n.equals(cleanName(n)) || n.length() < 3) {
                com.gummer.launcher.look.Toast.showIn(d.getRootPane(), com.gummer.launcher.popup.Notification.Type.WARNING, tr("nameBad"), null);
                name.requestFocusInWindow();
                return;
            }
            go(jobPage(ServerMaker.make(instance, fit, n, ids.get(plan.getSelectedIndex()), open.isSelected(), s == null ? null : s.getUsername())));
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
        p.add(header(FunIcon.Kind.BOX, tr("workTitle", j.name), null));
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
            String n = tr(send ? "noteSend" : "noteMake");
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
        p.add(tipRow(FunIcon.Kind.FRIENDS, tr("friends")));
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
        p.add(header(FunIcon.Kind.CONFUSED, tr("failTitle", j.name), j.error.isEmpty() ? tr("network") : j.error));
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
        JPanel row = new JPanel(new MigLayout("insets 0, gap 8, hidemode 3", "[]push[][]", ""));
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
        Toasts.done(ok ? FunIcon.Kind.PARTY : FunIcon.Kind.CONFUSED, tr("title"), ok ? tr("toastDone", j.name) : tr("toastFail", j.name), () -> {
            Window w = CommunityDock.mainWindow();
            if (w != null && ServerMaker.current() == j) open(w, launcher, null);
        });
    }
}
