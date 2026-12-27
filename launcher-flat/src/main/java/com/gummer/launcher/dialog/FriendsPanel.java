package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.account.Friends.Invite;
import com.gummer.launcher.account.Friends.State;
import com.gummer.launcher.account.ServerAccount.AccountException;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.StringSelection;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * Запрошення в гру: мене покликали («Прийняти», «Відхилити», встановити збірку, приєднатись), відкриті світи друзів з
 * адресою, свої запрошення («Скасувати»). Дані: {@link Friends}.
 *
 * <p>До 22.12.2026 тут були ще вкладки «Друзі» і «Заявки в друзі» вікна «Акаунт ГК»: тепер це {@link PeopleView}.</p>
 */
@Log
final class FriendsPanel extends JPanel {

    static final Color GREEN = new Color(0x3C, 0xB0, 0x43);
    static final Color RED = new Color(0xD9, 0x53, 0x4F);

    /*
     * 21.12.2026 (гаммер схвалив: «Згрупувати їх за тим, у що грають: "у StalDayZ: 3", "у своїх збірках: 2", як групи друзів
     * у Steam. Плоский список гірше читається»): групи одні для «Друзів» і для друзів у списку онлайн.
     */
    /** Група друга; порядок тут це порядок у списку. */
    enum Group {
        WANT("friends.group.want"), STALDAYZ("friends.group.stal"), MAIN("friends.group.main"), OWN("friends.group.own"),
        LAUNCHER("friends.group.launcher"), OFFLINE("friends.offline");

        private final String key;

        Group(String key) {
            this.key = key;
        }

        /** {@code world}: відкрив світ для друзів (лаунчер при цьому може бути і закритий). */
        static Group of(boolean want, boolean online, Friends.Playing p, boolean world) {
            if (want) return WANT;
            if (online && p != null) return "staldayz".equals(p.kind) ? STALDAYZ : "main".equals(p.kind) ? MAIN : OWN;
            return world ? OWN : online ? LAUNCHER : OFFLINE;
        }
    }

    /** Підпис групи: «Грають на StalDayZ: 3». */
    static JLabel groupLine(Group g, int n) {
        JLabel l = new JLabel(tr("friends.group.line", tr(g.key), n));
        l.setFont(Fonts.derive(l.getFont(), Font.BOLD, 12.5f));
        l.setForeground(LookTheme.palette().text2);
        l.setBorder(BorderFactory.createEmptyBorder(8, 14, 3, 14));
        return l;
    }

    private final Launcher launcher;
    private final JPanel list = new JPanel(Mig.of("insets 0 0 4 0, wrap 1, fillx, gapy 8", "[0:0:,grow,fill]", ""));
    private final Runnable listener = () -> SwingUtilities.invokeLater(() -> rebuild(false));

    FriendsPanel(Launcher launcher) {
        super(Mig.of("insets 4 20 12 20, wrap 1, fillx, gap 0 10", "[0:0:,grow,fill]", ""));
        setOpaque(false);
        this.launcher = launcher;
        JScrollPane scroll = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        list.setOpaque(false);
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        // список прокручується всередині: вікно не росте під кожного нового друга
        scroll.setPreferredSize(new Dimension(com.formdev.flatlaf.util.UIScale.scale(300), com.formdev.flatlaf.util.UIScale.scale(120)));
        add(scroll, "grow, pushy");
        rebuild(true);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Friends.addListener(listener);
        Friends.refreshNow();
    }

    @Override
    public void removeNotify() {
        Friends.removeListener(listener);
        super.removeNotify();
    }

    /** Відбиток показаного стану (див. {@link #rebuild(boolean)}). */
    private String shownKey;

    // ------------------------------------------------------------------ список

