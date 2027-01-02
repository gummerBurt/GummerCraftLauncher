/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.DesktopShortcut;
import com.skcraft.launcher.Configuration;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.persistence.Persistence;

import javax.swing.SwingUtilities;
import javax.swing.Timer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 02.12.2026 (власник: «багато хто качає лаунчер в завантажені або хрін зна куди»): разова тиха картка на старті
 * «Ярлик на робочий стіл?» з кнопками «Поставити» і «Не треба». Лише Windows, лаунчер з exe ({@link DesktopShortcut}),
 * і лише коли на робочому столі ще немає нічого з «GummerCraft» у назві. Не більше двох разів (якщо гравець не відповів,
 * картка зникає сама); після відповіді більше ніколи. Без звуку. Та сама кнопка є в налаштуваннях, «Загальні».
 */
final class ShortcutOffer {

    private static final int DELAY_MS = 12000, SHOW_MS = 25000, MAX_SHOWS = 2;
    static final int ANSWERED = 99;

    private ShortcutOffer() {
    }

    static void maybe(Launcher launcher) {
        if (launcher == null || launcher.getConfig().getShortcutOffer() >= MAX_SHOWS) return;
        // не одразу: на старті і так з'являються вікна (оновлення, зведення друзів), а гравець спершу дивиться на лаунчер
        Timer t = new Timer(DELAY_MS, e -> new Thread(() -> check(launcher), "shortcut-offer").start());
        t.setRepeats(false);
        t.start();
    }

    private static void check(Launcher launcher) {
        try {
            if (!DesktopShortcut.available() || DesktopShortcut.onDesktop()) return;
        } catch (RuntimeException e) {
            return;
        }
        SwingUtilities.invokeLater(() -> {
            // 25.12.2026: гравець саме відповідає на перше запитання. 01.01.2027: і не під будь-яким іншим вікном з питанням
            if (FirstRun.showing() || FirstReady.covered()) {
                maybe(launcher);
                return;
            }
            if (FirstReady.expected()) return; // 01.01.2027: ярлик запропонує «Готово! Грати» після встановлення першої збірки
            if (BuildOffer.taken()) return; // 28.12.2026: по одній картці за запуск, ярлик наступного разу
            Configuration c = launcher.getConfig();
            if (c.getShortcutOffer() >= MAX_SHOWS) return;
            c.setShortcutOffer(c.getShortcutOffer() + 1);
            Persistence.commitAndForget(c);
            Toasts.quiet(FunIcon.Kind.HOUSE, tr("shortcut.offer.title"), tr("shortcut.offer.text"), SHOW_MS,
                    new String[]{tr("shortcut.offer.yes"), tr("shortcut.offer.no")}, k -> {
                        c.setShortcutOffer(ANSWERED);
                        Persistence.commitAndForget(c);
                        if (k == 0) {
                            new Thread(() -> {
                                boolean ok = DesktopShortcut.tryCreate(tr("shortcut.description"));
                                Toasts.quiet(ok ? FunIcon.Kind.CHECK : FunIcon.Kind.CONFUSED, tr("settings.shortcut.title"),
                                        tr(ok ? "shortcut.offer.done" : "settings.shortcut.failed"), null);
                            }, "shortcut-create").start();
                        }
                    });
        });
    }
}
