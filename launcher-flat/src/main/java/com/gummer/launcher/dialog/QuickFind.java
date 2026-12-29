/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Find;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав: «Швидкий пошук Ctrl+K»): одне поле на все. Свої збірки (Enter запускає), друзі (розмова), розділи
 * спільноти, а від трьох літер ще гравці та збірки спільноти. Стрілки, Enter, Esc; клік поза вікном закриває.
 */
final class QuickFind {
    private static final int W = 610, ROW = 46, ROWS = 8;

    private static final class Item {
        final Icon icon;
        final String title, sub;
        final Runnable run;

        Item(Icon icon, String title, String sub, Runnable run) {
            this.icon = icon;
            this.title = title;
            this.sub = sub;
            this.run = run;
        }
    }

    private static QuickFind open;

    private final Window owner;
    private final JDialog d;
    private final JTextField field = com.gummer.launcher.look.SearchFocus.of(AccountUi.field(new JTextField(), tr("quick.hint")));
    private final DefaultListModel<Item> model = new DefaultListModel<Item>();
    private final JList<Item> list = new JList<Item>(model);
    private final Timer wait = new Timer(350, e -> online());
    private List<Item> far = Collections.emptyList();
    private String farFor = "";
    private int seq;

    /** Комбінація для вікна: головне вікно в усіх трьох виглядах та оверлей. */
    static void bind(final JFrame f) {
        f.getRootPane().registerKeyboardAction(e -> toggle(f), KeyStroke.getKeyStroke("ctrl K"), JComponent.WHEN_IN_FOCUSED_WINDOW);
    }

    static void toggle(Window owner) {
        if (open != null) open.close();
        else if (System.currentTimeMillis() - closed > 250) new QuickFind(owner).show(); // клік по полю пошуку вже закрив вікно
    }

    /** Коли вікно закрилось від втрати фокуса. */
    private static long closed;

