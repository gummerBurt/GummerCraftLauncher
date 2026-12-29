/*
 * GummerCraft Launcher
 * Copyright (C) 2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.gummer.launcher.modrinth.MrpackUpdate;
import com.gummer.launcher.popup.Notification;
import com.gummer.launcher.swing.Mig;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SwingExecutor;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.List;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.gummer.launcher.popup.ShowNotification.showNotification;
import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 17.11.2026 (власник: оновлення модпаків з Modrinth, «не автооновлювати, а пропонувати»). Вікна оновлення збірки
 * Modrinth: завантажити нову версію і порахувати зміни ({@link MrpackUpdate#prepare}), показати гравцю, що
 * зміниться і де він сам міняв файли (галочка «взяти з модпака», за замовчуванням лишається його версія), застосувати;
 * і «Повернути попередню версію». Спільне для сторінки Modrinth і вікна «Збірка» в трьох виглядах.
 */
public final class MrpackUpdateFlow {

    private static final Logger log = Logger.getLogger(MrpackUpdateFlow.class.getName());

    private MrpackUpdateFlow() {
    }

    /**
     * 19.12.2026: «Перевірити оновлення» модпака (ПКМ на збірці). Без кешу версій у лаунчері; імпортований з файлу модпак
     * спершу впізнається на сайті ({@link MrpackUpdate#identify}). Є новіша версія: одразу вікно оновлення, як кнопка
     * «Оновити до ...» у вікні збірки; немає: сповіщення з номером встановленої версії. Спершу було лише в «Бібліотеці»
     * (тест 156: у звичайному вигляді ПКМ лише перечитувало список), тепер спільне для всіх трьох виглядів.
     *
     * @param badges після перевірки: перемалювати значки оновлень
     * @param refresh після встановлення нової версії: тихо перечитати список збірок
     */
    public static void checkNow(final Frame owner, final Launcher launcher, final Instance inst, final Runnable badges,
                                final Runnable refresh) {
        final com.google.common.util.concurrent.ListenableFuture<MrpackUpdate.Check> task = launcher.getExecutor().submit(() -> {
            MrpackUpdate.identify(inst);
            MrpackUpdate.forgetAll(inst);
            return MrpackUpdate.canUpdate(inst) ? MrpackUpdate.check(inst) : null;
        });
        ObservableFuture<MrpackUpdate.Check> future = new ObservableFuture<MrpackUpdate.Check>(
                task, new com.skcraft.concurrency.SettableProgress(tr("mrpack.check.status"), -1));
        final String title = MrpackPacks.titleOf(inst);
        ProgressDialog.showProgress(owner, future, tr("mrpack.check.title"), tr("mrpack.check.status"));
        future.addListener(() -> {
            MrpackUpdate.Check c;
            try {
                c = task.get();
            } catch (Exception e) {
                if (cancelled(e)) return;
                Throwable t = e.getCause() != null ? e.getCause() : e;
                log.log(Level.WARNING, "Modpack update check failed: " + inst.getName(), t);
                SwingHelper.showErrorDialog(owner, tr("mrpack.check.failed", title), tr("mrpack.update.title"));
                return;
            }
            log.info("Modpack update check for " + inst.getName() + ": " + (c == null ? "not found on CurseForge or Modrinth"
                    : "installed " + c.currentNumber + ", newest " + (c.newest == null ? "-" : c.newest.number)));
            com.gummer.launcher.manage.UpdateBadges.recheck(inst, badges);
            if (c != null && c.gone) {
                SwingHelper.showMessageDialog(owner, tr(com.gummer.launcher.modrinth.HostPack.is(inst) ? "mrpack.host.gone" : "mrpack.hub.gone"),
                        tr("mrpack.update.title"), null, JOptionPane.INFORMATION_MESSAGE);
            } else if (c == null) {
                SwingHelper.showMessageDialog(owner, tr("mrpack.check.unknown", title), tr("mrpack.update.title"),
                        null, JOptionPane.INFORMATION_MESSAGE);
            } else if (c.newest != null) {
                start(owner, launcher, inst, c.newest, i -> InstanceManageDialog.installOnly(owner, launcher, i, refresh));
            } else {
                showNotification(owner, owner.getClass(), Notification.Type.SUCCESS,
                        tr("mrpack.check.latest", title, c.currentNumber == null ? "?" : c.currentNumber));
            }
        }, SwingExecutor.INSTANCE);
    }

