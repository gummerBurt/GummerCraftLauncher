/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.formdev.flatlaf.ui.FlatPasswordFieldUI;
import com.skcraft.launcher.util.SharedLocale;

import javax.swing.*;
import javax.swing.plaf.ComponentUI;
import javax.swing.text.Element;
import javax.swing.text.PasswordView;
import javax.swing.text.View;
import java.awt.*;

/**
 * 23.12.2026 (гаммер про пароль: «курсор стає вкінці, але між ним і останнім символом наче зайвий пробіл є»). Помилка Java
 * за масштабу екрана 125%: крапки малюються з дробовою шириною (6,9), а місце курсора рахується з цілою (8), і з кожною
 * крапкою він тікає далі праворуч. Тут крапки йдуть тим самим кроком, що й курсор.
 */
public final class PasswordUi extends FlatPasswordFieldUI {

    /** Викликає Swing через UIManager. */
    public static ComponentUI createUI(JComponent c) {
        return new PasswordUi();
    }

    /** Один раз після встановлення LaF. */
    public static void install() {
        UIManager.put("PasswordFieldUI", PasswordUi.class.getName());
        UIManager.put(PasswordUi.class.getName(), PasswordUi.class);
    }

    /** 29.12.2026 (гаммер: «бракує кнопки "показати пароль" замість зірочок»): око в кожному полі пароля лаунчера. */
    @Override
    protected void installDefaults() {
        super.installDefaults();
        showRevealButton = true;
        revealIcon = new Eye();
    }

    @Override
    protected JToggleButton createRevealButton() {
        final JToggleButton b = super.createRevealButton();
        b.setIcon(revealIcon);
        b.setContentAreaFilled(false); // закреслене око вже каже, що пароль видно
        b.setFocusable(false); // Tab веде з поля в поле, як і раніше
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        Runnable tip = () -> {
            String s = SharedLocale.tr(b.isSelected() ? "serverAccount.passwordHide" : "serverAccount.newPasswordShow");
            b.setToolTipText(s);
            b.getAccessibleContext().setAccessibleName(s);
        };
        tip.run();
        b.addItemListener(e -> tip.run());
        return b;
    }

    /** Око; закреслене: пароль видно, клік сховає його. */
    private static final class Eye implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            AbstractButton b = c instanceof AbstractButton ? (AbstractButton) c : null;
            g.setColor(b != null && b.getModel().isRollover() ? LookTheme.palette().text : LookTheme.palette().text2);
            g.translate(x, y);
            g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
            p.moveTo(1.5, 9);
            p.curveTo(4, 5, 6.4, 3.8, 9, 3.8);
            p.curveTo(11.6, 3.8, 14, 5, 16.5, 9);
            p.curveTo(14, 13, 11.6, 14.2, 9, 14.2);
            p.curveTo(6.4, 14.2, 4, 13, 1.5, 9);
            p.closePath();
            g.draw(p);
            g.draw(new java.awt.geom.Ellipse2D.Double(6.6, 6.6, 4.8, 4.8)); // edge-ok: лінія іконки, далеко від краю
            if (b != null && b.isSelected()) g.draw(new java.awt.geom.Line2D.Double(3, 15.5, 15, 2.5));
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 18;
        }

        @Override
        public int getIconHeight() {
            return 18;
        }
    }

    @Override
    public View create(Element elem) {
        return new Dots(elem);
    }

    private static final class Dots extends PasswordView {
        Dots(Element e) {
            super(e);
        }

        @Override
        protected int drawEchoCharacter(Graphics g, int x, int y, char c) {
            super.drawEchoCharacter(g, x, y, c);
            return x + step(c);
        }

        /** Java 9+; без Override, бо код збирається під Java 8. */
        protected float drawEchoCharacter(Graphics2D g, float x, float y, char c) {
            g.drawString(String.valueOf(c), x, y);
            return x + step(c);
        }

        private int step(char c) {
            return getContainer().getFontMetrics(getContainer().getFont()).charWidth(c);
        }
    }
}
