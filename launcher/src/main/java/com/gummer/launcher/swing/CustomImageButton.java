/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.swing;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.image.BufferedImage;

public class CustomImageButton extends JButton {

    CustomImageButton instance = this;
    Icon defaultIcon;
    Icon hoverIcon;

    public CustomImageButton(BufferedImage icon, int width, int height, String tooltip) {
        super(null, null);
        // 20.11.2026: картинка готується у фізичних пікселях екрана (CrispIcon), а не в логічних з розтягуванням
        // Java на 125-150%, тож піксельні написи кнопок не розмиваються
        defaultIcon = new com.skcraft.launcher.swing.CrispIcon(icon, width, height);
        hoverIcon = new com.skcraft.launcher.swing.CrispIcon(getHoveredImage(icon), width, height);
        setDisabledIcon(new com.skcraft.launcher.swing.CrispIcon(GrayFilter.createDisabledImage(icon), width, height));
        setIcon(defaultIcon);
        this.setOpaque(false);
        this.setContentAreaFilled(false);
        this.setBorderPainted(false);
        this.setFocusPainted(false);
        // 16.11.2026: поля сталі (старі FlatLaf 2/14), щоб тема вигляду (Button.margin) не роздувала кнопку-картинку
        this.setMargin(new Insets(2, 14, 2, 14));

        ToolTipManager.sharedInstance().setInitialDelay(700);
        this.setToolTipText(tooltip);

        this.addMouseListener(new MouseAdapter() {
            public void mouseEntered(java.awt.event.MouseEvent evt) {
                instance.setIcon(hoverIcon);
                instance.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            }

            public void mouseExited(java.awt.event.MouseEvent evt) {
                instance.setIcon(defaultIcon);
            }
        });
    }

    /** Замінити картинку кнопки (наприклад, кнопка соцмережі вибраної збірки); стан наведення зберігається. */
    /**
     * 28.11.2026 (власник: гальмує «швидке перемикання між модпаками»): вікно ставить картинку кнопки на кожен вибір
     * збірки, і щоразу робились три нові іконки (попіксельна підсвітка, сіра копія, зменшення). Готові іконки за
     * картинкою і розміром; картинки кнопок постійні (кеш FrameImages), тож їх кілька.
     */
    private static final java.util.Map<BufferedImage, Object[]> READY = new java.util.WeakHashMap<BufferedImage, Object[]>();
    private BufferedImage shown;
    private int shownW, shownH;

    public void setImage(BufferedImage icon, int width, int height) {
        if (icon == shown && width == shownW && height == shownH) return;
        boolean hovered = getIcon() == hoverIcon;
        Object[] r;
        synchronized (READY) {
            r = READY.get(icon);
        }
        if (r == null || (Integer) r[0] != width || (Integer) r[1] != height) {
            r = new Object[]{width, height, new com.skcraft.launcher.swing.CrispIcon(icon, width, height),
                    new com.skcraft.launcher.swing.CrispIcon(getHoveredImage(icon), width, height),
                    new com.skcraft.launcher.swing.CrispIcon(GrayFilter.createDisabledImage(icon), width, height)};
            synchronized (READY) {
                READY.put(icon, r);
            }
        }
        shown = icon;
        shownW = width;
        shownH = height;
        defaultIcon = (Icon) r[2];
        hoverIcon = (Icon) r[3];
        setDisabledIcon((Icon) r[4]);
        setIcon(hovered ? hoverIcon : defaultIcon);
    }

    public static Image getResizedImage(BufferedImage icon, int width, int height) {
        Image tmp = icon.getScaledInstance(width, height, Image.SCALE_SMOOTH);
        BufferedImage resize = new BufferedImage(width, height, BufferedImage.TYPE_INT_ARGB);

        Graphics2D g2d = resize.createGraphics();
        g2d.drawImage(tmp, 0, 0, null);
        g2d.dispose();

        return resize;
    }

    private static Image getHoveredImage(Image source) {
        BufferedImage bi = new BufferedImage(
            source.getWidth(null),
            source.getHeight(null),
            BufferedImage.TYPE_INT_ARGB);

        int[] pixel = {0, 0, 0, 0};
        float[] hsbvals = {0, 0, 0};

        bi.getGraphics().drawImage(source, 0, 0, null);

        for (int i = 0; i < bi.getHeight(); i++) {
            for (int j = 0; j < bi.getWidth(); j++) {
                bi.getRaster().getPixel(j, i, pixel);
                Color.RGBtoHSB(pixel[0], pixel[1], pixel[2], hsbvals);
                Color c = new Color(Color.HSBtoRGB(hsbvals[0], hsbvals[1], hsbvals[2] * 0.87F));
                bi.getRaster().setPixel(j, i, new int[]{c.getRed(), c.getGreen(), c.getBlue(), pixel[3]});
            }
        }

        return bi;
    }
}
