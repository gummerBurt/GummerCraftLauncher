/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Launcher;

import javax.swing.Timer;
import java.awt.Dialog;
import java.awt.Window;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 28.12.2026 (гаммер: «Нема збірок - варто запропонувати»): хто закрив майстер першого запуску ({@link FirstRun}), далі не
 * бачив жодної пропозиції, а близько 10% нових установок у перший день так нічого і не завантажують. Тиха картка
 * «Створимо збірку?» на наступних стартах, доки збірок немає. Не більше двох разів, як {@link ShortcutOffer}; після
 * відповіді більше ніколи. Не в той самий запуск, що й майстер, не разом з карткою ярлика і не поверх іншого вікна.
 */
final class BuildOffer {

    private static final Logger log = Logger.getLogger(BuildOffer.class.getName());
    private static final int DELAY_MS = 6000, AGAIN_MS = 2000, SHOW_MS = 25000, MAX_SHOWS = 2;
    private static final String SHOWN = "build.offered";

    private static boolean seen, taken;

    private BuildOffer() {
    }

    /** Чи цей запуск зайнятий карткою (показана або ось-ось буде): картка ярлика чекає наступного. */
    static boolean taken() {
        return taken;
    }

    static boolean wanted(boolean builds, boolean firstRun, int shown) {
        return !builds && !firstRun && shown < MAX_SHOWS;
    }

    private static int shown() {
        try {
            return Integer.parseInt(LauncherPrefs.getString(SHOWN, "0"));
        } catch (NumberFormatException e) {
            return MAX_SHOWS;
        }
    }

    /** Головне вікно прочитало список збірок; кличе {@link FirstRun#ready}, тож однаково в усіх виглядах. */
    static void maybe(final Launcher launcher) {
        if (seen || launcher == null) return;
        seen = true; // раз за запуск: видалив останню збірку посеред роботи, пропонувати не треба
        taken = wanted(WhatsNew.hasBuilds(launcher), FirstRun.asks(), shown());
        if (!taken) return;
        final Timer t = new Timer(AGAIN_MS, null);
        t.setInitialDelay(DELAY_MS);
        t.addActionListener(e -> {
            if (!wanted(WhatsNew.hasBuilds(launcher), FirstRun.asks(), shown())) {
                taken = false;
                t.stop();
            } else if (calm(launcher)) {
                t.stop();
                show();
            }
        });
        t.start();
    }

    /** Без інтернету майстер нічого не створить; під час гри чи поверх вікна картка лише заважала б. */
    private static boolean calm(Launcher launcher) {
        if (launcher.getInstances().isOffline() || com.gummer.launcher.manage.GameMigrate.versions(launcher, "fabric").isEmpty()) return false;
        if (com.gummer.launcher.util.RunningGame.any() || SectionTour.showing()) return false; // знайомство з панеллю теж чекає відповіді
        Window main = CommunityDock.mainWindow();
        if (main == null || !main.isShowing()) return false;
        for (Window w : Window.getWindows()) if (w instanceof Dialog && w.isVisible()) return false;
        return true;
    }

    private static void show() {
        LauncherPrefs.set(SHOWN, String.valueOf(shown() + 1));
        log.info("Build offer: shown " + shown());
        Toasts.quiet(FunIcon.Kind.BOX, tr("build.offer.title"), tr("build.offer.text"), SHOW_MS,
                new String[]{tr("build.offer.yes"), tr("first.skip")}, k -> {
                    LauncherPrefs.set(SHOWN, "99");
                    log.info("Build offer: " + (k == 0 ? "create" : "not now"));
                    if (k == 0) BuildWizard.open();
                });
    }
}
