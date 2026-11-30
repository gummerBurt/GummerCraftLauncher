/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Friends;

import javax.swing.*;
import javax.swing.event.AncestorEvent;
import javax.swing.event.AncestorListener;
import java.awt.*;

/**
 * 30.11.2026 (власник: «додати число на "Акаунт", як на "Підтримці"»): червоне число на плашці акаунта в головному
 * вікні: нові заявки в друзі, запрошення без відповіді і непрочитані повідомлення від друзів. Ті самі числа, що на
 * вкладках вікна «Акаунт» ({@code ServerAccountDialog.updateTabTitles}), тут сумою. Раніше про те, що прийшло, поки
 * лаунчер був закритий, видно було лише всередині вікна «Акаунт».
 */
public final class FriendBadge {

    /** Для проб: число замість справжнього стану (-1: справжнє). */
    static volatile int forced = -1;

    private FriendBadge() {
    }

    public static int count() {
        if (forced >= 0) return forced;
        Friends.State s = Friends.state();
        if (s == null) return 0;
        return s.incoming.size() + s.pendingInvites() + s.unreadMessages();
    }

    /** Перемальовувати {@code c} на кожну зміну друзів, поки він у вікні (вікно лаунчера перестворюється після гри). */
    static void follow(final JComponent c) {
        final Runnable r = () -> SwingUtilities.invokeLater(() -> {
            c.revalidate(); // місце під число (insets) з'являється і зникає разом з ним
            c.repaint();
        });
        c.addAncestorListener(new AncestorListener() {
            private boolean on;

            @Override
            public void ancestorAdded(AncestorEvent e) {
                if (on) return;
                on = true;
                Friends.addListener(r);
                c.repaint();
            }

            @Override
            public void ancestorRemoved(AncestorEvent e) {
                if (!on) return;
                on = false;
                Friends.removeListener(r);
            }

            @Override
            public void ancestorMoved(AncestorEvent e) {
            }
        });
    }

    /** Відступ праворуч під число: плашка вузька, і число поверх підпису його закривало (знімок 30.11). */
    static final int GAP = 6;

    /** Скільки місця праворуч забрати під число (0: числа немає). Ширина як у {@link SupportUnread#paint}. */
    static int reserve(JComponent c) {
        int n = count();
        if (n <= 0) return 0;
        FontMetrics fm = c.getFontMetrics(UIManager.getFont("Label.font").deriveFont(Font.BOLD, 10.5f));
        return Math.max(16, fm.stringWidth(n > 9 ? "9+" : String.valueOf(n)) + 9) + GAP;
    }

    /** {@code getInsets} плашки плюс місце під число праворуч: текст скорочується, а не ховається під числом. */
    static Insets insets(JComponent c, Insets base) {
        int r = reserve(c);
        return r == 0 ? base : new Insets(base.top, base.left, base.bottom, base.right + r);
    }

    /** Число праворуч посередині плашки, у звільненому місці (кликати з {@code paintChildren} після super). */
    static void paint(JComponent c, Graphics g, Color ring) {
        int n = count();
        if (n <= 0) return;
        SupportUnread.paint((Graphics2D) g, n, c.getWidth() - GAP - 2, (c.getHeight() - 16) / 2, ring);
    }

    /** Підказка плашки: зі скількома новинами. */
    static String tooltip(String base) {
        int n = count();
        return n > 0 ? com.skcraft.launcher.util.SharedLocale.tr("friends.badgeTip", n) : base;
    }
}
