/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.AccountCache;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.account.Friends.State;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.formdev.flatlaf.util.UIScale;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Calendar;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.11.2026 (власник: «додай приватні повідомлення (не чат, а просто пвд між двома друзями, окремою вкладкою - щоб
 * вони через лаунчер могли домовитись якшо шо)»): вкладка «Повідомлення» у вікні «Акаунт ГК».
 *
 * <p>Ліворуч друзі з кружечком онлайну і червоним лічильником непрочитаних, праворуч розмова «бульбашками»: свої
 * праворуч зелені, друга ліворуч. Лише текст до 500 символів, посилання не клікабельні (звичайний текст), кнопка
 * «Поскаржитись» зберігає переписку на сервері для адміністрації. Писати можна лише підтвердженим друзям (сервер
 * перевіряє сам). Відкрита розмова опитується раз на 4 с, лише поки вкладка на екрані; непрочитані на «таблетці»
 * приходять зі звичайним станом друзів раз на 45 с.</p>
 *
 * <p>Сервер: дії {@code msg_send}, {@code msg_list}, {@code msg_report} у {@code launcherSocial.php}.</p>
 */
final class MessagesPanel extends JPanel {

    private static final int MAX_LEN = 500;
    private static final int POLL_MS = 4000;
    /** 19.12.2026: з живим Push розмова все одно перечитується раз на хвилину, про всяк випадок. */
    private static final long PUSH_SAFETY_MS = 60_000L;
    /** Найширша бульбашка (тексту), логічні пікселі. */
    private static final int BUBBLE_W = 400;

    private final JPanel friendList = new JPanel(new MigLayout("insets 0, wrap 1, fillx, gap 0 4", "[grow,fill]", ""));
    private final CardLayout right = new CardLayout();
    private final JPanel rightCards = new JPanel(right);
    private final JPanel pickCard = new JPanel(new BorderLayout());
    private final JPanel thread = new JPanel(new MigLayout("insets 4 4 4 8, wrap 1, gap 0 6", "[grow]", ""));
    private final JScrollPane threadScroll;
    private final JLabel chatAvatar = new JLabel();
    private final JLabel chatNick = LookUi.title(" ", 16f);
    private final JLabel chatStatus = AccountUi.status(" ", false);
    private final JTextField input = AccountUi.field(new JTextField(), tr("friends.msg.hint"));
    private final JButton send = KidUi.iconButton(LookUi.primary(new JButton(tr("friends.msg.send"))), FunIcon.Kind.SEND);
    private final JLabel counter = new JLabel(" ");
    private final JLabel error = new JLabel(" ");
    private final Timer poll;
    private final Runnable listener = () -> SwingUtilities.invokeLater(this::rebuildFriends);
    /** 19.12.2026: підказка Push «щось нове в мене»: відкриту розмову перечитати одразу. */
    private final Runnable pushListener = () -> SwingUtilities.invokeLater(this::pushed);
    private volatile long lastLoadAt;
    /** Підказка прийшла, поки розмова ще вантажилась: перечитати одразу після відповіді, а не за хвилину. */
    private boolean pushedWhileLoading;
    /** 29.11.2026: розмови, прочитані наперед у фоні ({@link AccountCache}), дописуються у відкриту розмову. */
    private final Runnable cacheListener = () -> SwingUtilities.invokeLater(this::fromCache);
    /** Повідомлення відкритої розмови (для кешу). */
    private final List<JsonNode> shown = new ArrayList<JsonNode>();
    /** Що зараз у списку друзів: однаковий стан не перебудовує список. */
    private String friendsKey;

    private String current;
    private long lastId;
    private boolean loading;
    /** Номер відкритої розмови: відповідь на запит до старої розмови не потрапляє в нову. */
    private int session;
    /** Колонки: список друзів і розмова. */
    private static final String COLS = "[200!,fill][0:0:,grow,fill]";
    /** 30.11.2026 (власник: «Підказка в "Повідомлення" з'їхала»): без друзів порожня колонка списку зсувала підказку праворуч. */
    private static final String COLS_NONE = "[0!]0[0:0:,grow,fill]";
    private JScrollPane friendScroll;

