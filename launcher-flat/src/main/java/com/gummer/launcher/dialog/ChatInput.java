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
 */
final class ChatInput extends JPanel {

    private static final int ROWS = 5, MIN_H = 38;
    /** Поля згори і знизу разом. */
    private static final int SPARE = 18;

    final JTextArea area;
    /** 21.12.2026: картинки до надсилання (лише якщо викликано {@link #images}); рядок з ними ставить сама панель над полем. */
    final java.util.List<java.io.File> pics = new java.util.ArrayList<java.io.File>();
    final JLabel picLine = new JLabel(" ");
    private int maxPics;
    private JPanel row;
    private final JScrollPane scroll;
    private int lastH;

    ChatInput(final String placeholder, int limit, final Runnable send, JComponent... tools) {
        super(new BorderLayout(2, 0));
        setOpaque(false);
        area = new JTextArea() {
            @Override
            protected void paintComponent(Graphics g0) {
                Emoji.typed(this, g0, g -> super.paintComponent(g));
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

        scroll = new JScrollPane(area, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        // 22.12.2026 (гаммер: «в полі вводу текст не відцентрований»): посередині поля стоять самі літери, а не рядок шрифту,
        // у якого згори запас під надрядкові знаки більший, ніж знизу
        Font f = area.getFont();
        double cap = f.createGlyphVector(new java.awt.font.FontRenderContext(null, true, true), "Н").getVisualBounds().getHeight();
        int top = Math.max(2, Math.min(SPARE - 2, (int) Math.round((MIN_H + cap) / 2 - area.getFontMetrics(f).getAscent())));
        scroll.setBorder(new EmptyBorder(top, 14, SPARE - top, 0));
        scroll.setCursor(Cursor.getPredefinedCursor(Cursor.TEXT_CURSOR));
        add(scroll, BorderLayout.CENTER);

        row = new JPanel(new FlowLayout(FlowLayout.RIGHT, 2, 0));
        row.setOpaque(false);
        row.add(Emoji.picker(area));
        for (JComponent t : tools) row.add(t);
        JPanel low = new JPanel(new BorderLayout());
        low.setOpaque(false);
        low.setBorder(new EmptyBorder(0, 0, Math.max(0, (MIN_H - row.getPreferredSize().height) / 2), 6));
        low.add(row, BorderLayout.SOUTH);
        add(low, BorderLayout.EAST);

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
        area.addFocusListener(new FocusListener() {
            @Override
            public void focusGained(FocusEvent e) {
                repaint();
            }

            @Override
            public void focusLost(FocusEvent e) {
                repaint();
            }
        });
    }

    /*
     * 21.12.2026 (гаммер: картинки в особисті повідомлення і чат паті): кнопка з камерою (останні скріншоти гри або
     * файл), Ctrl + V скріна з буфера і перетягування картинки мишею, як у «Обговоренні».
     * 25.12.2026 (гаммер: «Гравці дуже просять дозволити кидати скріни в загальний чат»): у загальному чаті теж, по одній.
     */
    ChatInput images() {
        return images(ChatPics.MAX);
    }

    /** {@code max} 1: нова картинка замінює попередню. */
    ChatInput images(int max) {
        maxPics = max;
        final JButton cam = CommunityDock.flat(new JButton(new FunIcon(FunIcon.Kind.CAMERA, 18)));
        cam.setToolTipText(tr("community.forum.attachShotTip"));
        cam.setFocusable(false);
        cam.setMargin(new Insets(0, 2, 0, 2)); // як у наліпок поряд: інакше у вузькій панелі не видно підказки поля
        cam.addActionListener(e -> {
            if (CommunityDock.needLogin()) ForumCompose.shotMenu(cam, SwingUtilities.getWindowAncestor(this), true, this::addPic);
        });
        row.add(cam, 1);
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
        Color bg = UIManager.getColor("TextField.background");
        com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), MIN_H, bg != null ? bg : p.surface2,
                area.isFocusOwner() ? p.accentText : p.line);
        g.dispose();
    }
}