    /** @param force false (відповідь сервера): той самий стан і помилка не перебудовують список */
    private void rebuild(boolean force) {
        State s = Friends.state();
        StringBuilder key = new StringBuilder(s == null ? "-" : s.key).append('|').append(Friends.lastError());
        // запрошення: «Встановити» чи «Грати» залежить ще й від збірок на ПК (список у пам'яті)
        if (s != null) for (Invite i : s.invitesIn) key.append(FriendInvite.installedFor(launcher, i) != null ? '1' : '0');
        if (!force && key.toString().equals(shownKey)) return;
        shownKey = key.toString();
        list.removeAll();
        if (s == null) {
            boolean net = Friends.lastError() != null;
            // 09.12.2026: поки список іде з сервера, смужка завантаження, а не лише напис
            if (net) list.add(AccountUi.empty(FunIcon.Kind.CONFUSED, tr("friends.noNet")));
            else list.add(com.gummer.launcher.look.Loading.busy(tr("friends.loading")), "growx, wmin 0");
        } else {
            buildInvites(s);
        }
        if (s != null && "network".equals(Friends.lastError())) list.add(note(FunIcon.Kind.CONFUSED, tr("friends.noNet")), "gaptop 4, wmin 0");
        list.revalidate();
        list.repaint();
    }

