/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.text.AbstractDocument;
import javax.swing.text.DefaultEditorKit;
import java.awt.*;
import java.awt.event.*;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 20.12.2026 (гаммер: «кілька рядків у чаті»): поле вводу, що росте від одного до п'яти рядків. Enter надсилає,
 * Shift+Enter починає новий рядок; смайлик і решта кнопок праворуч у самому полі. Спільне для чату, чату паті і
 * коментарів.
 * <p>
 * 29.12.2026 (гаммер: «Усі техніки та технології копіюй з телеграму ... поле вводу дивне»): розкладка як у Telegram
 * Desktop. Ліворуч одна скріпка (скріншот, збірка, мод...), праворуч один смайлик (емодзі та наліпки двома вкладками):
 * чотири кольорові кнопки забирали в тексту половину вузької панелі. Рамка у фокусі більше не спалахує, рядків до восьми,
 * а довший текст ховається за краєм м'яко.
 */
final class ChatInput extends JPanel {

    private static final int ROWS = 8, MIN_H = 38, FADE = 8;
    /** Поля згори і знизу разом. */
    private static final int SPARE = 18;

    final JTextArea area;
    /** 21.12.2026: картинки до надсилання (лише якщо викликано {@link #images}); рядок з ними ставить сама панель над полем. */
    final java.util.List<java.io.File> pics = new java.util.ArrayList<java.io.File>();
    final JLabel picLine = new JLabel(" ");
    private int maxPics;
    /** Скріпка ліворуч; без неї тексту потрібне поле, з нею воно вже є. */
    private JButton clip;
    private int top;
    private final JScrollPane scroll;
    private int lastH;

    ChatInput(String placeholder, int limit, Runnable send) {
        this(placeholder, limit, send, null);
    }