    /**
     * 20.12.2026 (гаммер, AcceleratedMcWarfare на проді: «тисну перевірити оновлення - воно перевіряє і зникає, навіть
     * не пише нічого»): «Перевірити оновлення» звичайної збірки (не модпака) лише перечитувало список збірок. Тепер
     * питає сайти про свої моди гравця (як значок оновлень, але без кешу) і завжди відповідає: є оновлення, тоді
     * пропонує відкрити «Моди» з кнопкою «Оновити все»; немає, тоді сповіщення. Спільне для трьох виглядів.
     *
     * @param openMods відкрити вікно «Моди» цієї збірки
     */
    public static void checkMods(final Frame owner, final Launcher launcher, final Instance inst, final Runnable badges,
                                 final Consumer<Instance> openMods) {
        final String title = inst.getTitle();
        if (!com.gummer.launcher.manage.UpdateBadges.canCheck(inst)) {
            showNotification(owner, owner.getClass(), Notification.Type.SUCCESS, tr("mods.check.nothing", title));
            return;
        }
        final com.google.common.util.concurrent.ListenableFuture<com.gummer.launcher.manage.UpdateBadges.Info> task =
                launcher.getExecutor().submit(() -> com.gummer.launcher.manage.UpdateBadges.checkNow(inst));
        ObservableFuture<com.gummer.launcher.manage.UpdateBadges.Info> future = new ObservableFuture<com.gummer.launcher.manage.UpdateBadges.Info>(
                task, new com.skcraft.concurrency.SettableProgress(tr("mods.check.status"), -1));
        ProgressDialog.showProgress(owner, future, tr("mrpack.check.title"), tr("mods.check.status"));
        future.addListener(() -> {
            com.gummer.launcher.manage.UpdateBadges.Info info;
            try {
                info = task.get();
            } catch (Exception e) {
                if (cancelled(e)) return;
                info = null;
                log.log(Level.WARNING, "Mod update check failed: " + inst.getName(), e.getCause() != null ? e.getCause() : e);
            }
            if (badges != null) badges.run();
            if (info == null) {
                SwingHelper.showErrorDialog(owner, tr("mrpack.check.failed", title), tr("mrpack.check.title"));
                return;
            }
            log.info("Mod update check for " + inst.getName() + ": " + info.mods + " mods to update");
            if (info.mods > 0) {
                if (SwingHelper.confirmDialog(owner, tr("mods.check.found", title, info.mods), tr("mrpack.check.title"))) {
                    openMods.accept(inst);
                }
            } else {
                showNotification(owner, owner.getClass(), Notification.Type.SUCCESS, tr("mods.check.latest", title));
            }
        }, SwingExecutor.INSTANCE);
    }

    /** Оновити збірку до {@code target}. {@code done} отримує збірку після успіху (вікно доставляє гру і завантажувач). */
    public static void start(final Window owner, final Launcher launcher, final Instance instance,
                             final ModrinthBrowse.PackVersion target, final Consumer<Instance> done) {
        start(owner, launcher, instance, target, done, false);
    }

    /** 26.12.2026: гравець вже бачив, що нового на сервері ГК хоста, і погодився. Вдруге питаємо лише про файли, які він змінював. */
    static void fromServer(Window owner, Launcher launcher, Instance instance, ModrinthBrowse.PackVersion target, Consumer<Instance> done) {
        if (!ProgressDialog.refuseWhileBusy(owner)) start(owner, launcher, instance, target, done, true);
    }

