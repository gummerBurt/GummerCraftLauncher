/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.install.DiskSpaceException;
import com.gummer.launcher.look.Loading;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.MapCatalog;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.Worlds;
import com.gummer.launcher.popup.Notification;
import com.google.common.util.concurrent.ListenableFuture;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.swing.InstanceTableModel;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SwingExecutor;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 23.12.2026 (гаммер: «встановити-обрати збірку (показувати буде або ту куди мапа встане - тобто правильна або новіша
 * версія, якщо такої немає - запропонує встановити збірку під цю мапу)»): «Встановити» картки мапи CurseForge. У меню
 * збірки з тією самою версією гри, далі нова збірка, далі новіші збірки. Що саме робиться з файлом: {@link MapCatalog}.
 */
final class MapInstall {

    private static final Logger log = Logger.getLogger(MapInstall.class.getName());
    /** Скільки новіших збірок у самому меню, решта в «Інші збірки». */
    private static final int NEWER = 6;

    /** Одна мапа за раз (лише потік інтерфейсу). */
    private static boolean busy;

    private final Launcher launcher;
    private final Component page;
    private final ModrinthBrowse.Hit hit;
    private final String title;
    private final Consumer<String> installed;
    private final Consumer<String> play;
    private final BiConsumer<Notification.Type, String> toast;

    MapInstall(Launcher launcher, Component page, ModrinthBrowse.Hit hit, Consumer<String> installed, Consumer<String> play,
               BiConsumer<Notification.Type, String> toast) {
        this.launcher = launcher;
        this.page = page;
        this.hit = hit;
        this.title = LookUi.plainText(hit.title);
        this.installed = installed;
        this.play = play;
        this.toast = toast;
    }

    /** Клік по «Встановити»: файли мапи у фоні, потім меню. {@code first}: тека збірки, з якої прийшли, або null. */
    void ask(final JButton button, final String first) {
        Emoji.toggleable(button);
        if (Emoji.skipToggle(button)) return;
        button.setEnabled(false);
        Loading.keepWidth(button, tr("manage.browse.loading"));
        ModrinthBrowse.POOL.submit(() -> {
            List<ModrinthBrowse.PackVersion> got = null;
            try {
                got = CurseBrowse.mapFiles(launcher, hit);
            } catch (Exception e) {
                log.log(Level.INFO, "CurseForge map files failed: " + hit.slug, e);
            }
            final List<ModrinthBrowse.PackVersion> files = got;
            SwingUtilities.invokeLater(() -> {
                button.setEnabled(true);
                Loading.keepWidth(button, tr("mpage.mod.install"));
                if (files == null) toast.accept(Notification.Type.WARNING, tr("manage.browse.failedCurse"));
                else if (files.isEmpty()) toast.accept(Notification.Type.WARNING, tr("mpage.map.err.none", title));
                else if (button.isShowing()) DockUi.showInside(menu(button, files, first, false), button, 0, button.getHeight() + 2);
            });
        });
    }

    private JPopupMenu menu(final JButton button, final List<ModrinthBrowse.PackVersion> files, final String first, boolean picked) {
        List<Instance> same = new ArrayList<Instance>(), newer = new ArrayList<Instance>();
        synchronized (launcher.getInstances()) {
            for (Instance i : launcher.getInstances().getInstances()) {
                if (InstanceTableModel.isBrowser(i) || i.isHorizon() || !InstanceCopies.ready(i) || InstanceMods.packModsLocked(i)) continue;
                String game = ModrinthBrowse.gameVersionOf(i);
                ModrinthBrowse.PackVersion f = MapCatalog.fileFor(files, game);
                if (f != null) (MapCatalog.exact(f, game) ? same : newer).add(i);
            }
        }
        // найближча до мапи версія перша: що далі версія гри, то більше команд і механік мапи в ній змінилось
        newer.sort((a, b) -> Worlds.compareGame(ModrinthBrowse.gameVersionOf(a), ModrinthBrowse.gameVersionOf(b)));
        for (List<Instance> l : java.util.Arrays.asList(same, newer)) {
            for (Instance i : new ArrayList<Instance>(l)) {
                if (!i.getName().equals(first)) continue;
                l.remove(i);
                l.add(0, i);
            }
        }

        final JPopupMenu menu = new JPopupMenu();
        if (!same.isEmpty()) menu.add(head(tr("mpage.mod.into")));
        for (Instance i : same) menu.add(into(i, files));

        final ModrinthBrowse.PackVersion fresh = MapCatalog.newest(files);
        final String game = MapCatalog.gameFor(fresh, null);
        if (!same.isEmpty()) menu.addSeparator();
        JMenuItem create = new JMenuItem(game == null ? tr("mpage.map.newBuildAny") : tr("mpage.map.newBuild", game));
        if (game != null && !MapCatalog.canBuild(launcher, null, game)) {
            create.setEnabled(false);
            create.setText(tr("mpage.map.noVersion", game));
        }
        create.addActionListener(e -> start(fresh, null));
        menu.add(create);

        if (!newer.isEmpty()) {
            menu.addSeparator();
            menu.add(head(tr("mpage.map.newer")));
            JMenu rest = new JMenu(tr("mpage.map.rest"));
            for (int k = 0; k < newer.size(); k++) (k < NEWER || newer.size() == NEWER + 1 ? menu : rest.getPopupMenu()).add(into(newer.get(k), files));
            if (rest.getPopupMenu().getComponentCount() > 0) menu.add(rest);
        }
        if (files.size() > 1 && !picked) {
            menu.addSeparator();
            JMenuItem other = new JMenuItem(tr("mpage.map.pickFile"));
            other.addActionListener(e -> {
                ModrinthBrowse.PackVersion v = ModVersionPicker.pick(button, hit.title, "CurseForge", named(files));
                if (v == null) return;
                JPopupMenu again = menu(button, Collections.singletonList(v), first, true);
                if (button.isShowing()) DockUi.place(again, button, 0, button.getHeight() + 2);
            });
            menu.add(other);
        }
        return menu;
    }