    MessagesPanel() {
        super(new MigLayout("insets 4 20 10 20, fill, gap 12 8", COLS, "[grow,fill][]"));
        setOpaque(false);

        friendList.setOpaque(false);
        friendScroll = scroll(friendList);
        add(friendScroll, "grow, hidemode 2");

        // права частина: «вибери друга» або розмова
        rightCards.setOpaque(false);
        pickCard.setOpaque(false);
        rightCards.add(pickCard, "pick");

        JPanel chat = LookUi.card("insets 10 12 10 12, fill, gap 8 6", "[0:0:,grow,fill]", "[][grow,fill][][]");
        JPanel head = new JPanel(new MigLayout("insets 0, gap 10 0, fillx", "[][0:0:,grow,fill][]", "[]0[]"));
        head.setOpaque(false);
        head.add(chatAvatar, "spany 2, aligny center");
        head.add(chatNick, "wmin 0");
        JButton report = LookUi.danger(new JButton(tr("friends.msg.report")));
        report.addActionListener(e -> doReport());
        head.add(report, "spany 2, aligny center, h 30!, wrap");
        head.add(chatStatus, "wmin 0");
        chat.add(head, "wrap");

        thread.setOpaque(false);
        threadScroll = scroll(thread);
        chat.add(threadScroll, "grow, wrap");

        ((AbstractDocument) input.getDocument()).setDocumentFilter(new DocumentFilter() {
            @Override
            public void insertString(FilterBypass fb, int offset, String text, AttributeSet attr) throws BadLocationException {
                replace(fb, offset, 0, text, attr);
            }

            @Override
            public void replace(FilterBypass fb, int offset, int length, String text, AttributeSet attrs) throws BadLocationException {
                if (text == null) text = "";
                int room = MAX_LEN - (fb.getDocument().getLength() - length);
                if (room <= 0) return;
                if (text.length() > room) text = text.substring(0, room);
                super.replace(fb, offset, length, text, attrs);
            }
        });
        input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { count(); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { count(); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { count(); }
        });
        input.addActionListener(e -> doSend());
        send.addActionListener(e -> doSend());
        // 18.12.2026: емодзі і «Поділитись збіркою» (гаммер: «ділитись збіркою в чаті та в пп»)
        chat.add(input, "split 4, h 38!, growx, wmin 0");
        chat.add(Emoji.picker(input), "h 38!, growx 0");
        chat.add(BuildShare.button(this::sendText), "h 38!, growx 0");
        chat.add(send, "h 38!, growx 0, wrap");
        counter.setFont(counter.getFont().deriveFont(11.5f));
        counter.setForeground(LookTheme.palette().text3);
        error.setFont(error.getFont().deriveFont(Font.BOLD, 12f));
        error.setForeground(LookTheme.palette().danger);
        chat.add(error, "split 2, growx, wmin 0");
        chat.add(counter, "growx 0");
        rightCards.add(chat, "chat");
        add(rightCards, "grow, wrap");

        add(AccountUi.tip(FunIcon.Kind.SHIELD, tr("friends.msg.privacy")), "span 2, growx, wmin 0");

        // 19.12.2026: з живим з'єднанням Push нове повідомлення приходить підказкою «me» (pushListener), а таймер лише
        // страховка раз на хвилину; без з'єднання як раніше, раз на 4 с
        poll = new Timer(POLL_MS, e -> {
            if (!isShowing() || current == null || loading) return;
            if (com.gummer.launcher.account.Push.authed() && System.currentTimeMillis() - lastLoadAt < PUSH_SAFETY_MS) return;
            load(false);
        });
        rebuildFriends();
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Friends.addListener(listener);
        AccountCache.addListener(cacheListener);
        com.gummer.launcher.account.Push.addMeListener(pushListener);
        poll.start();
    }

    @Override
    public void removeNotify() {
        Friends.removeListener(listener);
        AccountCache.removeListener(cacheListener);
        com.gummer.launcher.account.Push.removeMeListener(pushListener);
        poll.stop();
        super.removeNotify();
    }

    /** Відкрити розмову з другом (кнопка «Написати» у списку друзів). */
    void open(String nick) {
        if (nick == null) return;
        if (nick.equalsIgnoreCase(current)) {
            input.requestFocusInWindow();
            return;
        }
        current = nick;
        session++;
        lastId = 0;
        shown.clear();
        thread.removeAll();
        error.setText(" ");
        input.setText("");
        // 29.11.2026: розмова з пам'яті одразу (прочитана наперед), сервер лише дописує новіше і позначає прочитаним
        List<JsonNode> cached = AccountCache.thread(nick);
        if (cached != null) {
            if (cached.isEmpty()) thread.add(AccountUi.empty(FunIcon.Kind.CHAT, tr("friends.msg.empty", nick)), "growx, alignx center");
            append(cached);
        }
        relayout(true);
        right.show(rightCards, "chat");
        rebuildFriends();
        load(cached == null);
        input.requestFocusInWindow();
    }

