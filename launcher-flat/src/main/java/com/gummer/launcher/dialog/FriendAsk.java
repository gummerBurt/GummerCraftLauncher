/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.lan.FriendNet;
import com.gummer.launcher.lan.LanAgent;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FriendPlay;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 27.12.2026: «Відкрити світ для друзів?» після звичайної «Грати». Раніше світ відкривався лише після «Граємо!» у
 * помічнику, а «Грати» в тій самій збірці мовчки лишала його закритим. Без згоди світ не відкривається: його бачать друзі.
 */
final class FriendAsk {

    private static final int W = 420;

    private FriendAsk() {
    }

    static void install(final Launcher launcher) {
        com.gummer.launcher.ui.UiHooks.askFriends = (w, in) -> ask(w, launcher, in);
    }

    /** false: гравець закрив вікно, гру не запускати. */
    private static boolean ask(Window owner, Launcher launcher, Instance in) {
        Boolean open = FriendNet.answer(in);
        if (open == null) {
            JCheckBox remember = new JCheckBox(tr("friend.ask.remember"));
            Object[] o = {tr("friend.ask.yes"), tr("friend.ask.no")};
            JCheckBox cheats = FriendNet.asksCheats(in) ? new JCheckBox(tr("friend.ask.cheats"), FriendNet.cheats(in)) : null;
            int r = JOptionPane.showOptionDialog(owner, page(cheats, remember), tr("friend.ask.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]);
            if (r != 0 && r != 1) return false;
            open = r == 0;
            if (cheats != null) FriendNet.cheats(in, cheats.isSelected());
            if (remember.isSelected()) FriendNet.answer(in, open);
        }
        if (open) host(owner, launcher, in);
        return true;
    }

    /** {@code cheats} null: у цій версії чити вмикаються і в грі. */
    static JComponent page(JCheckBox cheats, JCheckBox remember) {
        JPanel p = new JPanel(com.gummer.launcher.swing.Mig.of("insets 4, gap 14 8, wrap 2", "[][]", ""));
        p.setOpaque(false);
        p.add(FunIcon.label(FunIcon.Kind.FRIENDS, 52), "spany " + (cheats == null ? 2 : 3) + ", aligny top");
        p.add(KidUi.dialogText(tr("friend.ask.text"), W));
        if (cheats != null) {
            cheats.setOpaque(false);
            cheats.setToolTipText(tr("friend.cheatsTip"));
            p.add(cheats, "gaptop 4");
        }
        remember.setOpaque(false);
        remember.setToolTipText(tr("friend.ask.rememberTip"));
        p.add(remember, cheats == null ? "gaptop 4" : "");
        return LookUi.freeze(p);
    }

    /** Те саме, що «Граємо!» у помічнику: світ відкриється, щойно гравець у нього зайде. */
    private static void host(Window owner, Launcher launcher, Instance in) {
        FriendPlay.Result had = FriendPlay.existing(in);
        if (had == null) return;
        boolean lan = had.mode == FriendPlay.Mode.LAN;
        LanAgent.hostOnNextLaunch(in.getName(), had.offline);
        FriendWait.host(owner, launcher, in, lan);
    }
}
