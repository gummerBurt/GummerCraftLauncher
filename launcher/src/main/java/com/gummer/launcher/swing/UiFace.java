/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.swing;

import java.awt.Graphics2D;
import java.awt.Image;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.util.Map;
import java.util.WeakHashMap;

/**
 * 16.12.2026 ~19:00 (гаммер: «завантажувати власні іконки для "запуск", усіх кнопок ... приховувати текст кнопок та
 * видаляти/повертати рамку кнопки (на випадок якщо він замість наших кнопок захоче просто свої кнопки намалювати)»):
 * кнопка, якій редактор інтерфейсу (look.UiPlace) міняє вигляд. Кожна кнопка малює своє сама, тож рамка лишається
 * рамкою цієї кнопки, а підпис її підписом; редактор лише каже, що показувати.
 */
public interface UiFace {

    /** Клієнтська властивість (Boolean.TRUE): редактор змінив кнопці ширину чи висоту. */
    String SIZED = "gummer.uiFace.sized";

    /**
     * Що показувати. icon: своя картинка гравця замість значка кнопки (null: своя кнопки); text, frame, back: підпис,
     * рамка і фон (заливка) кнопки; tx, ty: зсув підпису в частках ширини і висоти кнопки (16.12.2026 ~19:30).
     */
    final class Face {
        public static final Face PLAIN = new Face(null, true, true, true, 0, 0);
        public final BufferedImage icon;
        public final boolean text, frame, back;
        public final double tx, ty;
        /** Розмір підпису (1 звичайний), 16.12.2026 ~19:35. */
        public final double ts;

        public Face(BufferedImage icon, boolean text, boolean frame, boolean back, double tx, double ty) {
            this(icon, text, frame, back, tx, ty, 1);
        }

        public Face(BufferedImage icon, boolean text, boolean frame, boolean back, double tx, double ty, double ts) {
            this(icon, text, frame, back, tx, ty, ts, -1, null);
        }

        /** 16.12.2026 ~20:00: ще колір підпису (-1 свій кнопки) і шрифт (null звичайний, див. {@link UiFace#font}). */
        public final int textColor;
        public final String font;

        public Face(BufferedImage icon, boolean text, boolean frame, boolean back, double tx, double ty, double ts, int textColor, String font) {
            this.textColor = textColor;
            this.font = font;
            this.ts = ts;
            this.icon = icon;
            this.text = text;
            this.frame = frame;
            this.back = back;
            this.tx = tx;
            this.ty = ty;
        }

        /** Зсув підпису в пікселях кнопки шириною w і висотою h. */
        public int dx(int w) {
            return (int) Math.round(tx * w);
        }

        public int dy(int h) {
            return (int) Math.round(ty * h);
        }

        public boolean same(Face o) {
            return o != null && icon == o.icon && text == o.text && frame == o.frame && back == o.back && tx == o.tx && ty == o.ty && ts == o.ts
                    && textColor == o.textColor && java.util.Objects.equals(font, o.font);
        }
    }

