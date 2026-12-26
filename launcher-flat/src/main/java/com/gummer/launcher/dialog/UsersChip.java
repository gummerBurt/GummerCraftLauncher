/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.i18n.Lang;
import com.gummer.launcher.server.LauncherUsers;
import com.skcraft.launcher.Launcher;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.text.NumberFormat;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 06.12.2026: лічильник «Користувачів: N» у Liquid Glass плашкою в стилі «Акаунт ГК» і «Скіни» (гаммер: «між прапорами
 * та над "грати з другом", в стилі іконок увійти скіни та прапори»). Та сама скляна підкладка ({@link SkinChip#paintGlassChip}),
 * ширина колонки 112, два рядки: дрібно сірий підпис з lang ({@code launcher.usersSince} без числа і двокрапки), під ним
 * жирно число; ліворуч іконка «друзі». Не натискається. Числа немає ({@link LauncherUsers#get()} = -1): схована.
 * Класика і Бібліотека далі показують картку {@link com.gummer.launcher.look.UsersLine}.
 */
final class UsersChip extends JPanel {

    private static final int ICON = 22;

    private final Launcher launcher;
    private final JLabel icon = new JLabel();
    private final JLabel caption = new JLabel();
    private final JLabel number = new JLabel();
    private final Font captionFont, numberFont;
    private double zoom = 1.0;
    private final Runnable onChange = () -> SwingUtilities.invokeLater(this::refresh);

    UsersChip(Launcher launcher) {
        super(Mig.of("insets 0 8 0 8, gap 6 0", "[][grow]", "[grow, center]"));
        this.launcher = launcher;
        setOpaque(false);
        putClientProperty(com.gummer.launcher.look.UiPlace.WHOLE, Boolean.TRUE); // 18.12.2026: обводка редактора на всю плашку
        // кольори і шрифти як у AccountChip: підпис сірий на 2 pt менший, число біле жирне
        number.setForeground(new Color(235, 235, 235));
        number.setFont(Fonts.derive(number.getFont(), Font.BOLD));
        caption.setForeground(new Color(190, 190, 190));
        caption.setFont(caption.getFont().deriveFont(caption.getFont().getSize2D() - 2f));
        captionFont = caption.getFont();
        numberFont = number.getFont();
        icon.setHorizontalAlignment(SwingConstants.CENTER);
        icon.setIcon(new FunIcon(FunIcon.Kind.FRIENDS, ICON - 2));
        add(icon, "w " + ICON + "!, h " + ICON + "!");
        // 06.12.2026 (гаммер, знімок з MacBook): колонка фіксована 112 px, а шрифт macOS ширший, тож «Користувачів»
        // обрізалось до «Користува...». Після розкладки підпис зменшується, доки не влізе (fitCaption), не менше 70%.
        JPanel lines = new JPanel(Mig.of("insets 0, gap 0, wrap 1", "[grow]", "[]0[]")) {
            @Override
            public void doLayout() {
                super.doLayout();
                fitCaption();
            }
        };
        lines.setOpaque(false);
        lines.add(caption, "wmin 0");
        lines.add(number, "wmin 0");
        add(lines, "growx, wmin 0");
        com.gummer.launcher.look.Fireworks.egg(this); // 16.12.2026: пасхалка
        LauncherUsers.start(launcher.getBaseDir(), launcher.getProperties().getProperty("launcherUsersUrl", ""));
        refresh();
    }

    /** Масштаб Liquid Glass, як у AccountChip.setZoom. */
    void setZoom(double z) {
        if (z == zoom) return;
        zoom = z;
        int box = (int) Math.round(ICON * z), pad = (int) Math.round(8 * z);
        MigLayout lay = (MigLayout) getLayout();
        Mig.layout(lay, "insets 0 " + pad + " 0 " + pad + ", gap " + (int) Math.round(6 * z) + " 0");
        lay.setComponentConstraints(icon, "w " + box + "!, h " + box + "!");
        icon.setIcon(new FunIcon(FunIcon.Kind.FRIENDS, box - (int) Math.round(2 * z)));
        caption.setFont(captionFont.deriveFont((float) (captionFont.getSize2D() * z)));
        number.setFont(numberFont.deriveFont((float) (numberFont.getSize2D() * z)));
        revalidate();
        repaint();
    }

    /** Підпис на всю ширину рядка: якщо текст ширший за місце, шрифт менший (до 70% від звичайного), без трикрапки. */
    private void fitCaption() {
        int avail = caption.getWidth();
        String t = caption.getText();
        if (avail <= 0 || t == null || t.isEmpty()) return;
        Font base = captionFont.deriveFont((float) (captionFont.getSize2D() * zoom));
        float size = base.getSize2D();
        int need = caption.getFontMetrics(base).stringWidth(t);
        if (need > avail) size = Math.max(size * 0.7f, size * avail / need - 0.25f);
        if (Math.abs(caption.getFont().getSize2D() - size) > 0.01f) caption.setFont(base.deriveFont(size));
    }

    private NumberFormat numberFormat() {
        try {
            String[] p = Lang.getFromName(launcher.getConfig().getLang()).getId().split("_"); // uk_ua, en_us
            return NumberFormat.getIntegerInstance(new java.util.Locale(p[0], p.length > 1 ? p[1].toUpperCase(java.util.Locale.ROOT) : ""));
        } catch (Exception e) {
            return NumberFormat.getIntegerInstance();
        }
    }

    private void refresh() {
        int n = LauncherUsers.get();
        boolean show = n > 0;
        if (show) {
            // число в форматі мови лаунчера (3 881 / 3,881); підпис = текст з lang без числа і двокрапки в кінці
            String num = numberFormat().format(n);
            String text = tr("launcher.usersSince", num);
            int at = text.lastIndexOf(num);
            String cap = at >= 0 ? (text.substring(0, at) + text.substring(at + num.length())).trim() : text;
            if (cap.endsWith(":")) cap = cap.substring(0, cap.length() - 1).trim();
            caption.setText(cap);
            number.setText(at >= 0 ? num : "");
        }
        if (show != isVisible()) setVisible(show);
        revalidate();
        repaint();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        LauncherUsers.addListener(onChange);
        refresh();
    }

    @Override
    public void removeNotify() {
        LauncherUsers.removeListener(onChange);
        super.removeNotify();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        SkinChip.paintGlassChip(g2, this, false);
        g2.dispose();
        super.paintComponent(g);
    }
}