    private static void start(final Window owner, final Launcher launcher, final Instance instance,
                              final ModrinthBrowse.PackVersion target, final Consumer<Instance> done, final boolean agreed) {
        if (!signedFor(instance)) return;
        final MrpackUpdate up = new MrpackUpdate(launcher, instance);
        final com.google.common.util.concurrent.ListenableFuture<MrpackUpdate.Plan> task =
                launcher.getExecutor().submit(() -> up.prepare(target));
        ObservableFuture<MrpackUpdate.Plan> future = new ObservableFuture<MrpackUpdate.Plan>(task, up);
        final String title = MrpackPacks.titleOf(instance);
        ProgressDialog.showProgress(owner, future, tr("mrpack.update.title"), tr("mrpack.update.preparing", title));
        future.addListener(() -> {
            MrpackUpdate.Plan plan;
            try {
                plan = task.get();
            } catch (Exception e) {
                if (cancelled(e)) return;
                Throwable t = e.getCause() != null ? e.getCause() : e;
                log.log(Level.WARNING, "Modpack update check failed: " + instance.getName(), t);
                String msg = MrpackUpdate.UNKNOWN_BASE.equals(t.getMessage()) ? tr("mrpack.update.unknownBase")
                        : failed(t);
                SwingHelper.showErrorDialog(owner, msg, tr("mrpack.update.title"));
                return;
            }
            boolean doubt = plan.report != null && plan.report.doubtful();
            if (doubt && !FriendInvite.trust(owner, plan.report, tr("mrpack.update.title")) || !(agreed && plan.conflicts().isEmpty()) && !confirm(owner, title, plan)) {
                plan.discard();
                return;
            }
            apply(owner, launcher, up, instance, plan, title, done, tr("mrpack.update.done", title, plan.target.number));
        }, SwingExecutor.INSTANCE);
    }

    /**
     * 18.11.2026: «Повернути до початкового стану» (див. {@link MrpackUpdate#prepareReset}): той самий шлях, що
     * оновлення, але до встановленої версії і з поверненням усього, що гравець змінив.
     */
    public static void reset(final Window owner, final Launcher launcher, final Instance instance,
                             final ModrinthBrowse.PackVersion current, final Consumer<Instance> done) {
        if (!signedFor(instance)) return;
        final MrpackUpdate up = new MrpackUpdate(launcher, instance);
        final com.google.common.util.concurrent.ListenableFuture<MrpackUpdate.Plan> task =
                launcher.getExecutor().submit(() -> up.prepareReset(current));
        ObservableFuture<MrpackUpdate.Plan> future = new ObservableFuture<MrpackUpdate.Plan>(task, up);
        final String title = MrpackPacks.titleOf(instance);
        ProgressDialog.showProgress(owner, future, tr("mrpack.reset.title"), tr("mrpack.reset.preparing", title));
        future.addListener(() -> {
            MrpackUpdate.Plan plan;
            try {
                plan = task.get();
            } catch (Exception e) {
                if (cancelled(e)) return;
                Throwable t = e.getCause() != null ? e.getCause() : e;
                log.log(Level.WARNING, "Modpack reset check failed: " + instance.getName(), t);
                SwingHelper.showErrorDialog(owner, failed(t), tr("mrpack.reset.title"));
                return;
            }
            if (plan.changes.isEmpty()) {
                plan.discard();
                SwingHelper.showMessageDialog(owner, tr("mrpack.reset.nothing", title), tr("mrpack.reset.title"), null, JOptionPane.INFORMATION_MESSAGE);
                return;
            }
            int back = plan.count(MrpackUpdate.Change.Type.ADD) + plan.count(MrpackUpdate.Change.Type.UPDATE)
                    + plan.count(MrpackUpdate.Change.Type.CHANGED_BY_YOU);
            int own = plan.count(MrpackUpdate.Change.Type.REMOVE);
            if (!SwingHelper.confirmDialog(owner, tr("mrpack.reset.confirm", title, plan.target.number, back, own), tr("mrpack.reset.title"))) {
                plan.discard();
                return;
            }
            apply(owner, launcher, up, instance, plan, title, done, tr("mrpack.reset.done", title));
        }, SwingExecutor.INSTANCE);
    }

