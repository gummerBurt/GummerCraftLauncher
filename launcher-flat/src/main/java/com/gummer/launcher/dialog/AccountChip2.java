package com.gummer.launcher.dialog;

import com.gummer.launcher.account.ServerAccount;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;
import net.miginfocom.swing.MigLayout;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 1.33: аккаунт на ГаммерКрафті в боковій панелі над Telegram (необов'язковий акаунт, ServerAccountDialog), 200x45.
 * Два рядки: дрібно «Аккаунт на ГаммерКрафті», під ним жирно «Увійти» або нік; зліва значок або голова скіна StalDayZ.
 *
 * <p>Де вже пробували (13.11): п'ятою кнопкою внизу виштовхувала «Запуск» за край вікна на групах з вибором версії,
 * вгорі справа налазила на лого збірки і довгий напис обрізався.</p>
 */
final class AccountChip2 extends JPanel {

    private static final int HEAD = 22;

    private final Launcher launcher;
    private final JLabel icon = new JLabel();
    private final JLabel text = new JLabel();
    private final JLabel caption = new JLabel(tr("serverAccount.chipShort"));
    private final Icon userIcon;
    private boolean hover;
    private int refreshId;
    /** Голова останнього завантаженого скіна: refresh() викликається на кожне відкриття вікна акаунта, і без цього
     *  голова на секунду мінялась на значок, поки скін качався знову (власник 13.11). */
    private String headUuid;
    private Icon headIcon;

    AccountChip2(Launcher launcher, Runnable onClick) {
        // редизайн 2: картка профілю в рейці, 232x56: голова 32, підпис і нік (стрілка «>» не влазила разом з підписом)
        // 17.11.2026: у верхньому ряду кнопок, висота 36: голова 22, дрібний підпис «Акаунт ГК» і нік
        super(new MigLayout("insets 0 10 0 12, gap 8 0", "[][grow]", "[grow,center]"));
        this.launcher = launcher;
        setOpaque(false);
        putClientProperty(com.gummer.launcher.look.UiPlace.WHOLE, Boolean.TRUE); // 18.12.2026: обводка редактора на всю плашку
        userIcon = new com.gummer.launcher.look.UserIcon(HEAD - 6); // 20.11.2026: векторний замість user.png 16x16
        text.setForeground(com.gummer.launcher.ui2.Ui.TEXT);
        text.setFont(com.gummer.launcher.ui2.Ui.font(Font.BOLD, 12.5f));
        caption.setForeground(com.gummer.launcher.ui2.Ui.TEXT_3);
        caption.setFont(com.gummer.launcher.ui2.Ui.font(Font.PLAIN, 11f));
        icon.setHorizontalAlignment(SwingConstants.CENTER);
        add(icon, "w 22!, h 22!");
        JPanel lines = new JPanel(new MigLayout("insets 0, gap 0, wrap 1", "[grow,fill]", "[]0[]"));
        lines.setOpaque(false);
        lines.add(caption, "wmin 0");
        lines.add(text, "wmin 0");
        add(lines, "growx, wmin 0");
        // клавіатура: Tab доходить сюди, пробіл чи Enter відкриває акаунт
        setFocusable(true);
        getAccessibleContext().setAccessibleName(tr("serverAccount.chip"));
        addFocusListener(new java.awt.event.FocusAdapter() {
            @Override
            public void focusGained(java.awt.event.FocusEvent e) {
                repaint();
            }

            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                repaint();
            }
        });
        for (String key : new String[]{"SPACE", "ENTER"}) {
            getInputMap(WHEN_FOCUSED).put(KeyStroke.getKeyStroke(key), "open");
        }
        getActionMap().put("open", new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                onClick.run();
            }
        });
        setToolTipText(tr("tooltip.serverAccount"));
        FriendBadge.follow(this); // 30.11.2026: число новин від друзів, як на «Підтримці»
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                // 18.11.2026 (власник: «інколи в повноекранному режимі, коли клацаєш по кнопці зміни дизайну, вона не
                // спрацьовує»): mouseClicked Swing не шле, якщо миша між натисканням і відпусканням зсунулась хоч на піксель.
                // Як у кнопки: відпускання над самою плашкою (воно приходить сюди, лише якщо натискали теж на ній)
                if (!e.getComponent().contains(e.getPoint())) return;
                if (SwingUtilities.isLeftMouseButton(e)) onClick.run();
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
        refresh();
    }

    private final Runnable cacheListener = () -> SwingUtilities.invokeLater(this::refresh);

    @Override
    public void addNotify() {
        super.addNotify();
        com.gummer.launcher.account.AccountCache.addListener(cacheListener);
    }

    @Override
    public void removeNotify() {
        com.gummer.launcher.account.AccountCache.removeListener(cacheListener);
        super.removeNotify();
    }

    /** Перечитати збережений вхід: нік, голова скіна (з AccountCache, без мережі). */
    void refresh() {
        final int id = ++refreshId;
        ServerAccount.Login login = ServerAccount.saved();
        if (login == null) {
            icon.setIcon(userIcon);
            text.setText(tr("serverAccount.chipLogin"));
        } else {
            icon.setIcon(login.uuid != null && login.uuid.equals(headUuid) && headIcon != null ? headIcon : userIcon);
            text.setText(login.nick);
            final String uuid = login.uuid;
            // 29.11.2026: голова з AccountCache (той самий скін, що у вікні акаунта), а не три запити до серверів на
            // кожне відкриття вікна; кеш оновлюється у фоні і сам кличе refresh() (addNotify)
            BufferedImage skin = com.gummer.launcher.account.AccountCache.ownSkin();
            BufferedImage head = null;
            try {
                if (skin != null) head = head(skin);
            } catch (RuntimeException ignored) {
                // без голови лишається значок
            }
            final BufferedImage h = head;
            if (h != null) {
                headUuid = uuid;
                headIcon = new com.skcraft.launcher.swing.CrispIcon(h, HEAD, HEAD);
                icon.setIcon(headIcon);
            }
        }
        revalidate();
        repaint();
    }

    /** Обличчя скіна з капюшоном, 8x8 (збільшує CrispIcon одразу до фізичних пікселів, без розмиття). */
    private static BufferedImage head(BufferedImage skin) {
        if (skin == null || skin.getWidth() < 64 || skin.getHeight() < 32) return null;
        BufferedImage small = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = small.createGraphics();
        g.drawImage(skin.getSubimage(8, 8, 8, 8), 0, 0, null);
        g.drawImage(skin.getSubimage(40, 8, 8, 8), 0, 0, null);
        g.dispose();
        return small;
    }

    @Override
    protected void paintComponent(Graphics g) {
        // редизайн 2: поверхня рейки на тон світліша, при наведенні ще світліша, фокус зеленою рамкою
        Graphics2D g2 = com.gummer.launcher.ui2.Ui.smooth(g);
        int arc = com.gummer.launcher.ui2.Ui.RADIUS;
        // 17.11.2026: над картинкою сцени, як кнопки «Вікі» і «Підтримка» (Btn GHOST onScene)
        g2.setColor(com.gummer.launcher.ui2.Ui.alpha(Color.BLACK, 110));
        g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
        if (hover) {
            g2.setColor(com.gummer.launcher.ui2.Ui.alpha(Color.WHITE, 28));
            g2.fillRoundRect(0, 0, getWidth(), getHeight(), arc, arc);
        }
        if (isFocusOwner()) com.gummer.launcher.ui2.Ui.focusRing(g2, getWidth(), getHeight(), arc);
        g2.dispose();
        super.paintComponent(g);
    }

    /** 30.11.2026: червоне число (заявки, запрошення, повідомлення від друзів) поверх тексту плашки. */
    @Override
    protected void paintChildren(Graphics g) {
        super.paintChildren(g);
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            FriendBadge.paint(this, g2, com.gummer.launcher.ui2.Ui.BG);
        } finally {
            g2.dispose();
        }
    }

    @Override
    public String getToolTipText() {
        return FriendBadge.tooltip(super.getToolTipText());
    }

    @Override
    public Insets getInsets() {
        return FriendBadge.insets(this, super.getInsets());
    }
}
