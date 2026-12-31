/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.Edge;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.RoundBg;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.FocusAdapter;
import java.awt.event.FocusEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 25.12.2026 (гаммер: «Інтерфейс керування сервером потрібно підтягнути під інтерфейс на сайті (з тими ж іконками ітд)»):
 * вигляд вікна «Мій сервер» такий самий, як темна тема host.gummercraft.fun: кольори з {@code style.css}, кнопки блоками з
 * нижньою гранню, значки з квадратиків. Самі значки дає сервіс ({@code /api/ui}, {@code icons}): намальований для сайту
 * з'являється і тут без нового лаунчера.
 */
final class HostSkin {

    static final Color CARD = new Color(0x25272B), FACE = new Color(0x33363B), EDGE = new Color(0x1F2124), INK = new Color(0xF1F1EE),
            SOFT = new Color(0xB3B6BC), LINE = new Color(0x3A3D43), HOVER = new Color(0x3D4147), GREEN = new Color(0x35853B),
            GREEN_EDGE = new Color(0x1D5A23), GREEN_BG = new Color(0x25402A), GREEN_INK = new Color(0x8FDC8B), RED = new Color(0xC2453C),
            RED_EDGE = new Color(0x84241E), RED_BG = new Color(0x47231F), RED_INK = new Color(0xFF9D92), SUN = new Color(0xFFCE6B),
            SUN_BG = new Color(0x463917), TERM = new Color(0x121315), RING = new Color(0x2F9BE8);
    /** Заокруглення кнопок і полів (діаметр). */
    private static final int ARC = 8;

    private HostSkin() {
    }

    /**
     * Заокруглене тло з готових кутів. Згладжена фігура рахується на процесорі і вантажиться у відеокарту шматками на кожен
     * кадр: на «Командах» це десятки кнопок, і прокрутка чекала Direct3D до 24 мс.
     */
    static void round(Graphics2D g0, int x, int y, int w, int h, int arc, Color c) {
        Graphics2D g = (Graphics2D) g0.create();
        g.translate(x, y);
        RoundBg.paint(g, w, h, arc, c, null, 0);
        g.dispose();
    }

    // ------------------------------------------------------------------ значки

    private static JsonNode icons;
    private static final Map<String, BufferedImage> DRAWN = new HashMap<String, BufferedImage>();

    /** Малюнки сервісу: {@code colors} (буква це колір) і {@code pixels} (12 рядків по 12 букв). Потік Swing. */
    static void icons(JsonNode n) {
        if (n == null || !n.path("pixels").isObject() || n.equals(icons)) return;
        icons = n;
        DRAWN.clear();
    }

    /** Значок, намальований квадратиками; невідомий сервісу лишає порожнє місце того ж розміру. */
    static final class Pixel implements Icon {
        private final String name;
        private final int size;

        Pixel(String name, int size) {
            this.name = name;
            this.size = size;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0;
            int px = (int) Math.round(size * Math.max(1, g.getTransform().getScaleX()));
            BufferedImage i = drawn(name, px);
            if (i != null) DevicePixels.draw(g, i, x, y, size, size);
        }
    }

    static BufferedImage drawn(String name, int px) {
        String key = name + "|" + px;
        BufferedImage i = DRAWN.get(key);
        if (i != null || icons == null) return i;
        JsonNode rows = icons.path("pixels").path(name);
        if (rows.size() == 0) return null;
        i = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
        int h = rows.size();
        for (int y = 0; y < h; y++) {
            String row = rows.path(y).asText();
            int w = Math.max(1, row.length());
            for (int x = 0; x < row.length(); x++) {
                String hex = icons.path("colors").path(row.substring(x, x + 1)).asText("");
                if (!hex.matches("#[0-9a-fA-F]{6}")) continue;
                int rgb = 0xFF000000 | Integer.parseInt(hex.substring(1), 16);
                for (int b = y * px / h; b < (y + 1) * px / h; b++) for (int a = x * px / w; a < (x + 1) * px / w; a++) i.setRGB(a, b, rgb);
            }
        }
        DRAWN.put(key, i);
        return i;
    }

    /** Ті самі «випадкові» числа, що й на сайті: зірки і грудки на тих самих місцях. */
    static final class Dice {
        private int h = (int) 2166136261L;