    /** Нове з кешу (фон прочитав розмову наперед) у відкриту розмову. */
    private void fromCache() {
        if (current == null || loading) return;
        List<JsonNode> cached = AccountCache.thread(current);
        if (cached == null || cached.isEmpty() || cached.get(cached.size() - 1).path("id").asLong() <= lastId) return;
        append(cached);
        relayout(true);
    }

    /** Дописати повідомлення, новіші за показані; true, якщо було вхідне. */
    private boolean append(List<JsonNode> list) {
        boolean incoming = false;
        for (JsonNode m : list) {
            long id = m.path("id").asLong();
            if (id <= lastId) continue;
            if (lastId == 0) thread.removeAll();
            lastId = id;
            shown.add(m);
            boolean mine = m.path("mine").asBoolean();
            if (!mine) incoming = true;
            thread.add(bubble(m.path("text").asText(""), mine, m.path("at").asLong()), mine ? "alignx right" : "alignx left");
        }
        return incoming;
    }

    // ------------------------------------------------------------------ список друзів

    private void rebuildFriends() {
        State s = Friends.state();
        // однаковий стан (нікого нового, ті самі кружечки і лічильники): нічого не чіпати, інакше список блимає
        StringBuilder k = new StringBuilder(String.valueOf(current)).append('|');
        if (s != null) for (Friend f : s.friends) k.append(f.nick).append(f.online).append(f.world != null).append(f.unread).append(',');
        if (k.toString().equals(friendsKey)) return;
        friendsKey = k.toString();
        friendList.removeAll();
        Friend currentFriend = null;
        if (s != null) {
            for (Friend f : s.friends) {
                if (f.nick.equalsIgnoreCase(current)) currentFriend = f;
                friendList.add(friendRow(f, f.nick.equalsIgnoreCase(current)), "h 46!");
            }
        }
        pickCard.removeAll();
        boolean none = s == null || s.friends.isEmpty();
        if (friendScroll.isVisible() == none) {
            friendScroll.setVisible(!none);
            ((MigLayout) getLayout()).setColumnConstraints(none ? COLS_NONE : COLS);
            revalidate();
        }
        // 30.11.2026 (власник: «Підказку в повідомленнях зроби на тому ж рівні, що і підказку в запрошеннях в гру»): над
        // нею невидима копія синьої картки «Запрошень» (та сама висота при тій самій ширині) і той самий зазор 10
        JPanel top = new JPanel(new MigLayout("insets 0, wrap 1, fillx, gap 0 10", "[0:0:,grow,fill]", ""));
        top.setOpaque(false);
        JPanel ghost = new JPanel(new MigLayout("insets 0, fillx", "[0:0:,grow,fill]", "")) {
            @Override
            protected void paintChildren(Graphics g) {
            }
        };
        ghost.setOpaque(false);
        ghost.add(FriendsPanel.note(FunIcon.Kind.GLOBE, tr("friends.relayNote")), "wmin 0");
        top.add(ghost, "wmin 0");
        top.add(AccountUi.empty(none ? FunIcon.Kind.FRIENDS : FunIcon.Kind.CHAT, tr(none ? "friends.msg.noFriends" : "friends.msg.pick")), "wmin 0");
        pickCard.add(top, BorderLayout.NORTH);
        if (current != null && s != null && currentFriend == null) {
            // друга прибрали зі списку: розмова закрита
            current = null;
            session++;
        }
        if (current == null) {
            right.show(rightCards, "pick");
        } else if (currentFriend != null) {
            chatAvatar.setIcon(new AccountUi.Avatar(currentFriend, 38, currentFriend.online, false));
            chatNick.setText(currentFriend.nick);
            boolean live = currentFriend.online || currentFriend.world != null;
            chatStatus.setText(live ? tr("friends.online") : currentFriend.seen > 0
                    ? tr("friends.offlineAgo", FriendsPanel.ago(s.now - currentFriend.seen)) : tr("friends.offline"));
            chatStatus.setForeground(live ? AccountUi.ONLINE : LookTheme.palette().text3);
        }
        friendList.revalidate();
        friendList.repaint();
        pickCard.revalidate();
    }

