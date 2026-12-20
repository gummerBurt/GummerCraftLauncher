package com.gummer.launcher.dialog;

import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 1.33: помітна кнопка «Змінити скін» вгорі справа, поруч з плашкою акаунта (AccountChip2). Власник 13.11: скін-система
 * має «вистрибувати» на гравця, щоб було видно, що скін міняється прямо в лаунчері.
 * 16.12.2026 (тестер: «в тебе одночасно виділено і UA, і Скіни, тому візуально трошки конфліктує»): зелений
 * контур лише при наведенні, у спокої плашка така сама, як сусідня «Акаунт ГК». Пульсацію «поки не натиснули» теж
 * прибрано (гаммер того ж дня: «в класиці скіни досі весь час обведені зеленим»).
 */
final class SkinChip2 extends JPanel {


    private boolean hover;

    SkinChip2(Runnable onClick) {
        // редизайн 2: друга за важливістю дія, тому зелений контур, а не суцільна заливка (суцільна лише в «Грати»)
        super(new MigLayout("insets 0 12 0 12, gap 8", "push[][]push", "[grow,center]"));
        setOpaque(false);
        putClientProperty(com.gummer.launcher.look.UiPlace.WHOLE, Boolean.TRUE); // 18.12.2026: обводка редактора на всю плашку
        JLabel icon = new JLabel(com.skcraft.launcher.swing.CrispIcon.of(Launcher.class, "default_skin.png", 20, 20));
        JLabel text = new JLabel(tr("serverAccount.skinChipShort")); // 17.11.2026: у верхньому ряду кнопок
        text.setForeground(com.gummer.launcher.ui2.Ui.TEXT);
        text.setFont(com.gummer.launcher.ui2.Ui.font(Font.BOLD, 13f));
        add(icon, "w 20!, h 20!");
        add(text);
        setToolTipText(tr("tooltip.skinChip"));
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));

        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                // 18.11.2026 (власник: «інколи в повноекранному режимі, коли клацаєш по кнопці зміни дизайну, вона не
                // спрацьовує»): mouseClicked Swing не шле, якщо миша між натисканням і відпусканням зсунулась хоч на піксель.
                // Як у кнопки: відпускання над самою плашкою (воно приходить сюди, лише якщо натискали теж на ній)
                if (!e.getComponent().contains(e.getPoint())) return;
                if (!SwingUtilities.isLeftMouseButton(e)) return;
                onClick.run();
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                hover = false;
                repaint();
            }
        });
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        int arc = com.gummer.launcher.ui2.Ui.RADIUS;
        g2.setColor(com.gummer.launcher.ui2.Ui.alpha(Color.BLACK, 110)); // 17.11.2026: над картинкою сцени
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
        if (hover) {
            g2.setColor(com.gummer.launcher.ui2.Ui.alpha(com.gummer.launcher.ui2.Ui.ACCENT_HOVER, 45));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
        }
        if (hover) {
            com.gummer.launcher.look.Edge.pill(g2, 0, 0, getWidth(), getHeight(), arc, null,
                    com.gummer.launcher.ui2.Ui.alpha(com.gummer.launcher.ui2.Ui.ACCENT_HOVER, 255), 1.5);
        }
        g2.dispose();
        super.paintComponent(g);
    }
}
