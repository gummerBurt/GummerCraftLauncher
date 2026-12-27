/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.PackSource;
import com.gummer.launcher.ui.UiHooks;

import javax.swing.JComponent;
import java.awt.Cursor;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import static com.skcraft.launcher.util.SharedLocale.tr;

/** 27.12.2026: клік по збірці на сторінці гравця відкриває модпак у каталозі лаунчера. */
final class PackOpen {

    private PackOpen() {
    }

    /** {@code close}: закрити сторінку гравця, коли модпак знайдено. Не знайдено чи немає мережі: сторінка залишається. */
    static void on(final JComponent c, final String src, final Runnable close) {
        for (java.awt.event.MouseListener l : c.getMouseListeners()) if (l instanceof Click) c.removeMouseListener(l);
        boolean can = PackSource.known(src) && BuildShare.launcher != null;
        c.setCursor(can ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : null);
        if (can) c.addMouseListener(new Click(c, src, close));
    }

    static String tip(String src) {
        return tr("pack.open.tip", site(src));
    }

    private static String site(String src) {
        return PackSource.curse(src) ? "CurseForge" : "Modrinth";
    }

    private static final class Click extends MouseAdapter {
        private final JComponent c;
        private final String src;
        private final Runnable close;
        private boolean busy;

        Click(JComponent c, String src, Runnable close) {
            this.c = c;
            this.src = src;
            this.close = close;
        }

        @Override
        public void mouseReleased(MouseEvent e) {
            if (e.getButton() != MouseEvent.BUTTON1 || busy || !c.contains(e.getPoint())) return;
            busy = true;
            c.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            CommunityDock.background(() -> new ModrinthBrowse.Hit[]{PackSource.find(BuildShare.launcher, src)}, found -> {
                done();
                if (!c.isShowing()) return; // сторінку вже закрили
                UiHooks.OpenProject open = UiHooks.openProject;
                if (found[0] == null || open == null) {
                    Toasts.show(FunIcon.Kind.CONFUSED, tr("pack.open.failed"), tr("pack.open.gone", site(src)), null);
                    return;
                }
                close.run();
                open.open(found[0], ModrinthBrowse.Kind.MODPACK, PackSource.curse(src));
            }, ex -> {
                done();
                Toasts.show(FunIcon.Kind.CONFUSED, tr("pack.open.failed"), tr("pack.open.net", site(src)), null);
            });
        }

        private void done() {
            busy = false;
            c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }
    }
}