    /** {@code sticker}: надіслати наліпку (отримує її позначку), null: тут наліпок немає. */
    ChatInput(final String placeholder, int limit, final Runnable send, java.util.function.Consumer<String> sticker) {
        super(new BorderLayout(2, 0));
        setOpaque(false);
        area = new JTextArea() {
            @Override
            public void updateUI() {
                setUI(new EmojiText.AreaUI());
            }

            @Override
            protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                if (getDocument().getLength() > 0) return;
                Graphics2D g = DockUi.smooth(g0);
                g.setColor(LookTheme.palette().text3);
                g.setFont(getFont());
                Insets in = getInsets();
                g.drawString(HubView.cut(area.getAccessibleContext().getAccessibleName(), g.getFontMetrics(), getWidth() - in.left - 4), in.left, in.top + g.getFontMetrics().getAscent());
                g.dispose();
            }
        };
        area.getAccessibleContext().setAccessibleName(placeholder);
        TagHints.install(area, this); // 29.12.2026: «#» підказує місця лаунчера
        com.gummer.launcher.look.SearchFocus.box(this, area); // 27.12.2026: клац по рамці чи поряд з нею теж у поле
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setOpaque(false);
        area.setBorder(new EmptyBorder(0, 0, 0, 0));
        area.setFont(UIManager.getFont("TextField.font").deriveFont(14f));
        // Tab переходить далі, а не ставить відступ у повідомлення
        area.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        area.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
        ((AbstractDocument) area.getDocument()).setDocumentFilter(new CommunityDock.Limit(limit));
        ChatScroll.bind(area, KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), send);
        area.getInputMap().put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, InputEvent.SHIFT_DOWN_MASK), DefaultEditorKit.insertBreakAction);

        scroll = new JScrollPane(area, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER) {
            @Override
            public void paint(Graphics g) {
                super.paint(g);
                fade(g);
            }

            @Override
            protected boolean isPaintingOrigin() {
                return true; // курсор блимає сам по собі, і без цього стирав би м'який край
            }
        };
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        JScrollBar bar = scroll.getVerticalScrollBar();
        ChatScroll.wideBar(bar);
        bar.setUnitIncrement(16);
        bar.setCursor(Cursor.getDefaultCursor());
        // 22.12.2026 (гаммер: «в полі вводу текст не відцентрований»): посередині поля стоять самі літери, а не рядок шрифту,
        // у якого згори запас під надрядкові знаки більший, ніж знизу
        Font f = area.getFont();
        double cap = f.createGlyphVector(new java.awt.font.FontRenderContext(null, true, true), "Н").getVisualBounds().getHeight();
        top = Math.max(2, Math.min(SPARE - 2, (int) Math.round((MIN_H + cap) / 2 - area.getFontMetrics(f).getAscent())));
        scroll.setBorder(new EmptyBorder(top, 14, SPARE - top, 0));
        scroll.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        add(scroll, BorderLayout.CENTER);

        add(low(Emoji.picker(area, sticker), 0, 4), BorderLayout.EAST);

        area.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent e) {
                SwingUtilities.invokeLater(ChatInput.this::grow);
            }

            @Override
            public void removeUpdate(DocumentEvent e) {
                SwingUtilities.invokeLater(ChatInput.this::grow);
            }

            @Override
            public void changedUpdate(DocumentEvent e) {
            }
        });
        area.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                grow();
            }
        });
    }

    /*
     * 21.12.2026 (гаммер: картинки в особисті повідомлення і чат паті): кнопка з камерою (останні скріншоти гри або
     * файл), Ctrl + V скріна з буфера і перетягування картинки мишею, як у «Обговоренні».
     * 25.12.2026 (гаммер: «Гравці дуже просять дозволити кидати скріни в загальний чат»): у загальному чаті теж, по одній.
     */
    ChatInput images() {
        return images(ChatPics.MAX, null, null);
    }

    /** Поле росте вгору, кнопка лишається внизу. */
    private static JComponent low(JButton b, int left, int right) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.setBorder(new EmptyBorder(0, left, Math.max(0, (MIN_H - b.getPreferredSize().height) / 2), right));
        p.add(b, BorderLayout.SOUTH);
        return p;
    }

    /** Текст, що не вміщається, тане біля краю, а не обривається посеред літери. */
    private void fade(Graphics g0) {
        Rectangle v = scroll.getViewport().getBounds();
        int at = scroll.getVerticalScrollBar().getValue(), max = area.getHeight() - v.height;
        if (max <= 0) return;
        Graphics2D g = (Graphics2D) g0.create();
        Color bg = background(), none = new Color(bg.getRed(), bg.getGreen(), bg.getBlue(), 0);
        if (at > 0) {
            g.setPaint(new GradientPaint(0, v.y, bg, 0, v.y + FADE, none));
            g.fillRect(v.x, v.y, v.width, FADE);
        }
        if (at < max) {
            int y = v.y + v.height;
            g.setPaint(new GradientPaint(0, y - FADE, none, 0, y, bg));
            g.fillRect(v.x, y - FADE, v.width, FADE);
        }
        g.dispose();
    }

    private static Color background() {
        Color bg = UIManager.getColor("TextField.background");
        return new Color((bg != null ? bg : LookTheme.palette().surface2).getRGB());
    }

    /** Скріпка чи смайлик лініями: кольорові картинки в полі перебивали сам текст. */
    static final class Glyph implements Icon {
        private final boolean clip;

        Glyph(boolean clip) {
            this.clip = clip;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = DockUi.smooth(g0);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            LookTheme.Palette p = LookTheme.palette();
            g.setColor(c instanceof AbstractButton && ((AbstractButton) c).getModel().isRollover() ? p.text : p.text2);
            g.setStroke(new BasicStroke(1.7f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.translate(x, y);
            if (clip) {
                java.awt.geom.Path2D s = new java.awt.geom.Path2D.Double();
                s.moveTo(17.2, 9.4);
                s.lineTo(10.1, 16.5);
                s.curveTo(8, 18.6, 5, 18.4, 3.3, 16.7);
                s.curveTo(1.6, 15, 1.4, 12, 3.5, 9.9);
                s.lineTo(10.6, 2.8);
                s.curveTo(12, 1.4, 14, 1.5, 15.2, 2.7);
                s.curveTo(16.4, 3.9, 16.5, 5.9, 15.1, 7.3);
                s.lineTo(8.2, 14.2);
                s.curveTo(7.5, 14.9, 6.5, 14.9, 5.9, 14.3);
                s.curveTo(5.2, 13.6, 5.2, 12.6, 5.9, 11.9);
                s.lineTo(11.9, 5.9);
                g.draw(s);
            } else {
                g.draw(new java.awt.geom.Ellipse2D.Double(1.5, 1.5, 17, 17)); // edge-ok: лінія іконки, далеко від краю
                g.fill(new java.awt.geom.Ellipse2D.Double(5.9, 6.3, 2.4, 2.8));
                g.fill(new java.awt.geom.Ellipse2D.Double(11.7, 6.3, 2.4, 2.8));
                g.draw(new java.awt.geom.Arc2D.Double(5.6, 6.6, 8.8, 7.6, 200, 140, java.awt.geom.Arc2D.OPEN));
            }
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 20;
        }

        @Override
        public int getIconHeight() {
            return 20;
        }
    }

    /**
     * {@code max} 1: нова картинка замінює попередню. {@code share}: у скріпці ще «Поділитись» збіркою, модом чи скіном
     * (отримує позначку), null: лише картинки; {@code friend}: з ким діалог.
     */
    ChatInput images(int max, final java.util.function.Consumer<String> share, final java.util.function.Supplier<String> friend) {
        maxPics = max;
        clip = CommunityDock.flat(new JButton(new Glyph(true)));
        clip.setToolTipText(tr("chat.attach"));
        clip.setFocusable(false);
        clip.setMargin(new Insets(6, 7, 6, 7));
        clip.addActionListener(e -> {
            if (CommunityDock.needLogin()) ForumCompose.shotMenu(clip, SwingUtilities.getWindowAncestor(this), true, this::addPic,
                    share == null ? null : m -> BuildShare.items(m, clip, share, friend == null ? null : friend.get()));
        });
        add(low(clip, 4, 0), BorderLayout.WEST);
        scroll.setBorder(new EmptyBorder(top, 0, SPARE - top, 0));
        ForumCompose.acceptImages(area, this::addPic);
        picLine.setFont(picLine.getFont().deriveFont(11.5f));
        picLine.setForeground(LookTheme.palette().text2);
        picLine.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        picLine.setToolTipText(tr("community.forum.cancelTip"));
        picLine.setVisible(false);
        picLine.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                clearPics();
            }
        });
        return this;
    }

    private void addPic(java.io.File f) {
        if (!CommunityDock.needLogin()) return;
        java.util.List<java.io.File> next = maxPics == 1 ? new java.util.ArrayList<java.io.File>() : pics;
        if (!ForumCompose.addShot(next, f)) return;
        if (next != pics) {
            pics.clear();
            pics.addAll(next);
        }
        picsChanged();
        area.requestFocusInWindow();
    }

    void clearPics() {
        pics.clear();
        picsChanged();
    }

    private void picsChanged() {
        picLine.setText(pics.isEmpty() ? " " : tr(pics.size() == 1 ? "community.forum.attLine" : "community.forum.attLines", ForumCompose.names(pics)));
        picLine.setVisible(!pics.isEmpty());
        Container p = picLine.getParent();
        if (p != null) {
            p.revalidate();
            p.repaint();
        }
    }

    private int height() {
        int one = area.getFontMetrics(area.getFont()).getHeight();
        int text = area.getWidth() > 0 ? area.getPreferredSize().height : one * Math.max(1, area.getLineCount());
        return Math.max(MIN_H, Math.min(one * ROWS, text) + SPARE);
    }

    private void grow() {
        if (height() == lastH) return;
        revalidate();
        repaint();
    }

    @Override
    public Dimension getPreferredSize() {
        lastH = height();
        return new Dimension(super.getPreferredSize().width, lastH);
    }

    @Override
    public Dimension getMinimumSize() {
        return new Dimension(80, MIN_H);
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = DockUi.smooth(g0);
        LookTheme.Palette p = LookTheme.palette();
        com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), MIN_H, background(), p.line);
        g.dispose();
    }
}
