/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.look.Loading;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.manage.ModSets;
import com.gummer.launcher.manage.ModUpdates;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.PackCatalog;
import com.gummer.launcher.popup.Notification;
import com.gummer.launcher.stats.LaunchStats;
import com.google.common.util.concurrent.ListenableFuture;
import com.gummer.launcher.swing.Mig;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.swing.InstanceTableModel;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SwingExecutor;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026: «Встановити» картки ресурспака чи шейдера в «Додати +»: у меню збірки, у які він підходить, і нова збірка.
 * Шейдеру без Iris, Oculus чи OptiFine у збірці лаунчер пропонує встановити і мод. Що саме робиться: {@link PackCatalog}.
 */
final class PackInstall {

    private static final Logger log = Logger.getLogger(PackInstall.class.getName());

    private final Launcher launcher;
    private final Component page;
    private final ModrinthBrowse.Hit hit;
    private final ModrinthBrowse.Kind kind;
    private final String title;
    private final Consumer<String> installed;
    private final BiConsumer<Notification.Type, String> toast;

    PackInstall(Launcher launcher, Component page, ModrinthBrowse.Hit hit, ModrinthBrowse.Kind kind, Consumer<String> installed,
                BiConsumer<Notification.Type, String> toast) {
        this.launcher = launcher;
        this.page = page;
        this.hit = hit;
        this.kind = kind;
        this.title = LookUi.plainText(hit.title);
        this.installed = installed;
        this.toast = toast;
    }

    private boolean shader() {
        return kind == ModrinthBrowse.Kind.SHADER;
    }

    /** Ключ тексту свого виду: mpage.rp.* чи mpage.shader.*. */
    private String key(String name) {
        return (shader() ? "mpage.shader." : "mpage.rp.") + name;
    }

    private String offline() {
        return tr(CurseBrowse.isCurseId(hit.id) ? "manage.browse.failedCurse" : "manage.browse.failed");
    }

    private Window owner() {
        return SwingUtilities.getWindowAncestor(page);
    }

