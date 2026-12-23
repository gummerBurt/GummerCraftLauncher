/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.formdev.flatlaf.ui.FlatPasswordFieldUI;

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