        Dice(String s) {
            for (char c : s.toCharArray()) h = (h ^ c) * 16777619;
        }

        int roll(int n) {
            h = ((h ^ h >>> 15) * (int) 2246822507L) ^ ((h ^ h >>> 13) * (int) 3266489909L);
            return (int) ((h & 0xFFFFFFFFL) % n);
        }
    }

    private static final int[] SKINS = {0xF3C9A5, 0xE5B088, 0xD29A70, 0xA86F49, 0x7D4E31}, HAIR = {0x3B2716, 0x6A4322, 0xA3672C, 0xD9A441, 0x262A33, 0xB5472F, 0x8D97A3},
            EYES = {0x3468C8, 0x2F8A4C, 0x6A4322, 0x6D3FD1, 0x1C8FA5}, WEAR = {0x22A35A, 0x2F7DE1, 0xE0913A, 0xC94F8C, 0x7A55D6, 0xD9534F, 0x1F9D94, 0xE4B62E};

    /** Обличчя гравця, намальоване за ніком: таке саме, як на сайті ({@code art.js}). */
    static final class Face implements Icon {
        final Color skin, wear;
        private final Color hair, eyes;
        private final int cut, size;

        Face(String nick, int size) {
            Dice r = new Dice(nick.toLowerCase(java.util.Locale.ROOT));
            skin = new Color(SKINS[r.roll(SKINS.length)]);
            hair = new Color(HAIR[r.roll(HAIR.length)]);
            eyes = new Color(EYES[r.roll(EYES.length)]);
            wear = new Color(WEAR[r.roll(WEAR.length)]);
            cut = r.roll(4);
            this.size = size;
        }

        @Override
        public int getIconWidth() {
            return size;
        }

        @Override
        public int getIconHeight() {
            return size;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            g.translate(x, y);
            Color top = cut == 3 ? wear : hair;
            box(g, 0, 0, 8, 8, skin);
            box(g, 0, 0, 8, 2, top);
            if (cut < 2) {
                box(g, 0, 2, 1, cut == 0 ? 1 : 5, top);
                box(g, 7, 2, 1, cut == 0 ? 1 : 5, top);
            } else if (cut == 2) {
                box(g, 0, 2, 4, 1, top);
                box(g, 0, 3, 1, 1, top);
                box(g, 7, 2, 1, 2, top);
            } else box(g, 0, 2, 8, 1, new Color(0, 0, 0, 51));
            box(g, 1, 4, 1, 1, Color.WHITE);
            box(g, 2, 4, 1, 1, eyes);
            box(g, 5, 4, 1, 1, eyes);
            box(g, 6, 4, 1, 1, Color.WHITE);
            box(g, 3, 6, 2, 1, new Color(0, 0, 0, 61));
            g.dispose();
        }

        private void box(Graphics2D g, int x, int y, int w, int h, Color c) {
            g.setColor(c);
            g.fillRect(x * size / 8, y * size / 8, (x + w) * size / 8 - x * size / 8, (y + h) * size / 8 - y * size / 8);
        }
    }

    static JLabel picture(String name, int size) {
        return new JLabel(new Pixel(name, size));
    }

    // ------------------------------------------------------------------ шрифти і текст

    static Font font(float size, boolean bold) {
        return bold ? LookUi.title(" ", size).getFont() : UIManager.getFont("Label.font").deriveFont(size);
    }

    static JLabel label(String text, float size, boolean bold, Color c) {
        JLabel l = HostWindow.plain(LookUi.title(LookUi.plainText(text), size));
        l.setFont(font(size, bold));
        l.setForeground(c);
        return l;
    }

    /** Текст з переносом рядків. */
    /**
     * Приглушений білий на тлі {@code ground}: непрозорий, уже змішаний з тлом. Напівпрозорим текст не робити: такий Java малює
     * без ClearType, ширше, ніж міряє, і кінець рядка обрізається (30.12.2026: «кнопками прям» замість «прямо в»).
     */
    static Color soft(Color ground, int alpha) {
        int r = ground.getRed(), g = ground.getGreen(), b = ground.getBlue();
        return new Color(r + (255 - r) * alpha / 255, g + (255 - g) * alpha / 255, b + (255 - b) * alpha / 255);
    }

    static JTextArea text(String s, float size, Color c) {
        JTextArea a = KidUi.text(s, size, false);
        a.setForeground(c);
        return a;
    }

