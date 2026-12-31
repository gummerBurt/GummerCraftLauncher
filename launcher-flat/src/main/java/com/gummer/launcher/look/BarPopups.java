/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.formdev.flatlaf.ui.FlatPopupFactory;
import com.gummer.launcher.util.FlatClientProperties;
import com.formdev.flatlaf.util.SystemInfo;

import javax.swing.*;
import java.awt.*;

/**
 * 31.12.2026: меню, списки і підказки, які заходять на нижню смугу головного вікна ({@link MorphRootPane#setBar}). Swing
 * малює спливне, що влазить у вікно, у його шарі, а шар закінчується над смугою, тож нижні 34 px зникали. Таке спливне
 * стає окремим вікном системи, як і те, що виходить за край лаунчера. На Linux окремі вікна стають не туди (01.12.2026,
 * {@code FancyLauncher}), тож там спливне піднімається над смугу.
 */
public final class BarPopups extends FlatPopupFactory {

    /** Після кожного UIManager.setLookAndFeel: FlatLaf ставить свою. */
    public static void install() {
        PopupFactory.setSharedInstance(new BarPopups());
    }

    @Override
    public Popup getPopup(Component owner, Component contents, int x, int y) throws IllegalArgumentException {
        int bar = owner == null || contents == null ? Integer.MAX_VALUE : MorphRootPane.barTop(owner);
        boolean over = bar != Integer.MAX_VALUE && crosses(owner, contents, x, y, bar);
        if (over && SystemInfo.isLinux) {
            y = Math.max(0, bar - contents.getPreferredSize().height);
            over = false;
        }
        if (contents instanceof JComponent) {
            JComponent c = (JComponent) contents;
            if (over) {
                c.putClientProperty(FlatClientProperties.POPUP_FORCE_HEAVY_WEIGHT, Boolean.TRUE);
                c.putClientProperty(MINE, Boolean.TRUE);
            } else if (c.getClientProperty(MINE) != null) { // те саме меню, відкрите вище
                c.putClientProperty(FlatClientProperties.POPUP_FORCE_HEAVY_WEIGHT, null);
                c.putClientProperty(MINE, null);
            }
        }
        return super.getPopup(owner, contents, x, y);
    }

    private static final String MINE = "gc.overBar";

    private static boolean crosses(Component owner, Component contents, int x, int y, int bar) {
        Window w = SwingUtilities.getWindowAncestor(owner);
        Dimension d = contents.getPreferredSize();
        return w != null && y + d.height > bar && w.getBounds().intersects(x, y, Math.max(1, d.width), Math.max(1, d.height));
    }
}
