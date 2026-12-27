/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026 (гаммер: «пошук гравця - зроби його таким як у "додати друга", з підказками та доповненням ніку. Бо там зараз
 * треба прям ідеально ввести нік»): список гравців просто під полем, щойно набрано три літери. Стрілки вибирають, Enter
 * відкриває вибраного, Tab лише дописує нік, Esc ховає список. Живе в шарі вікна над вмістом, тож фокус лишається в полі.
 */
final class NickHints {

    static final int MIN = 3, MAX = 16;
    /** Стільки сервер віддає щонайбільше: менше, то це всі, і довший початок ніка можна відсіяти тут. */
    static final int FULL = 20;
    private static final int ROW = 44, HIGH = 7 * ROW;

    interface Search {
        List<Community.Found> find(String q) throws Exception;
    }

    private final JTextField in;
    private final Search search;
    private final Consumer<String> pick;
    private final Timer delay = new Timer(300, e -> ask());
    private final JPanel list = new JPanel(Mig.of("insets 4, wrap 1, gap 0 0, fillx", "[0:0:,grow,fill]", ""));
    private final JScrollPane box = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
    private final List<Row> rows = new ArrayList<Row>();
    private List<Community.Found> have;
    private String haveFor = "";
    private int seq, at = -1;
    private boolean quiet, enter;