    static JTextArea bold(String s, float size) {
        JTextArea a = text(s, size, INK);
        a.setFont(font(size, true));
        return a;
    }

    /** Рядки завширшки до {@code w}, не більше {@code most}; що не вмістилось, закінчується трьома крапками. */
    static List<String> lines(FontMetrics m, String s, int w, int most) {
        List<String> out = new ArrayList<String>();
        String line = "";
        for (String word : s.trim().split("\\s+")) {
            String more = line.isEmpty() ? word : line + " " + word;
            if (m.stringWidth(more) <= w || line.isEmpty()) {
                line = more;
                continue;
            }
            out.add(line);
            line = word;
        }
        out.add(line);
        if (out.size() > most) {
            String last = out.get(most - 1) + " " + out.get(most);
            out = new ArrayList<String>(out.subList(0, most - 1));
            out.add(last);
        }
        for (int i = 0; i < out.size(); i++) out.set(i, cut(m, out.get(i), w));
        return out;
    }

    private static String cut(FontMetrics m, String s, int w) {
        if (m.stringWidth(s) <= w) return s;
        while (s.length() > 1 && m.stringWidth(s + "…") > w) s = s.substring(0, s.length() - 1);
        return s.trim() + "…";
    }

    // ------------------------------------------------------------------ кнопки

    enum Kind {
        FACE(HostSkin.FACE, HOVER, EDGE, INK),
        MAIN(GREEN, new Color(0x3A9141), GREEN_EDGE, Color.WHITE),
        RED(HostSkin.RED, new Color(0xD04D43), RED_EDGE, Color.WHITE),
        DANGER(HostSkin.FACE, HOVER, EDGE, RED_INK),
        /** На землі під картиною. */
        GROUND(new Color(0xE9E6E0), Color.WHITE, new Color(0xB5AEA4), new Color(0x2A2522)),
        GROUND_RED(new Color(0xE9E6E0), Color.WHITE, new Color(0xB5AEA4), new Color(0xA52D25)),
        PICKED(GREEN_BG, GREEN_BG, GREEN, INK),
        LINK(null, null, null, SOFT);

        final Color fill, over, edge, ink;

        Kind(Color fill, Color over, Color edge, Color ink) {
            this.fill = fill;
            this.over = over;
            this.edge = edge;
            this.ink = ink;
        }
    }

    /** Кнопка як кам'яний блок: рівна заливка і темніша нижня грань, у натиснутої грань зверху. */
    /** Стрілка вниз: кнопка відкриває список. */
    static final class Down implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(c.getForeground());
            g.setStroke(new BasicStroke(1.8f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawPolyline(new int[]{x + 1, x + 5, x + 9}, new int[]{y + 1, y + 5, y + 1}, 3);
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 10;
        }

        @Override
        public int getIconHeight() {
            return 6;
        }
    }

    static class Block extends JButton {
        final Kind kind;
        private final int edge;
        private boolean mouse;

