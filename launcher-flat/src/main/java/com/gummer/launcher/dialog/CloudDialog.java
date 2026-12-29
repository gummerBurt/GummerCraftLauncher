/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.google.common.util.concurrent.ListenableFuture;
import com.gummer.launcher.account.Cloud;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.util.SwingExecutor;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/** 22.12.2026: вікно «Хмара» ({@link Cloud}): що збережено і збірки з інших ПК, які можна встановити тут. */
final class CloudDialog {

    private static final int W = 520;
    private static final String PREF_H = "cloud.rows";

    private static int height() {
        try {
            return Integer.parseInt(LauncherPrefs.getString(PREF_H, "0"));
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private final JDialog d;
    private final Launcher launcher;
    private final JLabel state = DockUi.plain(" ", 13f, false, LookTheme.palette().text2);
    private final JPanel rows = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[0:0:,grow,fill]", ""));

    static void open(Window owner) {
        Launcher l = BuildShare.launcher;
        if (l == null || !CommunityDock.needLogin() || DockUi.raise(tr("cloud.title"))) return;
        new CloudDialog(owner, l);
    }

    /** На цьому ПК вперше, а в хмарі є збірки: картка з кнопкою (один раз на акаунт). */
    static void offer() {
        SwingUtilities.invokeLater(() -> Toasts.done(FunIcon.Kind.GLOBE, tr("cloud.offerTitle"), tr("cloud.offer"), 20000,
                new String[]{tr("cloud.show"), tr("cloud.later")}, k -> {
                    if (k == 0) open(CommunityDock.mainWindow());
                }));
    }

    private CloudDialog(Window owner, Launcher launcher) {
        this.launcher = launcher;
        d = DockUi.dialog(owner, tr("cloud.title"), false);
        JPanel root = DockUi.column(W);
        root.add(DockUi.head(FunIcon.Kind.GLOBE, tr("cloud.title"), tr("cloud.note"), W));
        JPanel card = LookUi.card("insets 12 14 12 14, wrap 1, fillx, gap 0 6", "[0:0:,grow,fill]", "");
        final JCheckBox on = new JCheckBox(tr("cloud.on"), Cloud.on());
        on.setOpaque(false);
        on.setIconTextGap(10);
        on.addActionListener(e -> {
            Cloud.on(on.isSelected());
            state();
        });
        card.add(on, "wmin 0");
        card.add(state, "wmin 0");
        root.add(card);
        rows.setOpaque(false);
        root.add(rows);
        JButton wipe = LookUi.secondary(new JButton(tr("cloud.clear")));
        wipe.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(d, tr("cloud.clearAsk"), tr("cloud.title"), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
            wipe.setEnabled(false);
            CommunityDock.background(() -> {
                Cloud.clear();
                return null;
            }, r -> {
                Cloud.on(false); // інакше за кілька хвилин усе збереглося б знову
                on.setSelected(false);
                state();
                last = new ArrayList<Cloud.Pc>();
                fill(last);
                wipe.setEnabled(true);
            }, ex -> {
                wipe.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        JButton now = LookUi.primary(new JButton(tr("cloud.now")));
        now.addActionListener(e -> {
            now.setEnabled(false);
            CommunityDock.background(() -> Cloud.save(launcher, true), ok -> {
                now.setEnabled(true);
                state();
            }, ex -> {
                now.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        root.add(DockUi.buttons(wipe, now));
        state();
        if (last != null && !lastFor.equals(me())) last = null; // інший акаунт
        if (last != null) fill(last);
        // 23.12.2026: місце під вміст таке, яким він був минулого разу, і три крапки: кнопки внизу не їдуть
        else rows.add(new DockUi.Dots(tr("community.loading")), "h " + Math.max(96, Math.min(420, height())) + "!");
        DockUi.show(d, root, owner);
        reload();
    }

    private void state() {
        long at = Cloud.savedAt();
        state.setText(!Cloud.on() ? tr("cloud.off") : at == 0 ? tr("cloud.never") : tr("cloud.saved", date(at)));
    }

    private static String date(long sec) {
        return new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(sec * 1000));
    }

    private void reload() {
        CommunityDock.background(Cloud::load, pcs -> {
            last = pcs;
            lastFor = me();
            fill(pcs);
        }, ex -> {
            if (last == null) note(CommunityDock.errorText(ex)); // що було, те й лишається
        });
    }

    private void note(String text) {
        rows.removeAll();
        rows.add(DockUi.fixed(KidUi.text(text, 13f, true), W), "wmin 0, h 96::, aligny top");
        shown();
    }

    private void shown() {
        LauncherPrefs.set(PREF_H, String.valueOf(rows.getPreferredSize().height));
        rows.revalidate();
        rows.repaint();
        DockUi.refit(d);
    }

    /** Що було в хмарі минулого разу: повторне відкриття одразу з вмістом. */
    private static List<Cloud.Pc> last;
    private static String lastFor = "";
    private boolean shownOnce;
    private String key = " ";

    private static String me() {
        ServerAccount.Login l = ServerAccount.saved();
        return l == null ? "" : l.nick;
    }

    private void fill(List<Cloud.Pc> pcs) {
        if (shownOnce && !d.isDisplayable()) return;
        shownOnce = true;
        List<Cloud.Build> want = Cloud.missing(launcher, pcs);
        StringBuilder k = new StringBuilder();
        for (Cloud.Pc p : pcs) k.append(p.dev).append(p.at).append(';');
        for (Cloud.Build b : want) k.append(b.kind).append(b.project).append(b.title).append(';');
        if (k.toString().equals(key)) return; // те саме, що вже показано
        key = k.toString();
        Cloud.Pc other = null;
        for (Cloud.Pc p : pcs) if (!p.mine && (other == null || p.at > other.at)) other = p;
        if (other == null) {
            note(tr("cloud.onlyHere"));
            return;
        }
        rows.removeAll();
        if (Cloud.hasSettings(other)) {
            final Cloud.Pc from = other;
            rows.add(row(new FunIcon(FunIcon.Kind.WRENCH, 30), tr("cloud.settings"), tr("cloud.settingsFrom", other.os, date(other.at).substring(0, 10)), tr("cloud.apply"), b -> {
                boolean again = Cloud.apply(launcher, from);
                b.setEnabled(false);
                Toasts.done(FunIcon.Kind.WRENCH, tr("cloud.settingsDone"), tr(again ? "cloud.settingsAgain" : "cloud.settingsNow"));
            }), "wmin 0");
        }
        rows.add(DockUi.plain(want.isEmpty() ? tr("cloud.allHere") : tr("cloud.builds", want.size()), 14f, true, LookTheme.palette().text), "gaptop 6, wmin 0");
        JPanel list = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[0:0:,grow,fill]", ""));
        list.setOpaque(false);
        for (final Cloud.Build b : want) {
            String from = "mr".equals(b.kind) ? "Modrinth" : "cf".equals(b.kind) ? "CurseForge" : "hub".equals(b.kind) ? tr("community.sec.hub.name") : tr("cloud.own");
            String what = ModrinthPage.loaderTitle(b.loaderName()) + (b.mc.isEmpty() ? "" : " " + b.mc) + " · " + tr("cloud.mods", b.mods) + " · " + from;
            list.add(row(new FunIcon(FunIcon.Kind.BOX, 30), b.title, b.cut() ? what + " · " + tr("cloud.cut") : what, tr("share.install"), x -> install(b)), "wmin 0");
        }
        JScrollPane sp = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        sp.setBorder(BorderFactory.createEmptyBorder());
        sp.setOpaque(false);
        sp.getViewport().setOpaque(false);
        sp.getVerticalScrollBar().setUnitIncrement(20);
        if (!want.isEmpty()) rows.add(sp, "wmin 0, h " + Math.min(300, list.getPreferredSize().height + 2) + "!");
        shown();
    }

    private static JComponent row(Icon icon, String title, String sub, String act, Consumer<JButton> run) {
        JPanel r = LookUi.card("insets 8 12 8 10, gap 10 0, fillx", "[][0:0:,grow,fill][]", "[]0[]");
        r.add(new JLabel(icon), "spany 2");
        r.add(DockUi.plain(title, 13.5f, true, LookTheme.palette().text), "wmin 0");
        final JButton b = LookUi.secondary(new JButton(act));
        b.addActionListener(e -> run.accept(b));
        r.add(b, "spany 2, h 32!, wrap");
        r.add(DockUi.plain(sub, 12f, false, LookTheme.palette().text2), "wmin 0");
        return r;
    }

    // ------------------------------------------------------------------ встановити

    /** Модпак з картки {@code h}: збережена версія, а немає її, то найновіша під ту саму версію гри. */
    private String pack(Cloud.Build b, ModrinthBrowse.Hit h, MrpackPacks importer) throws Exception {
        boolean cf = CurseBrowse.isCurseId(h.id);
        List<ModrinthBrowse.PackVersion> all = cf ? CurseBrowse.versions(launcher, h) : ModrinthBrowse.modpackVersions(h.id);
        ModrinthBrowse.PackVersion pick = null;
        for (ModrinthBrowse.PackVersion v : all) if (b.version.equals(v.id)) pick = v;
        if (pick == null) for (ModrinthBrowse.PackVersion v : all) if (pick == null && v.games.contains(b.mc)) pick = v; // ту версію автор прибрав
        if (pick == null) throw new IOException(ModrinthBrowse.NO_VERSION);
        return cf ? CurseBrowse.install(launcher, h, pick, importer) : ModrinthBrowse.installModpackVersion(launcher, h, pick, importer);
    }

    private void install(final Cloud.Build b) {
        if (ProgressDialog.refuseWhileBusy(d)) return;
        if ("hub".equals(b.kind)) {
            CommunityDock.background(() -> Hub.info(b.project, false), i -> HubView.install(d, i.item, in -> reload()), CommunityDock::toastError);
            return;
        }
        final MrpackPacks importer = new MrpackPacks();
        final List<String> lost = new ArrayList<String>();
        final ListenableFuture<String> task = launcher.getExecutor().submit(() -> {
            if ("own".equals(b.kind)) {
                importer.setStatus(tr("mrpack.status.connecting"), -1);
                launcher.getTemporaryDir().mkdirs();
                File f = File.createTempFile("gummer-cloud-", ".mrpack", launcher.getTemporaryDir());
                try {
                    lost.addAll(Cloud.pack(launcher, b, f));
                    return importer.importFile(launcher, f);
                } finally {
                    f.delete();
                }
            }
            ModrinthBrowse.Hit h = new ModrinthBrowse.Hit();
            h.id = h.slug = b.project;
            h.title = b.title;
            try {
                return pack(b, h, importer);
            } catch (IOException e) {
                // 29.12.2026: автор прибрав модпак з цього сайту: той самий з другого, під ту саму версію гри
                ModrinthBrowse.Hit o;
                try {
                    o = com.gummer.launcher.manage.ModSources.other(ModrinthBrowse.Kind.MODPACK, h);
                } catch (IOException off) {
                    throw e;
                }
                if (o == null || Thread.currentThread().isInterrupted()) throw e;
                return pack(b, o, importer);
            }
        });
        ObservableFuture<String> future = new ObservableFuture<String>(task, importer);
        ProgressDialog.showProgress(d, future, tr("mrpack.progressTitle"), tr("mrpack.progressText", b.title));
        future.addListener(() -> {
            try {
                String name = task.get();
                if (name == null) return;
                launcher.getConfig().setLastInstance(name);
                Consumer<String> show = UiHooks.showInstance;
                if (show != null) show.accept(name);
                Toasts.done(FunIcon.Kind.BOX, tr("share.installedTitle"), lost.isEmpty() ? tr("cloud.done", b.title) : tr("cloud.doneLost", b.title, String.join(", ", lost)));
                Timer t = new Timer(1500, e -> {
                    if (d.isShowing()) reload();
                });
                t.setRepeats(false);
                t.start();
            } catch (Exception e) {
                Throwable t = e.getCause() != null ? e.getCause() : e;
                if (!(t instanceof InterruptedException) && !(e instanceof java.util.concurrent.CancellationException)) CommunityDock.toastError(t);
            }
        }, SwingExecutor.INSTANCE);
    }

    /** Картка для «Акаунта ГК»; null: немає входу. */
    static String line() {
        if (ServerAccount.saved() == null) return null;
        long at = Cloud.savedAt();
        return !Cloud.on() ? tr("cloud.off") : at == 0 ? tr("cloud.never") : tr("cloud.saved", date(at));
    }
}
