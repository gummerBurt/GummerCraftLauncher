/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.install.Downloads;
import com.gummer.launcher.popup.Notification;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.util.RunningGame;
import com.google.common.util.concurrent.ListenableFuture;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SwingExecutor;

import javax.swing.*;
import java.awt.*;
import java.awt.event.AWTEventListener;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.util.concurrent.Callable;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.12.2026: встановлення у фоні з боку вікон ({@link Downloads}). Хто натиснув «Встановити» і чекає, бачить те саме, що й
 * раніше: лаунчер відкриває нову збірку і питає, що далі. Хто за цей час пішов в інше місце чи грає, лишається там, де є, і
 * отримує сповіщення ({@link #quiet}).
 */
final class Fetch {
    /** Скільки разів гравець клацав і друкував у лаунчері, крім сторінки завантажень і нижньої смуги. */
    private static long touches;
    private static Mark now;

    static {
        AWTEventListener l = e -> {
            if (e.getID() != MouseEvent.MOUSE_PRESSED && e.getID() != KeyEvent.KEY_PRESSED) return;
            Object src = e.getSource();
            if (src instanceof Component && (SwingUtilities.getAncestorOfClass(DownloadsPage.class, (Component) src) != null
                    || SwingUtilities.getAncestorOfClass(BottomBar.class, (Component) src) != null)) return;
            touches++;
        };
        Toolkit.getDefaultToolkit().addAWTEventListener(l, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.KEY_EVENT_MASK);
    }

    private Fetch() {
    }

    /** Чи гравець ще чекає саме на це встановлення. */
    static final class Mark {
        private final long at = touches;
        private boolean gone;
    }

    /** На початку встановлення. Другий крок того самого встановлення пам'ятає, що гравець уже пішов. */
    static Mark mark() {
        return now != null && now.gone ? now : new Mark();
    }

    /** Крок після встановлення: всередині {@link #quiet} каже, чи можна міняти те, що на екрані. */
    static void then(Mark m, Runnable r) {
        m.gone = m.gone || touches != m.at || RunningGame.any() || ProgressDialog.isBusy();
        Mark was = now;
        now = m;
        try {
            r.run();
        } finally {
            now = was;
        }
    }

    /** Гравець зайнятий іншим: нічого не відкривати і не перемикати. */
    static boolean quiet() {
        return now != null && now.gone;
    }

    /**
     * Поставити в чергу. З головного вікна йде у фоні, а у вікні, яке закриває собою лаунчер (помічник), видно вікно
     * поступу, як і раніше: там гравець чекає саме на це.
     */
    static <T> ObservableFuture<T> start(Window owner, Launcher launcher, String title, Instance instance, boolean part,
                                         Callable<T> work, ProgressObservable progress, String head, String text) {
        if (now != null && instance != null) Downloads.nextStep(instance.getName());
        ObservableFuture<T> future = Downloads.start(launcher, title, instance, false, part, work, progress);
        if (owner instanceof Dialog && ((Dialog) owner).isModal()) {
            ProgressDialog.showProgress(owner, future, head, text);
        } else if (!quiet() && now == null) {
            say(Notification.Type.INFO, tr("downloads.startedToast", title));
        }
        return future;
    }

    private static void say(Notification.Type type, String text) {
        Window w = CommunityDock.mainWindow();
        if (w instanceof Frame) com.gummer.launcher.look.Toast.show((Frame) w, type, text, null, DownloadsPage::open);
    }

    /** Помилка: вікно з поясненням, а якщо гравець зайнятий, лише сповіщення (причина на сторінці завантажень). */
    static void errors(Window owner, ListenableFuture<?> future, String title) {
        if (!quiet()) {
            SwingHelper.addErrorDialogCallback(alive(owner), future);
            return;
        }
        future.addListener(() -> {
            try {
                future.get();
            } catch (Exception e) {
                if (!MrpackUpdateFlow.cancelled(e)) {
                    Toasts.show(FunIcon.Kind.CONFUSED, tr("downloads.failedTitle"), title, DownloadsPage::open);
                }
            }
        }, SwingExecutor.INSTANCE);
    }

    /** Нова збірка у списку: вибрати її, а якщо гравець уже в іншому місці, лише перечитати список. */
    static void show(Launcher launcher, String name) {
        java.util.function.Consumer<String> show = UiHooks.showInstance;
        boolean quiet = quiet();
        if (!quiet) launcher.getConfig().setLastInstance(name);
        if (show != null) show.accept(quiet ? null : name);
    }

    /** Збірка готова, а гравець у іншому місці: сповіщення з кнопкою «Грати». */
    static void ready(Instance in) {
        if (in == null) return;
        String title = in.getTitle() == null ? in.getName() : in.getTitle();
        Toasts.done(FunIcon.Kind.BOX, tr("downloads.readyTitle"), title, 12_000, new String[]{tr("downloads.play")}, i -> play(in));
    }

    static void play(Instance in) {
        if (in == null || UiHooks.launchInstance == null) return;
        DownloadsPage.close();
        Instance fresh = named(in.getName());
        UiHooks.launchInstance.accept(fresh != null ? fresh : in);
    }

    static Instance named(String name) {
        Launcher l = BuildShare.launcher;
        if (l == null || name == null) return null;
        synchronized (l.getInstances()) {
            for (Instance i : l.getInstances().getInstances()) if (name.equals(i.getName())) return i;
        }
        return null;
    }

    /** Вікно, з якого почали, могло перебудуватись (інша мова чи вигляд) або закритись. */
    static Window alive(Window owner) {
        if (owner != null && owner.isDisplayable()) return owner;
        Window main = CommunityDock.mainWindow();
        return main != null ? main : owner;
    }

    /** Збірку саме ставлять чи оновлюють: сказати і нічого з нею не робити. */
    static boolean refuse(Instance in) {
        if (!Downloads.busy(in)) return false;
        say(Notification.Type.WARNING, tr("downloads.busy", in.getTitle() == null ? in.getName() : in.getTitle()));
        return true;
    }

    /** Хрестик головного вікна, поки щось завантажується. false: вікно лишається. */
    static boolean mayClose(Window w) {
        int n = Downloads.queue().size();
        if (n == 0) return true;
        Object[] options = {tr("downloads.exit.stay"), tr("downloads.exit.close")};
        return JOptionPane.showOptionDialog(w, tr("downloads.exit.text"), tr("downloads.exit.title"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.QUESTION_MESSAGE, null, options, options[0]) == 1;
    }
}