        Block(String text, Kind kind, boolean big) {
            super(LookUi.plainText(text));
            this.kind = kind;
            this.edge = kind == Kind.LINK ? 0 : big ? 4 : 3;
            HostWindow.plain(this);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setOpaque(false);
            setIconTextGap(8);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(font(big ? 15.5f : 13f, true));
            putClientProperty("FlatLaf.style", "minimumWidth: 0; margin: 0,0,0,0; disabledText: " + LookUi.hex(kind.ink));
            setForeground(kind.ink);
            int side = kind == Kind.LINK ? 4 : big ? 22 : 14;
            setBorder(new EmptyBorder(kind == Kind.LINK ? 4 : big ? 9 : 7, side, (kind == Kind.LINK ? 4 : big ? 9 : 7) + edge, side));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    mouse = true;
                }
            });
            addFocusListener(new FocusAdapter() {
                @Override
                public void focusLost(FocusEvent e) {
                    mouse = false;
                }
            });
        }

        /** Ширина за тими ж метриками, якими текст малюється: інакше довгий напис закінчувався трьома крапками. */
        @Override
        public Dimension getPreferredSize() {
            FontMetrics m = DockUi.metrics(getFont());
            Insets in = getInsets();
            int icon = getIcon() == null ? 0 : getIcon().getIconWidth() + getIconTextGap();
            return new Dimension(in.left + in.right + icon + m.stringWidth(getText()) + 3, in.top + in.bottom + Math.max(m.getHeight(), getIcon() == null ? 0 : getIcon().getIconHeight()));
        }

        final boolean down() {
            return edge > 0 && getModel().isArmed() && getModel().isPressed();
        }

        /** Слабша, доки натиснути не можна: як на сайті, напівпрозора вся кнопка. */
        final Graphics2D begin(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            if (!isEnabled()) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, .5f));
            return g;
        }

        final void block(Graphics2D g) {
            int w = getWidth(), h = getHeight();
            if (kind.fill != null) {
                boolean over = isEnabled() && getModel().isRollover();
                Shape was = g.getClip();
                round(g, 0, 0, w, h, ARC, kind.edge);
                g.clipRect(0, down() ? edge : 0, w, h - edge);
                round(g, 0, 0, w, h, ARC, over ? kind.over : kind.fill);
                g.setClip(was);
            }
            if (isFocusOwner() && !mouse) {
                Edge.pill(g, 0, 0, w, h, ARC, null, RING, 2);
            }
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = begin(g0);
            block(g);
            boolean link = kind == Kind.LINK, over = isEnabled() && getModel().isRollover();
            if (down()) g.translate(0, edge);
            g.setFont(getFont());
            FontMetrics m = g.getFontMetrics();
            int icon = getIcon() == null ? 0 : getIcon().getIconWidth() + getIconTextGap(), room = getWidth() - (link ? 4 : 12), high = getHeight() - edge;
            String s = cut(m, getText(), room - icon);
            int spare = getWidth() - icon - m.stringWidth(s), x = link && getHorizontalAlignment() == LEFT ? 2 : Math.max(2, link ? spare - 2 : spare / 2), y = (high - m.getHeight()) / 2 + m.getAscent();
            boolean after = getHorizontalTextPosition() == LEFT; // стрілка списку після назви
            if (getIcon() != null) getIcon().paintIcon(this, g, after ? x + m.stringWidth(s) + getIconTextGap() : x, (high - getIcon().getIconHeight()) / 2);
            if (after) icon = 0;
            Color c = link && over ? INK : getForeground();
            g.setColor(c);
            g.drawString(s, x + icon, y);
            if (link) {
                g.setColor(DockUi.alpha(c, over ? 255 : 115));
                g.fillRect(x + icon, y + 3, m.stringWidth(s), 1);
            }
            g.dispose();
        }
    }

    /** Адреса сервера великим блоком на всю ширину: клац по будь-якому його місцю копіює її. Довга адреса зменшується, а не обрізається. */
    static final class Address extends Block {
        private final String about, address, word;
        private final Font small = font(12.5f, false);

        Address(String about, String address, String word) {
            super("", Kind.FACE, false);
            this.about = LookUi.plainText(about);
            this.address = LookUi.plainText(address);
            this.word = LookUi.plainText(word);
            getAccessibleContext().setAccessibleName(word + ". " + about + ": " + address);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 10 + DockUi.metrics(small).getHeight() + 2 + DockUi.metrics(font(18f, true)).getHeight() + 13);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }

        /** Найбільший розмір, з яким адреса стоїть в один рядок. */
        static Font fit(String s, int room) {
            float size = 18f;
            while (size > 11f && DockUi.metrics(font(size, true)).stringWidth(s) > room) size -= .5f;
            return font(size, true);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = begin(g0);
            block(g);
            if (down()) g.translate(0, 3);
            int h = getHeight() - 3, side = 16;
            g.setFont(getFont());
            FontMetrics m = g.getFontMetrics();
            int x = getWidth() - side - m.stringWidth(word), room = x - 24 - side - 16;
            g.setColor(INK);
            g.drawString(word, x, (h - m.getHeight()) / 2 + m.getAscent());
            new Pixel("copy", 20).paintIcon(this, g, x - 28, (h - 20) / 2);
            g.setFont(small);
            m = g.getFontMetrics();
            g.setColor(SOFT);
            g.drawString(cut(m, about, room), side, 10 + m.getAscent());
            int y = 10 + m.getHeight() + 2, line = DockUi.metrics(font(18f, true)).getHeight();
            g.setFont(fit(address, room));
            m = g.getFontMetrics();
            g.setColor(INK);
            g.drawString(cut(m, address, room), side, y + (line - m.getHeight()) / 2 + m.getAscent());
            g.dispose();
        }
    }

    /**
     * Плитка: значок і назва, що переноситься. {@code tall}: значок над назвою («День», «Ніч», гравець), інакше збоку, а під
     * назвою може бути пояснення (готові варіанти).
     */
    static final class Tile extends Block {
        private final Icon icon;
        private final String title, hint;
        private final boolean tall;
        private final Font hintFont = font(12.5f, false);

        Tile(Icon icon, String title, String hint, Kind kind, boolean tall) {
            super("", kind, false);
            this.icon = icon;
            this.title = LookUi.plainText(title);
            this.hint = hint == null ? "" : LookUi.plainText(hint);
            this.tall = tall;
            getAccessibleContext().setAccessibleName(this.hint.isEmpty() ? this.title : this.title + ". " + this.hint);
        }

        private int side() {
            return tall ? 6 : 12;
        }

        private int textWidth(int w) {
            return Math.max(20, tall ? w - 2 * side() : w - 2 * side() - (icon == null ? 0 : icon.getIconWidth() + 10));
        }

        /** Рядки для ширини {@code laid}: розкладка питає їх кілька разів, а кожен кадр ще двічі. */
        private int laid = -1;
        private List<String> titleLines, hintLines;

        private void lay(int w) {
            if (w == laid) return;
            titleLines = HostSkin.lines(DockUi.metrics(getFont()), title, textWidth(w), hint.isEmpty() ? 2 : 3);
            hintLines = hint.isEmpty() ? Collections.<String>emptyList() : HostSkin.lines(DockUi.metrics(hintFont), hint, textWidth(w), 6);
            laid = w;
        }

        private List<String> title(int w) {
            lay(w);
            return titleLines;
        }

        private List<String> hint(int w) {
            lay(w);
            return hintLines;
        }

        private int words(int w) {
            return title(w).size() * DockUi.metrics(getFont()).getHeight() + (hint.isEmpty() ? 0 : 2 + hint(w).size() * DockUi.metrics(hintFont).getHeight());
        }

        int tall(int w) {
            int t = words(w), i = icon == null ? 0 : icon.getIconHeight();
            return tall ? 12 + i + 7 + t + 13 : Math.max(44, Math.max(i, t) + 9 + 12);
        }

        @Override
        public Dimension getPreferredSize() {
            int w = getWidth() > 0 ? getWidth() : 160;
            return new Dimension(w, tall(w));
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, 40);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = begin(g0);
            block(g);
            int w = getWidth(), h = getHeight() - 3, iw = icon == null ? 0 : icon.getIconWidth(), ih = icon == null ? 0 : icon.getIconHeight(), all = words(w), y;
            if (down()) g.translate(0, 3);
            if (tall) {
                y = Math.max(6, (h - ih - 7 - all) / 2);
                if (icon != null) icon.paintIcon(this, g, (w - iw) / 2, y);
                y += ih + 7;
            } else {
                y = (h - all) / 2;
                if (icon != null) icon.paintIcon(this, g, side(), hint.isEmpty() ? (h - ih) / 2 : Math.max(8, y + 2));
            }
            int x = tall || icon == null ? side() : side() + iw + 10;
            y = lines(g, getFont(), kind.ink, title(w), x, y, w) + 2;
            if (!hint.isEmpty()) lines(g, hintFont, SOFT, hint(w), x, y, w);
            g.dispose();
        }

        private int lines(Graphics2D g, Font f, Color c, List<String> l, int x, int y, int w) {
            g.setFont(f);
            g.setColor(c);
            FontMetrics m = g.getFontMetrics();
            for (String s : l) {
                g.drawString(s, tall ? (w - m.stringWidth(s)) / 2 : x, y + m.getAscent());
                y += m.getHeight();
            }
            return y;
        }
    }

    /** Рядок меню: значок, назва, лічильник справа. {@code sub}: вкладений (плагін під «Командами»). */
    static final class Item extends JButton {
        private final boolean on, sub, stop;
        private final int count;

        Item(String icon, String name, boolean on, boolean sub, int count, boolean stop) {
            super(LookUi.plainText(name), sub ? null : new Pixel(icon, 24));
            this.on = on;
            this.sub = sub;
            this.count = count;
            this.stop = stop;
            HostWindow.plain(this);
            setHorizontalAlignment(LEFT);
            setIconTextGap(11);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(font(sub ? 13f : 14f, !sub));
            setForeground(INK);
            putClientProperty("FlatLaf.style", "minimumWidth: 0; margin: 0,0,0,0");
            setBorder(new EmptyBorder(0, 10, 0, count > 0 ? 40 : 8));
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(0, sub ? 30 : 38);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            if (on || getModel().isRollover()) {
                round(g, 0, 0, getWidth(), getHeight(), ARC, on ? GREEN_BG : HOVER);
            }
            if (isFocusOwner() && !on) {
                Edge.pill(g, 0, 0, getWidth(), getHeight(), ARC, null, RING, 2);
            }
            super.paintComponent(g);
            if (count > 0) {
                String s = String.valueOf(count);
                g.setFont(font(12f, true));
                FontMetrics m = g.getFontMetrics();
                int w = Math.max(20, m.stringWidth(s) + 10), x = getWidth() - w - 8, y = (getHeight() - 20) / 2;
                g.setColor(stop ? RED : SUN_BG);
                g.fillRoundRect(x, y, w, 20, 4, 4);
                g.setColor(stop ? Color.WHITE : SUN);
                g.drawString(s, x + (w - m.stringWidth(s)) / 2, y + (20 - m.getHeight()) / 2 + m.getAscent());
            }
            g.dispose();
        }
    }

    /** Вкладка: назва, кількість, зелена лінія під обраною. {@code flat}: категорія каталогу, обрана на зеленому тлі. */
    static final class Tab extends JButton {
        private final boolean on, flat;
        private final String count;

        Tab(String name, int count, boolean on, boolean flat) {
            super(LookUi.plainText(name));
            this.on = on;
            this.flat = flat;
            this.count = count > 0 ? String.valueOf(count) : "";
            HostWindow.plain(this);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setFont(font(flat ? 12.5f : 13.5f, true));
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics m = DockUi.metrics(getFont());
            int w = m.stringWidth(getText()) + (count.isEmpty() ? 0 : 7 + DockUi.metrics(font(12.5f, false)).stringWidth(count));
            return new Dimension(w + (flat ? 18 : 24) + 1, flat ? 30 : 38);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth(), h = getHeight(), x = flat ? 9 : 12;
            if (flat && on) {
                round(g, 0, 0, w, h, ARC, GREEN_BG);
            } else if (on) {
                g.setColor(GREEN);
                g.fillRect(0, h - 3, w, 3);
            }
            if (isFocusOwner() && !on) {
                Edge.pill(g, 0, 0, w, h, ARC, null, RING, 2);
            }
            g.setFont(getFont());
            FontMetrics m = g.getFontMetrics();
            int y = (h - (flat ? 0 : 3) - m.getHeight()) / 2 + m.getAscent();
            g.setColor(on || getModel().isRollover() ? INK : SOFT);
            g.drawString(getText(), x, y);
            if (!count.isEmpty()) {
                x += m.stringWidth(getText()) + 7;
                g.setFont(font(12.5f, false));
                g.setColor(SOFT);
                g.drawString(count, x, y);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ складові

    /**
     * Одне за одним з переносом на новий рядок; {@code cell > 0}: сітка з однакових клітинок, не вужчих за нього
     * ({@code repeat(auto-fill, minmax(...))} на сайті).
     */
    static class Flow extends JPanel {
        private final int cell, gapX, gapY;
        private int laid = -1;

        Flow(int cell, int gapX, int gapY) {
            super(null);
            this.cell = cell;
            this.gapX = gapX;
            this.gapY = gapY;
            setOpaque(false);
        }

        private int run(int w, boolean place) {
            Insets in = getInsets();
            int n = getComponentCount(), left = in.left, y = in.top;
            w = Math.max(1, w - in.left - in.right);
            if (n == 0) return in.top + in.bottom;
            if (cell > 0) {
                int cols = Math.max(1, (w + gapX) / (cell + gapX)), wide = (w - gapX * (cols - 1)) / cols;
                for (int i = 0; i < n; i += cols) {
                    int h = 0;
                    for (int k = i; k < Math.min(n, i + cols); k++) h = Math.max(h, tall(getComponent(k), wide));
                    if (place) for (int k = i; k < Math.min(n, i + cols); k++) getComponent(k).setBounds(left + (k - i) * (wide + gapX), y, wide, h);
                    y += h + gapY;
                }
                return y - gapY + in.bottom;
            }
            int x = 0, from = 0, h = 0;
            for (int i = 0; i <= n; i++) {
                Dimension d = i < n ? getComponent(i).getPreferredSize() : null;
                if (d == null || x > 0 && x + d.width > w) {
                    if (place) for (int k = from; k < i; k++) {
                        Component c = getComponent(k);
                        c.setLocation(c.getX(), y + (h - c.getHeight()) / 2);
                    }
                    y += h + gapY;
                    x = h = 0;
                    from = i;
                }
                if (d == null) break;
                int wide = Math.min(d.width, w);
                if (place) getComponent(i).setBounds(left + x, y, wide, d.height);
                x += wide + gapX;
                h = Math.max(h, d.height);
            }
            return y - gapY + in.bottom;
        }

        private static int tall(Component c, int w) {
            if (c instanceof Tile) return ((Tile) c).tall(w);
            if (c instanceof Flow) return ((Flow) c).run(w, false);
            if (c instanceof Stack) return ((Stack) c).tall(w);
            return c.getPreferredSize().height;
        }

        @Override
        public Dimension getPreferredSize() {
            int w = getWidth() > 0 ? getWidth() : 700;
            return new Dimension(cell > 0 ? cell : 60, run(w, false));
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, getPreferredSize().height);
        }

        @Override
        public void doLayout() {
            run(getWidth(), true);
        }

        @Override
        public void setBounds(int x, int y, int w, int h) {
            super.setBounds(x, y, w, h);
            if (w > 0 && w != laid) {
                laid = w;
                if (run(w, false) != h) SwingUtilities.invokeLater(this::revalidate); // висота залежить від ширини, як у тексту
            }
        }
    }

    /** Стовпчик з тлом і відступами: набір плагінів, група «Час» зі своїми плитками. Останнє притиснуте до низу. */
    static final class Stack extends JPanel {
        private final Color fill;
        private final int pad, gap;

        Stack(Color fill, int pad, int gap) {
            super(null);
            this.fill = fill;
            this.pad = pad;
            this.gap = gap;
            setOpaque(false);
        }

        private int[] heights(int w) {
            int[] h = new int[getComponentCount()];
            for (int i = 0; i < h.length; i++) {
                Component c = getComponent(i);
                if (c instanceof JTextArea && c.getWidth() != w) c.setSize(w, Short.MAX_VALUE);
                h[i] = c instanceof Flow ? ((Flow) c).run(w, false) : c.getPreferredSize().height;
            }
            return h;
        }

        int tall(int w) {
            int all = 2 * pad;
            for (int h : heights(Math.max(20, w - 2 * pad))) all += h + gap;
            return all - gap;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, tall(getWidth() > 0 ? getWidth() : 240));
        }

        @Override
        public void doLayout() {
            int w = Math.max(20, getWidth() - 2 * pad), y = pad;
            int[] h = heights(w);
            for (int i = 0; i < h.length; i++) {
                Component c = getComponent(i);
                boolean last = fill != null && i == h.length - 1 && i > 0;
                boolean own = c instanceof JButton || c instanceof JLabel && ((JLabel) c).getIcon() != null; // текст на всю ширину: інакше в дробовому масштабі зрізало останню літеру
                c.setBounds(pad, last ? getHeight() - pad - h[i] : y, own ? Math.min(w, c.getPreferredSize().width) : w, h[i]);
                y += h[i] + gap;
            }
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (fill == null) return;
            Graphics2D g = DockUi.smooth(g0);
            round(g, 0, 0, getWidth(), getHeight(), ARC, fill);
            g.dispose();
        }
    }

    /** Панель з рівним тлом: повідомлення, земля під картиною. {@code top}: верхні кути гострі, бо над нею картина. */
    static class Fill extends JPanel {
        private final Color fill, line;
        private final boolean top;

        Fill(LayoutManager l, Color fill, Color line, boolean top) {
            super(l);
            this.fill = fill;
            this.line = line;
            this.top = top;
            setOpaque(false);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (fill == null) return;
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(line == null ? fill : line);
            round(g, 0, 0, getWidth(), getHeight(), ARC, g.getColor());
            if (top) g.fillRect(0, 0, getWidth(), ARC);
            if (line != null) round(g, 2, 2, getWidth() - 4, getHeight() - 4, ARC - 3, fill);
            g.dispose();
        }
    }

    /** Перемикач: квадратна ручка, як на сайті. */
    static final class Switch extends JCheckBox {
        Switch(boolean on) {
            super("", on);
            setOpaque(false);
            setBorder(null);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(50, 28);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        public Dimension getMaximumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int y = (getHeight() - 28) / 2, x = isSelected() ? 25 : 3;
            round(g, 0, y, 50, 28, ARC, isSelected() ? GREEN : new Color(0x9AA0A7));
            round(g, x, y + 3, 22, 22, 4, new Color(0xD5D8DC));
            round(g, x, y + 3, 22, 19, 4, Color.WHITE);
            if (isFocusOwner()) {
                Edge.pill(g, 0, y, 50, 28, ARC, null, RING, 2);
            }
            g.dispose();
        }
    }

    /** Смужка: скільки зайнято або зроблено. Перемальовується, лише коли змінилось число. */
    static final class Bar extends JComponent {
        private double part;
        private final int h;

        Bar(int h, double part) {
            this.h = h;
            this.part = part;
        }

        void part(double v) {
            v = Math.max(0, Math.min(1, v));
            if (Math.abs(v - part) < .004) return;
            part = v;
            repaint();
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(60, h);
        }

        @Override
        public Dimension getMinimumSize() {
            return new Dimension(0, h);
        }

        @Override
        protected void paintComponent(Graphics g) {
            g.setColor(LINE);
            g.fillRect(0, 0, getWidth(), h);
            g.setColor(part > .9 && h > 8 ? new Color(0xD97706) : GREEN);
            g.fillRect(0, 0, (int) Math.round(getWidth() * part), h);
        }
    }

    static JComponent line(int thick) {
        JPanel l = new JPanel();
        l.setBackground(LINE);
        l.setPreferredSize(new Dimension(10, thick));
        l.setMinimumSize(new Dimension(0, thick));
        return l;
    }

    /** Поле чи список у кольорах сайту. */
    static <T extends JComponent> T field(T f) {
        String s = "arc: 8; background: " + LookUi.hex(CARD) + "; borderColor: " + LookUi.hex(LINE) + "; focusedBorderColor: " + LookUi.hex(GREEN) + "; focusColor: " + LookUi.hex(GREEN);
        if (f instanceof JComboBox) s += "; buttonBackground: " + LookUi.hex(CARD);
        else s += "; placeholderForeground: #8A8D92";
        f.putClientProperty("FlatLaf.style", s);
        f.setForeground(INK);
        return f;
    }

    /**
     * Висота тексту і плиток залежить від ширини, відомої лише після розкладки: доводимо її до кінця до першого кадру.
     * Новий текст ширини ще не знає і просить зайві рядки. Сам він одразу стає меншим, а висота рядка під ним лишається,
     * тому після першого проходу перераховуємо все: інакше розділ щоразу підскакував угору вже на очах.
     */
    static void settle(JComponent root) {
        for (int i = 0; i < 4; i++) {
            root.validate();
            if (!stale(root, i == 0)) return;
        }
        root.validate();
    }

    private static boolean stale(Container c, boolean fresh) {
        boolean any = false;
        for (Component k : c.getComponents()) {
            boolean own = k instanceof Flow || k instanceof JTextArea && ((JTextArea) k).getLineWrap() || k instanceof Stack;
            if (own && k.getWidth() > 0 && k.getParent() != null && !(k.getParent() instanceof Stack) && !(k.getParent() instanceof Flow)
                    && (fresh || k.getHeight() < k.getPreferredSize().height)) {
                k.invalidate();
                any = true;
            } else if (k instanceof Flow && k.getWidth() > 0 && k.getHeight() != k.getPreferredSize().height && !(k.getParent() instanceof Flow) && !(k.getParent() instanceof Stack)) {
                k.invalidate();
                any = true;
            }
            if (k instanceof Container) any |= stale((Container) k, fresh);
        }
        return any;
    }
}
