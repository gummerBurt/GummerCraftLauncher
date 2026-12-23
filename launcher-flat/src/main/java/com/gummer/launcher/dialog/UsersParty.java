/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.Fireworks;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.server.LauncherUsers;
import com.skcraft.launcher.Launcher;
import net.miginfocom.swing.MigLayout;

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
        if (wait != null || !due(LauncherUsers.get(), LauncherPrefs.getBoolean(SEEN, false))) return;
        // 3 с спокою: вікно щойно з'явилось, гравець ще роздивляється
        wait = new Timer(3000, e -> {
            if (frame == null || !frame.isShowing() || !frame.isActive()) return;
            wait.stop();
            LauncherPrefs.set(SEEN, true);
            show(frame);
        });
        wait.start();
    }

    static void show(JFrame owner) {
        Fireworks.party(owner);
        final JDialog d = new JDialog(owner, tr("party.users.title"), Dialog.ModalityType.APPLICATION_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel p = new JPanel(new MigLayout("insets 24 28 20 28, wrap 1, gap 0 14, fillx", "[grow,center]", ""));
        p.setOpaque(false);
        p.add(FunIcon.label(FunIcon.Kind.PARTY, 64));
        // висота тексту відома одразу (dialogText), тож вікно не міняє розмір після появи
        p.add(KidUi.dialogText(tr("party.users.text"), 400));
        JButton ok = KidUi.iconButton(LookUi.primary(new JButton(tr("party.users.ok"))), FunIcon.Kind.HEART);
        ok.setHorizontalTextPosition(SwingConstants.LEADING); // «Ок» і сердечко після нього
        ok.addActionListener(e -> d.dispose());
        p.add(ok, "h 38!, wmin 120");
        d.setContentPane(p);
        d.getRootPane().setDefaultButton(ok);
        LookUi.decorate(d, owner);
        KidUi.refit(d);
        d.setVisible(true);
    }
}