    private QuickFind(Window owner) {
        this.owner = owner;
        d = new JDialog(owner, tr("quick.title"), Dialog.ModalityType.MODELESS);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.setUndecorated(true);
        d.getRootPane().setWindowDecorationStyle(JRootPane.NONE);
        d.setAlwaysOnTop(owner.isAlwaysOnTop());
        LookTheme.Palette p = LookTheme.palette();
        JPanel c = new JPanel(new BorderLayout(0, 8));
        c.setBackground(p.surface);
        c.setBorder(BorderFactory.createCompoundBorder(BorderFactory.createLineBorder(p.line), BorderFactory.createEmptyBorder(12, 12, 10, 12)));
        field.putClientProperty("FlatLaf.style", "arc: 14; margin: 6,8,6,8");
        field.putClientProperty("JTextField.leadingIcon", new com.formdev.flatlaf.icons.FlatSearchIcon());
        field.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        field.setFont(field.getFont().deriveFont(15f));
        ((AbstractDocument) field.getDocument()).setDocumentFilter(new CommunityDock.Limit(60));
        c.add(field, BorderLayout.NORTH);
        list.setCellRenderer(new Cell());
        list.setFixedCellHeight(ROW);
        list.setBackground(p.surface);
        list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        list.setFocusable(false);
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0) list.setSelectedIndex(i);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                int i = list.locationToIndex(e.getPoint());
                if (i >= 0 && list.getCellBounds(i, i).contains(e.getPoint())) go(model.get(i));
            }
        };
        list.addMouseListener(m);
        list.addMouseMotionListener(m);
        JScrollPane s = DockView.scroll(list);
        s.setPreferredSize(new Dimension(W, ROW * ROWS));
        c.add(s, BorderLayout.CENTER);
        c.add(DockUi.plain(tr("quick.keys"), 11.5f, false, p.text3), BorderLayout.SOUTH);
        d.setContentPane(c);
        wait.setRepeats(false);
        field.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                typed();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                typed();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        });
        key(KeyEvent.VK_DOWN, 0, () -> move(1));
        key(KeyEvent.VK_UP, 0, () -> move(-1));
        key(KeyEvent.VK_ENTER, 0, () -> {
            if (list.getSelectedValue() != null) go(list.getSelectedValue());
        });
        key(KeyEvent.VK_ESCAPE, 0, this::close);
        key(KeyEvent.VK_K, java.awt.event.InputEvent.CTRL_DOWN_MASK, this::close);
        d.addWindowFocusListener(new WindowAdapter() {
            @Override
            public void windowLostFocus(WindowEvent e) {
                closed = System.currentTimeMillis();
                close();
            }
        });
    }

    private void key(int code, int mods, final Runnable run) {
        String k = "gc.quick." + code;
        field.getInputMap().put(KeyStroke.getKeyStroke(code, mods), k);
        field.getActionMap().put(k, new AbstractAction() {
            @Override
            public void actionPerformed(java.awt.event.ActionEvent e) {
                run.run();
            }
        });
    }

    private void show() {
        open = this;
        fill();
        d.pack();
        Rectangle r = owner.getBounds();
        d.setLocation(r.x + (r.width - d.getWidth()) / 2, r.y + Math.max(40, r.height / 7));
        d.setVisible(true);
        field.requestFocusInWindow();
    }

    private void close() {
        if (open == this) open = null;
        wait.stop();
        seq++;
        d.dispose();
    }

    private void go(Item i) {
        close();
        i.run.run();
    }

    private void move(int by) {
        if (model.isEmpty()) return;
        int i = Math.floorMod(list.getSelectedIndex() + by, model.size());
        list.setSelectedIndex(i);
        list.ensureIndexIsVisible(i);
    }

    private void typed() {
        seq++;
        String q = field.getText().trim();
        if (q.length() < 3) {
            far = Collections.emptyList();
            farFor = "";
            wait.stop();
        } else wait.restart();
        SwingUtilities.invokeLater(this::fill);
    }

    /** Гравці та збірки спільноти: із сервера, коли гравець спинився. */
    private void online() {
        final String q = field.getText().trim();
        final int my = ++seq;
        if (q.length() < 3) return;
        final boolean signed = ServerAccount.saved() != null;
        CommunityDock.background(() -> {
            Object[] r = {Collections.<Community.Found>emptyList(), Collections.<Hub.Item>emptyList(), Collections.<Hub.Item>emptyList(), Collections.<Hub.Item>emptyList()};
            if (signed) try {
                r[0] = Community.search(q);
            } catch (Exception e) {
                // без гравців: решта знайденого все одно корисна
            }
            try {
                r[1] = Hub.list(Hub.BUILD, new Find(Find.ALL, q, Find.ANY, java.util.Collections.<String, String>emptyMap()), 0).items;
            } catch (Exception e) {
                // без збірок спільноти
            }
            try {
                r[2] = Hub.list(Hub.SCHEM, new Find(Find.ALL, q, Find.ANY, java.util.Collections.<String, String>emptyMap()), 0).items;
            } catch (Exception e) {
                // без схематик
            }
            try {
                r[3] = Hub.list(Hub.SKIN, new Find(Find.ALL, q, Find.ANY, java.util.Collections.<String, String>emptyMap()), 0).items;
            } catch (Exception e) {
                // без скінів
            }
            return r;
        }, r -> {
            if (my != seq) return;
            List<String> said = new ArrayList<String>();
            for (int k = 1; k < 4; k++) for (Object o : ((List<?>) r[k]).subList(0, Math.min(5, ((List<?>) r[k]).size()))) said.addAll(HubView.names(java.util.Collections.singletonList((Hub.Item) o)));
            com.gummer.launcher.look.Say.once(said, () -> {
                if (my != seq) return;
                List<Item> out = new ArrayList<Item>();
                Friends.State s = Friends.state();
                int n = 0;
                for (final Object o : (List<?>) r[1]) {
                    final Hub.Item i = (Hub.Item) o;
                    if (n++ < 5) out.add(new Item(new FunIcon(FunIcon.Kind.ROCKET, 26), HubView.name(i), tr("quick.pub", i.by.nick), () -> CommunityDock.openPub(i.id, i.kind)));
                }
                n = 0;
                for (final Object o : (List<?>) r[2]) {
                    final Hub.Item i = (Hub.Item) o;
                    if (n++ < 5) out.add(new Item(new FunIcon(FunIcon.Kind.BLUEPRINT, 26), HubView.name(i), tr("community.schem.one") + " · " + i.by.nick, () -> CommunityDock.openPub(i.id, i.kind)));
                }
                n = 0;
                for (final Object o : (List<?>) r[3]) {
                    final Hub.Item i = (Hub.Item) o;
                    if (n++ < 5) out.add(new Item(new FunIcon(FunIcon.Kind.SKIN, 26), HubView.name(i), tr("community.skin.one") + " · " + i.by.nick, () -> CommunityDock.openPub(i.id, i.kind)));
                }
                n = 0;
                for (Object o : (List<?>) r[0]) {
                    final Community.Found f = (Community.Found) o;
                    CommunityDock.Rel rel = CommunityDock.relation(s, f.nick);
                    if (rel == CommunityDock.Rel.FRIEND || rel == CommunityDock.Rel.SELF || n++ >= 5) continue;
                    out.add(new Item(new AccountUi.Avatar(f.nick, 28, f.online, false, f.uuid, ""), f.nick, tr("quick.player"), () -> PlayerCard.open(owner(), f.nick)));
                }
                far = out;
                farFor = q;
                fill();
            });
        }, ex -> {
        });
    }

    private Window owner() {
        return owner.isShowing() ? owner : CommunityDock.mainWindow();
    }

    private static boolean has(String title, String q) {
        return title.toLowerCase(Locale.ROOT).contains(q);
    }

    private List<Instance> builds;

    private static long at(Instance in) {
        return in.getLastAccessed() == null ? 0 : in.getLastAccessed().getTime();
    }

    private void fill() {
        String q = field.getText().trim().toLowerCase(Locale.ROOT);
        List<Item> out = new ArrayList<Item>();
        final Launcher l = BuildShare.launcher;
        boolean game = com.gummer.launcher.util.RunningGame.any();
        int n = 0;
        if (builds == null) { // раз за відкриття: останні запущені першими
            builds = new ArrayList<Instance>();
            if (l != null) for (int i = 0; i < l.getInstances().size(); i++) if (l.getInstances().get(i).isInstalled()) builds.add(l.getInstances().get(i));
            builds.sort((a, b) -> Long.compare(at(b), at(a)));
        }
        if (!game) for (final Instance in : builds) {
            String title = LaunchBar.titleOf(in);
            if (n >= 6 || !has(title, q)) continue;
            n++;
            Icon face = LaunchBar.iconOf(in);
            out.add(new Item(face == null ? new FunIcon(FunIcon.Kind.BOX, 28) : LaunchBar.sized(face, 28), title, tr("quick.play"), () -> {
                if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(CommunityDock.mainWindow())) return;
                if (UiHooks.launchInstance != null) UiHooks.launchInstance.accept(in);
            }));
        }
        Friends.State s = ServerAccount.saved() == null ? null : Friends.state();
        n = 0;
        if (s != null) for (final Friends.Friend f : MessagesPanel.byLast(s.friends)) {
            if (n >= 6 || !has(f.nick, q)) continue;
            n++;
            out.add(new Item(new AccountUi.Avatar(f, 28, f.online, false), f.nick, tr("friends.msg.write"), () -> CommunityDock.openMail(f.nick)));
        }
        if (!game && com.gummer.launcher.account.PlayLink.id(q) != null) { // 27.12.2026: посилання «Гра з другом»
            final String link = q;
            out.add(new Item(new FunIcon(FunIcon.Kind.FRIENDS, 26), tr("playLink.menu"), tr("playLink.title"), () -> HostGuest.look(owner(), link)));
        }
        if (!game && com.gummer.launcher.manage.HostInvite.code(q) != null) { // 26.12.2026: посилання-запрошення вставлено в пошук
            final String link = q;
            out.add(new Item(new FunIcon(FunIcon.Kind.GLOBE, 26), tr("hostGuest.menu"), tr("hostGuest.title"), () -> HostGuest.look(owner(), link)));
        }
        if (!game) { // 25.12.2026: «мапи», «шейдери», «скін»: те саме, що плитки «Головної»
            // 29.12.2026: ще розділи налаштувань, вкладки «Керування збіркою», завантаження: лише коли їх шукають
            List<QuickAccess.Item> go = q.isEmpty() ? Places.usual(builds) : Places.all(builds);
            for (QuickAccess.Item x : go) if (x.match(q)) out.add(new Item(new FunIcon(x.icon, 26), x.title, x.sub, x.run));
        }
        final String me = com.gummer.launcher.account.ServerAccount.savedNick(); // 29.12.2026: своя сторінка
        if (!me.isEmpty() && has(tr("community.profile.title"), q)) {
            out.add(new Item(new FunIcon(FunIcon.Kind.STAR, 26), tr("community.profile.title"), me, () -> PlayerCard.open(owner(), me)));
        }
        for (final CommunityDock.Section x : CommunityDock.Section.values()) {
            if (x == CommunityDock.Section.SHOP) continue; // нижче, разом з «Прикрасами»
            if (x == CommunityDock.Section.SUPPORT && !game) continue; // розділ є лише в оверлеї
            if (x == CommunityDock.Section.SERVER) { // 25.12.2026
                if (!game && com.gummer.launcher.manage.ServerMaker.open() && has(tr(x.key("title")), q)) {
                    out.add(new Item(new FunIcon(x.icon, 26), tr(x.key("title")), tr("quick.section"), () -> HostWindow.open(owner(), null, null)));
                }
                continue;
            }
            if (x == (game ? CommunityDock.Section.HOME : CommunityDock.Section.GAME) || !has(tr(x.key("title")), q)) continue;
            out.add(new Item(new FunIcon(x.icon, 26), tr(x.key("title")), tr("quick.section"), () -> {
                if (x == CommunityDock.Section.MAIL) {
                    if (CommunityDock.needLogin()) CommunityDock.openMail(null);
                } else CommunityDock.openSection(x);
            }));
        }
        if (com.gummer.launcher.account.Cosmetics.mineNow() != null) { // 23.12.2026
            if (has(tr("shop.title"), q)) out.add(new Item(new FunIcon(FunIcon.Kind.SHOP, 26), tr("shop.title"), tr("quick.section"), () -> Shop.open(owner())));
            if (has(tr("cos.title"), q)) out.add(new Item(new FunIcon(FunIcon.Kind.STAR, 26), tr("cos.title"), tr("quick.section"), () -> Wardrobe.open(owner())));
        }
        if (farFor.equalsIgnoreCase(q)) out.addAll(far);
        Item was = list.getSelectedValue();
        model.clear();
        int at = 0;
        for (Item i : out) {
            if (was != null && was.title.equals(i.title) && was.sub.equals(i.sub)) at = model.size();
            model.addElement(i);
        }
        if (model.isEmpty()) {
            model.addElement(new Item(new FunIcon(FunIcon.Kind.CONFUSED, 26), tr(q.length() < 3 || farFor.equalsIgnoreCase(q) ? "quick.none" : "community.searching"), "", () -> {
            }));
        }
        list.setSelectedIndex(at);
        list.ensureIndexIsVisible(at);
    }

    /** Рядок: іконка, назва, праворуч що станеться. */
    private static final class Cell extends JComponent implements ListCellRenderer<Item> {
        private Item i;
        private boolean on;

        @Override
        public Component getListCellRendererComponent(JList<? extends Item> list, Item value, int index, boolean selected, boolean focus) {
            i = value;
            on = selected;
            return this;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            if (on) {
                g.setColor(p.surface3);
                g.fillRoundRect(0, 1, w - 4, h - 2, 14, 14);
            }
            i.icon.paintIcon(this, g, 10, (h - i.icon.getIconHeight()) / 2);
            Font f = UIManager.getFont("Label.font");
            g.setFont(f.deriveFont(12f));
            int free = w - 80 - getFontMetrics(Fonts.derive(f, Font.BOLD, 13.5f)).stringWidth(i.title);
            String sub = HubView.cut(i.sub, g.getFontMetrics(), Math.max(w / 2 - 30, free)); // 29.12.2026: назва збірки буває довга
            int sw = g.getFontMetrics().stringWidth(sub), base = h / 2 + 5;
            g.setColor(p.text3);
            g.drawString(sub, w - 18 - sw, base);
            g.setFont(Fonts.derive(f, Font.BOLD, 13.5f));
            g.setColor(p.text);
            g.drawString(HubView.cut(i.title, g.getFontMetrics(), w - 18 - sw - 12 - 50), 50, base);
            g.dispose();
        }
    }
}
