/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.util.SharedLocale;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;

/**
 * 16.12.2026 (гаммер: «дай можливість ЧЕРВОНИМ ПЕРЕМИКАЧЕМ перенести і світи на меншу версію ... шоб юзер знав, шо це
 * небезпечно»): підтвердження для світу з новішої гри. Кнопка дії працює, лише коли ввімкнено червоний перемикач.
 */
final class DangerDialog {

    final JDialog d;
    final JCheckBox risk = new JCheckBox();
    final JButton go = new JButton(tr("risk.go"));
    private final Window owner;
    private boolean agreed;

    DangerDialog(Window owner, String text) {
        this.owner = owner;
        d = new JDialog(owner, tr("risk.title"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        JPanel root = KidUi.column();
        root.add(KidUi.header(FunIcon.Kind.CONFUSED, tr("risk.title"), text));
        root.add(KidUi.dangerRow(tr("risk.switch"), tr("risk.switchSub"), risk, KidUi.W - 90), "wmin 0, gaptop 6");
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.putClientProperty("FlatLaf.styleClass", null);
        cancel.addActionListener(e -> d.dispose());
        go.putClientProperty("FlatLaf.style", "background: " + LookUi.hex(LookTheme.palette().danger)
                + "; foreground: #FFFFFF; arc: " + LookTheme.palette().buttonArc);
        go.setEnabled(false);
        go.addActionListener(e -> {
            agreed = true;
            d.dispose();
        });
        risk.addItemListener(e -> go.setEnabled(risk.isSelected()));
        JPanel buttons = new JPanel(new MigLayout("insets 0, gap 8", "push[][]", "[34!]"));
        buttons.setOpaque(false);
        buttons.add(cancel, "h 34!");
        buttons.add(go, "h 34!");
        root.add(buttons, "gaptop 6");
        d.setContentPane(root);
        d.getRootPane().setDefaultButton(cancel); // Enter нічого не псує
    }

    /** true: гравець увімкнув перемикач і підтвердив. */
    boolean ask() {
        LookUi.decorate(d, owner);
        KidUi.refit(d);
        d.setVisible(true);
        return agreed;
    }

    private static String tr(String key) {
        return SharedLocale.tr(key);
    }
}