    /** {@code pick}: нік вибрано зі списку чи набрано повністю (може бути порожнім: Enter у порожньому полі). */
    NickHints(JTextField in, Search search, Consumer<String> pick) {
        this.in = in;
        this.search = search;
        this.pick = pick;
        delay.setRepeats(false);
        list.setOpaque(true);
        box.setFocusable(false);
        box.getVerticalScrollBar().setUnitIncrement(ROW / 2);
        in.setFocusTraversalKeysEnabled(false); // Tab дописує нік; без списку веде далі, як завжди
        in.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                typed();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                typed();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        });
        in.addActionListener(e -> go());
        in.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                key(e);
            }
        });
        in.addFocusListener(new FocusAdapter() {
            @Override
            public void focusLost(FocusEvent e) {
                hide();
            }
        });
        in.addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && !in.isShowing()) hide();
        });
        in.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                hide();
            }

            @Override
            public void componentResized(ComponentEvent e) {
                hide();
            }
        });
    }

    /** Поставити нік у поле без підказок. */
    void set(String nick) {
        quiet = true;
        try {
            in.setText(nick);
        } finally {
            quiet = false;
        }
        hide();
    }

    /** Кнопка біля поля чи Enter: вибраний у списку, інакше набране. */
    void go() {
        String q = query();
        if (shown() && at >= 0) {
            choose(rows.get(at).nick);
        } else if (!fits(q)) {
            choose(q);
        } else if (known(q) == null) { // список ще в дорозі: дочекатись, щоб не шукати пів ніка
            enter = true;
            delay.stop();
            ask();
        } else settle(known(q), q);
    }

    /** Шукати, хоч зі списку не вибрано: повний нік чи єдиний збіг одразу, з кількох вибере людина. */
    private void settle(List<Community.Found> found, String q) {
        if (found.isEmpty()) choose(q);
        else if (found.size() == 1 || low(found.get(0).nick).equals(low(q))) choose(found.get(0).nick);
        else {
            in.requestFocusInWindow(); // «Знайти» забрало фокус, і список сховався
            fill(found, q);
        }
    }

    boolean shown() {
        return box.getParent() != null;
    }

    private String query() {
        return in.getText().trim();
    }

    static boolean fits(String q) {
        return q.length() >= MIN && q.length() <= MAX;
    }

    /** Збіги, які вже відомі без сервера; null: треба питати. */
    private List<Community.Found> known(String q) {
        return have != null && haveFor.equals(low(q)) ? have : narrow(have, haveFor, q);
    }

    private static String low(String s) {
        return s.toLowerCase(Locale.ROOT);
    }

    /** Відповідь на коротший початок ніка підходить і довшому, якщо сервер віддав усіх. null: треба питати. */
    static List<Community.Found> narrow(List<Community.Found> all, String was, String q) {
        if (all == null || was.isEmpty() || all.size() >= FULL || !low(q).startsWith(was)) return null;
        List<Community.Found> out = new ArrayList<Community.Found>();
        for (Community.Found f : all) {
            if (low(f.nick).equals(low(q))) out.add(0, f);
            else if (low(f.nick).startsWith(low(q))) out.add(f);
        }
        return out;
    }

    private void typed() {
        if (quiet) return;
        seq++;
        enter = false;
        String q = query();
        if (!fits(q)) {
            delay.stop();
            hide();
            return;
        }
        List<Community.Found> known = known(q);
        if (known != null) {
            delay.stop();
            fill(known, q);
        } else {
            if (!shown()) say(tr("community.searching"));
            delay.restart();
        }
    }

    private void ask() {
        final String q = query();
        if (!fits(q)) return;
        final int my = ++seq;
        if (!shown()) say(tr("community.searching"));
        CommunityDock.background(() -> search.find(q), found -> {
            if (my != seq) return;
            have = found;
            haveFor = low(q);
            boolean now = enter;
            enter = false;
            if (now) settle(found, q); // Enter натиснули ще до відповіді
            else if (in.isFocusOwner() || shown()) fill(found, q);
        }, ex -> {
            if (my != seq) return;
            enter = false;
            say(CommunityDock.errorText(ex));
        });
    }

    private void choose(String nick) {
        delay.stop();
        seq++;
        enter = false;
        set(nick);
        pick.accept(nick);
    }

    private void key(KeyEvent e) {
        int k = e.getKeyCode();
        if (k == KeyEvent.VK_TAB) {
            e.consume();
            if (shown() && at >= 0 && !e.isShiftDown()) {
                set(rows.get(at).nick);
                in.setCaretPosition(in.getText().length());
            } else if (e.isShiftDown()) in.transferFocusBackward();
            else in.transferFocus();
        } else if (!shown()) {
            List<Community.Found> again = k == KeyEvent.VK_DOWN && fits(query()) ? known(query()) : null;
            if (again != null && !again.isEmpty()) {
                e.consume();
                fill(again, query());
            }
        } else if (k == KeyEvent.VK_ESCAPE) {
            e.consume(); // лише список, а не вікно
            hide();
        } else if ((k == KeyEvent.VK_DOWN || k == KeyEvent.VK_UP) && !rows.isEmpty()) {
            e.consume();
            select((at + (k == KeyEvent.VK_DOWN ? 1 : rows.size() - 1)) % rows.size());
            rows.get(at).scrollRectToVisible(new Rectangle(0, 0, 1, ROW));
        }
    }

    private void select(int n) {
        if (n == at) return;
        int was = at;
        at = n;
        if (was >= 0 && was < rows.size()) rows.get(was).repaint();
        if (n >= 0) rows.get(n).repaint();
    }

    private void fill(List<Community.Found> found, String q) {
        if (found.isEmpty()) {
            say(tr("community.searchNone", q));
            return;
        }
        list.removeAll();
        rows.clear();
        for (Community.Found f : found) {
            Row r = new Row(f, rows.size());
            rows.add(r);
            list.add(r, "h " + ROW + "!");
        }
        at = 0;
        place(found.size() * ROW + 8);
        SwingUtilities.invokeLater(() -> box.getVerticalScrollBar().setValue(0));
    }

    private void say(String text) {
        list.removeAll();
        rows.clear();
        at = -1;
        JTextArea t = KidUi.text(text, 12.5f, true);
        t.setFocusable(false);
        t.setBorder(new EmptyBorder(8, 8, 8, 8));
        list.add(t, "wmin 0");
        place(52);
    }

    private void place(int high) {
        JRootPane root = SwingUtilities.getRootPane(in);
        if (root == null || !in.isShowing()) return;
        LookTheme.Palette p = LookTheme.palette();
        list.setBackground(p.surface);
        box.setBorder(BorderFactory.createLineBorder(p.line));
        JLayeredPane over = root.getLayeredPane();
        Point a = SwingUtilities.convertPoint(in, 0, in.getHeight() + 4, over);
        int w = Math.max(in.getWidth(), 300), h = Math.min(Math.min(high, HIGH) + 2, Math.max(ROW, over.getHeight() - a.y - 8));
        if (box.getParent() == null) over.add(box, JLayeredPane.POPUP_LAYER);
        box.setBounds(Math.max(4, Math.min(a.x, over.getWidth() - w - 8)), a.y, w, h);
        list.revalidate();
        box.validate();
        box.repaint();
    }

    void hide() {
        Container over = box.getParent();
        if (over == null) return;
        Rectangle r = box.getBounds();
        over.remove(box);
        over.repaint(r.x, r.y, r.width, r.height);
        at = -1;
    }

    /** Для тестів і проб. */
    List<String> nicks() {
        List<String> l = new ArrayList<String>();
        if (shown()) for (Row r : rows) l.add(r.nick);
        return l;
    }

    private final class Row extends JPanel {
        final String nick;
        private final int n;

        Row(Community.Found f, int n) {
            super(Mig.of("insets 0 8 0 8, gap 10 0, fill", "[][0:0:,grow,fill]", "push[]0[]push"));
            this.nick = f.nick;
            this.n = n;
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            add(new JLabel(new AccountUi.Avatar(f.nick, 30, f.online, false, f.uuid, "")), "spany 2");
            JPanel name = new JPanel(new NameFlow());
            name.setOpaque(false);
            name.add(DockUi.plain(f.nick, 13f, true, ProfileBadges.nickColor(f.badges, p.text)));
            ProfileBadges.addIcons(name, f.badges, 14);
            add(name, "wmin 0, wrap");
            JLabel st = AccountUi.status(f.online ? tr("community.inLauncher") : FriendsPanel.offlineSince(f.lastSeen), f.online);
            st.setFont(st.getFont().deriveFont(11.5f));
            add(st, "wmin 0");
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    select(Row.this.n);
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) choose(nick);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (at != n) return;
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(LookTheme.palette().surface3);
            g.fillRoundRect(0, 1, getWidth(), getHeight() - 2, 12, 12);
            g.dispose();
        }
    }
}