    /** Версії і підхожі збірки у фоні, потім меню. */
    void ask(final JButton button) {
        Emoji.toggleable(button);
        if (Emoji.skipToggle(button)) return;
        button.setEnabled(false);
        Loading.keepWidth(button, tr("manage.browse.loading"));
        final List<Instance> all = new ArrayList<Instance>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) if (!InstanceTableModel.isBrowser(i)) all.add(i);
        }
        ModrinthBrowse.POOL.submit(() -> {
            JPopupMenu made = null;
            try {
                final List<ModrinthBrowse.PackVersion> versions = com.gummer.launcher.manage.ModSources.versions(launcher, kind, hit).get(1);
                final List<Instance> fit = new ArrayList<Instance>(), have = new ArrayList<Instance>();
                for (Instance i : all) {
                    if (!PackCatalog.takes(i, kind) || !PackCatalog.fits(versions, ModrinthBrowse.gameVersionOf(i))) continue;
                    (ModrinthBrowse.looksInstalled(PackCatalog.dirOf(i, kind), hit.id, hit.slug) ? have : fit).add(i);
                }
                SwingUtilities.invokeLater(() -> {
                    ready(button);
                    if (button.isShowing()) DockUi.showInside(menu(versions, fit, have), button, 0, button.getHeight() + 2);
                });
            } catch (Exception e) {
                log.log(Level.INFO, "Versions failed: " + kind + " " + hit.slug, e);
                SwingUtilities.invokeLater(() -> {
                    ready(button);
                    toast.accept(Notification.Type.WARNING, offline());
                });
            }
        });
    }

    private static void ready(JButton button) {
        button.setEnabled(true);
        Loading.keepWidth(button, tr("mpage.mod.install"));
    }

    JPopupMenu menu(final List<ModrinthBrowse.PackVersion> versions, List<Instance> fit, List<Instance> have) {
        JPopupMenu menu = new JPopupMenu();
        if (!fit.isEmpty() || !have.isEmpty()) menu.add(off(tr("mpage.mod.into")));
        for (final Instance i : fit) {
            JMenuItem item = new JMenuItem(name(i));
            item.addActionListener(e -> into(i));
            menu.add(item);
        }
        for (Instance i : have) menu.add(off(name(i) + " · " + tr("mpage.mod.already")));
        if (fit.isEmpty() && have.isEmpty()) menu.add(off(tr(key("noBuilds"))));
        menu.addSeparator();
        JMenuItem create = new JMenuItem(tr(key("newBuild")));
        create.addActionListener(e -> newBuild(versions));
        menu.add(create);
        return menu;
    }

    private static JMenuItem off(String text) {
        JMenuItem i = new JMenuItem(text);
        i.setEnabled(false);
        return i;
    }

    private static String name(Instance i) {
        String game = ModrinthBrowse.gameVersionOf(i);
        return i.getTitle() + (game == null || i.getTitle().contains(game) ? "" : "  (Minecraft " + game + ")");
    }

    // ------------------------------------------------------------------ у наявну збірку

    private void into(final Instance target) {
        if (!shader()) {
            put(target, null);
            return;
        }
        // чи ввімкнеться шейдер у цій збірці: диск і, якщо мода немає, пошук того, що їй підходить
        ModrinthBrowse.POOL.submit(() -> {
            ModSets.Plan plan = null;
            try {
                if (ModSets.available(target) && ModSets.shaderModIn(target) == null) plan = ModSets.planAsync(target, ModSets.SHADERS).get();
            } catch (Exception e) {
                log.log(Level.INFO, "No shader mod plan for " + target.getName(), e);
            }
            final ModSets.Plan p = plan;
            SwingUtilities.invokeLater(() -> decide(target, p));
        });
    }

    private void decide(Instance target, ModSets.Plan plan) {
        ModSets.Group mod = plan == null ? null : plan.group("shaderMod");
        if (mod == null || mod.state == ModSets.State.HAVE) {
            put(target, null);
            return;
        }
        if (mod.state == ModSets.State.READY) {
            Object[] buttons = {tr("mpage.shader.both"), tr("mpage.shader.alone"), tr("button.cancel")};
            int r = JOptionPane.showOptionDialog(owner(), tr("mpage.shader.needMod", target.getTitle(), mod.titles()),
                    tr("shaders.helper.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, buttons, buttons[0]);
            if (r == 0) put(target, plan);
            else if (r == 1) put(target, null);
            return;
        }
        Object[] buttons = {tr("mpage.shader.alone"), tr("button.cancel")};
        if (JOptionPane.showOptionDialog(owner(), tr(plan.offline ? "mpage.shader.modOffline" : "mpage.shader.noMod", target.getTitle()),
                tr("shaders.helper.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, buttons, buttons[0]) == 0) put(target, null);
    }

    /** {@code withMod}: спершу мод для шейдерів з цього плану. */
    private void put(final Instance target, final ModSets.Plan withMod) {
        toast.accept(Notification.Type.INFO, tr("mpage.mod.installing", title, target.getTitle()));
        ModrinthBrowse.POOL.submit(() -> {
            try {
                PackCatalog.install(launcher, kind, hit, ModrinthBrowse.gameVersionOf(target), ModrinthBrowse.loadersOf(kind, target),
                        PackCatalog.dirOf(target, kind));
                LaunchStats.added(launcher, kind.projectType);
                final ModSets.Result mod = withMod == null ? null
                        : ModSets.install(target, withMod, Collections.singleton("shaderMod"), false);
                SwingUtilities.invokeLater(() -> {
                    if (mod != null && !mod.skipped.isEmpty()) {
                        toast.accept(Notification.Type.WARNING, tr("mpage.shader.modFailed", title, target.getTitle(), String.join("; ", mod.skipped)));
                    } else {
                        toast.accept(Notification.Type.SUCCESS, tr(key("done"), title, target.getTitle()));
                    }
                });
            } catch (Exception e) {
                log.log(Level.WARNING, "Install failed: " + kind + " " + hit.slug + " -> " + target.getName(), e);
                SwingUtilities.invokeLater(() -> failed(e, ModrinthBrowse.gameVersionOf(target)));
            }
        });
    }

    private void failed(Throwable t, String game) {
        String m = t.getMessage();
        if (ModrinthBrowse.NO_VERSION.equals(m)) toast.accept(Notification.Type.WARNING, tr("manage.browse.noVersion", title, game == null ? "?" : game));
        else if (CurseBrowse.NOT_DOWNLOADED.equals(m)) toast.accept(Notification.Type.WARNING, tr("cpage.notDownloaded", title));
        else if (t instanceof ModUpdates.LoaderTooOld) toast.accept(Notification.Type.WARNING, t.getLocalizedMessage());
        else SwingHelper.showErrorDialog(owner(), tr("manage.browse.installFailed", title), tr("errorTitle"), t);
    }

    // ------------------------------------------------------------------ нова збірка

    private void newBuild(final List<ModrinthBrowse.PackVersion> versions) {
        ModrinthBrowse.POOL.submit(() -> {
            try {
                final List<String[]> builds = PackCatalog.newBuilds(launcher, kind, versions);
                SwingUtilities.invokeLater(() -> choose(builds));
            } catch (Exception e) {
                log.log(Level.INFO, "New build list failed: " + hit.slug, e);
                SwingUtilities.invokeLater(() -> toast.accept(Notification.Type.WARNING, tr("manage.browse.failed")));
            }
        });
    }

    private void choose(List<String[]> builds) {
        if (builds.isEmpty()) {
            toast.accept(Notification.Type.WARNING, tr(key("noNewBuild"), title));
            return;
        }
        JComboBox<String> box = new JComboBox<String>();
        for (String[] b : builds) box.addItem(ModrinthPage.loaderTitle(b[0]) + " " + b[1]);
        box.setMaximumRowCount(16);
        JTextField name = new JTextField(title);
        JPanel form = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
        form.add(LookUi.body(tr(key("newBuildHint"), title), true), "w 380!");
        form.add(new JLabel(tr("mpage.mod.newBuildVersion")), "gaptop 6");
        form.add(box);
        form.add(new JLabel(tr("mpage.mod.newBuildName")), "gaptop 6");
        form.add(name);
        LookUi.freeze(form);
        Object[] buttons = {tr("mpage.mod.newBuildGo"), tr("button.cancel")};
        if (JOptionPane.showOptionDialog(owner(), form, tr(key("newBuild")), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, buttons, buttons[0]) != 0) return;
        make(builds.get(Math.max(0, box.getSelectedIndex())), InstanceCopies.cleanTitle(name.getText()));
    }

    private void make(final String[] build, final String named) {
        final InstanceCopies.Copier copier = PackCatalog.copier(launcher, build, named);
        final ListenableFuture<String> task = launcher.getExecutor().submit(() -> {
            String made = copier.call();
            PackCatalog.fill(launcher, made, build, kind, hit);
            return made;
        });
        ObservableFuture<String> future = new ObservableFuture<String>(task, copier);
        ProgressDialog.showProgress(owner(), future, tr(key("newBuild")), tr("manage.copy.preparing"));
        future.addListener(() -> {
            String made;
            try {
                made = task.get();
            } catch (Exception e) {
                Throwable t = e.getCause() != null ? e.getCause() : e;
                if (t instanceof java.util.concurrent.CancellationException || t instanceof InterruptedException) return;
                log.log(Level.WARNING, "New build failed: " + kind + " " + hit.slug, t);
                failed(t, build[1]);
                return;
            }
            LaunchStats.added(launcher, kind.projectType);
            toast.accept(Notification.Type.SUCCESS, tr("mpage.mod.newBuildDone", named != null ? named : title));
            if (installed != null) installed.accept(made); // вікно вибирає збірку і ставить гру
        }, SwingExecutor.INSTANCE);
    }
}