    /** 21.12.2026: «Оновити» на сторінці збірки у «Спільноті»: одразу вікно зі змінами, як кнопка у вікні збірки. */
    static void updateHub(final Window owner, final Launcher launcher, final Instance in, final Consumer<Instance> done) {
        if (!signedFor(in) || ProgressDialog.refuseWhileBusy(owner)) return;
        CommunityDock.background(() -> {
            MrpackUpdate.forgetAll(in);
            return MrpackUpdate.check(in);
        }, c -> {
            if (c != null && c.gone) SwingHelper.showMessageDialog(owner, tr("mrpack.hub.gone"), tr("mrpack.update.title"), null, JOptionPane.INFORMATION_MESSAGE);
            else if (c == null || c.newest == null) done.accept(in);
            else start(owner, launcher, in, c.newest, i -> InstanceManageDialog.installOnly(owner, launcher, i, () -> done.accept(i)));
        }, CommunityDock::toastError);
    }

    /** 21.12.2026: файли збірок зі «Спільноти» сервер дає лише тим, хто увійшов в акаунт GummerCraft. */
    private static boolean signedFor(Instance in) {
        return com.gummer.launcher.modrinth.HubPack.idOf(in).isEmpty() || CommunityDock.needLogin();
    }

    /** 23.12.2026: гравець натиснув «Скасувати» у вікні прогресу: вікно «Не вдалось ...» тут зайве. */
    static boolean cancelled(Exception e) {
        Throwable t = e.getCause() != null ? e.getCause() : e;
        return t instanceof java.util.concurrent.CancellationException || t instanceof InterruptedException;
    }

    private static String failed(Throwable t) {
        if (t instanceof com.gummer.launcher.account.ServerAccount.AccountException) return CommunityDock.errorText(t);
        return tr("mrpack.update.failed", String.valueOf(t.getMessage()));
    }

