/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.Fireworks;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.server.LauncherUsers;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 23.12.2026 (гаммер: «коли юзерів лаунчера буде 10000 (а це дуже скоро) має з'явитись салют та вікно»): привітання з
 * 10 000 гравців, раз на комп'ютер. Число те саме, що в плашці «Користувачів» ({@link LauncherUsers}). Чекає, доки
 * головне вікно на екрані і активне: під час гри його немає, а поверх іншого вікна лаунчера привітання не вискочить.
 * Хто вперше запустить лаунчер, коли гравців вже помітно більше ({@link #LATE}), вікна не побачить: новина стара.
 */
final class UsersParty {

    static final int GOAL = 10000, LATE = 11000;
    private static final String SEEN = "users10000";

    private static JFrame frame;
    private static boolean listening;
    private static Timer wait;

    private UsersParty() {
    }

    /** Головне вікно готове (кожен з трьох виглядів кличе це раз). */
    static void watch(JFrame f, Launcher launcher) {
        frame = f;
        if (listening) return;
        listening = true;
        LauncherUsers.addListener(() -> SwingUtilities.invokeLater(UsersParty::check));
        LauncherUsers.start(launcher.getBaseDir(), launcher.getProperties().getProperty("launcherUsersUrl", ""));
        SwingUtilities.invokeLater(UsersParty::check);
    }

    static boolean due(int users, boolean seen) {
        return !seen && users >= GOAL && users < LATE;
    }

    private static void check() {
        final boolean test = XmasGift.preview("party");
        if (wait != null || !test && !due(LauncherUsers.get(), LauncherPrefs.getBoolean(SEEN, false))) return;
        // 3 с спокою: вікно щойно з'явилось, гравець ще роздивляється
        wait = new Timer(3000, e -> {
            if (frame == null || !frame.isShowing() || !frame.isActive()) return;
            wait.stop();
            if (!test) LauncherPrefs.set(SEEN, true);
            show(frame);
        });
        wait.start();
    }

    /** 24.12.2026 (гаммер: «стандартне вікно лаунчера, для такої події треба щось гарніше»): сцена {@link PartyStage}. */
    static void show(JFrame owner) {
        final JDialog d = DockUi.dialog(owner, tr("party.users.title"), false);
        final PartyStage stage = new PartyStage(() -> Fireworks.party(owner, 60000)); // доки вікно відкрите
        JPanel p = new JPanel(Mig.of("insets 16 18 18 18, wrap 1, gap 0 16", "[" + PartyStage.W + "!,center]", ""));
        p.add(stage, "w " + PartyStage.W + "!, h " + PartyStage.H + "!");
        // висота тексту відома одразу, тож вікно не міняє розмір після появи
        p.add(XmasGift.center(tr("party.users.text"), PartyStage.W - 50));
        JButton ok = KidUi.iconButton(LookUi.primary(new JButton(tr("party.users.ok"))), FunIcon.Kind.HEART);
        ok.setHorizontalTextPosition(SwingConstants.LEADING); // «Вітаю» і сердечко після нього
        ok.addActionListener(e -> d.dispose());
        p.add(ok, "h 40!, wmin 140");
        d.getRootPane().setDefaultButton(ok);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                stage.stop();
                Fireworks.party(owner, 4000); // вікно закрито: ще трохи салюту по всьому лаунчеру
            }
        });
        DockUi.show(d, p, owner);
    }
}
