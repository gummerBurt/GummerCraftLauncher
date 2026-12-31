/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.skcraft.launcher.Launcher;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.IOException;
import java.io.InputStream;

/**
 * Дизайн 1.35: кнопка-слот у стилі хотбару Minecraft (налаштування, вікі, підтримка). Вдавлена клітинка, біла рамка
 * виділення при наведенні (як вибраний слот у грі), іконка і підпис з тінню. {@link #setBadge} показує червону крапку
 * (нова відповідь підтримки).
 */
public class HotbarSlot extends JButton implements com.gummer.launcher.swing.UiFace {

    public static final int WIDTH = 100, HEIGHT = 88;

    private final Image icon;
    private final String caption;
    private boolean hover;
    private int badge;
    /**
     * 24.11.2026 (власник: «кнопка "Налаштування збірки" загалом найважливіша, її потрібно якось виділити»): слот із
     * зеленим відтінком і зеленою рамкою, колір як у сяйва «Запуску» ({@link #HIGHLIGHT}).
     */
    private boolean highlight;
    private static final Color HIGHLIGHT = new Color(0x8C, 0xE0, 0x4A);
    /** Колір виділення: зелений «Налаштування збірки» чи свій ({@link #highlight(Color)}). */
    private Color accent = HIGHLIGHT;

    /** 16.12.2026 ~19:00: вигляд з редактора інтерфейсу (своя іконка, без підпису, без рамки). */
    private Face face = Face.PLAIN;
    /** Де намальовано підпис востаннє (для ручки підпису в редакторі). */
    private java.awt.Rectangle labelAt;

    @Override
    public void setFace(Face f) {
        if (f == null) f = Face.PLAIN;
        if (f.same(face)) return;
        face = f;
        repaint();
    }

    @Override
    public java.awt.Rectangle faceLabel() {
        return labelAt == null ? null : new java.awt.Rectangle(labelAt);
    }

    /** 24.11.2026: виділений слот (кнопка «Налаштування збірки»). */
    public HotbarSlot highlight() {
        return highlight(HIGHLIGHT);
    }

    /**
     * 01.12.2026 (власник про ключ «Помічник»: «такого ж розміру як інші, але я б її ще якось виділив - кольором
     * (жовтий? помаранчевий?)»): виділений слот свого кольору, відтінок клітинки і рамка як у «Налаштування збірки».
     */
    public HotbarSlot highlight(Color color) {
        highlight = true;
        accent = color;
        repaint();
        return this;
    }

    public HotbarSlot(String iconPath, String caption, String tooltip) {
        this(iconPath, caption, tooltip, WIDTH);
    }