    /**
     * 16.12.2026 ~19:35: рядки підпису кнопки збираються тут і малюються разом, збільшені в ts раз довкола спільного
     * центру (кілька рядків не наїжджають один на одного). Шрифт і колір беруться з g2 у момент {@link #add}.
     */
    /** Вшиті шрифти підпису кнопки за назвою з UiLayout.FONTS (null чи невідомий: null, свій шрифт кнопки). */
    static java.awt.Font font(String id) {
        if (id == null) return null;
        synchronized (FONTS) {
            if (FONTS.containsKey(id)) return FONTS.get(id);
            String path = "minecraft".equals(id) ? "/com/skcraft/launcher/ui/font/minecraftfontukr.ttf"
                    : "geist".equals(id) ? "/com/gummer/launcher/fonts/Geist-Regular.ttf"
                    : "mono".equals(id) ? "/com/gummer/launcher/fonts/GeistMono-Regular.ttf"
                    : "light".equals(id) ? "/com/gummer/launcher/fonts/Inter-Light.ttf"
                    : "bold".equals(id) ? "/com/gummer/launcher/fonts/Inter-Bold.ttf" : null;
            java.awt.Font f = null;
            if (path != null) {
                try (java.io.InputStream in = UiFace.class.getResourceAsStream(path)) {
                    if (in != null) f = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, in);
                } catch (Exception ignored) {
                    // шрифту немає в цій збірці лаунчера: звичайний
                }
            }
            FONTS.put(id, f);
            return f;
        }
    }

    /** Публічний доступ для назв у меню редактора (зразок шрифту). */
    static java.awt.Font fontFor(String id) {
        return font(id);
    }

    java.util.Map<String, java.awt.Font> FONTS = new java.util.HashMap<String, java.awt.Font>();

    final class Labels {
        private final java.util.List<Object[]> items = new java.util.ArrayList<Object[]>();

        /** measure: рядок входить у рамку підпису (тінь під рядком ні). */
        public void add(java.awt.Graphics2D g, String text, int x, int baseline, boolean measure) {
            if (text == null || text.isEmpty()) return;
            items.add(new Object[]{text, x, baseline, g.getFont(), g.getPaint(), measure});
        }

        /**
         * Малює зібране і повертає, де підпис (null, якщо рядків не було); список очищається. Свій колір підпису
         * замінює колір рядків (не тіні), свій шрифт замінює шрифт тієї ж висоти, рядок лишається з тим самим центром.
         */
        public java.awt.Rectangle paint(java.awt.Graphics2D g, Face face) {
            double ts = face != null ? face.ts : 1;
            java.awt.Font own = face != null ? UiFace.font(face.font) : null;
            java.awt.Color tc = face != null && face.textColor >= 0 ? new java.awt.Color(face.textColor) : null;
            java.awt.Rectangle at = null;
            for (Object[] it : items) {
                java.awt.Font was = (java.awt.Font) it[3];
                if (own != null) {
                    java.awt.Font f = own.deriveFont(was.getSize2D());
                    int w0 = g.getFontMetrics(was).stringWidth((String) it[0]), w1 = g.getFontMetrics(f).stringWidth((String) it[0]);
                    it[1] = (Integer) it[1] + (w0 - w1) / 2;
                    it[3] = f;
                }
                boolean measure = (Boolean) it[5];
                if (tc != null && measure) it[4] = tc;
                if (!measure) continue;
                java.awt.FontMetrics fm = g.getFontMetrics((java.awt.Font) it[3]);
                int x = (Integer) it[1], baseline = (Integer) it[2];
                java.awt.Rectangle r = new java.awt.Rectangle(x - 1, baseline - fm.getAscent(), fm.stringWidth((String) it[0]) + 3, fm.getAscent() + fm.getDescent() + 1);
                at = at == null ? r : at.union(r);
            }
            if (own != null) { // тінь рядка йде за рядком (вона додається перед ним)
                for (int k = 0; k + 1 < items.size(); k++) {
                    Object[] a = items.get(k), b = items.get(k + 1);
                    if (!(Boolean) a[5] && (Boolean) b[5]) {
                        a[1] = (Integer) b[1] + 1;
                        a[3] = b[3];
                    }
                }
            }
            if (!items.isEmpty()) {
                java.awt.Graphics2D d = (java.awt.Graphics2D) g.create();
                try {
                    if (at != null && ts != 1) {
                        double cx = at.getCenterX(), cy = at.getCenterY();
                        d.translate(cx, cy);
                        d.scale(ts, ts);
                        d.translate(-cx, -cy);
                    }
                    for (Object[] it : items) {
                        d.setFont((java.awt.Font) it[3]);
                        d.setPaint((java.awt.Paint) it[4]);
                        d.drawString((String) it[0], (Integer) it[1], (Integer) it[2]);
                    }
                } finally {
                    d.dispose();
                }
            }
            if (at != null && ts != 1) {
                double nw = at.width * ts, nh = at.height * ts;
                at = new java.awt.Rectangle((int) Math.floor(at.getCenterX() - nw / 2), (int) Math.floor(at.getCenterY() - nh / 2),
                        (int) Math.ceil(nw), (int) Math.ceil(nh));
            }
            items.clear();
            return at;
        }
    }

    void setFace(Face face);

    /** Підпис можна сховати чи зсунути окремо від картинки (у кнопки-картинки він намальований у самій картинці: false). */
    default boolean faceText() {
        return true;
    }

    /** Рамку можна прибрати окремо від картинки. */
    default boolean faceFrame() {
        return true;
    }

    /** Фон (заливку) можна прибрати окремо від рамки. */
    default boolean faceBack() {
        return true;
    }

    /** Де кнопка намалювала підпис востаннє (з зсувом), у її координатах; null: підпису немає. Для ручки редактора. */
    default java.awt.Rectangle faceLabel() {
        return null;
    }

    /** Готові зменшені картинки (своя іконка часто 512 px і більше, а малюється в 40). */
    final class Cache {
        private static final Map<Image, Object[]> SIZED = new WeakHashMap<Image, Object[]>();

        private Cache() {
        }

        static synchronized BufferedImage sized(BufferedImage src, int w, int h) {
            if (src.getWidth() == w && src.getHeight() == h) return src;
            Object[] c = SIZED.get(src);
            if (c != null && (Integer) c[0] == w && (Integer) c[1] == h) return (BufferedImage) c[2];
            BufferedImage out = src;
            int cw = src.getWidth(), ch = src.getHeight();
            // поступово вдвічі, потім точно: без «драбинок» на великій картинці
            while (cw / 2 >= w && ch / 2 >= h) {
                cw /= 2;
                ch /= 2;
                out = step(out, cw, ch);
            }
            out = step(out, w, h);
            SIZED.put(src, new Object[]{w, h, out});
            return out;
        }

        private static BufferedImage step(BufferedImage src, int w, int h) {
            BufferedImage b = new BufferedImage(Math.max(1, w), Math.max(1, h), BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = b.createGraphics();
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            g.drawImage(src, 0, 0, b.getWidth(), b.getHeight(), null);
            g.dispose();
            return b;
        }
    }

    /**
     * Своя картинка, вписана в прямокутник (пропорції зберігаються, по центру). Наведення трохи збільшує її, натискання
     * опускає на 1 px: без рамки інакше не видно, що це кнопка.
     */
    static void paintIcon(Graphics2D g, BufferedImage img, int x, int y, int w, int h, boolean hover, boolean pressed) {
        if (img == null || w <= 0 || h <= 0 || img.getWidth() <= 0 || img.getHeight() <= 0) return;
        double k = Math.min(w / (double) img.getWidth(), h / (double) img.getHeight());
        if (hover && !pressed) k *= 1.05;
        int iw = Math.max(1, (int) Math.round(img.getWidth() * k)), ih = Math.max(1, (int) Math.round(img.getHeight() * k));
        double ds = Math.max(1.0, g.getTransform().getScaleX());
        BufferedImage s = Cache.sized(img, Math.max(1, (int) Math.round(iw * ds)), Math.max(1, (int) Math.round(ih * ds)));
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.drawImage(s, x + (w - iw) / 2, y + (h - ih) / 2 + (pressed ? 1 : 0), iw, ih, null);
        } finally {
            g2.dispose();
        }
    }
}
