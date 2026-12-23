/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.swing;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.image.BufferedImage;

public class CustomImageButton extends JButton implements UiFace {

    CustomImageButton instance = this;
    Icon defaultIcon;
    Icon hoverIcon;
    /** 16.12.2026 ~19:00: картинка кнопки як є (для малювання меншою, ніж задумано) і своя картинка гравця. */
    private BufferedImage source, hoverSource, faceIcon;
    private int iconW, iconH;
    private Rectangle drawn;

    public CustomImageButton(BufferedImage icon, int width, int height, String tooltip) {
        super(null, null);
        source = icon;
        iconW = width;
        iconH = height;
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
        source = icon;
        hoverSource = null;
        iconW = width;
        iconH = height;
        defaultIcon = (Icon) r[2];
        hoverIcon = (Icon) r[3];
        setDisabledIcon((Icon) r[4]);
        setIcon(hovered ? hoverIcon : defaultIcon);
    }

    // ------------------------------------------------------------------ 16.12.2026 ~19:00: редактор інтерфейсу

    /** Підпис, рамка і фон намальовані в самій картинці: окремо їх не сховати, лише замінити всю картинку своєю. */
    @Override
    public void setFace(Face face) {
        BufferedImage icon = face != null ? face.icon : null;
        if (icon == faceIcon) return;
        faceIcon = icon;
        repaint();
    }

    @Override
    public boolean faceText() {
        return false;
    }

    @Override
    public boolean faceFrame() {
        return false;
    }

    @Override
    public boolean faceBack() {
        return false;
    }

    /** Своя картинка не прямокутна: хоч один її кут прозорий. */
    public boolean ownShape() {
        BufferedImage i = faceIcon;
        if (i == null || !i.getColorModel().hasAlpha()) return false;
        int x = i.getWidth() - 1, y = i.getHeight() - 1;
        return (i.getRGB(0, 0) >>> 24) < 40 || (i.getRGB(x, 0) >>> 24) < 40 || (i.getRGB(0, y) >>> 24) < 40 || (i.getRGB(x, y) >>> 24) < 40;
    }

    /** Де намальована картинка, коли кнопка не звичайна (своя картинка чи менша за картинку), інакше null. */
    public Rectangle drawnRect() {
        return drawn;
    }

    @Override
    protected void paintComponent(Graphics g) {
        Insets in = getInsets();
        int aw = getWidth() - in.left - in.right, ah = getHeight() - in.top - in.bottom;
        boolean hover = getModel().isRollover() || getIcon() == hoverIcon;
        boolean pressed = getModel().isPressed() && getModel().isArmed();
        if (faceIcon != null) {
            // своя картинка на всю кнопку (поля кнопки теж, бо гравець малює кнопку цілком)
            drawn = fitRect(faceIcon, 0, 0, getWidth(), getHeight());
            UiFace.paintIcon((Graphics2D) g, faceIcon, 0, 0, getWidth(), getHeight(), hover && isEnabled(), pressed);
            return;
        }
        // лише кнопка, якій редактор змінив розмір (UiFace.SIZED): деінде все як було
        if (source != null && Boolean.TRUE.equals(getClientProperty(UiFace.SIZED)) && (aw < iconW - 1 || ah < iconH - 1) && aw > 0 && ah > 0) {
            // кнопку зробили меншою за картинку (редактор інтерфейсу): картинка зменшується, а не обрізається
            BufferedImage img = !isEnabled() ? source : hover ? hovered() : source;
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                if (!isEnabled()) g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.5f));
                drawn = fitRect(img, in.left, in.top, aw, ah);
                UiFace.paintIcon(g2, img, in.left, in.top, aw, ah, false, false);
            } finally {
                g2.dispose();
            }
            return;
        }
        drawn = null;
        super.paintComponent(g);
    }

    private BufferedImage hovered() {
        if (hoverSource == null && source != null) {
            Image h = getHoveredImage(source);
            hoverSource = h instanceof BufferedImage ? (BufferedImage) h : source;
        }
        return hoverSource != null ? hoverSource : source;
    }

    private static Rectangle fitRect(BufferedImage img, int x, int y, int w, int h) {
        double k = Math.min(w / (double) img.getWidth(), h / (double) img.getHeight());
        int iw = (int) Math.round(img.getWidth() * k), ih = (int) Math.round(img.getHeight() * k);
        return new Rectangle(x + (w - iw) / 2, y + (h - ih) / 2, iw, ih);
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