    /** У вікні вибору біля назви файлу видно і версії гри (в мап різні файли часто під різні версії). */
    private static List<ModrinthBrowse.PackVersion> named(List<ModrinthBrowse.PackVersion> files) {
        List<ModrinthBrowse.PackVersion> out = new ArrayList<ModrinthBrowse.PackVersion>();
        for (ModrinthBrowse.PackVersion f : files) {
            ModrinthBrowse.PackVersion v = new ModrinthBrowse.PackVersion();
            v.id = f.id;
            v.name = f.name;
            String games = f.games.isEmpty() ? "" : f.games.size() == 1 ? f.games.get(0) : f.games.get(0) + " - " + f.games.get(f.games.size() - 1);
            v.number = games.isEmpty() || f.number.contains(games) ? f.number : f.number + "  (" + games + ")";
            v.type = f.type;
            v.date = f.date;
            v.games.addAll(f.games);
            v.extra = f.extra;
            out.add(v);
        }
        return out;
    }

    private static JMenuItem head(String text) {
        JMenuItem h = new JMenuItem(text);
        h.setEnabled(false);
        return h;
    }

    private JMenuItem into(final Instance i, List<ModrinthBrowse.PackVersion> files) {
        final String game = ModrinthBrowse.gameVersionOf(i);
        final ModrinthBrowse.PackVersion f = MapCatalog.fileFor(files, game);
        JMenuItem item = new JMenuItem(i.getTitle() + (i.getTitle().contains(game) ? "" : "  (Minecraft " + game + ")"));
        item.addActionListener(e -> start(f, i));
        return item;
    }

    private Window owner() {
        return SwingUtilities.getWindowAncestor(page);
    }

    /** Завантажена мапа і моди, яких їй бракуватиме. */
    private static final class Got {
        final MapCatalog.Ready ready;
        final List<String> missing;

        Got(MapCatalog.Ready ready, List<String> missing) {
            this.ready = ready;
            this.missing = missing;
        }
    }

    /** {@code target} null: нова збірка. */
    private void start(final ModrinthBrowse.PackVersion file, final Instance target) {
        if (busy) return;
        busy = true;
        final MapCatalog.Progress progress = new MapCatalog.Progress();
        run(() -> {
            MapCatalog.Ready r = MapCatalog.fetch(launcher, hit, file, progress);
            boolean ok = false;
            try {
                List<String> missing = target == null || r.mods.isEmpty() ? r.mods : r.missing(InstanceMods.modsDir(target));
                if (Thread.interrupted()) throw new InterruptedException();
                ok = true;
                return new Got(r, missing);
            } finally {
                if (!ok) r.close();
            }
        }, progress, got -> decide(file, target, got));
    }

