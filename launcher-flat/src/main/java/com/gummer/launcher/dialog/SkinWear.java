/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.AccountCache;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.account.ServerAccount.Target;
import com.gummer.launcher.curseforge.CurseForge;
import com.gummer.launcher.swing.NativeFileDialog;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;
import java.util.concurrent.Callable;

import static com.skcraft.launcher.util.SharedLocale.tr;

/** 27.12.2026: вдягнути, домалювати чи скачати скін поза вікном «Скіни» (публікація у «Спільноті», «Мої скіни»). */
final class SkinWear {

    private SkinWear() {
    }

    /** Куди вдягнути; null: передумав. */
    private static Target ask(Window owner) {
        Object[] o = {Target.GUMMERCRAFT.title, Target.STALDAYZ.title, tr("friends.cancel")};
        JPanel p = new JPanel(com.gummer.launcher.swing.Mig.of("insets 0, wrap 1", "[]", ""));
        p.setOpaque(false);
        p.add(KidUi.dialogText(Target.GUMMERCRAFT.title + " - " + low(tr("serverAccount.skinDesc.gummercraft")), 360));
        p.add(KidUi.dialogText(Target.STALDAYZ.title + " - " + low(tr("serverAccount.skinDesc.staldayz")), 360), "gaptop 6");
        int r = JOptionPane.showOptionDialog(owner, p, tr("community.skin.where"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]);
        return r == 0 ? Target.GUMMERCRAFT : r == 1 ? Target.STALDAYZ : null;
    }

    private static String low(String s) {
        return s.isEmpty() ? s : s.substring(0, 1).toLowerCase(java.util.Locale.ROOT) + s.substring(1);
    }

    /** {@code png} читається у фоні після вибору сервера; {@code after} у потоці Swing, коли скін уже на гравці. */
    static void wear(Window owner, Callable<byte[]> png, boolean slim, Runnable after) {
        if (!CommunityDock.needLogin()) return;
        Target t = ask(owner);
        if (t != null) send(t, png, slim, after);
    }

    private static void send(final Target t, final Callable<byte[]> png, final boolean slim, final Runnable after) {
        final Launcher l = BuildShare.launcher;
        final ServerAccount.Login me = ServerAccount.saved();
        if (l == null || me == null) return;
        Toasts.done(FunIcon.Kind.SKIN, tr("community.skin.wearing"), tr("serverAccount.uploading"));
        CommunityDock.background(() -> {
            byte[] b = png.call();
            new ServerAccount(l.getProperties()).uploadSkin(t, me, b, slim);
            AccountCache.skinUploaded(t, b);
            return b;
        }, b -> {
            Toasts.done(FunIcon.Kind.SKIN, tr("community.skin.worn", t.title), tr("community.skin.wornText"));
            if (after != null) after.run();
        }, CommunityDock::toastError);
    }

    /** Малювалка з цим скіном; «Застосувати» вдягне його там, де гравець обрав. */
    static void paint(Window owner, int[] px, boolean slim) {
        final Launcher l = BuildShare.launcher;
        if (l == null || px == null || !CommunityDock.needLogin()) return;
        final Target t = ask(owner);
        if (t == null) return;
        final String where = t == Target.STALDAYZ ? "staldayz" : "gummercraft";
        SkinPaint.open(owner, l.getBaseDir(), where, t.title, px, slim, true, (png, s) ->
                send(t, () -> png, s, () -> SkinPaint.forget(l.getBaseDir(), where)));
    }

    /** «Скачати»: вікно збереження одразу в «Завантаженнях». Назва файла, якщо збережено; null: передумав. */
    static String save(Component at, byte[] png, String name) throws IOException {
        NativeFileDialog fd = new NativeFileDialog(at).filter(tr("serverAccount.pngFilter"), "png").fileName(name);
        List<File> dirs = CurseForge.downloadDirs();
        if (!dirs.isEmpty()) fd.folder(dirs.get(0));
        File f = fd.saveFile();
        if (f == null) return null;
        Files.write(f.toPath(), png);
        return f.getName();
    }
}
