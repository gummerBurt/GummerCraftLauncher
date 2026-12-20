/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import lombok.extern.java.Log;

import javax.imageio.ImageIO;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.List;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 18.12.2026 (гаммер: «Додай якісь класичні емодзі»): 24 свої піксельні емодзі для загального чату й особистих.
 *
 * <p>У тексті повідомлення лежать звичайні символи Unicode (🙂, 👍, ❤), тож сервер, скарги в Telegram і старі лаунчери
 * бачать їх як є. Java на Windows малює емодзі лише чорно-білими, тож у повідомленнях лаунчер ставить замість відомих
 * символів свої кольорові картинки ({@code com/gummer/launcher/emoji/*.png}, 64x64 з 19.12.2026, зроблені для лаунчера, без чужих
 * наборів і їхніх ліцензій). Невідомі емодзі лишаються символами шрифту.</p>
 */
@Log
public final class Emoji {

    /** Ім'я картинки і символи. Порядок вікна вибору. */
    private static final List<String[]> ALL = new ArrayList<String[]>();
    private static final Map<Integer, String> BY_CP = new HashMap<Integer, String>();
    private static final Map<String, BufferedImage> IMG = new HashMap<String, BufferedImage>();
    private static final String RES = "/com/gummer/launcher/emoji/";

    static {
        try (InputStream in = Emoji.class.getResourceAsStream(RES + "emoji.properties")) {
            if (in != null) {
                for (String line : new String(readAll(in), StandardCharsets.UTF_8).split("\n")) {
                    line = line.trim();
                    if (line.isEmpty() || line.startsWith("#") || line.indexOf('=') < 0) continue;
                    String name = line.substring(0, line.indexOf('='));
                    StringBuilder code = new StringBuilder();
                    for (String h : line.substring(line.indexOf('=') + 1).trim().split(" ")) code.appendCodePoint(Integer.parseInt(h, 16));
                    try (InputStream img = Emoji.class.getResourceAsStream(RES + name + ".png")) {
                        if (img == null) continue;
                        IMG.put(name, ImageIO.read(img));
                    }
                    ALL.add(new String[]{name, code.toString()});
                    BY_CP.put(code.codePointAt(0), name);
                }
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Emoji set failed", e);
        }
    }

    private Emoji() {
    }

    private static byte[] readAll(InputStream in) throws java.io.IOException {
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        byte[] b = new byte[4096];
        for (int n; (n = in.read(b)) > 0; ) out.write(b, 0, n);
        return out.toByteArray();
    }

    /** Зменшені копії під пікселі екрана: ім'я + розмір у пікселях екрана. */
    private static final Map<String, BufferedImage> SCALED = new HashMap<String, BufferedImage>();

    /*
     * 19.12.2026, тест гаммера: «дуже шакальні піксельні емодзі». Картинки тепер 64x64 зі згладжуванням
     * (`Лаунчер - робоча/emoji_gen2.py`), і лаунчер зменшує їх плавно (усереднення площі) рівно під пікселі екрана з
     * урахуванням масштабу Windows, а не розтягує 16x16 найближчим сусідом.
     */
    private static BufferedImage scaled(String name, BufferedImage im, int px) {
        if (px >= im.getWidth()) return im;
        String key = name + "@" + px;
        synchronized (SCALED) {
            BufferedImage s = SCALED.get(key);
            if (s != null) return s;
            s = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = s.createGraphics();
            g.drawImage(im.getScaledInstance(px, px, Image.SCALE_AREA_AVERAGING), 0, 0, null);
            g.dispose();
            if (SCALED.size() > 400) SCALED.clear();
            SCALED.put(key, s);
            return s;
        }
    }

    /** Картинка емодзі розміром {@code size} (логічні пікселі). */
    public static Icon icon(final String name, final int size) {
        final BufferedImage im = IMG.get(name);
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                if (im == null) return;
                Graphics2D g = (Graphics2D) g0.create();
                double k = Math.max(1, g.getTransform().getScaleX());
                int px = (int) Math.round(size * k);
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
                g.drawImage(scaled(name, im, px), x, y, size, size, null);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return size;
            }

            @Override
            public int getIconHeight() {
                return size;
            }
        };
    }

    /** Відомі емодзі в документі: картинки замість символів (текст документа не змінюється). */
    public static void decorate(StyledDocument doc, int size) {
        try {
            String t = doc.getText(0, doc.getLength());
            int n = 0;
            for (int i = 0; i < t.length(); ) {
                int cp = t.codePointAt(i);
                int len = Character.charCount(cp);
                String name = BY_CP.get(cp);
                if (name != null) {
                    if (i + len < t.length() && t.charAt(i + len) == '\uFE0F') len++; // ❤️: символ і «кольоровий» селектор
                    SimpleAttributeSet a = new SimpleAttributeSet();
                    a.addAttribute(AbstractDocument.ElementNameAttribute, StyleConstants.IconElementName);
                    StyleConstants.setIcon(a, icon(name, size));
                    a.addAttribute("gc.emoji", ++n); // сусідні однакові не зливаються в одну картинку
                    doc.setCharacterAttributes(i, len, a, false);
                }
                i += len;
            }
        } catch (BadLocationException e) {
            // документ змінився: прикрасимо наступного разу
        }
    }

    /** Текст повідомлення з кольоровими емодзі, переноситься по словах (замість JTextArea). */
    public static JTextPane view(String text, Font font, Color fg) {
        JTextPane p = new JTextPane() {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }
        };
        p.setEditorKit(new EvenKit());
        p.setEditable(false);
        p.setOpaque(false);
        p.setBorder(null);
        p.setFont(font);
        p.setForeground(fg);
        p.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        p.setText(text);
        decorate(p.getStyledDocument(), Math.max(16, Math.round(font.getSize2D() * 1.35f)));
        return p;
    }

    /*
     * 20.12.2026 (гаммер: «коли ставиш емодзі, між рядками тексту стає більша відстань»). Проба (Segoe UI 13,5):
     * JTextArea без емодзі дає рядки по 19 px, а цей JTextPane по 20 px (висота шрифту дробова і округлюється вгору),
     * рядок з картинкою 22 px (картинка 18 px стоїть на базовій лінії і вилазить над літерами). Тепер кожен рядок
     * рівно висоти шрифту, як у JTextArea, а картинка по центру рядка.
     */
    private static final class EvenKit extends StyledEditorKit {
        private final ViewFactory views = new ViewFactory() {
            private final ViewFactory base = EvenKit.super.getViewFactory();

            @Override
            public View create(Element e) {
                String kind = e.getName();
                if (AbstractDocument.ContentElementName.equals(kind)) return new EvenLabel(e);
                if (StyleConstants.IconElementName.equals(kind)) return new EvenIcon(e);
                return base.create(e);
            }
        };

        @Override
        public ViewFactory getViewFactory() {
            return views;
        }
    }

    private static FontMetrics lineMetrics(View v, Font f) {
        Container c = v.getContainer();
        return c != null ? c.getFontMetrics(f) : Toolkit.getDefaultToolkit().getFontMetrics(f);
    }

    private static final class EvenLabel extends LabelView {
        EvenLabel(Element e) {
            super(e);
        }

        @Override
        public float getPreferredSpan(int axis) {
            return axis == Y_AXIS ? lineMetrics(this, getFont()).getHeight() : super.getPreferredSpan(axis);
        }

        @Override
        public float getAlignment(int axis) {
            if (axis != Y_AXIS) return super.getAlignment(axis);
            FontMetrics fm = lineMetrics(this, getFont());
            return fm.getAscent() / (float) fm.getHeight();
        }
    }

    private static final class EvenIcon extends IconView {
        EvenIcon(Element e) {
            super(e);
        }

        private FontMetrics fm() {
            Container c = getContainer();
            return lineMetrics(this, c != null ? c.getFont() : UIManager.getFont("Label.font"));
        }

        @Override
        public float getPreferredSpan(int axis) {
            return axis == Y_AXIS ? fm().getHeight() : super.getPreferredSpan(axis);
        }

        @Override
        public float getAlignment(int axis) {
            if (axis != Y_AXIS) return super.getAlignment(axis);
            FontMetrics fm = fm();
            return fm.getAscent() / (float) fm.getHeight();
        }

        @Override
        public void paint(Graphics g, Shape a) {
            Icon icon = StyleConstants.getIcon(getAttributes());
            if (icon == null) return;
            Rectangle r = a instanceof Rectangle ? (Rectangle) a : a.getBounds();
            icon.paintIcon(getContainer(), g, r.x, r.y + (r.height - icon.getIconHeight()) / 2);
        }
    }

    /** Чи є в тексті щось для картинок (щоб звичайні повідомлення лишались легкими JTextArea). */
    public static boolean has(String text) {
        if (text == null) return false;
        for (int i = 0; i < text.length(); ) {
            int cp = text.codePointAt(i);
            if (BY_CP.containsKey(cp)) return true;
            i += Character.charCount(cp);
        }
        return false;
    }

    /** Кнопка-смайлик біля поля вводу: вікно з усіма емодзі, клік вставляє символ у поле. */
    public static JButton picker(final JTextComponent target) {
        final JButton b = new JButton(icon("slight_smile", 20));
        b.setToolTipText(tr("emoji.pick"));
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.setMargin(new Insets(0, 2, 0, 2));
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        toggleable(b);
        b.addActionListener(e -> {
            if (skipToggle(b)) return; // повторний клік: вікно щойно закрилось цим же кліком
            final JPopupMenu pop = new JPopupMenu();
            watch(b, pop);
            JPanel grid = new JPanel(new GridLayout(0, 8, 2, 2));
            grid.setBorder(new EmptyBorder(6, 6, 6, 6));
            grid.setBackground(LookTheme.palette().surface);
            for (final String[] em : ALL) {
                JButton one = new JButton(icon(em[0], 24));
                one.setContentAreaFilled(false);
                one.setBorderPainted(false);
                one.setFocusPainted(false);
                one.setMargin(new Insets(3, 3, 3, 3));
                one.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                one.addActionListener(x -> {
                    if (target.isEditable() && target.isEnabled()) {
                        target.requestFocusInWindow();
                        target.replaceSelection(em[1]);
                    }
                    pop.setVisible(false);
                });
                grid.add(one);
            }
            pop.add(grid);
            pop.show(b, b.getWidth() - pop.getPreferredSize().width, -pop.getPreferredSize().height);
        });
        return b;
    }

    /*
     * 18.12.2026 (гаммер: «повторний клац по смайлам та поділитись збіркою має закрити вікно»). Вікно JPopupMenu
     * закривається ще на натисканні миші поза ним, тобто й на самій кнопці, а відпускання знову відкривало його.
     * Тому: вікно пише в кнопку, коли закрилось; натискання на кнопку відразу після цього позначає, що відкривати не
     * треба, і дія кнопки цей раз пропускає.
     */
    private static final String POP_CLOSED = "gc.popClosed", POP_SKIP = "gc.popSkip";

    public static void toggleable(final AbstractButton b) {
        b.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                Object t = b.getClientProperty(POP_CLOSED);
                boolean just = t instanceof Long && System.currentTimeMillis() - (Long) t < 250;
                b.putClientProperty(POP_SKIP, just ? Boolean.TRUE : null);
            }
        });
    }

    public static boolean skipToggle(AbstractButton b) {
        boolean skip = b.getClientProperty(POP_SKIP) != null;
        b.putClientProperty(POP_SKIP, null);
        return skip;
    }

    public static void watch(final AbstractButton b, JPopupMenu pop) {
        pop.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
            }

            @Override
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                b.putClientProperty(POP_CLOSED, System.currentTimeMillis());
            }

            @Override
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
            }
        });
    }
}