    private static void apply(final Window owner, final Launcher launcher, final MrpackUpdate up, final Instance instance, final MrpackUpdate.Plan plan,
                              final String title, final Consumer<Instance> done, final String doneText) {
        if (Fetch.refuse(instance)) return;
        ManageFollow.closeFor(instance);
        final Fetch.Mark mark = Fetch.mark();
        final ObservableFuture<String> future = Fetch.start(owner, launcher, title, instance, true, () -> up.apply(plan), up,
                tr("mrpack.update.title"), tr("mrpack.update.applying", title));
        future.addListener(() -> Fetch.then(mark, () -> {
            try {
                future.get();
                instance.setUpdatePending(true); // новий завантажувач чи його версія ставиться наступним кроком
                com.gummer.launcher.manage.UpdateBadges.recheck(instance, null);
                showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class, Notification.Type.SUCCESS, doneText);
                InstanceManageDialog.toldAlready = instance.getName();
                if (done != null) done.accept(instance);
            } catch (Exception e) {
                if (cancelled(e)) return;
                Throwable t = e.getCause() != null ? e.getCause() : e;
                log.log(Level.WARNING, "Modpack update failed: " + instance.getName(), t);
                String m = String.valueOf(t.getMessage());
                // 09.12.2026: збірка CurseForge, гравець не скачав заборонені автором файли: нічого не змінено
                if (Fetch.quiet()) {
                    Fetch.errors(owner, future, title);
                    return;
                }
                SwingHelper.showErrorDialog(Fetch.alive(owner), m.startsWith(MrpackUpdate.CF_MISSING)
                        ? tr("mrpack.update.cfMissing", m.substring(MrpackUpdate.CF_MISSING.length()))
                        : tr("mrpack.update.failedApplied", m), tr("mrpack.update.title"));
            }
        }), SwingExecutor.INSTANCE);
    }

    /** Вікно «що зміниться»: підсумок, конфлікти з галочками. true - оновлювати. */
    static boolean confirm(Window owner, String title, MrpackUpdate.Plan plan) {
        LookTheme.Palette p = LookTheme.palette();
        JPanel panel = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[grow,fill]", ""));
        panel.setOpaque(false);
        int upd = plan.count(MrpackUpdate.Change.Type.UPDATE), add = plan.count(MrpackUpdate.Change.Type.ADD),
                rem = plan.count(MrpackUpdate.Change.Type.REMOVE), gone = plan.count(MrpackUpdate.Change.Type.DELETED_BY_YOU);
        panel.add(LookUi.title(tr("mrpack.update.summaryTitle", title, plan.fromNumber, plan.target.number), 15f), "wmin 0");
        panel.add(LookUi.body(tr("mrpack.update.summary", upd, add, rem), true), "wmin 0, w 460!");
        panel.add(LookUi.body(tr("mrpack.update.keeps"), true), "wmin 0, w 460!");
        // 18.11.2026 (власник: «список змін модпака перед оновленням»): що написав автор про нові версії
        if (plan.changelog != null) {
            panel.add(LookUi.title(tr("mrpack.update.changelogTitle"), 13f), "wmin 0, gaptop 6");
            JTextArea log = new JTextArea(plan.changelog);
            log.setEditable(false);
            log.setLineWrap(true);
            log.setWrapStyleWord(true);
            log.setOpaque(false);
            log.setForeground(p.text2);
            log.setFont(log.getFont().deriveFont(12f));
            log.setCaretPosition(0);
            JScrollPane ls = new JScrollPane(log, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            ls.setBorder(BorderFactory.createEmptyBorder());
            ls.setOpaque(false);
            ls.getViewport().setOpaque(false);
            ls.getVerticalScrollBar().setUnitIncrement(20);
            panel.add(ls, "wmin 0, w 460!, hmax 200");
        }
        if (gone > 0) panel.add(LookUi.body(tr("mrpack.update.deletedByYou", gone), true), "wmin 0, w 460!");
        if (!plan.skipped.isEmpty()) panel.add(LookUi.body(tr("mrpack.hub.skipped", String.join(", ", plan.skipped)), true), "wmin 0, w 460!");
        final List<MrpackUpdate.Change> conflicts = plan.conflicts();
        // 19.12.2026 (FTB Continuum 2, 1.0.3 -> 1.2.0: понад 12 тисяч файлів, які гра генерує щозапуску): рядок на теку,
        // а не на файл; галочки за замовчуванням з плану (MrpackUpdate: версія модпака, окрім особистого і модів)
        final Map<String, List<MrpackUpdate.Change>> groups = new LinkedHashMap<String, List<MrpackUpdate.Change>>();
        for (MrpackUpdate.Change ch : conflicts) groups.computeIfAbsent(groupOf(ch), k -> new ArrayList<MrpackUpdate.Change>()).add(ch);
        final List<JCheckBox> boxes = new ArrayList<JCheckBox>();
        final List<List<MrpackUpdate.Change>> boxed = new ArrayList<List<MrpackUpdate.Change>>();
        if (!conflicts.isEmpty()) {
            JTextArea c = LookUi.body(tr("mrpack.update.conflicts", conflicts.size()), true);
            c.setForeground(p.warn);
            panel.add(c, "wmin 0, w 460!, gaptop 6");
            JPanel list = new JPanel(Mig.of("insets 4 0 4 0, wrap 1, gap 0 2, fillx", "[grow,fill]", ""));
            list.setOpaque(false);
            for (Map.Entry<String, List<MrpackUpdate.Change>> g : groups.entrySet()) {
                List<MrpackUpdate.Change> items = g.getValue();
                MrpackUpdate.Change ch = items.get(0);
                String kind = ch.type == MrpackUpdate.Change.Type.OWN_VERSION ? tr("mrpack.update.ownVersion")
                        : ch.newPath == null ? tr("mrpack.update.changedRemoved") : tr("mrpack.update.changed");
                String label = items.size() == 1 ? ch.path : tr("mrpack.update.group", g.getKey().substring(g.getKey().indexOf('|') + 1), items.size());
                if (items.size() > 1) kind = tr("mrpack.update.groupKind");
                boolean take = true;
                for (MrpackUpdate.Change x : items) take &= x.takePack;
                JCheckBox b = new JCheckBox("<html>" + SwingHelper.htmlEscape(label) + "&nbsp;&nbsp;<span style=\"color:"
                        + LookUi.hex(p.text3) + "\">" + SwingHelper.htmlEscape(kind) + "</span></html>", take);
                b.setOpaque(false);
                b.setToolTipText(tr("mrpack.update.takePackTip"));
                boxes.add(b);
                boxed.add(items);
                list.add(b, "wmin 0");
            }
            JScrollPane sp = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.getVerticalScrollBar().setUnitIncrement(20);
            panel.add(sp, "wmin 0, w 460!, hmax 220");
            panel.add(LookUi.body(tr("mrpack.update.conflictsHint"), true), "wmin 0, w 460!");
        }
        Object[] options = {tr("mrpack.update.go"), tr("button.cancel")};
        LookUi.freeze(panel);
        int r = JOptionPane.showOptionDialog(owner, panel, tr("mrpack.update.title"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        if (r != 0) return false;
        for (int i = 0; i < boxes.size(); i++) {
            for (MrpackUpdate.Change ch : boxed.get(i)) ch.takePack = boxes.get(i).isSelected();
        }
        return true;
    }

    /**
     * 19.12.2026: група рядка у списку конфліктів. Моди і особисте поштучно (там кожен файл свідомий вибір), решта за
     * двома першими теками («config/ftbquests», «modern_industrialization/runtime_datagen»), окремо за типом і за тим,
     * що стоїть галочкою за замовчуванням.
     */
    static String groupOf(MrpackUpdate.Change ch) {
        String path = ch.path;
        String[] parts = path.split("/");
        if (ch.type == MrpackUpdate.Change.Type.OWN_VERSION || !ch.takePack || parts.length < 3) return "1|" + path;
        String folder = parts[0] + "/" + parts[1];
        return (ch.newPath == null ? "r|" : "c|") + folder;
    }

    /** «Повернути попередню версію» (з резервної копії останнього оновлення). */
    public static void rollback(final Window owner, final Launcher launcher, final Instance instance, final Consumer<Instance> done) {
        final String from = MrpackUpdate.backupVersion(instance);
        if (from == null) return;
        final String title = MrpackPacks.titleOf(instance);
        if (!SwingHelper.confirmDialog(owner, tr("mrpack.update.rollbackConfirm", title, from), tr("mrpack.update.rollbackTitle"))) return;
        final com.google.common.util.concurrent.ListenableFuture<Object> task = launcher.getExecutor().submit(() -> {
            MrpackUpdate.restore(instance);
            return null;
        });
        task.addListener(() -> {
            try {
                task.get();
                instance.setUpdatePending(true);
                com.gummer.launcher.manage.UpdateBadges.recheck(instance, null);
                showNotification(LauncherFrameFlat.rootFrame, LauncherFrameFlat.class, Notification.Type.SUCCESS,
                        tr("mrpack.update.rolledBack", title, from));
                InstanceManageDialog.toldAlready = instance.getName();
                if (done != null) done.accept(instance);
            } catch (Exception e) {
                if (cancelled(e)) return;
                Throwable t = e.getCause() != null ? e.getCause() : e;
                log.log(Level.WARNING, "Modpack rollback failed: " + instance.getName(), t);
                SwingHelper.showErrorDialog(owner, tr("mrpack.update.rollbackFailed", String.valueOf(t.getMessage())), tr("mrpack.update.rollbackTitle"));
            }
        }, SwingExecutor.INSTANCE);
    }
}