    /** «Куди мене покликали»: запрошення мені, відкриті світи друзів без запрошення, мої запрошення. */
    private void buildInvites(State s) {
        Set<String> covered = new HashSet<String>();
        List<Friend> openWorlds = new ArrayList<Friend>();
        for (Invite i : s.invitesIn) covered.add(i.nick.toLowerCase());
        for (Friend f : s.friends) if (f.world != null && !covered.contains(f.nick.toLowerCase())) openWorlds.add(f);
        if (s.invitesIn.isEmpty() && openWorlds.isEmpty() && s.invitesOut.isEmpty()) {
            list.add(AccountUi.empty(FunIcon.Kind.PARTY, tr("friends.invitesEmpty")));
            return;
        }
        if (!s.invitesIn.isEmpty()) {
            list.add(AccountUi.section(tr("friends.invitesIn"), s.invitesIn.size()));
            for (Invite i : s.invitesIn) {
                JPanel row = row();
                boolean live = i.world != null || i.online;
                row.add(new JLabel(new AccountUi.Avatar(i.nick, 48, live, false)), "spany 2, aligny top");
                JTextArea title = LookUi.body(tr("friends.inviteFrom", i.nick, i.pack), false);
                title.setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 14.5f));
                title.setForeground(LookTheme.palette().text);
                row.add(title, "growx, wmin 0");
                if (!i.accepted()) {
                    JButton yes = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.accept"))), FunIcon.Kind.CHECK);
                    JButton no = LookUi.danger(new JButton(tr("friends.decline")));
                    // прийняти і одразу встановити збірку, якщо файл уже на сервері (етап 3)
                    yes.addActionListener(e -> {
                        yes.setEnabled(false);
                        background(() -> Friends.act("invite_answer", "id", i.id, "accept", "1"), resp -> {
                            if (i.packReady && FriendInvite.installedFor(launcher, i) == null) {
                                FriendInvite.install(SwingUtilities.getWindowAncestor(this), launcher, i);
                            }
                        }, ex -> {
                            yes.setEnabled(true);
                            showError(ex);
                        });
                    });
                    no.addActionListener(e -> act(no, "invite_answer", "id", i.id, "accept", "0"));
                    row.add(yes, "spany 2, aligny center, h 36!, split 2");
                    row.add(no, "aligny center, h 36!, wrap");
                    String info = tr("friends.inviteInfo", gameLine(i.mc, i.loader), hoursLeft(i.expires - s.now));
                    if (i.packReady && i.packSize > 0) info += " " + tr("friends.packSizeLine", FriendInvite.mb(i.packSize));
                    row.add(muted(info), "growx, wmin 0");
                } else {
                    Instance mine = FriendInvite.installedFor(launcher, i);
                    if (mine == null && i.packReady && !i.downloaded) {
                        JButton inst = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.installPack"))), FunIcon.Kind.BOX);
                        inst.addActionListener(e -> FriendInvite.install(SwingUtilities.getWindowAncestor(this), launcher, i));
                        row.add(inst, "spany 2, aligny center, h 38!, wrap");
                        row.add(muted(tr("friends.installHint", FriendInvite.mb(i.packSize))), "growx, wmin 0");
                    } else if (mine == null && i.packReady) {
                        // уже скачано раніше, а збірки нема (видалили): файл міг ще не зникнути, пробуємо ще раз
                        JButton inst = KidUi.iconButton(LookUi.secondary(new JButton(tr("friends.installPack"))), FunIcon.Kind.BOX);
                        inst.addActionListener(e -> FriendInvite.install(SwingUtilities.getWindowAncestor(this), launcher, i));
                        row.add(inst, "spany 2, aligny center, h 36!, wrap");
                        row.add(muted(tr("friends.installAgain", i.nick)), "growx, wmin 0");
                    } else if (mine == null) {
                        row.add(new JLabel(""), "wrap");
                        row.add(muted(tr("friends.packUploading", i.nick)), "growx, wmin 0");
                    } else if (i.world != null) {
                        String address = withPort(i.world.address);
                        JButton join = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.join"))), FunIcon.Kind.PLAY);
                        join.addActionListener(e -> FriendInvite.join(SwingUtilities.getWindowAncestor(this), mine, address));
                        row.add(join, "spany 2, aligny top, h 40!, split 2, flowy, sgx btn");
                        row.add(copyButton(i.world.address), "h 32!, sgx btn, wrap");
                        row.add(muted(tr("friends.inviteWorldOpen", address)), "growx, wmin 0");
                    } else {
                        JButton join = KidUi.iconButton(LookUi.secondary(new JButton(tr("friends.worldClosed"))), FunIcon.Kind.PLAY);
                        join.setEnabled(false);
                        row.add(join, "spany 2, aligny center, h 36!, wrap");
                        row.add(muted(tr("friends.inviteWaiting", i.nick)), "growx, wmin 0");
                    }
                }
                list.add(row);
            }
        }
        if (!openWorlds.isEmpty()) {
            list.add(AccountUi.section(tr("friends.openWorlds"), openWorlds.size()), "gaptop 8");
            for (Friend f : openWorlds) {
                JPanel row = row();
                row.add(new JLabel(new AccountUi.Avatar(f, 44, true, false)), "spany 2, aligny center");
                row.add(LookUi.title(f.nick, 15f), "growx, wmin 0");
                row.add(copyButton(f.world.address), "spany 2, aligny center, h 34!, wrap");
                row.add(AccountUi.status(tr("friends.openWorldLine", f.world.pack.isEmpty() ? "?" : f.world.pack, withPort(f.world.address)), true), "growx, wmin 0");
                list.add(row);
            }
        }
        if (!s.invitesOut.isEmpty()) {
            list.add(AccountUi.section(tr("friends.invitesOut"), s.invitesOut.size()), "gaptop 8");
            for (Invite i : s.invitesOut) {
                JPanel row = row();
                row.add(new JLabel(new AccountUi.Avatar(i.nick, 36, null, true)), "spany 2, aligny center");
                JTextArea t = LookUi.body(tr("friends.inviteTo", i.nick, i.pack), false);
                t.setFont(Fonts.derive(t.getFont(), Font.BOLD, 13.5f));
                row.add(t, "growx, wmin 0");
                JButton cancel = LookUi.secondary(new JButton(tr("friends.cancel")));
                cancel.addActionListener(e -> act(cancel, "invite_cancel", "id", i.id));
                row.add(cancel, "spany 2, aligny center, h 34!, wrap");
                String st = "declined".equals(i.state) ? "friends.inviteDeclined"
                        : !i.packReady ? "friends.inviteOutNoPack"
                        : i.downloaded ? "friends.inviteOutTaken"
                        : "accepted".equals(i.state) ? "friends.inviteAccepted" : "friends.invitePending";
                boolean good = "friends.inviteOutTaken".equals(st) || "friends.inviteAccepted".equals(st);
                if (st.equals("friends.inviteOutNoPack")) row.add(muted(tr(st)), "growx, wmin 0");
                else row.add(AccountUi.status(tr(st), good), "growx, wmin 0");
                list.add(row);
            }
        }
    }

    /** Адреса з портом 25565: ретранслятор e4mc слухає лише його (власник 29.11: «встав її - з портом 25565»). */
    static String withPort(String address) {
        return address.matches(".*:\\d+$") ? address : address + ":25565";
    }

    private JButton copyButton(String raw) {
        String address = withPort(raw);
        JButton b = KidUi.iconButton(LookUi.secondary(new JButton(tr("friends.copyAddress"))), FunIcon.Kind.COPY);
        b.addActionListener(e -> {
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new StringSelection(address), null);
            b.setText(tr("friends.copied"));
        });
        return b;
    }

    private static String gameLine(String mc, String loader) {
        String l = loader == null || loader.isEmpty() ? "" : " " + Character.toUpperCase(loader.charAt(0)) + loader.substring(1);
        return "Minecraft " + (mc == null || mc.isEmpty() ? "?" : mc) + l;
    }

    private static String hoursLeft(long sec) {
        return String.valueOf(Math.max(1, (sec + 3599) / 3600));
    }

    // ------------------------------------------------------------------ дії

    /** Збірки, в які можна покликати: свої з завантажувачем модів, встановлені (як «Гра з другом»). */
    private static List<Instance> invitable(Launcher launcher) {
        List<Instance> out = new ArrayList<Instance>();
        if (launcher == null) return out;
        com.skcraft.launcher.InstanceList all = launcher.getInstances();
        for (int k = 0; k < all.size(); k++) {
            Instance in = all.get(k);
            if (in.isInstalled() && FriendPlay.playable(in)) { // 27.12.2026: і ваніль
                out.add(in);
                FriendPlay.netModKnown(in); // 21.12.2026: пошук мода під версію у фоні, щоб у списку було видно, де його немає
            }
        }
        return out;
    }

    /** Вибір збірки з версією гри, завантажувачем і позначкою, що мода для гри через інтернет немає. */
    static JComboBox<Instance> packBox(List<Instance> packs) {
        JComboBox<Instance> box = new JComboBox<Instance>(packs.toArray(new Instance[0])) {
            @Override
            public Dimension getMinimumSize() { // 23.12.2026: довга назва випирала за край вікна, і стрілки списку не було видно
                return new Dimension(120, super.getMinimumSize().height);
            }
        };
        box.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean focus) {
                Instance in = (Instance) v;
                String[] ld = in == null ? null : ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
                String text = in == null ? "" : in.getTitle() + "   (" + gameLine(ModrinthBrowse.gameVersionOf(in), ld == null || ld.length == 0 ? "" : ld[0]) + ")";
                // 21.12.2026: під цю версію мода для гри через інтернет немає (як 26.4): видно ще до відправки
                if (in != null && Boolean.FALSE.equals(FriendPlay.netModKnown(in))) text += "   " + tr("friends.noModShort");
                return super.getListCellRendererComponent(l, text, i, sel, focus);
            }
        });
        return box;
    }

    /** Запросити друга у свою збірку (розділ «Друзі»). */
    static void invite(Component at, Launcher launcher, String who) {
        List<Instance> packs = invitable(launcher);
        if (packs.isEmpty()) {
            JOptionPane.showMessageDialog(at, tr("friends.inviteNoPacks"), tr("friends.invite"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JComboBox<Instance> box = packBox(packs);
        // 23.12.2026: обрана в лаунчері збірка, а коли мода для гри разом під неї немає, перша, де він є (стояла просто перша)
        Instance now = LaunchBar.selected();
        if (now == null || !packs.contains(now) || Boolean.FALSE.equals(FriendPlay.netModKnown(now))) {
            now = null;
            for (Instance i : packs) if (now == null && !Boolean.FALSE.equals(FriendPlay.netModKnown(i))) now = i;
        }
        if (now != null) box.setSelectedItem(now);
        int w = Math.max(420, Math.min(600, box.getPreferredSize().width));
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, fillx", "[" + w + "!,fill]", ""));
        p.add(new JLabel(html(tr("friends.inviteAsk", who))));
        p.add(box, "gaptop 6");
        p.add(wrapText(tr("friends.inviteHow")), "gaptop 10");
        Object[] options = {tr("friends.inviteSend"), tr("friends.cancel")};
        // 30.11.2026 (власник: «тисну "запросити в гру" ... нічого не стається»): без freeze JOptionPane падав з NPE
        // «xTotal is null» (FlatLaf + MigLayout з текстом, що переноситься, як 18.11), і вікно не з'являлось
        LookUi.freeze(p);
        int r = JOptionPane.showOptionDialog(at, p, tr("friends.invite"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        Instance in = (Instance) box.getSelectedItem();
        if (r != 0 || in == null) return;
        FriendInvite.send(SwingUtilities.getWindowAncestor(at), launcher, in, who, null);
    }

    private void act(JButton b, String action, String... kv) {
        b.setEnabled(false);
        background(() -> Friends.act(action, kv), resp -> { }, ex -> {
            b.setEnabled(true);
            showError(ex);
        });
    }

    private void showError(Throwable ex) {
        JOptionPane.showMessageDialog(this, errorText(ex), tr("friends.tab"), JOptionPane.WARNING_MESSAGE);
    }

    static String errorText(Throwable ex) {
        if (ex instanceof AccountException) return ((AccountException) ex).text();
        log.log(Level.WARNING, "Friends request failed", ex);
        return tr("serverAccount.error.unknown", ex.getClass().getSimpleName());
    }

    private static <T> void background(Callable<T> work, Consumer<T> ok, Consumer<Throwable> err) {
        Thread t = new Thread(() -> {
            try {
                T r = work.call();
                SwingUtilities.invokeLater(() -> ok.accept(r));
            } catch (Throwable e) {
                SwingUtilities.invokeLater(() -> err.accept(e));
            }
        }, "friends-action");
        t.setDaemon(true);
        t.start();
    }

    // ------------------------------------------------------------------ дрібниці

    /**
     * 27.12.2026 (гаммер: «В тих хто не в мережі має писати "Був в мережі стільки то часу назад"»): один текст у всіх місцях,
     * без скорочень. {@code ago} у секундах, менше 1: час невідомий, тоді «Не в мережі».
     */
    static String offline(long ago) {
        return ago > 0 ? tr("friends.offlineAgo", ago(Math.max(60, ago))) : tr("friends.offline"); // «був в мережі щойно» не кажуть
    }

    /** Те саме для {@link Community.Card#lastSeen} і {@link Community.Found#lastSeen}. */
    static String offlineSince(long lastSeen) {
        return offline(lastSeen > 0 ? Math.max(1, System.currentTimeMillis() / 1000 - lastSeen) : 0);
    }

    static String ago(long sec) {
        if (sec < 60) return tr("friends.agoNow");
        if (sec < 3600) return tr("friends.agoMin", sec / 60);
        if (sec < 86400) return tr("friends.agoHour", sec / 3600);
        return tr("friends.agoDay", sec / 86400);
    }

    static JButton green(JButton b) {
        b.setBackground(GREEN);
        b.setForeground(Color.WHITE);
        return b;
    }

    /** Картка рядка: аватар, нік і статус, кнопки праворуч. */
    private static JPanel row() {
        return LookUi.card("insets 10 12 10 12, gap 12 2, fillx", "[][0:0:,grow,fill][]", "");
    }

    /** Порада з іконкою над списком (ретранслятор, немає зв'язку). */
    static JPanel note(FunIcon.Kind icon, String text) {
        JPanel r = LookUi.card("insets 8 12 8 12, gap 10 0, fillx", "[][0:0:,grow,fill]", "[top]");
        r.add(FunIcon.label(icon, 24));
        r.add(KidUi.text(text, 12.5f, true), "growx, wmin 0, gaptop 2");
        return r;
    }

    private static String html(String s) {
        return "<html>" + SwingHelper.htmlEscape(s) + "</html>";
    }

    /** Сірий текст, що переноситься (довгі назви збірок і адреси не обрізаються). */
    private static JTextArea muted(String text) {
        return KidUi.text(text, 12.5f, true);
    }

    private static JTextArea wrapText(String text) {
        JTextArea a = new JTextArea(text);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setEditable(false);
        a.setFocusable(false);
        a.setOpaque(false);
        a.setBorder(null);
        a.setFont(UIManager.getFont("Label.font"));
        a.setForeground(UIManager.getColor("Label.foreground"));
        return a;
    }

    /** Кружечок онлайну. */
    static final class Dot implements Icon {
        private final Color color;

        Dot(Color color) {
            this.color = color;
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            int d = getIconWidth();
            com.gummer.launcher.look.Edge.pill(g2, x, y, d, d, d, color, color.darker());
            g2.dispose();
        }

        @Override
        public int getIconWidth() {
            return com.formdev.flatlaf.util.UIScale.scale(12);
        }

        @Override
        public int getIconHeight() {
            return getIconWidth();
        }
    }
}
