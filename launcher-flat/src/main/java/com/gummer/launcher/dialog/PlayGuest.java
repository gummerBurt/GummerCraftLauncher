/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.ServerAccount.AccountException;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.PlayLink;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 27.12.2026: друг дав посилання «Гра з другом» ({@link PlayLink}). Входи ті самі, що в запрошення на сервер
 * ({@link HostGuest}): кнопка на сайті, скопійоване посилання, пошук, меню. Далі одне вікно: збірка є - «Зайти», немає -
 * «Встановити і зайти». Без згоди нічого не встановлюється.
 */
@Log
final class PlayGuest {

    /** Останнє посилання з буфера, яке вже показали: вдруге про нього не питаємо. */
    static final String SEEN = "playLink.seen";
    private static volatile boolean open;

    private PlayGuest() {
    }

    /** Посилання зі сайту, пошуку чи меню. false: це не посилання «Гра з другом». */
    static boolean look(Window owner, Launcher launcher, String text) {
        String id = PlayLink.id(text);
        if (id == null) return false;
        ask(owner, launcher, id, false);
        return true;
    }

    /** Посилання з буфера обміну, лише раз. */
    static void copied(Window owner, Launcher launcher, String id) {
        if (!id.equals(LauncherPrefs.getString(SEEN, ""))) ask(owner, launcher, id, true);
    }

    /** {@code quiet}: гравець нічого не натискав, тож про помилку, власне посилання і під час гри мовчимо. */
    private static void ask(final Window owner, final Launcher launcher, final String id, final boolean quiet) {
        if (open || quiet && (ProgressDialog.isBusy() || GameOverlay.game() != null)) return;
        open = true;
        CommunityDock.background(() -> PlayLink.info(id), i -> {
            try {
                ServerAccount.Login me = ServerAccount.saved();
                boolean own = me != null && i.from.equalsIgnoreCase(me.nick);
                if (quiet) LauncherPrefs.set(SEEN, id);
                if (own || !i.ready) {
                    if (!quiet || !own) say(owner, tr(own ? "playLink.own" : "playLink.notReady", i.from), JOptionPane.INFORMATION_MESSAGE);
                    return;
                }
                show(owner, launcher, i);
            } finally {
                open = false;
            }
        }, e -> {
            open = false;
            log.log(Level.INFO, "Play link is not available: " + e);
            if (quiet && e instanceof AccountException && "play_gone".equals(((AccountException) e).code)) LauncherPrefs.set(SEEN, id);
            if (!quiet) say(owner, FriendsPanel.errorText(e), JOptionPane.WARNING_MESSAGE);
        });
    }

    private static void say(Window owner, String text, int kind) {
        JOptionPane.showMessageDialog(owner, KidUi.dialogText(text, 400), tr("playLink.title"), kind);
    }

    private static void show(Window owner, Launcher launcher, PlayLink.Info i) {
        final Friends.Invite inv = i.toInvite();
        final Instance mine = FriendInvite.installedFor(launcher, inv);
        Object[] o = {tr(mine == null ? "hostGuest.install" : "playLink.join"), tr("hostGuest.later")};
        if (JOptionPane.showOptionDialog(owner, page(i, mine != null), tr("playLink.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]) != 0) return;
        if (mine == null) FriendInvite.installLink(owner, launcher, i);
        else if (i.world != null) FriendInvite.join(null, mine, FriendsPanel.withPort(i.world.address));
        else FriendWait.afterInstall(owner, launcher, inv, mine.getName(), "", i);
    }

    static JComponent page(PlayLink.Info i, boolean have) {
        JPanel p = new JPanel(Mig.of("insets 4 4 8 4, wrap 1, gap 0 10", "[]", ""));
        p.setOpaque(false);
        JPanel h = new JPanel(Mig.of("insets 0, gap 14 4", "[][]", "[][]"));
        h.setOpaque(false);
        h.add(FunIcon.label(FunIcon.Kind.FRIENDS, 52), "spany 2, aligny top");
        h.add(HostGuest.big(tr("playLink.head", i.from), 390), "wrap");
        h.add(KidUi.dialogText(about(i), 390));
        p.add(h);
        p.add(KidUi.dialogText(tr(have ? "playLink.have" : "playLink.text"), 460));
        if (i.world == null) p.add(KidUi.dialogText(tr(i.other ? "playLink.other" : "playLink.noWorld", i.from), 460));
        return com.gummer.launcher.look.LookUi.freeze(p);
    }

    /** «Назва · Minecraft 1.20.1 · Fabric ». */
    static String about(PlayLink.Info i) {
        StringBuilder b = new StringBuilder(i.pack);
        if (!i.mc.isEmpty()) b.append(" · Minecraft ").append(i.mc);
        String l = i.loader.equals("neoforge") ? "NeoForge" : i.loader.isEmpty() ? "" : Character.toUpperCase(i.loader.charAt(0)) + i.loader.substring(1);
        if (!l.isEmpty()) b.append(" · ").append(l);
        return b.toString();
    }
}