    /** Мапу прочитано: чи не новіша вона за збірку і чи не потрібні їй моди. */
    private void decide(ModrinthBrowse.PackVersion file, Instance target, Got got) {
        String real = got.ready.game(), fresh = MapCatalog.gameFor(file, real);
        boolean can = MapCatalog.canBuild(launcher, got.ready.loader(), fresh);
        if (target != null && real != null && Worlds.compareGame(ModrinthBrowse.gameVersionOf(target), real) < 0) {
            // автор позначив старішу версію, ніж та, якою світ збережено
            String text = tr("mpage.map.older", title, real, target.getTitle(), ModrinthBrowse.gameVersionOf(target));
            Object[] buttons = can ? new Object[]{tr("mpage.map.newBuild", fresh), tr("button.cancel")} : new Object[]{tr("button.cancel")};
            if (JOptionPane.showOptionDialog(owner(), text, tr("mpage.map.title"), JOptionPane.DEFAULT_OPTION,
                    JOptionPane.WARNING_MESSAGE, null, buttons, buttons[0]) != 0 || !can) {
                drop(got);
                return;
            }
            target = null;
        }
        List<String> m = target == null ? got.ready.mods : got.missing;
        if (!m.isEmpty()) {
            String names = String.join(", ", m.subList(0, Math.min(8, m.size())));
            if (m.size() > 8) names = tr("worldImport.more", names, m.size() - 8);
            String text = target == null ? tr("mpage.map.missingNew", title, names, ModrinthPage.loaderTitle(got.ready.loader())) : tr("mpage.map.missing", title, names);
            if (!SwingHelper.confirmDialog(owner(), text, tr("mpage.map.title"))) {
                drop(got);
                return;
            }
        }
        put(file, target, got);
    }

    private void drop(final Got got) {
        busy = false;
        ModrinthBrowse.POOL.submit(got.ready::close);
    }

    private void put(final ModrinthBrowse.PackVersion file, final Instance target, final Got got) {
        final List<File> worlds = Collections.synchronizedList(new ArrayList<File>());
        run(() -> {
            try {
                if (target == null) return MapCatalog.installNew(launcher, got.ready, hit, file);
                worlds.addAll(MapCatalog.install(got.ready, target));
                return target.getName();
            } finally {
                got.ready.close();
            }
        }, new ProgressObservable() {
            @Override
            public double getProgress() {
                return -1;
            }

            @Override
            public String getStatus() {
                return tr("mpage.map.copying", title);
            }
        }, name -> {
            busy = false;
            if (target == null) {
                if (installed != null) installed.accept(name); // вікно вибирає збірку і ставить гру
                return;
            }
            Object[] buttons = {tr("manage.worlds.play"), tr("mpage.map.later")};
            String text = worlds.size() > 1 ? tr("mpage.map.doneMany", title, target.getTitle(), worlds.size()) : tr("mpage.map.done", title, target.getTitle());
            if (play == null || JOptionPane.showOptionDialog(owner(), text, tr("mpage.map.title"), JOptionPane.DEFAULT_OPTION,
                    JOptionPane.INFORMATION_MESSAGE, null, buttons, buttons[0]) != 0) return;
            if (worlds.size() == 1 && Worlds.canQuickPlay(target)) Worlds.requestQuickPlay(target, worlds.get(0).getName());
            play.accept(target.getName());
        });
    }

    /** Робота з вікном прогресу. Помилка: пояснення гравцю, скасування мовчки; {@code done} лише після успіху. */
    private <T> void run(Callable<T> job, ProgressObservable progress, final Consumer<T> done) {
        final ListenableFuture<T> task = launcher.getExecutor().submit(job);
        ObservableFuture<T> future = new ObservableFuture<T>(task, progress);
        ProgressDialog.showProgress(owner(), future, tr("mpage.map.title"), tr("mpage.map.progress", title));
        future.addListener(() -> {
            T result;
            try {
                result = task.get();
            } catch (Exception e) {
                busy = false;
                Throwable t = e.getCause() != null && !(e instanceof CancellationException) ? e.getCause() : e;
                if (t instanceof CancellationException || t instanceof InterruptedException) return;
                failed(t);
                return;
            }
            done.accept(result);
        }, SwingExecutor.INSTANCE);
    }

    private void failed(Throwable t) {
        log.log(Level.WARNING, "Map install failed: " + hit.slug, t);
        if (t instanceof MapCatalog.MapException) {
            JOptionPane.showMessageDialog(owner(), tr("mpage.map.err." + t.getMessage(), title), tr("mpage.map.title"),
                    JOptionPane.WARNING_MESSAGE);
        } else if (t instanceof DiskSpaceException) {
            JOptionPane.showMessageDialog(owner(), t.getLocalizedMessage(), tr("mpage.map.title"), JOptionPane.WARNING_MESSAGE);
        } else {
            SwingHelper.showErrorDialog(owner(), tr("manage.browse.installFailed", title), tr("errorTitle"), t);
        }
    }
}