    private JComponent friendRow(Friend f, boolean selected) {
        AccountUi.Pill b = new AccountUi.Pill(f.nick);
        b.setIcon(new AccountUi.Avatar(f, 30, f.online, false));
        b.setIconTextGap(UIScale.scale(10));
        b.setHorizontalAlignment(SwingConstants.LEADING);
        b.setSelected(selected);
        // відкрита розмова: лічильник уже не потрібен (повідомлення прочитано, поки вона на екрані)
        b.badge = selected ? 0 : f.unread;
        LookTheme.Palette pal = LookTheme.palette();
        b.putClientProperty("FlatLaf.style", "arc: 16; font: bold; margin: 4,8,4,10; selectedBackground: " + LookUi.hex(pal.accent)
                + "; selectedForeground: #FFFFFF; background: " + LookUi.hex(pal.surface) + "; hoverBackground: "
                + LookUi.hex(pal.surface3) + "; borderWidth: 0; focusWidth: 0");
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> {
            b.setSelected(true);
            open(f.nick);
        });
        return b;
    }

    // ------------------------------------------------------------------ розмова

    private void pushed() {
        if (!isShowing() || current == null) return;
        if (loading) pushedWhileLoading = true;
        else load(false);
    }

    private void loaded() {
        loading = false;
        if (!pushedWhileLoading) return;
        pushedWhileLoading = false;
        SwingUtilities.invokeLater(this::pushed);
    }

    private void load(boolean first) {
        final String nick = current;
        final int my = session;
        final long after = lastId;
        loading = true;
        lastLoadAt = System.currentTimeMillis();
        background(() -> Friends.ask("msg_list", "nick", nick, "after", String.valueOf(after)), resp -> {
            loaded();
            if (my != session) return;
            JsonNode list = resp.path("messages");
            if (first && list.size() == 0 && lastId == 0) {
                thread.removeAll();
                thread.add(AccountUi.empty(FunIcon.Kind.CHAT, tr("friends.msg.empty", nick)), "growx, alignx center");
                AccountCache.putThread(nick, shown);
                relayout(false);
                return;
            }
            List<JsonNode> got = new ArrayList<JsonNode>();
            for (JsonNode m : list) got.add(m);
            boolean hadUnread = append(got);
            AccountCache.putThread(nick, shown);
            if (got.isEmpty()) return;
            relayout(true);
            // сервер позначив прочитаним: лічильник на «таблетці» оновлюється одразу
            if (hadUnread) Friends.refreshNow();
        }, ex -> {
            loaded();
            if (my != session) return;
            if (first) error.setText(FriendsPanel.errorText(ex));
        });
    }

    private void relayout(boolean toBottom) {
        thread.revalidate();
        thread.repaint();
        // текст з переносом знає свою висоту лише після першої розкладки: ще один прохід і прокрутка вниз
        SwingUtilities.invokeLater(() -> {
            KidUi.invalidateAll(thread);
            thread.revalidate();
            if (toBottom) SwingUtilities.invokeLater(() -> {
                JScrollBar v = threadScroll.getVerticalScrollBar();
                v.setValue(v.getMaximum());
            });
        });
    }

    /** Бульбашка повідомлення: свої зелені праворуч, друга сірі ліворуч; лише текст, посилання не відкриваються. */
    private static JPanel bubble(String text, boolean mine, long at) {
        final Color bg = mine ? LookTheme.palette().accent : LookTheme.palette().surface2;
        JPanel b = new JPanel(new MigLayout("insets 7 11 5 11, wrap 1, gap 0 2", "[grow,fill]", "")) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(bg);
                int r = UIScale.scale(16);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), r, r);
                g.dispose();
            }
        };
        b.setOpaque(false);
        if (com.gummer.launcher.account.Community.SHARE.matcher(text).find() || Emoji.has(text)) {
            // 18.12.2026: кольорові емодзі і картка збірки
            Font f = UIManager.getFont("Label.font").deriveFont(13.5f);
            boolean card = com.gummer.launcher.account.Community.SHARE.matcher(text).find();
            FontMetrics fm = b.getFontMetrics(f);
            int w = 0;
            for (String line : BuildShare.plain(text).split("\n", -1)) w = Math.max(w, fm.stringWidth(line) + fm.getHeight() / 2);
            w = card ? UIScale.scale(BUBBLE_W) : Math.max(UIScale.scale(40), Math.min(UIScale.scale(BUBBLE_W), w + 8));
            b.add(BuildShare.sized(BuildShare.body(text, f, mine ? Color.WHITE : LookTheme.palette().text), w));
            JLabel time = new JLabel(time(at));
            time.setFont(time.getFont().deriveFont(10.5f));
            time.setForeground(mine ? new Color(255, 255, 255, 170) : LookTheme.palette().text3);
            time.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, UIScale.scale(3)));
            b.add(time, mine ? "alignx right, growx 0" : "alignx left, growx 0");
            return b;
        }
        JTextArea t = LookUi.body(text, false);
        t.setFont(UIManager.getFont("Label.font").deriveFont(13.5f));
        t.setForeground(mine ? Color.WHITE : LookTheme.palette().text);
        // ширина за найдовшим рядком, але не ширше BUBBLE_W; висота під перенос на цю ширину одразу
        FontMetrics fm = t.getFontMetrics(t.getFont());
        int w = 0;
        for (String line : t.getText().split("\n", -1)) w = Math.max(w, fm.stringWidth(line));
        w = Math.max(UIScale.scale(40), Math.min(UIScale.scale(BUBBLE_W), w + 4));
        t.setSize(w, Short.MAX_VALUE);
        t.setPreferredSize(new Dimension(w, t.getPreferredSize().height));
        b.add(t);
        JLabel time = new JLabel(time(at));
        time.setFont(time.getFont().deriveFont(10.5f));
        time.setForeground(mine ? new Color(255, 255, 255, 170) : LookTheme.palette().text3);
        // дробовий шрифт (10,5) малюється на піксель ширше, ніж міряється: запас праворуч, інакше остання цифра обрізана
        time.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, UIScale.scale(3)));
        b.add(time, mine ? "alignx right, growx 0" : "alignx left, growx 0");
        return b;
    }

    private static String time(long at) {
        Date d = new Date(at * 1000L);
        Calendar c = Calendar.getInstance(), n = Calendar.getInstance();
        c.setTime(d);
        boolean today = c.get(Calendar.YEAR) == n.get(Calendar.YEAR) && c.get(Calendar.DAY_OF_YEAR) == n.get(Calendar.DAY_OF_YEAR);
        return new SimpleDateFormat(today ? "HH:mm" : "dd.MM HH:mm").format(d);
    }

    private void count() {
        int n = input.getText().length();
        counter.setText(n >= MAX_LEN - 100 ? tr("friends.msg.left", n, MAX_LEN) : " ");
    }

    private void doSend() {
        sendText(input.getText().trim());
    }

    /** Текст з поля або позначка збірки ({@link BuildShare}): поле очищається лише коли надіслано саме його. */
    private void sendText(final String text) {
        final String nick = current;
        if (text.isEmpty() || nick == null) return;
        send.setEnabled(false);
        error.setText(" ");
        final int my = session;
        background(() -> Friends.ask("msg_send", "nick", nick, "text", text), resp -> {
            send.setEnabled(true);
            if (my != session) return;
            if (text.equals(input.getText().trim())) input.setText("");
            input.requestFocusInWindow();
            if (!loading) load(false);
        }, ex -> {
            send.setEnabled(true);
            error.setText(tr("friends.msg.sendFailed", FriendsPanel.errorText(ex)));
        });
    }

    private void doReport() {
        final String nick = current;
        if (nick == null) return;
        int r = JOptionPane.showConfirmDialog(this, KidUi.dialogText(tr("friends.msg.reportAsk", nick), 400),
                tr("friends.msg.report"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        background(() -> Friends.ask("msg_report", "nick", nick),
                resp -> JOptionPane.showMessageDialog(this, tr("friends.msg.reported"), tr("friends.msg.report"), JOptionPane.INFORMATION_MESSAGE),
                ex -> JOptionPane.showMessageDialog(this, FriendsPanel.errorText(ex), tr("friends.msg.report"), JOptionPane.WARNING_MESSAGE));
    }

    // ------------------------------------------------------------------ дрібниці

    private static JScrollPane scroll(JComponent view) {
        JScrollPane s = new JScrollPane(view, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        s.setBorder(BorderFactory.createEmptyBorder());
        s.setOpaque(false);
        s.getViewport().setOpaque(false);
        s.getVerticalScrollBar().setUnitIncrement(16);
        s.setPreferredSize(new Dimension(UIScale.scale(200), UIScale.scale(120)));
        return s;
    }

    private static <T> void background(Callable<T> work, Consumer<T> ok, Consumer<Throwable> err) {
        Thread t = new Thread(() -> {
            try {
                T r = work.call();
                SwingUtilities.invokeLater(() -> ok.accept(r));
            } catch (Throwable e) {
                SwingUtilities.invokeLater(() -> err.accept(e));
            }
        }, "friends-messages");
        t.setDaemon(true);
        t.start();
    }
}
