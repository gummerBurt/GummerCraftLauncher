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
    /** Прапори: символ це дві літери країни (🇺 і 🇦), кожна окрема кодова точка. */
    private static final Map<String, String> FLAGS = new HashMap<String, String>();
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
                    if (letter(code.codePointAt(0))) FLAGS.put(code.toString(), name);
                    else BY_CP.put(code.codePointAt(0), name);
                }
            }
        } catch (Exception e) {
            log.log(Level.WARNING, "Emoji set failed", e);
        }
    }

    private Emoji() {
    }

    /** Літера прапора. */
    private static boolean letter(int cp) {
        return cp >= 0x1F1E6 && cp <= 0x1F1FF;
    }

    /** Емодзі, що починається на місці {@code i}, або null. */
    static String named(String s, int i) {
        int cp = s.codePointAt(i);
        return !letter(cp) ? BY_CP.get(cp) : i + 4 <= s.length() ? FLAGS.get(s.substring(i, i + 4)) : null;
    }

    /** Скільки char займає відоме емодзі на місці {@code i} (разом із «кольоровим» селектором). */
    static int span(String s, int i) {
        int cp = s.codePointAt(i), n = letter(cp) ? 4 : Character.charCount(cp);
        return i + n < s.length() && s.charAt(i + n) == 0xFE0F ? n + 1 : n;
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
        if (px == im.getWidth()) return im;
        String key = name + "@" + px;
        synchronized (SCALED) {
            BufferedImage s = SCALED.get(key);
            if (s != null) return s;
            s = new BufferedImage(px, px, BufferedImage.TYPE_INT_ARGB);
            Graphics2D g = s.createGraphics();
            if (px > im.getWidth()) {
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.drawImage(im, 0, 0, px, px, null);
            } else {
                g.drawImage(im.getScaledInstance(px, px, Image.SCALE_AREA_AVERAGING), 0, 0, null);
            }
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
                // 30.12.2026: картинка вже під пікселі екрана. Згладжування при кожному малюванні рахував процесор, і чат чи
                // новини з емодзі гортались важче
                com.gummer.launcher.look.DevicePixels.draw(g, scaled(name, im, px), x, y, size, size);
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
                String name = named(t, i);
                if (name != null) {
                    len = span(t, i);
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
            public FontMetrics getFontMetrics(Font f) {
                return com.gummer.launcher.look.ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration());
            }

            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }

            @Override
            protected void processMouseEvent(java.awt.event.MouseEvent e) {
                if (!Selections.offText(this, e)) super.processMouseEvent(e); // подвійний клік поза літерами: відповідь
            }

            @Override
            protected void processMouseMotionEvent(java.awt.event.MouseEvent e) {
                if (!Selections.shake(this, e)) super.processMouseMotionEvent(e); // 22.12.2026: рука здригнулась на кліку, це не виділення
            }

            /** 25.12.2026: курсор щойно доданого тексту прокручував «Головну» до себе; прокручує лише виділення мишею. */
            @Override
            public void scrollRectToVisible(Rectangle r) {
                if (isFocusOwner()) super.scrollRectToVisible(r);
            }
        };
        p.setEditorKit(new EvenKit());
        p.setEditable(false);
        p.setOpaque(false);
        p.setBorder(null);
        p.setFont(font);
        p.setForeground(fg);
        p.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        // 29.12.2026 (гаммер: «доданий емодзі наче зменшує текст»): від одного емодзі Java переводила весь текст на розкладку
        // для складного письма: літери обрисами, без ClearType, тонші за сусідні бульбашки. Ця позначка документа ставиться
        // при вставлянні, а рядки читають її, коли будуються, тож текст кладеться ще до показу, і позначка знімається
        StyledDocument doc = new DefaultStyledDocument();
        try {
            doc.insertString(0, text, null);
        } catch (BadLocationException e) {
            throw new IllegalStateException(e);
        }
        decorate(doc, Math.max(16, Math.round(font.getSize2D() * 1.35f)));
        if (!java.text.Bidi.requiresBidi(text.toCharArray(), 0, text.length())) doc.putProperty("i18n", Boolean.FALSE);
        p.setDocument(doc);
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
            if (named(text, i) != null) return true;
            i += Character.charCount(text.codePointAt(i));
        }
        return false;
    }

    /**
     * 20.12.2026 (гаммер: «в закріпленому не видно емодзі»): один рядок з кольоровими емодзі і трьома крапками в кінці,
     * коли не влазить. Звичайний напис малює емодзі шрифтом Windows, чорно-білими.
     */
    static JComponent line(final String text, final Font font, final Color fg) {
        final JComponent c = new JComponent() {
            private int px() {
                return Math.max(14, Math.round(font.getSize2D() * 1.25f));
            }

            @Override
            public FontMetrics getFontMetrics(Font f) {
                return com.gummer.launcher.look.ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration());
            }

            /** Малює (g != null) або лише міряє текст від x; повертає кінець. */
            private int run(Graphics2D g, String s, int base) {
                FontMetrics fm = getFontMetrics(font);
                int x = 0;
                StringBuilder word = new StringBuilder();
                for (int i = 0; i <= s.length(); ) {
                    int cp = i < s.length() ? s.codePointAt(i) : -1;
                    String name = cp < 0 ? null : named(s, i);
                    if (cp < 0 || name != null) {
                        if (word.length() > 0) {
                            if (g != null) g.drawString(word.toString(), x, base);
                            // 24.12.2026: за 150-200% емодзі прилипало до слова або відлітало від нього: ширина така, як намальовано
                            x += g != null ? (int) Math.ceil(font.getStringBounds(word.toString(), g.getFontRenderContext()).getWidth()) : fm.stringWidth(word.toString());
                            word.setLength(0);
                        }
                        if (cp < 0) break;
                        if (g != null) icon(name, px()).paintIcon(this, g, x + 1, (getHeight() - px()) / 2);
                        x += px() + 2;
                        i += span(s, i);
                        continue;
                    }
                    word.appendCodePoint(cp);
                    i += Character.charCount(cp);
                }
                return x;
            }

            @Override
            public Dimension getPreferredSize() {
                return new Dimension(run(null, text, 0) + 2, getFontMetrics(font).getHeight());
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                FontMetrics fm = getFontMetrics(font);
                String s = text;
                if (run(null, s, 0) > getWidth()) {
                    int n = s.length();
                    while (n > 0 && run(null, s.substring(0, n) + "…", 0) > getWidth()) n = s.offsetByCodePoints(n, -1);
                    s = s.substring(0, n).trim() + "…";
                }
                g.setFont(font);
                g.setColor(fg);
                com.gummer.launcher.look.TextAA.apply(g);
                run(g, s, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                g.dispose();
            }
        };
        c.setFont(font);
        return c;
    }

    /** Ширина рядка з картинками емодзі (шрифт міряє їх інакше, і бульбашка зі смайлами переносила останнє слово). */
    static int width(String s, Font font, FontMetrics fm) {
        int w = 0, px = Math.max(16, Math.round(font.getSize2D() * 1.35f)) + 2;
        StringBuilder word = new StringBuilder();
        for (int i = 0; i < s.length(); ) {
            int cp = s.codePointAt(i);
            if (named(s, i) != null) {
                w += px;
                i += span(s, i);
            } else {
                word.appendCodePoint(cp);
                i += Character.charCount(cp);
            }
        }
        return w + fm.stringWidth(word.toString());
    }

    /** Кнопка-смайлик біля поля вводу: вікно з усіма емодзі, клік вставляє символ у поле. */
    public static JButton picker(JTextComponent target) {
        return picker(target, null);
    }

    /** Чи востаннє були відкриті наліпки: наступного разу відкриються вони ж, як у Telegram. */
    private static boolean onStickers;

    /** 29.12.2026: {@code sticker}: разом з наліпками на другій вкладці (отримує позначку обраної), null: лише емодзі. */
    static JButton picker(final JTextComponent target, final java.util.function.Consumer<String> sticker) {
        final JButton b = new JButton(new ChatInput.Glyph(false));
        b.setToolTipText(tr(sticker == null ? "emoji.pick" : "emoji.andStickers"));
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        // 21.12.2026 (гаммер: «зроби зону вибору емодзі більшою ("допомога попадання")»): кнопка ловить клік на 36 px,
        // а клітинки у вікні стоять впритул і більші, тож між смайлами немає місця, де клік пропадає
        b.setMargin(new Insets(6, 7, 6, 7));
        b.setFocusable(false); // 23.12.2026: поле лишається з фокусом, одразу після емодзі можна писати далі
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        toggleable(b);
        b.addActionListener(e -> {
            if (skipToggle(b)) return; // повторний клік: вікно щойно закрилось цим же кліком
            final JPopupMenu pop = new JPopupMenu();
            watch(b, pop);
            JComponent grid = cells(target);
            pop.add(sticker == null ? grid : both(grid, Stickers.grid(tag -> {
                pop.setVisible(false);
                if (CommunityDock.needLogin()) sticker.accept(tag);
            })));
            pop.show(b, b.getWidth() - pop.getPreferredSize().width, -pop.getPreferredSize().height);
        });
        return b;
    }

    /**
     * 29.12.2026 (замір: перше відкриття вікна смайликів тримало лаунчер 32 мс, далі 14): класи вікна і картинки потрібного
     * розміру готові наперед, поки гравець нічого не робить. {@code k}: масштаб екрана.
     */
    static void warm(final double k) {
        both(cells(new JTextField()), Stickers.grid(tag -> {
        }));
        Thread t = new Thread(() -> {
            int px = (int) Math.round(24 * Math.max(1, k));
            for (String[] em : ALL) if (IMG.get(em[0]) != null) scaled(em[0], IMG.get(em[0]), px);
        }, "emoji-warm");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** Сітка емодзі: клік вставляє символ у поле. */
    private static JComponent cells(final JTextComponent target) {
        JPanel grid = new JPanel(new GridLayout(0, 8, 0, 0));
        grid.setBorder(new EmptyBorder(6, 6, 6, 6));
        grid.setBackground(LookTheme.palette().surface);
        for (final String[] em : ALL) {
            JButton one = new JButton(icon(em[0], 24));
            one.setContentAreaFilled(false);
            one.setBorderPainted(false);
            one.setFocusPainted(false);
            one.setMargin(new Insets(6, 6, 6, 6));
            one.setFocusable(false);
            one.setRolloverEnabled(true);
            one.getModel().addChangeListener(x -> {
                boolean hot = one.getModel().isRollover();
                if (hot == one.isContentAreaFilled()) return;
                one.setContentAreaFilled(hot); // підсвітка клітинки під мишею: видно, куди влучить клік
                one.repaint();
            });
            one.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            one.addActionListener(x -> {
                if (target.isEditable() && target.isEnabled()) {
                    target.requestFocusInWindow();
                    target.replaceSelection(em[1]);
                }
                // 29.12.2026 (гаммер: «клац по смайлику не закривав вікно смайликів, шоб можна було наспамити багато
                // смайликів»): вікно лишається, закриває його клац поза ним або ще раз по смайлику в полі
            });
            grid.add(one);
        }
        return grid;
    }

    /** Дві вкладки згори, вікно одного розміру: перемикання нічого не зсуває. */
    private static JComponent both(JComponent emoji, JComponent stickers) {
        final CardLayout cards = new CardLayout();
        final JPanel body = new JPanel(cards);
        body.setOpaque(false);
        for (JComponent c : new JComponent[]{emoji, stickers}) {
            JPanel top = new JPanel(new BorderLayout());
            top.setOpaque(false);
            top.add(c, BorderLayout.NORTH);
            body.add(top, c == emoji ? "e" : "s");
        }
        JPanel tabs = new JPanel(new GridLayout(1, 2, 0, 0));
        tabs.setOpaque(false);
        final JButton[] tab = new JButton[2];
        final Runnable show = () -> {
            cards.show(body, onStickers ? "s" : "e");
            for (int i = 0; i < 2; i++) {
                boolean on = (i == 1) == onStickers;
                tab[i].setForeground(on ? LookTheme.palette().accentText : LookTheme.palette().text2);
                tab[i].putClientProperty("on", on);
                tab[i].repaint();
            }
        };
        for (int i = 0; i < 2; i++) {
            final boolean st = i == 1;
            tab[i] = new JButton(tr(st ? "community.sticker.pick" : "emoji.pick")) {
                @Override
                protected void paintComponent(Graphics g) {
                    super.paintComponent(g);
                    g.setColor(Boolean.TRUE.equals(getClientProperty("on")) ? LookTheme.palette().accentText : LookTheme.palette().line);
                    int h = Boolean.TRUE.equals(getClientProperty("on")) ? 2 : 1;
                    g.fillRect(0, getHeight() - h, getWidth(), h);
                }
            };
            tab[i].setContentAreaFilled(false);
            tab[i].setBorderPainted(false);
            tab[i].setFocusPainted(false);
            tab[i].setFocusable(false);
            tab[i].setMargin(new Insets(7, 6, 8, 6));
            tab[i].setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            tab[i].addActionListener(e -> {
                onStickers = st;
                show.run();
            });
            tabs.add(tab[i]);
        }
        show.run();
        JPanel all = new JPanel(new BorderLayout());
        all.setBackground(LookTheme.palette().surface);
        all.add(tabs, BorderLayout.NORTH);
        all.add(body, BorderLayout.CENTER);
        return all;
    }

    /*
     * 18.12.2026 (гаммер: «повторний клац по смайлам та поділитись збіркою має закрити вікно»). Вікно JPopupMenu
     * закривається ще на натисканні миші поза ним, тобто й на самій кнопці, а відпускання знову відкривало його.
     * Тому: вікно пише в кнопку, коли закрилось; натискання на кнопку відразу після цього позначає, що відкривати не
     * треба, і дія кнопки цей раз пропускає.
     */
    private static final String POP_CLOSED = "gc.popClosed", POP_SKIP = "gc.popSkip", POP_OPEN = "gc.popOpen";

    /*
     * 20.12.2026 (гаммер після 1.46.1: «лкм досі робить цю помилку»): рахувати час натискання і закриття ненадійно
     * (живий клік гаммера знову відкривав меню, хоча проба Robot проходила). Тепер як у JComboBox: кнопка позначена
     * «doNotCancelPopup», тож натискання на неї не закриває її ж відкрите меню взагалі, а дія кнопки бачить, що меню
     * відкрите, і закриває його сама. Без часу і без гонок, скільки б кнопку не тримали. Натискання на іншу кнопку з
     * меню закриває попереднє, як і раніше (нове меню забирає вибір у MenuSelectionManager).
     */
    private static Object hideKey;

    private static Object hideKey() {
        if (hideKey == null) {
            Object k = null;
            try {
                k = new JComboBox<Object>().getClientProperty("doNotCancelPopup");
            } catch (RuntimeException ignored) {
                // без ключа лишається стара перевірка часу
            }
            hideKey = k != null ? k : Boolean.FALSE;
        }
        return hideKey == Boolean.FALSE ? null : hideKey;
    }

    public static void toggleable(final JComponent b) {
        if (b.getClientProperty(POP_SKIP + ".on") != null) return;
        b.putClientProperty(POP_SKIP + ".on", Boolean.TRUE);
        Object key = hideKey();
        if (key != null) b.putClientProperty("doNotCancelPopup", key);
        b.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                Object t = b.getClientProperty(POP_CLOSED);
                boolean just = t instanceof Long && System.currentTimeMillis() - (Long) t < 250;
                b.putClientProperty(POP_SKIP, just ? Boolean.TRUE : null);
            }
        });
    }

    /** Дія кнопки: меню цієї кнопки відкрите (чи щойно закрилось цим натисканням): закрити і нічого не відкривати. */
    public static boolean skipToggle(JComponent b) {
        Object open = b.getClientProperty(POP_OPEN);
        if (open instanceof JPopupMenu && ((JPopupMenu) open).isVisible()) {
            b.putClientProperty(POP_SKIP, null);
            ((JPopupMenu) open).setVisible(false);
            return true;
        }
        boolean skip = b.getClientProperty(POP_SKIP) != null;
        b.putClientProperty(POP_SKIP, null);
        return skip;
    }

    /**
     * 22.12.2026 (гаммер: «повторний клац по всіх кнопках де це має сенс має закривати те що робить перший клац»): один
     * захист на всі меню, що відкриваються лівим кліком, і на кнопках, і на намальованих плитках (скріншот у формі
     * публікації, гравець паті). true: меню цього місця вже відкрите, воно закрилось, нове не показувати. Меню правої
     * кнопки сюди не потрапляють: там другий клік показує меню іншого рядка.
     */
    public static boolean again(JPopupMenu menu, Component c) {
        if (!(c instanceof AbstractButton) && !(c instanceof JComponent && leftClick())) return false;
        JComponent b = (JComponent) c;
        toggleable(b);
        if (skipToggle(b)) return true;
        watch(b, menu);
        return false;
    }

    private static boolean leftClick() {
        java.awt.AWTEvent e = java.awt.EventQueue.getCurrentEvent();
        return e instanceof java.awt.event.MouseEvent && SwingUtilities.isLeftMouseButton((java.awt.event.MouseEvent) e)
                && !((java.awt.event.MouseEvent) e).isPopupTrigger();
    }

    private static final String POP_WAIT = "gc.popWait";

    /**
     * Меню, яке спершу питає диск чи сервер. Перший клік: ключ очікування, з ним потім {@link #ready}. Повторний клік
     * закриває меню одразу, а поки воно ще не з'явилось, скасовує його (null: нічого не робити).
     */
    public static Object ask(JComponent b) {
        toggleable(b);
        if (skipToggle(b)) return null;
        if (b.getClientProperty(POP_WAIT) != null) {
            b.putClientProperty(POP_WAIT, null);
            return null;
        }
        Object key = new Object();
        b.putClientProperty(POP_WAIT, key);
        return key;
    }

    /** Відповідь прийшла (чи помилка): чи досі чекають саме на неї. */
    public static boolean ready(JComponent b, Object key) {
        if (key == null || b.getClientProperty(POP_WAIT) != key) return false;
        b.putClientProperty(POP_WAIT, null);
        return true;
    }

    public static void watch(final JComponent b, final JPopupMenu pop) {
        b.putClientProperty(POP_OPEN, pop);
        pop.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
            }

            @Override
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                b.putClientProperty(POP_CLOSED, System.currentTimeMillis());
                SwingUtilities.invokeLater(() -> {
                    if (b.getClientProperty(POP_OPEN) == pop && !pop.isVisible()) b.putClientProperty(POP_OPEN, null);
                });
            }

            @Override
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
            }
        });
    }

    /*
     * 21.12.2026 (гаммер: «додати вимальовування емодзі всюди. Поставив емодзі в статус - не малюється. І ще кілька таких
     * місць бачив»). Кольорові емодзі були лише в бульбашках чату, закріпленому і цитаті: кожне таке місце малювало їх
     * своїм кодом. Решта (статус, профіль, теми, коментарі, плитки, сповіщення, поля вводу) малює текст шрифтом, а шрифт
     * лаунчера емодзі не має. Тепер вікна спільноти малюють через {@link Paint}: кожен рядок тексту, де є відоме емодзі,
     * виходить з картинками замість символу. Розмітка не змінюється: картинка стоїть на місці символу, по його ширині,
     * тому переноси, «...» і курсор у полях залишаються там, де були.
     */

    /** Графіка, що малює відомі емодзі картинками (див. {@link Paint}); вже обгорнуту не обгортає вдруге. */
    static Graphics graphics(Graphics g) {
        return g instanceof Paint || !(g instanceof Graphics2D) ? g : new Paint((Graphics2D) g);
    }

    /** Панель, усе всередині якої малюється з кольоровими емодзі ({@link #graphics}). */
    static JPanel host(JComponent inner) {
        JPanel p = new JPanel(new BorderLayout()) {
            @Override
            public void paint(Graphics g) {
                super.paint(graphics(g));
            }

            @Override
            protected boolean isPaintingOrigin() {
                return true; // перемальовування будь-чого всередині теж іде через paint вище
            }
        };
        p.setOpaque(false);
        p.add(inner, BorderLayout.CENTER);
        return p;
    }

    /**
     * 22.12.2026 (гаммер: «коли вкладаєш емодзі в поле вводу, воно чорнобіле»): поле, у якому пишуть. Рядок з емодзі Java
     * малює готовими обрисами літер, а не текстом, тож {@link Paint} їх не впізнає. Місце кожного емодзі відоме самому полю:
     * обрис там не малюється, замість нього стає картинка. {@code usual}: звичайне малювання поля (текст, виділення, курсор).
     */
    public static void typed(JTextComponent t, Graphics g0, java.util.function.Consumer<Graphics> usual) {
        String s = t.getText();
        if (!(g0 instanceof Graphics2D) || !has(s)) {
            usual.accept(g0);
            return;
        }
        final java.awt.geom.Area holes = new java.awt.geom.Area();
        Map<Rectangle, String> at = new java.util.LinkedHashMap<Rectangle, String>();
        FontMetrics fm = t.getFontMetrics(t.getFont());
        double cap = t.getFont().createGlyphVector(fm.getFontRenderContext(), "Н").getVisualBounds().getHeight();
        try {
            for (int i = 0; i < s.length(); ) {
                int cp = s.codePointAt(i), n = Character.charCount(cp);
                String name = named(s, i);
                if (name != null) {
                    n = span(s, i);
                    Rectangle a = t.modelToView(i), b = t.modelToView(i + n);
                    if (a != null && b != null) {
                        int w = b.y == a.y && b.x > a.x ? b.x - a.x : fm.stringWidth(s.substring(i, i + n));
                        Rectangle r = new Rectangle(a.x, a.y, w, a.height);
                        holes.add(new java.awt.geom.Area(r));
                        int px = Math.min(Math.max(8, w), fm.getHeight());
                        // картинка по середині великих літер того самого рядка
                        at.put(new Rectangle(a.x + (w - px) / 2, (int) Math.round(a.y + fm.getAscent() - cap / 2 - px / 2.0), px, px), name);
                    }
                }
                i += n;
            }
        } catch (BadLocationException e) {
            at.clear(); // текст саме змінюється: цей кадр як є
            holes.reset();
        }
        if (g0 instanceof Paint) g0 = ((Paint) g0).raw; // картинки ставимо самі, інакше вийшло б двічі
        usual.accept(new Outlines((Graphics2D) g0, holes));
        for (Map.Entry<Rectangle, String> e : at.entrySet()) icon(e.getValue(), e.getKey().width).paintIcon(t, g0, e.getKey().x, e.getKey().y);
    }

    /** Поле в один рядок, у якому пишуть гравці: з кольоровими емодзі. */
    static JTextField field(String text) {
        return new JTextField(text) {
            @Override
            public void updateUI() {
                setUI(new EmojiText.FieldUI());
            }

            @Override
            protected void paintComponent(Graphics g0) {
                typed(this, g0, g -> super.paintComponent(g));
            }
        };
    }

    /** Те саме на кілька рядків. */
    static JTextArea area(String text, int rows, int cols) {
        return new JTextArea(text, rows, cols) {
            @Override
            public void updateUI() {
                setUI(new EmojiText.AreaUI()); // 29.12.2026: малює емодзі сам і не міняє решту літер
            }
        };
    }

    /** Не малює обрисів літер на місцях емодзі ({@link #typed}). */
    private static final class Outlines extends com.formdev.flatlaf.util.Graphics2DProxy {
        private final java.awt.geom.Area holes;

        Outlines(Graphics2D g, java.awt.geom.Area holes) {
            super(g);
            this.holes = holes;
        }

        @Override
        public Graphics create() {
            return new Outlines((Graphics2D) super.create(), holes);
        }

        private void around(java.awt.geom.Area holes, java.util.function.Consumer<Graphics2D> draw) {
            Graphics2D g = (Graphics2D) super.create();
            java.awt.geom.Area rest = new java.awt.geom.Area(new Rectangle(-100000, -100000, 200000, 200000));
            rest.subtract(holes);
            g.clip(rest);
            draw.accept(g);
            g.dispose();
        }

        @Override
        public void drawGlyphVector(java.awt.font.GlyphVector v, float x, float y) {
            // 23.12.2026: обрис символу буває ширший за своє місце, і праворуч від 🎉 у назві теми стирчав білий хвостик
            java.awt.geom.Area all = new java.awt.geom.Area(holes);
            for (int i = 0; i < v.getNumGlyphs(); i++) {
                java.awt.geom.Rectangle2D place = v.getGlyphLogicalBounds(i).getBounds2D(), ink = v.getGlyphVisualBounds(i).getBounds2D();
                if (ink.isEmpty() || !holes.contains(x + place.getCenterX(), y - 1)) continue;
                all.add(new java.awt.geom.Area(new java.awt.geom.Rectangle2D.Double(x + ink.getX() - 1, y + ink.getY() - 1, ink.getWidth() + 2, ink.getHeight() + 2)));
            }
            around(all, g -> g.drawGlyphVector(v, x, y));
        }

        /*
         * Короткі емодзі (❤, ✅) Java малює звичайним текстом. 23.12.2026: тут теж було вирізане місце, але літера системного
         * шрифту буває ширша за нього, і праворуч від сердечка в статусі стирчав білий уламок. Тепер символ не малюється
         * зовсім: лише текст до нього і після нього, на тих самих місцях.
         */
        private boolean words(String s, float x, float y) {
            if (!has(s)) return false;
            FontMetrics fm = getFontMetrics();
            int from = 0;
            for (int i = 0; i < s.length(); ) {
                boolean emoji = named(s, i) != null;
                int n = emoji ? span(s, i) : Character.charCount(s.codePointAt(i));
                if (emoji) {
                    if (i > from) super.drawString(s.substring(from, i), x + fm.stringWidth(s.substring(0, from)), y);
                    from = i + n;
                }
                i += n;
            }
            if (from < s.length()) super.drawString(s.substring(from), x + fm.stringWidth(s.substring(0, from)), y);
            return true;
        }

        @Override
        public void drawString(String s, int x, int y) {
            if (!words(s, x, y)) super.drawString(s, x, y);
        }

        @Override
        public void drawString(String s, float x, float y) {
            if (!words(s, x, y)) super.drawString(s, x, y);
        }

        @Override
        public void drawChars(char[] d, int off, int len, int x, int y) {
            if (!words(new String(d, off, len), x, y)) super.drawChars(d, off, len, x, y);
        }
    }

    /** Розмір картинки на місці символу, який шрифт системи міряє як {@code adv}. */
    private static int picture(Font f, double adv) {
        return (int) Math.min(Math.round(f.getSize2D() * 1.4f), Math.max(Math.round(f.getSize2D() * 1.15f), Math.round(adv)));
    }

    /**
     * 29.12.2026 (Vemchik, Linux: прапор у «Про себе» стояв на останній літері міста): шрифт системи без такого прапора дає
     * йому лише кілька пікселів, а картинка ширша і ставала по центру цього місця, тобто на сусідні літери. Тепер вона має
     * стільки місця, скільки займає, і в малюванні ({@link Paint}), і в розмітці напису. Де символ ширший, усе як було.
     */
    static final class Wide extends FontMetrics {
        private final FontMetrics base;

        private Wide(FontMetrics base) {
            super(base.getFont());
            this.base = base;
        }

        static FontMetrics of(FontMetrics base, String text) {
            return has(text) ? new Wide(base) : base;
        }

        @Override
        public int stringWidth(String s) {
            double more = 0;
            for (int i = 0; i < s.length(); ) {
                boolean emoji = named(s, i) != null;
                int n = emoji ? span(s, i) : Character.charCount(s.codePointAt(i));
                if (emoji) {
                    double adv = font.getStringBounds(s.substring(i, i + n), base.getFontRenderContext()).getWidth();
                    more += Math.max(0, picture(font, adv) - adv);
                }
                i += n;
            }
            return base.stringWidth(s) + (int) Math.ceil(more);
        }

        @Override
        public int charsWidth(char[] c, int off, int len) {
            return len <= 0 ? 0 : stringWidth(new String(c, off, len));
        }

        @Override
        public int charWidth(char c) {
            return base.charWidth(c);
        }

        @Override
        public int charWidth(int c) {
            return base.charWidth(c);
        }

        @Override
        public java.awt.font.FontRenderContext getFontRenderContext() {
            return base.getFontRenderContext();
        }

        @Override
        public int getAscent() {
            return base.getAscent();
        }

        @Override
        public int getDescent() {
            return base.getDescent();
        }

        @Override
        public int getLeading() {
            return base.getLeading();
        }

        @Override
        public int getHeight() {
            return base.getHeight();
        }

        @Override
        public int getMaxAscent() {
            return base.getMaxAscent();
        }

        @Override
        public int getMaxDescent() {
            return base.getMaxDescent();
        }
    }

    /** Текст з відомими емодзі малюється з картинками на місці символів. */
    static final class Paint extends com.formdev.flatlaf.util.Graphics2DProxy {
        private final Graphics2D raw;

        Paint(Graphics2D g) {
            super(g);
            raw = g;
        }

        /**
         * Навмисно порожній. {@link Graphics#finalize} не порожній, тож Java ставила кожен такий об'єкт у чергу прибирання,
         * а їх створює кожен напис: 22.12.2026 після прокрутки чату в пам'яті лежало 103 тисячі разом із SunGraphics2D.
         * Swing сам кличе dispose, а порожній метод JVM у чергу не ставить (так само зроблено в SunGraphics2D).
         */
        @Override
        @SuppressWarnings("deprecation")
        public void finalize() {
        }

        @Override
        public Graphics create() {
            return new Paint((Graphics2D) super.create());
        }

        @Override
        public Graphics create(int x, int y, int w, int h) {
            return new Paint((Graphics2D) super.create(x, y, w, h));
        }

        @Override
        public void drawString(String s, int x, int y) {
            if (has(s)) text(s, x, y);
            else super.drawString(s, x, y);
        }

        @Override
        public void drawString(String s, float x, float y) {
            if (has(s)) text(s, x, y);
            else super.drawString(s, x, y);
        }

        @Override
        public void drawChars(char[] d, int off, int len, int x, int y) {
            String s = new String(d, off, len);
            if (has(s)) text(s, x, y);
            else super.drawChars(d, off, len, x, y);
        }

        private void text(String s, float x, float y) {
            Font f = getFont();
            FontMetrics fm = getFontMetrics();
            java.awt.font.FontRenderContext frc = getFontRenderContext();
            StringBuilder word = new StringBuilder();
            for (int i = 0; i <= s.length(); ) {
                int cp = i < s.length() ? s.codePointAt(i) : -1;
                String name = cp < 0 ? null : named(s, i);
                if (cp >= 0 && name == null) {
                    word.appendCodePoint(cp);
                    i += Character.charCount(cp);
                    continue;
                }
                if (word.length() > 0) {
                    String w = word.toString();
                    super.drawString(w, x, y);
                    x += (float) f.getStringBounds(w, frc).getWidth();
                    word.setLength(0);
                }
                if (cp < 0) break;
                int n = span(s, i);
                // ширина символу така, як її поміряла розмітка ({@link Wide}); картинка по центру цього місця
                double adv = f.getStringBounds(s.substring(i, i + n), frc).getWidth();
                int px = picture(f, adv);
                adv = Math.max(adv, px);
                int ix = (int) Math.round(x + (adv - px) / 2), iy = Math.round(y - fm.getAscent() + (fm.getAscent() + fm.getDescent() - px) / 2f);
                icon(name, px).paintIcon(null, this, ix, iy);
                x += (float) adv;
                i += n;
            }
        }
    }
}