    /** 17.11.2026: вужчий слот (кнопка «Збірка» біля «Запуску», де місця мало). */
    public HotbarSlot(String iconPath, String caption, String tooltip, int width) {
        this.icon = readIcon(iconPath);
        this.caption = caption;
        setToolTipText(tooltip);
        setContentAreaFilled(false);
        setBorderPainted(false);
        setFocusPainted(false);
        setFocusable(false);
        setOpaque(false);
        setRolloverEnabled(true);
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        // 22.11.2026 («Налаштування збірки» замість «Збірка»): довгий підпис у два рядки тим самим шрифтом, що в інших
        // слотах (жирний 11), слот ширшає лише під довший рядок («Налаштування»), а не під весь підпис (так спершу
        // «Запуск» у віконному режимі вилазив за край вікна)
        if (caption != null) {
            Font cf = Fonts.derive(getFont(), Font.BOLD, 11f);
            FontMetrics cfm = getFontMetrics(cf);
            int need = 0;
            // 22.11.2026 ~22:00 (власник: на його екрані знову «Налаштуван…»): рядок міряється найширшим з можливих
            // малювань (масштаб Windows 100-200%, дробові метрики і без), бо Swing міряє вужче, ніж потім малює
            for (String l : captionLines(caption, cfm, Integer.MAX_VALUE / 2, width - 10)) need = Math.max(need, com.gummer.launcher.look.TextFit.widest(cf, l));
            width = Math.max(width, need + 8); // по 4 px з боків, щоб текст не лягав на рамку слота
        }
        Dimension d = new Dimension(width, HEIGHT);
        setPreferredSize(d);
        setMinimumSize(d);
        setMaximumSize(d);
        addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseEntered(java.awt.event.MouseEvent e) {
                hover = true;
                repaint();
            }

            @Override
            public void mouseExited(java.awt.event.MouseEvent e) {
                hover = false;
                repaint();
            }
        });
    }

    private static Image readIcon(String path) {
        try (InputStream in = Launcher.class.getResourceAsStream(path)) {
            return in != null ? ImageIO.read(in) : null;
        } catch (IOException e) {
            return null;
        }
    }

    public void setBadge(boolean badge) {
        setBadge(badge ? 1 : 0);
    }

    /** 16.11.2026: число непрочитаних відповідей підтримки (0: значка немає). */
    public void setBadge(int count) {
        if (badge != count) {
            badge = count;
            repaint();
        }
    }

    /** Підпис в один рядок, якщо влазить в oneLine; інакше два рядки з розривом на пробілі, що дає найвужчий довший рядок. */
    private static String[] captionLines(String caption, FontMetrics fm, int max, int oneLine) {
        String c = caption == null ? "" : caption;
        if (fm.stringWidth(c) <= oneLine) return new String[]{c};
        String[] best = null;
        int bestW = Integer.MAX_VALUE;
        for (int i = c.indexOf(' '); i > 0; i = c.indexOf(' ', i + 1)) {
            String a = c.substring(0, i).trim(), b = c.substring(i + 1).trim();
            int bw = Math.max(fm.stringWidth(a), fm.stringWidth(b));
            if (bw < bestW) {
                bestW = bw;
                best = new String[]{a, b};
            }
        }
        if (best == null) best = new String[]{c};
        for (int k = 0; k < best.length; k++) {
            String t = best[k];
            while (fm.stringWidth(t) > max && t.length() > 3) t = t.substring(0, t.length() - 2) + "…";
            best[k] = t;
        }
        return best;
    }

    /** Значок кнопки в квадраті s x s. */
    public interface Mark {
        void paint(Graphics2D g, int x, int y, int s);
    }

    /**
     * 22.12.2026: кнопка іншого вигляду лаунчера, складена як слот: картинка над підписом (або сама картинка). Повертає,
     * де підпис. Своїх кнопок Liquid Glass це не стосується, вони малюються нижче.
     */
    public static java.awt.Rectangle paintSlot(Graphics2D g2, int w, int h, Font base, Face face, String caption, Mark mark, boolean hover, boolean pressed) {
        int dy = pressed ? 1 : 0;
        if (face.back) {
            g2.setColor(face.back(pressed ? new Color(0, 0, 0, 170) : hover ? new Color(60, 60, 60, 170) : new Color(0, 0, 0, 130)));
            g2.fillRect(3, 3, w - 6, h - 6);
        }
        if (face.frame) {
            g2.setColor(new Color(255, 255, 255, hover ? 235 : 60));
            g2.setStroke(new BasicStroke(2f));
            g2.drawRect(2, 2, w - 5, h - 5);
            g2.setStroke(new BasicStroke(1f));
        }
        g2.setFont(Fonts.derive(base, Font.BOLD, 11f));
        FontMetrics fm = g2.getFontMetrics();
        String[] lines = face.text ? captionLines(caption, fm, w - 4, w - 10) : new String[0];
        int pad = face.frame || face.back ? 6 : 0;
        int textH = lines.length == 0 ? 0 : 15 + (lines.length - 1) * (fm.getAscent() + 1) + 2;
        if (face.icon != null) {
            com.gummer.launcher.swing.UiFace.paintIcon(g2, face.icon, pad, pad, w - 2 * pad, h - 2 * pad - textH, hover, pressed);
        } else if (mark != null) {
            int s = Math.max(12, Math.min(Math.min(w, h - textH) - 16, 34));
            mark.paint(g2, (w - s) / 2, Math.max(4, (h - textH - s) / 2) + dy, s);
        }
        int lineH = fm.getAscent() + 1;
        com.gummer.launcher.swing.UiFace.Labels ll = new com.gummer.launcher.swing.UiFace.Labels();
        for (int i = 0; i < lines.length; i++) {
            int tx = (w - fm.stringWidth(lines[i])) / 2 + face.dx(w), ty = h - 15 - (lines.length - 1 - i) * lineH + dy + face.dy(h);
            g2.setColor(new Color(40, 40, 40));
            if (face.textColor < 0 || luma(face.textColor) > 110) ll.add(g2, lines[i], tx + 1, ty + 1, false);
            g2.setColor(hover ? Color.WHITE : new Color(225, 225, 225));
            ll.add(g2, lines[i], tx, ty, true);
        }
        return ll.paint(g2, face, w);
    }

    /** Навпаки: кнопка Класики в Liquid Glass, картинка ліворуч від підпису. */
    private java.awt.Rectangle paintFlat(Graphics2D g2, int w, int h, boolean pressed) {
        int dy = pressed ? 1 : 0;
        if (face.back) {
            g2.setColor(face.back(pressed ? new Color(0, 0, 0, 200) : hover ? new Color(70, 74, 84, 220) : new Color(38, 40, 47, 220)));
            g2.fillRoundRect(0, 0, w, h, 6, 6);
        }
        if (face.frame && (hover || highlight || !face.back)) {
            com.gummer.launcher.look.Edge.pill(g2, 0, 0, w, h, 6, null, highlight ? accent : new Color(255, 255, 255, hover ? 150 : 90), 1.5);
        }
        g2.setFont(Fonts.derive(getFont(), Font.BOLD, 13f));
        FontMetrics fm = g2.getFontMetrics();
        int s = face.icon != null ? h - 8 : Math.min(24, h - 8);
        int room = Math.max(20, w - s - 20);
        // 22.12.2026: «Вікі та FAQ» у кнопці, яку зробили під «Вікі», рвалось на «Ві FAQ»: перше слово, як у Класиці
        String cap = fm.stringWidth(caption) > 2 * room && caption.indexOf(' ') > 0 ? caption.substring(0, caption.indexOf(' ')) : caption;
        String[] lines = face.text ? captionLines(cap, fm, room, w - s - 24) : new String[0];
        int lw = 0;
        for (String l : lines) lw = Math.max(lw, fm.stringWidth(l));
        if (lines.length == 0 && face.icon != null) {
            int pad = face.frame || face.back ? 4 : 0;
            com.gummer.launcher.swing.UiFace.paintIcon(g2, face.icon, pad, pad, w - 2 * pad, h - 2 * pad, hover, pressed);
            return null;
        }
        int x = Math.max(6, (w - s - (lines.length == 0 ? 0 : 8 + lw)) / 2);
        if (face.icon != null) com.gummer.launcher.swing.UiFace.paintIcon(g2, face.icon, x, 4, s, s, hover, pressed);
        else if (icon != null) paintMark(g2, x, (h - s) / 2 + dy, s);
        com.gummer.launcher.swing.UiFace.Labels ll = new com.gummer.launcher.swing.UiFace.Labels();
        int lineH = fm.getHeight() - 2, ty = (h - lineH * lines.length) / 2 + fm.getAscent() - 1 + dy;
        g2.setColor(Color.WHITE);
        for (int i = 0; i < lines.length; i++) ll.add(g2, lines[i], x + s + 8 + face.dx(w), ty + i * lineH + face.dy(h), true);
        return ll.paint(g2, face, w);
    }

    private void paintMark(Graphics2D g2, int x, int y, int s) {
        double ds = com.gummer.launcher.look.DevicePixels.scale(g2);
        int px = com.gummer.launcher.look.DevicePixels.px(s, ds);
        com.gummer.launcher.look.DevicePixels.draw(g2, com.gummer.launcher.look.DevicePixels.cached(icon, px, px, true), x, y, s, s);
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            com.gummer.launcher.look.TextAA.apply(g2);
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            int w = getWidth(), h = getHeight();
            boolean pressed = getModel().isPressed() && getModel().isArmed();
            if (FLAT.equals(getClientProperty(KIND))) {
                labelAt = paintFlat(g2, w, h, pressed);
                SupportUnread.paint(g2, badge, w - 2, 2, new Color(0x1A, 0x1A, 0x1A));
                return;
            }

            // клітинка: темна, з тінню зверху-зліва і світлим краєм знизу-справа (вдавлена, як слот інвентарю)
            // 16.12.2026 ~19:00: без рамки (редактор інтерфейсу) немає країв клітинки, ~19:30 без фону немає її заливки
            BufferedImage faceIcon = face.icon;
            boolean faceFrame = face.frame;
            if (face.back) {
                // 20.12.2026: прозорість фону кнопки з редактора
                g2.setColor(face.back(pressed ? new Color(0, 0, 0, 120) : hover ? new Color(255, 255, 255, 34) : new Color(255, 255, 255, 12)));
                g2.fillRect(3, 3, w - 6, h - 6);
                if (highlight) { // 24.11.2026: зелений відтінок клітинки
                    g2.setColor(face.back(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), pressed ? 30 : hover ? 62 : 44)));
                    g2.fillRect(3, 3, w - 6, h - 6);
                }
            }
            if (faceFrame) {
                g2.setColor(new Color(0, 0, 0, 110));
                g2.fillRect(3, 3, w - 6, 2);
                g2.fillRect(3, 3, 2, h - 6);
                g2.setColor(new Color(255, 255, 255, 38));
                g2.fillRect(3, h - 5, w - 6, 2);
                g2.fillRect(w - 5, 3, 2, h - 6);
            }

            // іконка (білий силует 48x48, зменшений до 38) і підпис
            int dy = pressed ? 1 : 0;
            Font font = Fonts.derive(getFont(), Font.BOLD, 11f);
            g2.setFont(font);
            // 23.12.2026: кнопка зі своїм виглядом з редактора малює підпис ширше, ніж міряє, і «Керування» торкалось рамки
            g2.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            FontMetrics fm = g2.getFontMetrics();
            // 22.11.2026: довгий підпис у два рядки (див. конструктор); для двох рядків іконка трохи менша і вище,
            // щоб текст її не торкався
            // «…» лише якщо рядок справді не влазить у слот з відступом 2 px з боків (слот уже міряний з запасом)
            String[] lines = face.text ? captionLines(caption, fm, w - 4, w - 10) : new String[0];
            boolean two = lines.length > 1;
            if (faceIcon != null) {
                // своя іконка гравця: над підписом, а без підпису на всю кнопку (без рамки і фону до самого краю)
                int pad = faceFrame || face.back ? 6 : 0;
                int textH = lines.length == 0 ? 0 : 15 + (lines.length - 1) * (fm.getAscent() + 1) + 2;
                com.gummer.launcher.swing.UiFace.paintIcon(g2, faceIcon, pad, pad, w - 2 * pad, h - 2 * pad - textH, hover, pressed);
            } else if (icon != null && lines.length == 0) {
                // без підпису: значок по центру кнопки
                int s = Math.max(8, Math.min(Math.min(w, h) - (faceFrame ? 16 : 4), 56));
                double ds = com.gummer.launcher.look.DevicePixels.scale(g2);
                int px = com.gummer.launcher.look.DevicePixels.px(s, ds);
                com.gummer.launcher.look.DevicePixels.draw(g2, com.gummer.launcher.look.DevicePixels.cached(icon, px, px, true), (w - s) / 2, (h - s) / 2 + dy, s, s);
            } else if (icon != null) {
                int s = two ? 32 : 38;
                // 16.11.2026: зменшена іконка готується один раз (у фізичних пікселях), а не на кожному кадрі
                double ds = com.gummer.launcher.look.DevicePixels.scale(g2);
                int px = com.gummer.launcher.look.DevicePixels.px(s, ds);
                com.gummer.launcher.look.DevicePixels.draw(g2, com.gummer.launcher.look.DevicePixels.cached(icon, px, px, true), (w - s) / 2, (two ? 8 : 12) + dy, s, s);
            }
            int lineH = fm.getAscent() + 1;
            com.gummer.launcher.swing.UiFace.Labels ll = new com.gummer.launcher.swing.UiFace.Labels();
            for (int i = 0; i < lines.length; i++) {
                String text = lines[i];
                // 16.12.2026 ~19:30: підпис можна зсунути по кнопці (редактор інтерфейсу)
                int tx = (w - fm.stringWidth(text)) / 2 + face.dx(w), ty = h - 15 - (lines.length - 1 - i) * lineH + dy + face.dy(h);
                g2.setColor(new Color(40, 40, 40));
                // 22.12.2026: під темним підписом (свій колір з редактора) темна тінь лише розмазувала літери
                if (face.textColor < 0 || luma(face.textColor) > 110) ll.add(g2, text, tx + 1, ty + 1, false);
                g2.setColor(hover || highlight ? Color.WHITE : new Color(225, 225, 225));
                ll.add(g2, text, tx, ty, true);
            }
            labelAt = ll.paint(g2, face, w); // 16.12.2026 ~19:35: свій розмір підпису

            // 24.11.2026: виділений слот: зелена рамка в 2 пікселі (при наведенні її змінює біла)
            if (highlight && !hover && faceFrame) {
                g2.setColor(new Color(accent.getRed(), accent.getGreen(), accent.getBlue(), 220));
                g2.setStroke(new BasicStroke(2f));
                g2.drawRect(2, 2, w - 5, h - 5);
                g2.setStroke(new BasicStroke(1f));
            }
            // вибраний слот: біла рамка в 3 пікселі, як у хотбарі
            if (hover && faceFrame) {
                g2.setColor(new Color(255, 255, 255, 235));
                g2.setStroke(new BasicStroke(3f));
                g2.drawRect(1, 1, w - 3, h - 3);
                g2.setColor(new Color(0, 0, 0, 90));
                g2.setStroke(new BasicStroke(1f));
                g2.drawRect(3, 3, w - 7, h - 7);
            }

            if (!hover) CoachMark.paintRing(g2, this, 4); // 17.11.2026: увага на кнопку «Збірка», поки її не відкривали
            SupportUnread.paint(g2, badge, w - 7, 7, new Color(0x1A, 0x1A, 0x1A));
        } finally {
            g2.dispose();
        }
    }

    private static double luma(int rgb) {
        return .299 * (rgb >> 16 & 255) + .587 * (rgb >> 8 & 255) + .114 * (rgb & 255);
    }

    /** Темна смуга хотбару, в яку кладуться слоти. */
    public static JPanel bar() {
        JPanel bar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4)) {
            @Override
            public Dimension getPreferredSize() {
                for (Component c : getComponents()) if (c.isVisible()) return super.getPreferredSize();
                return new Dimension(0, 0); // усі кнопки винесено редактором інтерфейсу
            }

            @Override
            protected void paintComponent(Graphics g) {
                // 16.12.2026: усі кнопки винесено редактором інтерфейсу: порожньої підкладки не видно
                boolean any = false;
                for (Component c : getComponents()) any |= c.isVisible();
                if (!any) return;
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                com.gummer.launcher.look.Edge.pill(g2, 0, 0, getWidth(), getHeight(), 10, new Color(0, 0, 0, 150), new Color(255, 255, 255, 30));
                g2.dispose();
                super.paintComponent(g);
            }
        };
        bar.setOpaque(false);
        return bar;
    }

    /** Скільки ступенів яскравості має «дихання» сяйва: перемальовка лише тоді, коли ступінь змінився. */
    private static final int GLOW_LEVELS = 24;

    /**
     * Бліде світіння навколо компонента, що повільно «дихає» (кнопка запуску). 16.11.2026: кільце малюється один раз
     * у готову картинку (у фізичних пікселях) і кожен кадр лише накладається з потрібною прозорістю; перемальовка
     * тільки при зміні ступеня яскравості (~11 разів на секунду замість 20) і не в згорнутому вікні.
     */
    public static JPanel glow(JComponent inner, Color color) {
        final int pad = 8;
        final long start = System.currentTimeMillis();
        JPanel wrap = new JPanel(new BorderLayout()) {
            private int level = -1;
            private final java.util.Map<String, java.awt.image.BufferedImage> rings = new java.util.HashMap<String, java.awt.image.BufferedImage>();
            private final Timer timer = new Timer(50, e -> {
                int l = level();
                if (l != level && isShowing() && !com.gummer.launcher.look.Scrolling.elsewhere(this) && !com.gummer.launcher.look.DevicePixels.iconified(this)) {
                    level = l;
                    // одразу (repaint() зливався з ділянкою напису біля логотипа в один прямокутник). 18.12.2026 (заміри
                    // простою): одним проходом по всьому кільцю, а не чотирма смужками: кожен paintImmediately заново
                    // малює фон і все під ним, і чотири смужки коштували 5.5 мс на тік (10 тіків на секунду, ~5% часу EDT
                    // постійно), один прохід 1.8 мс
                    paintImmediately(glowRect(inner, pad));
                }
            });

            private int level() {
                if (!inner.isEnabled() || shaped()) return 0;
                double t = (System.currentTimeMillis() - start) / 2200.0 * Math.PI * 2;
                double k = 0.55 + 0.45 * (0.5 + 0.5 * Math.sin(t));
                return (int) Math.round(k * GLOW_LEVELS);
            }

            /** 22.12.2026: картинка своєї форми (сонце, човен): прямокутна рамка сяйва навколо неї зайва. */
            private boolean shaped() {
                return inner instanceof com.gummer.launcher.swing.CustomImageButton && ((com.gummer.launcher.swing.CustomImageButton) inner).ownShape();
            }

            @Override
            public void addNotify() {
                super.addNotify();
                if (!com.gummer.launcher.look.LookTheme.LITE) timer.start(); // спрощений режим: кнопка без «дихання»
            }

            @Override
            public void removeNotify() {
                timer.stop();
                super.removeNotify();
            }

            @Override
            protected void paintComponent(Graphics g) {
                int l = level < 0 ? level() : level;
                if (!inner.isEnabled() || shaped()) l = 0;
                if (l <= 0) return;
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    // 16.11.2026: сяйво навколо самої картинки кнопки, а не її меж (поля кнопки залежать від теми і масштабу)
                    Rectangle r = glowRect(inner, pad);
                    if (r.width <= 2 * pad || r.height <= 2 * pad) return;
                    double ds = com.gummer.launcher.look.DevicePixels.scale(g2);
                    String key = r.width + "x" + r.height + "@" + ds;
                    java.awt.image.BufferedImage ring = rings.get(key);
                    if (ring == null) {
                        if (rings.size() > 4) rings.clear();
                        ring = glowRing(r.width, r.height, ds, pad, color);
                        rings.put(key, ring);
                    }
                    g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, l / (float) GLOW_LEVELS)));
                    com.gummer.launcher.look.DevicePixels.draw(g2, ring, r.x, r.y, r.width, r.height);
                } finally {
                    g2.dispose();
                }
            }
        };
        wrap.setOpaque(false);
        wrap.setBorder(BorderFactory.createEmptyBorder(pad, pad, pad, pad));
        wrap.add(inner, BorderLayout.CENTER);
        return wrap;
    }

    /** Кільце сяйва на повну яскравість (прозорість кожної смуги як і раніше), w x h логічних пікселів. */
    private static java.awt.image.BufferedImage glowRing(int w, int h, double ds, int pad, Color color) {
        java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(com.gummer.launcher.look.DevicePixels.px(w, ds),
                com.gummer.launcher.look.DevicePixels.px(h, ds), java.awt.image.BufferedImage.TYPE_INT_ARGB_PRE);
        Graphics2D g2 = img.createGraphics();
        try {
            g2.scale(ds, ds);
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g2.setStroke(new BasicStroke(2f));
            for (int i = pad; i >= 1; i--) {
                double f = 1.0 - (i - 1) / (double) pad;
                int a = (int) (70 * f * f);
                com.gummer.launcher.look.Edge.pill(g2, pad - i, pad - i, w - 2 * (pad - i), h - 2 * (pad - i), 8 + i * 2, null,
                        new Color(color.getRed(), color.getGreen(), color.getBlue(), Math.max(0, Math.min(255, a))), 2.0);
            }
        } finally {
            g2.dispose();
        }
        return img;
    }

    /** Прямокутник сяйва в координатах обгортки: картинка кнопки (по центру її вмісту) плюс pad; без картинки межі кнопки. */
    static Rectangle glowRect(JComponent inner, int pad) {
        Rectangle b = inner.getBounds();
        // 16.12.2026 ~19:00: своя картинка «Запуску» чи менша кнопка (редактор інтерфейсу): сяйво навколо намальованого
        Rectangle dr = inner instanceof com.gummer.launcher.swing.CustomImageButton ? ((com.gummer.launcher.swing.CustomImageButton) inner).drawnRect() : null;
        if (dr != null && !dr.isEmpty()) return new Rectangle(b.x + dr.x - pad, b.y + dr.y - pad, dr.width + 2 * pad, dr.height + 2 * pad);
        Icon ic = inner instanceof AbstractButton ? ((AbstractButton) inner).getIcon() : null;
        if (ic == null || ic.getIconWidth() <= 0) {
            return new Rectangle(b.x - pad, b.y - pad, b.width + 2 * pad, b.height + 2 * pad);
        }
        Insets in = inner.getInsets();
        int iw = Math.min(ic.getIconWidth(), b.width), ih = Math.min(ic.getIconHeight(), b.height);
        int x = b.x + in.left + (b.width - in.left - in.right - iw) / 2;
        int y = b.y + in.top + (b.height - in.top - in.bottom - ih) / 2;
        x = Math.max(b.x, Math.min(x, b.x + b.width - iw));
        y = Math.max(b.y, Math.min(y, b.y + b.height - ih));
        return new Rectangle(x - pad, y - pad, iw + 2 * pad, ih + 2 * pad);
    }
}
