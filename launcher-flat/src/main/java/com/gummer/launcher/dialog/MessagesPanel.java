/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.AccountCache;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.account.Friends.State;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.Say;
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
 * праворуч зелені, друга ліворуч. Лише текст до 4096 символів, посилання не клікабельні (звичайний текст), кнопка
 * «Поскаржитись» зберігає переписку на сервері для адміністрації. Писати можна лише підтвердженим друзям (сервер
 * перевіряє сам). Відкрита розмова опитується раз на 4 с, лише поки вкладка на екрані; непрочитані на «таблетці»
 * приходять зі звичайним станом друзів раз на 45 с.</p>
 *
 * <p>Сервер: дії {@code msg_send}, {@code msg_list}, {@code msg_report} у {@code launcherSocial.php}.</p>
 */
final class MessagesPanel extends JPanel {

    /** 29.12.2026 (гаммер: «ліміт на одне пвд збільши»): було 500; як у Telegram, на сервері {@code LS_MSG_LEN}. */
    private static final int MAX_LEN = 4096;
    private static final int POLL_MS = 4000;
    /** 19.12.2026: з живим Push розмова все одно перечитується раз на хвилину, про всяк випадок. */
    private static final long PUSH_SAFETY_MS = 60_000L;
    /** Найширша бульбашка (тексту), логічні пікселі. */
    private static final int BUBBLE_W = 400;

    private final JPanel friendList = new JPanel(Mig.of("insets 0, wrap 1, fillx, gap 0 4", "[grow,fill]", ""));
    private final CardLayout right = new CardLayout();
    private final JPanel rightCards = new JPanel(right);
    private final JPanel pickCard = new JPanel(new GridBagLayout());
    private final JPanel thread = new JPanel(Mig.of("insets 4 4 4 8, wrap 1, gap 0 6", "[grow]", "")) {
        @Override
        public void scrollRectToVisible(Rectangle r) {
            // курсор тексту нової бульбашки не тягне розмову до себе (як у CommunityDock.ChatRows)
        }
    };
    private final JScrollPane threadScroll;
    /** 20.12.2026: прокрутка, кнопка вниз і дати ті самі, що в загальному чаті. */
    private final ChatScroll smart;
    /*
     * 23.12.2026 (гаммер: «коли я відкриваю діалог наприклад з гаммером, прострибує історія чату»): розмова малювалась
     * згори, а вниз прокручувалась кількома кроками пізніше. Тепер розкладка і прокрутка робляться до першого кадру, а доки
     * повідомлень чи картинок ще немає, замість них три крапки.
     */
    private final DotsGate gate;
    /** Розмову ще жодного разу не прочитано: відповіді чекають крапки. */
    private boolean unread;
    /** Скільки прийшло, поки розмову прокручено вгору. */
    private int below;
    private long lastAt;
    /** 21.12.2026: на сервері є старші повідомлення, ніж показано (догортання до початку розмови). */
    private boolean more;
    private boolean loadingOlder;
    private final JLabel chatAvatar = new JLabel();
    private final JLabel chatNick = LookUi.title(" ", 16f);
    private final JLabel chatStatus = AccountUi.status(" ", false);
    /**
     * 20.12.2026 (гаммер: «повідомлення писалось не в один довгий рядок, а як в телеграмі»): те саме поле, що в загальному
     * чаті, росте до п'яти рядків; Enter надсилає, Shift+Enter новий рядок. Емодзі і «Поділитись збіркою» в самому полі.
     */
    private final ChatInput box = new ChatInput(tr("friends.msg.hint"), MAX_LEN, this::doSend, this::sendText).images(ChatPics.MAX, this::sendText, () -> this.current);
    private final JTextArea input = box.area;
    private final JButton send = new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 18), 38, LookTheme.palette().accent, tr("friends.msg.send"), null, this::doSend); // як у чаті та «Обговоренні»
    private final JLabel counter = new JLabel(" ");
    /** 23.12.2026: з переносом, бо довша помилка обривалась трьома крапками на середині поради. */
    private final JTextArea error = KidUi.text(" ", 12f, false);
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
    /**
     * 27.12.2026: старіші за {@link #shown}, уже в пам'яті, але бульбашок ще немає. Розмова зі 100 повідомлень будувалась уся
     * одразу і тримала вікно 40-60 мс на кожному відкритті (перше 135). Тепер стільки, скільки видно, решта на підході до верху.
     */
    private List<JsonNode> rest = new ArrayList<JsonNode>();
    /** Скільки з них додається за раз. */
    private static final int STEP = 8;

    /** Уся завантажена розмова, для пам'яті лаунчера. */
    private List<JsonNode> loadedAll() {
        List<JsonNode> all = new ArrayList<JsonNode>(rest);
        all.addAll(shown);
        return all;
    }
    /** Що зараз у списку друзів: однаковий стан не перебудовує список. */
    private String friendsKey;

    private String current;
    /** 22.12.2026 (гаммер вибрав: «Дрібниці месенджера»): по яке повідомлення друг уже прочитав; -1: він це приховав. */
    private long readTo;
    /** Галочки під моїми бульбашками за номером повідомлення. */
    private final java.util.Map<Long, Tick> ticks = new java.util.HashMap<Long, Tick>();
    /** Повідомлення за номером: сюди веде пошук у розмові. */
    private final java.util.Map<Long, JComponent> bubbles = new java.util.HashMap<Long, JComponent>();
    private final JPanel formerBox = new JPanel(new BorderLayout());
    private final JTextField talks = com.gummer.launcher.look.SearchFocus.of(AccountUi.field(new JTextField(), tr("friends.msg.findTalk")));
    private final JPanel left = new JPanel(new BorderLayout(0, 6));
    private final JTextField finder = com.gummer.launcher.look.SearchFocus.of(AccountUi.field(new JTextField(), tr("friends.msg.find")));
    private final JPanel foundList = new CommunityDock.Rows();
    private JScrollPane foundScroll;
    private final JPanel findBox = new JPanel(new BorderLayout(0, 6));
    private int findSeq;
    private final Timer findWait = new Timer(350, e -> find());
    private final Runnable typingListener = () -> SwingUtilities.invokeLater(this::rebuildFriends);
    /** «пише…» зникає без події: стан звіряється, доки хтось друкує. */
    private final Timer typingTick = new Timer(1000, e -> rebuildFriends());
    private long lastId;
    private boolean loading;
    /** Номер відкритої розмови: відповідь на запит до старої розмови не потрапляє в нову. */
    private int session;
    /** Колонки: список друзів і розмова. */
    private static final String COLS = "[200!,fill][0:0:,grow,fill]";
    /** 30.11.2026 (власник: «Підказка в "Повідомлення" з'їхала»): без друзів порожня колонка списку зсувала підказку праворуч. */
    private static final String COLS_NONE = "[0!]0[0:0:,grow,fill]";
    private JScrollPane friendScroll;

    /** Рівне темне тло, як в інших розділах панелі. */
    @Override
    protected void paintComponent(Graphics g) {
        super.paintComponent(g);
        if (!dock) return;
        DockView.paintSheet(this, g);
        // 23.12.2026 (гаммер: «потрібен роздільник - бо виглядає наче щось не прогрузилось»): список і розмова різні частини
        if (!left.isVisible() || !rightCards.isVisible()) return;
        g.setColor(DockUi.alpha(Color.WHITE, 22));
        g.fillRect((left.getX() + left.getWidth() + rightCards.getX()) / 2, 8, 1, getHeight() - 16);
    }

    /*
     * 21.12.2026 (гаммер схвалив: «Список розмов і сам чат поруч, як у Telegram Desktop, коли панель широка. Зараз розмова
     * перекриває список»): у панелі спільноти від SPLIT список ліворуч і розмова праворуч, вужче щось одне: список, а після
     * кліку розмова з «Назад» до списку. У вікні акаунта, як і раніше, завжди поруч.
     */
    /** У панелі спільноти ({@link CommunityDock}), а не у вікні акаунта. */
    private final boolean dock;
    private static final int SPLIT = 560;
    private static final String COLS_DOCK = "[190:33%:300,fill]", COLS_LIST = "[0:0:,grow,fill]0[0!]";
    /** Ширина, яку дадуть, поки розкладки ще не було. */
    private int expected;
    private String cols;
    /** Під яку ширину зібрано бульбашки. */
    private int builtBubble;

    MessagesPanel(boolean dock) {
        super(Mig.of(dock ? "insets 8 8 8 8, fill, gap 10 8" : "insets 4 20 10 20, fill, gap 12 8", COLS, "[grow,fill][]"));
        this.dock = dock;
        cols = COLS;
        setOpaque(false);
        if (dock) setBorder(DockView.sheet());
        addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                arrange();
            }
        });

        friendList.setOpaque(false);
        friendScroll = scroll(friendList);
        left.setOpaque(false);
        talks.putClientProperty("FlatLaf.style", "arc: 999; margin: 4,8,4,8");
        talks.putClientProperty("JTextField.leadingIcon", new com.formdev.flatlaf.icons.FlatSearchIcon());
        talks.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        onText(talks, this::rebuildFriends);
        left.add(talks, BorderLayout.NORTH);
        left.add(friendScroll, BorderLayout.CENTER);
        add(left, "grow, hidemode 2");

        // права частина: «вибери друга» або розмова
        rightCards.setOpaque(false);
        pickCard.setOpaque(false);
        rightCards.add(pickCard, "pick");

        JPanel chat = LookUi.card("insets 10 12 10 12, fill, gap 8 6", "[0:0:,grow,fill]", "[][grow,fill][][][]");
        JPanel head = new JPanel(Mig.of("insets 0, gap 10 0, fillx", "[][0:0:,grow,fill][]4[]", "[]0[]"));
        head.setOpaque(false);
        head.add(chatAvatar, "spany 2, aligny center");
        head.add(chatNick, "wmin 0");
        // 22.12.2026: пошук і меню «…» замість великої червоної «Поскаржитись»: вона потрібна раз на рік, а місця брала найбільше
        head.add(new DockUi.Round(new com.formdev.flatlaf.icons.FlatSearchIcon(), 32, null, tr("friends.msg.find"), null, () -> finding(!findBox.isVisible())), "spany 2, aligny center");
        final DockUi.Round[] etc = new DockUi.Round[1];
        etc[0] = new DockUi.Round(dots(), 32, null, tr("friends.msg.more"), null, () -> talkMenu(etc[0]));
        head.add(etc[0], "spany 2, aligny center, wrap");
        head.add(chatStatus, "wmin 0");
        java.awt.event.MouseAdapter card = new java.awt.event.MouseAdapter() {
            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                if (current != null) PlayerCard.open(SwingUtilities.getWindowAncestor(MessagesPanel.this), current);
            }
        };
        for (JLabel l : new JLabel[]{chatAvatar, chatNick}) {
            l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            l.addMouseListener(card);
        }
        findBox.setOpaque(false);
        findBox.setVisible(false);
        finder.putClientProperty("FlatLaf.style", "arc: 999; margin: 4,8,4,8");
        finder.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
        findBox.add(finder, BorderLayout.NORTH);
        foundScroll = DockView.scroll(foundList);
        findBox.add(foundScroll, BorderLayout.CENTER);
        findWait.setRepeats(false);
        onText(finder, findWait::restart);
        finder.registerKeyboardAction(e -> finding(false), KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_FOCUSED);
        JPanel north = new JPanel(new BorderLayout(0, 6));
        north.setOpaque(false);
        north.add(head, BorderLayout.NORTH);
        north.add(findBox, BorderLayout.CENTER);
        // 23.12.2026: місце кожного рядка назване прямо. Схований рядок (hidemode 3) забирав з собою і перенос, і під полем
        // вводу з'являлась друга колонка: вся розмова стискалась у пів картки
        chat.add(north, "cell 0 0");

        thread.setOpaque(false);
        threadScroll = scroll(thread);
        threadScroll.getViewport().addComponentListener(new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                if (!shown.isEmpty() && builtBubble != bubbleW()) SwingUtilities.invokeLater(MessagesPanel.this::rebubble);
            }
        });
        smart = new ChatScroll(threadScroll, () -> below);
        smart.keys(input);
        threadScroll.getVerticalScrollBar().addAdjustmentListener(e -> {
            if (below > 0 && smart.atBottom()) below = 0;
            translateSeen();
            // 21.12.2026 (гаммер: «"доскролити" до початку можливо?»): біля верху довантажити старші
            if (e.getValue() < (rest.isEmpty() ? UIScale.scale(60) : threadScroll.getHeight()) && !e.getValueIsAdjusting() && (more || !rest.isEmpty()) && !loadingOlder && !shown.isEmpty()) SwingUtilities.invokeLater(this::loadOlder);
        });
        gate = new DotsGate(smart);
        gate.opened = () -> layoutNow(true);
        chat.add(gate, "cell 0 1, grow");

        // межа MAX_LEN у самому ChatInput
        input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                count();
                keepDraft(); // 23.12.2026: після кожної літери, як у чаті та лоббі: вимкнули ПК чи лаунчер закрився, а текст на місці
                if (current != null && input.isFocusOwner()) com.gummer.launcher.account.Plus.iType(current, null);
            }
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                count();
                keepDraft();
            }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { count(); }
        });
        // 18.12.2026: емодзі і «Поділитись збіркою» (гаммер: «ділитись збіркою в чаті та в пп»), з 20.12 усередині поля
        chat.add(box.picLine, "cell 0 2, wmin 0, hidemode 3");
        chat.add(box, "cell 0 3, growx, wmin 0, aligny bottom, hidemode 3");
        chat.add(send, "cell 0 3, h 38!, growx 0, aligny bottom, hidemode 3");
        formerBox.setOpaque(false);
        formerBox.setVisible(false);
        chat.add(formerBox, "cell 0 3, growx, wmin 0, hidemode 3"); // 23.12.2026: уже не друзі, лише читання
        counter.setFont(counter.getFont().deriveFont(11.5f));
        counter.setForeground(LookTheme.palette().text3);
        error.setFont(Fonts.derive(error.getFont(), Font.BOLD, 12f));
        error.setForeground(LookTheme.palette().danger);
        chat.add(error, "cell 0 4, growx, wmin 0");
        chat.add(counter, "cell 0 4, growx 0");
        rightCards.add(chat, "chat");
        add(rightCards, "grow, hidemode 2, wrap");

        if (!dock) add(AccountUi.tip(FunIcon.Kind.SHIELD, tr("friends.msg.privacy")), "span 2, growx, wmin 0");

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
        com.gummer.launcher.account.Plus.addTypingListener(typingListener);
        if (current != null) { // розмова була відкрита: поки панелі не було, черга могла змінитись
            tail();
            relayout(true);
        }
        poll.start();
    }

    @Override
    public void removeNotify() {
        Friends.removeListener(listener);
        AccountCache.removeListener(cacheListener);
        com.gummer.launcher.account.Push.removeMeListener(pushListener);
        com.gummer.launcher.account.Plus.removeTypingListener(typingListener);
        typingTick.stop();
        poll.stop();
        keepDraft();
        quiet();
        super.removeNotify();
    }

    /** Панель каже, яку ширину дасть (до першої розкладки міряти нічого). */
    void expect(int w) {
        expected = w;
        arrange();
    }

    /** Список, розмова чи обидва. */
    private void arrange() {
        State s = Friends.state();
        boolean none = all(s).isEmpty();
        boolean one = dock && (expected > 0 ? expected : getWidth()) < SPLIT;
        boolean list = !none && (!one || current == null), talk = none || !one || current != null;
        String want = !list ? COLS_NONE : !talk ? COLS_LIST : dock ? COLS_DOCK + "[0:0:,grow,fill]" : COLS;
        if (list == left.isVisible() && talk == rightCards.isVisible() && want.equals(cols)) return;
        cols = want;
        left.setVisible(list);
        rightCards.setVisible(talk);
        ((MigLayout) getLayout()).setColumnConstraints(want);
        revalidate();
        repaint();
    }

    /** Вузька панель, відкрита розмова: назад до списку. false: назад уже нікуди. */
    boolean back() {
        if (!dock || current == null || left.isVisible()) return false;
        keepDraft();
        current = null;
        session++;
        quiet();
        rebuildFriends();
        return true;
    }

    /** Панель знову відкрили: дочитати те, що прийшло, поки її не було. */
    void fresh() {
        Friends.refreshNow();
        if (current != null && !loading) load(false);
    }

    /** Найширший текст бульбашки: у вузькій панелі менше за {@link #BUBBLE_W}, інакше її край за рамкою. */
    private int bubbleW() {
        // місце під смугу прокрутки враховано завжди: інакше її поява перебудовувала всі бульбашки вже на екрані
        int w = threadScroll.getWidth() <= 0 ? 0 : threadScroll.getWidth() - threadScroll.getVerticalScrollBar().getPreferredSize().width;
        // поля списку 4 + 8, поля бульбашки 11 + 11, відступ від чужого краю
        return w <= 0 ? UIScale.scale(BUBBLE_W) : Math.max(UIScale.scale(120), Math.min(UIScale.scale(BUBBLE_W), w - UIScale.scale(58)));
    }

    /** Ширина розмови інша: бульбашки заново під неї, на тому ж місці. */
    private void rebubble() {
        if (shown.isEmpty() || builtBubble == bubbleW()) return;
        final boolean low = smart.atBottom();
        final JScrollBar v = threadScroll.getVerticalScrollBar();
        final int fromEnd = v.getMaximum() - v.getValue();
        List<JsonNode> all = new ArrayList<JsonNode>(shown);
        clearThread();
        shown.clear();
        lastId = lastAt = 0;
        append(all);
        tail();
        relayout(low);
        if (!low) v.setValue(Math.max(0, v.getMaximum() - fromEnd));
    }

    private void keepDraft() {
        if (current != null && mine()) ChatPics.draft("dm." + current, input.getText());
    }

    /** 23.12.2026: чия розмова відкрита: після зміни акаунта на цьому ПК вона закривається, а чернетка лишається власнику. */
    private String owner = "";

    private boolean mine() {
        return owner.equalsIgnoreCase(com.gummer.launcher.account.ServerAccount.savedNick());
    }

    /** Відкрита розмова саме з {@code nick}. */
    boolean with(String nick) {
        return current != null && current.equalsIgnoreCase(nick);
    }

    /** Відкрити розмову з другом (кнопка «Написати» у списку друзів). */
    void open(String nick) {
        if (nick == null) return;
        if (nick.equalsIgnoreCase(current)) {
            input.requestFocusInWindow();
            return;
        }
        keepDraft();
        finding(false);
        current = nick;
        com.gummer.launcher.account.Community.Player who = com.gummer.launcher.account.Community.known(nick);
        com.gummer.launcher.account.Community.Card card = com.gummer.launcher.account.Community.cardNow(nick);
        List<String> marks = card != null ? card.player.badges : who.badges;
        guest = mayWrite(marks) ? Friend.stranger(nick, who.uuid, who.avatar, marks.contains("mod") || marks.contains("creator")) : null;
        owner = com.gummer.launcher.account.ServerAccount.savedNick();
        session++;
        lastId = lastAt = 0;
        below = 0;
        readTo = 0;
        shown.clear();
        rest = new ArrayList<JsonNode>();
        clearThread();
        error.setText(" ");
        input.setText(ChatPics.draft("dm." + nick)); // 21.12.2026: чернетка живе і після закриття лаунчера
        box.clearPics();
        loadingOlder = false;
        // 29.11.2026: розмова з пам'яті одразу (прочитана наперед), сервер лише дописує новіше і позначає прочитаним
        List<JsonNode> cached = AccountCache.thread(nick);
        more = cached != null && cached.size() >= 100; // справжнє значення дасть сервер на першому запиті
        right.show(rightCards, "chat");
        rebuildFriends();
        validate(); // ширина розмови відома ще до бульбашок
        unread = cached == null;
        gate.hold(() -> !unread);
        if (cached != null) {
            if (cached.isEmpty()) thread.add(nothingYet(nick), "growx, wmin 0");
            append(lastOf(cached));
        }
        tail();
        relayout(true);
        gate.settle();
        load(cached == null);
        input.requestFocusInWindow();
        if (dock) SwingUtilities.invokeLater(input::requestFocusInWindow); // розмова щойно стала видимою замість списку
    }

    /** Останні повідомлення на два екрани (найнижча бульбашка з часом близько 45 px); старші чекають у {@link #rest}. */
    private List<JsonNode> lastOf(List<JsonNode> all) {
        int from = Math.max(0, all.size() - Math.max(16, 2 * threadScroll.getHeight() / UIScale.scale(45)));
        rest = new ArrayList<JsonNode>(all.subList(0, from));
        return all.subList(from, all.size());
    }

    /** Нове з кешу (фон прочитав розмову наперед) у відкриту розмову. */
    private void fromCache() {
        if (current == null || loading) return;
        List<JsonNode> cached = AccountCache.thread(current);
        if (cached == null || cached.isEmpty() || cached.get(cached.size() - 1).path("id").asLong() <= lastId) return;
        boolean low = smart.atBottom();
        if (!low) for (JsonNode m : cached) if (m.path("id").asLong() > lastId && !m.path("mine").asBoolean()) below++;
        append(cached);
        tail();
        relayout(low);
    }

    // ------------------------------------------------------------------ в дорозі

    /*
     * 29.12.2026 (гаммер: «Після ентер нехай пвд одразу покажеться в чаті, а всі обробки серверні йдуть на фоні»): як у
     * Telegram. Мої ще не доставлені стоять у кінці розмови з годинником ({@link Outbox}), а коли сервер віддає справжнє,
     * воно стає на те саме місце.
     */
    private Outbox out;
    private final Runnable outChanged = this::outMoved;

    private void outMoved() {
        if (out == null) return;
        for (Outbox.Item i : out.items()) if (i.sent) { // дійшло: справжнє забрати з сервера
            pushed();
            break;
        }
        boolean low = smart.atBottom();
        tail();
        relayout(low);
        oops();
    }

    /** Бульбашки в дорозі і рядок дня над ними. */
    private final List<Component> going = new ArrayList<Component>();

    private Outbox out() {
        if (current == null || !mine()) return null;
        final String nick = current;
        Outbox o = Outbox.of("dm." + nick, i -> Friends.ask("msg_send", "nick", nick, "text", i.text, "img", i.aid).path("id").asLong(0));
        if (o != out) {
            quiet();
            out = o;
            o.listen(outChanged);
        }
        return o;
    }

    /** Розмову закрито: її черга працює далі, але нічого тут не малює. */
    private void quiet() {
        if (out != null) out.unlisten(outChanged);
        out = null;
    }

    /** Поставити повідомлення в дорозі в кінець розмови; розкладку робить той, хто кличе. */
    private void tail() {
        for (Component c : going) thread.remove(c);
        going.clear();
        Outbox o = out();
        if (o == null) return;
        for (Outbox.Item i : o.items()) {
            ticks.remove(i.id);
            bubbles.remove(i.id);
        }
        List<Outbox.Real> own = new ArrayList<Outbox.Real>();
        for (int k = shown.size() - 1; k >= 0 && shown.get(k).path("id").asLong() > o.since(); k--) {
            JsonNode m = shown.get(k);
            if (m.path("mine").asBoolean()) own.add(0, new Outbox.Real(m.path("id").asLong(), m.path("text").asText(""), m.path("img").asText("")));
        }
        o.settle(own, lastId);
        if (o.items().isEmpty()) return;
        if (shown.isEmpty()) thread.removeAll(); // запрошення написати першим
        long prev = lastAt;
        for (final Outbox.Item i : o.items()) {
            if (prev == 0 || !ChatScroll.sameDay(prev, i.at)) grow(ChatScroll.line(ChatScroll.dayName(i.at), false), "growx");
            prev = i.at;
            JPanel b = bubble(i.text, i.text, true, i.at, i.pic != null, i.id);
            if (i.pic != null) b.add(ChatPics.local(i.pic, i.picW, i.picH), "cell 0 0, growx 0, alignx right");
            Tick t = ticks.get(i.id);
            t.going = i;
            if (i.failed != null) b.setToolTipText(i.failed);
            else if (!i.sent) Outbox.later(b);
            o.hook(i, b);
            grow(b, "alignx right");
        }
    }

    private void grow(Component c, String how) {
        going.add(c);
        thread.add(c, how);
    }

    /** Чому не надіслалось, словами під розмовою; немає таких: рядок порожній. */
    private void oops() {
        String bad = null;
        if (out != null) for (Outbox.Item i : out.items()) if (i.failed != null) bad = i.failed;
        error.setText(bad == null ? " " : tr("friends.msg.sendFailed", bad));
    }

    /** Дописати повідомлення, новіші за показані; true, якщо було вхідне. */
    private boolean append(List<JsonNode> list) {
        boolean incoming = false;
        for (Component c : going) thread.remove(c); // вони завжди останні: tail() поверне їх на місце
        going.clear();
        builtBubble = bubbleW();
        always = PrivateSay.always(current);
        if (always) translate(list.subList(Math.max(0, list.size() - LAST), list.size())); // ці одразу внизу, на очах
        for (JsonNode m : list) {
            long id = m.path("id").asLong();
            if (id <= lastId) continue;
            if (lastId == 0) thread.removeAll();
            lastId = id;
            shown.add(m);
            boolean mine = m.path("mine").asBoolean();
            if (!mine) incoming = true;
            long at = m.path("at").asLong();
            if (lastAt == 0 || !ChatScroll.sameDay(lastAt, at)) thread.add(ChatScroll.line(ChatScroll.dayName(at), false), "growx");
            lastAt = at;
            JPanel b = bubble(m.path("text").asText(""), mine, m.path("at").asLong(), m.path("img").asText(""), id);
            bubbles.put(id, b);
            looks.put(id, look(m));
            thread.add(b, mine ? "alignx right" : "alignx left");
        }
        return incoming;
    }

    /**
     * 23.12.2026: старіші над показаними. Раніше вся розмова знищувалась і будувалась заново (70 мс у потоці інтерфейсу
     * посеред прокрутки вгору), тепер готові бульбашки залишаються на місці.
     */
    private void prepend(List<JsonNode> older) {
        long first = shown.get(0).path("at").asLong(), last = older.get(older.size() - 1).path("at").asLong();
        // найстаріше з показаних починало день; якщо він почався ще раніше, назва дня піде вище
        if (ChatScroll.sameDay(first, last) && thread.getComponentCount() > 0) thread.remove(0);
        int i = 0;
        long prev = 0;
        for (JsonNode m : older) {
            long at = m.path("at").asLong(), id = m.path("id").asLong();
            boolean mine = m.path("mine").asBoolean();
            if (prev == 0 || !ChatScroll.sameDay(prev, at)) thread.add(ChatScroll.line(ChatScroll.dayName(at), false), "growx", i++);
            prev = at;
            JPanel b = bubble(m.path("text").asText(""), mine, at, m.path("img").asText(""), id);
            bubbles.put(id, b);
            looks.put(id, look(m));
            thread.add(b, mine ? "alignx right" : "alignx left", i++);
        }
        shown.addAll(0, older);
    }

    // ------------------------------------------------------------------ список друзів

    /*
     * 21.12.2026 (гаммер: «В "Повідомлення" я хочу щоб вище були ті хто останні написали повідомлення»): як у
     * месенджерах, вгорі той, з ким листувались останнім. Час дає сервер (поле last); поки його немає, береться останнє
     * повідомлення з уже завантаженого листування, а ті, від кого є непрочитане, стоять вище за решту. Хто не листувався,
     * залишаються як були: спершу онлайн, далі за ніком.
     */
    static List<Friend> byLast(List<Friend> friends) {
        final java.util.Map<Friend, Long> at = new java.util.HashMap<Friend, Long>();
        for (Friend f : friends) {
            long t = f.last;
            List<com.fasterxml.jackson.databind.JsonNode> th = AccountCache.thread(f.nick);
            if (th != null && !th.isEmpty()) t = Math.max(t, th.get(th.size() - 1).path("at").asLong(0));
            at.put(f, t);
        }
        List<Friend> out = new java.util.ArrayList<Friend>(friends);
        java.util.Collections.sort(out, (a, b) -> {
            if ((a.unread > 0) != (b.unread > 0) && (a.last == 0 || b.last == 0)) return a.unread > 0 ? -1 : 1;
            return Long.compare(at.get(b), at.get(a)); // стабільне сортування: однаковий час залишає порядок сервера
        });
        return out;
    }

    /** Нова розмова з модератором (чи модератора з гравцем): на сервері її ще немає, доки ніхто не написав. */
    private Friend guest;

    /** Друзі, модератори, з якими є розмова, та колишні друзі, з якими залишилась переписка (сервер її не видаляє). */
    private List<Friend> all(State s) {
        if (s == null) return new java.util.ArrayList<Friend>();
        List<Friend> out = new java.util.ArrayList<Friend>(s.friends);
        out.addAll(s.former);
        if (guest != null && !guest.nick.equalsIgnoreCase(current)) guest = null;
        if (guest != null) {
            for (Friend f : out) if (f.nick.equalsIgnoreCase(guest.nick)) return out;
            out.add(guest);
        }
        return out;
    }

    /** Не друг, якому все ж можна написати: він модератор або модератор я. */
    static boolean mayWrite(List<String> badges) {
        return badges.contains("mod") || badges.contains("creator") || PlayerCard.isMod();
    }

    private void rebuildFriends() {
        State s = Friends.state();
        // однаковий стан (нікого нового, ті самі кружечки і лічильники): нічого не чіпати, інакше список блимає
        StringBuilder k = new StringBuilder(String.valueOf(current)).append('|');
        List<Friend> order = byLast(all(s));
        boolean typing = false;
        for (Friend f : order) {
            boolean t = com.gummer.launcher.account.Plus.isTyping(f.nick);
            typing |= t;
            k.append(f.nick).append(f.former).append(f.write).append(f.online).append(f.world != null).append(f.unread).append(f.last).append(f.lastText).append(f.lastSeen).append(t)
                    .append(f.playing == null ? "" : f.playing.title).append(',');
        }
        if (typing && !typingTick.isRunning() && isShowing()) typingTick.start();
        else if (!typing) typingTick.stop();
        final String q = talks.getText().trim().toLowerCase(java.util.Locale.ROOT);
        k.append('/').append(q);
        k.append('/').append(com.gummer.launcher.account.ServerAccount.savedNick());
        if (k.toString().equals(friendsKey)) return;
        friendsKey = k.toString();
        if (current != null && !mine()) {
            current = null;
            session++;
        }
        friendList.removeAll();
        Friend currentFriend = null;
        if (s != null) {
            for (Friend f : order) {
                if (f.nick.equalsIgnoreCase(current)) currentFriend = f;
                if (q.isEmpty() || f.nick.toLowerCase(java.util.Locale.ROOT).contains(q)) friendList.add(friendRow(f, f.nick.equalsIgnoreCase(current)), "h 54!");
            }
        }
        if (!order.isEmpty() && friendList.getComponentCount() == 0) friendList.add(KidUi.text(tr("friends.msg.noTalk", talks.getText().trim()), 12.5f, true), "wmin 0");
        pickCard.removeAll();
        boolean none = order.isEmpty();
        // 22.12.2026 (гаммер: «обери друга ліворуч спавниться посередині і летить наверх на очах»): над підказкою стояла
        // невидима картка, висота якої ставала відома лише після другої розкладки. Тепер розмір підказки сталий, місце по центру
        JPanel tip = DockUi.empty(none ? FunIcon.Kind.FRIENDS : FunIcon.Kind.CHAT, tr(none ? "friends.msg.noFriends" : "friends.msg.pick"));
        if (none && s != null) tip.add(DockView.primary(FunIcon.Kind.LINK, tr("community.people.invite"), () -> PeopleView.codeDialog(SwingUtilities.getWindowAncestor(this))), "h 36!");
        pickCard.add(tip);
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
            boolean writes = com.gummer.launcher.account.Plus.isTyping(currentFriend.nick);
            boolean past = currentFriend.former && !currentFriend.write, other = currentFriend.former && currentFriend.write;
            box.setVisible(!past);
            box.picLine.setVisible(!past && !box.pics.isEmpty());
            send.setVisible(!past);
            formerBox.removeAll();
            if (past) formerBox.add(KidUi.text(tr("friends.msg.formerNote", currentFriend.nick), 12.5f, true));
            formerBox.setVisible(past);
            chatStatus.setText(writes ? tr("friends.msg.typing") : past ? tr("friends.msg.former") : other ? tr(currentFriend.mod ? "friends.msg.mod" : "friends.msg.stranger") : PeopleView.status(s, currentFriend));
            chatStatus.setForeground(writes ? LookTheme.palette().accentText : live ? AccountUi.ONLINE : LookTheme.palette().text3);
        }
        arrange();
        friendList.revalidate();
        friendList.repaint();
        pickCard.revalidate();
    }

    private JComponent friendRow(Friend f, boolean selected) {
        // відкрита розмова: лічильник уже не потрібен (повідомлення прочитано, поки вона на екрані)
        return new Talk(f, selected, selected ? 0 : f.unread);
    }

    /** 22.12.2026 (гаммер вибрав: «Повідомлення як у Telegram»): аватар з онлайном, нік, уривок останнього, час і лічильник. */
    private final class Talk extends JButton {
        private final Friend f;
        private final boolean on, writes;
        private final int badge;
        private final Icon face;
        private final String line;

        Talk(final Friend f, boolean on, int badge) {
            this.f = f;
            this.on = on;
            this.badge = badge;
            writes = com.gummer.launcher.account.Plus.isTyping(f.nick);
            face = new AccountUi.Avatar(f, 38, f.online, false);
            String text = ShareCards.plain(f.lastText).replace((char) 10, ' ').trim();
            if (text.isEmpty() && f.lastPic) text = tr("friends.msg.pic");
            line = writes ? tr("friends.msg.typing") : text.isEmpty() ? tr("friends.msg.start") : f.lastMine ? tr("friends.msg.you", text) : text;
            setBorder(null);
            setContentAreaFilled(false);
            setRolloverEnabled(true);
            setFocusable(true);
            setOpaque(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            getAccessibleContext().setAccessibleName(f.nick);
            setPreferredSize(new Dimension(180, 54));
            java.awt.event.MouseAdapter ma = new java.awt.event.MouseAdapter() {
                @Override
                public void mouseEntered(java.awt.event.MouseEvent e) {
                    getModel().setRollover(true);
                    repaint();
                }

                @Override
                public void mouseExited(java.awt.event.MouseEvent e) {
                    getModel().setRollover(false);
                    repaint();
                }

                @Override
                public void mouseReleased(java.awt.event.MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) open(f.nick);
                }
            };
            addMouseListener(ma);
            registerKeyboardAction(e -> open(f.nick), KeyStroke.getKeyStroke("ENTER"), JComponent.WHEN_FOCUSED);
            registerKeyboardAction(e -> open(f.nick), KeyStroke.getKeyStroke("SPACE"), JComponent.WHEN_FOCUSED);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            if (on || getModel().isRollover() || isFocusOwner()) {
                g.setColor(on ? p.accent : DockUi.alpha(Color.WHITE, 18));
                g.fillRoundRect(0, 0, w, h, 16, 16);
            }
            face.paintIcon(this, g, 8, (h - 38) / 2);
            int x = 8 + 38 + 10, right = w - 10;
            Color dim = on ? new Color(255, 255, 255, 200) : p.text3;
            Font small = UIManager.getFont("Label.font").deriveFont(11f);
            if (f.last > 0 && !f.lastText.isEmpty() || f.lastPic) {
                String t = when(f.last);
                g.setFont(small);
                int tw = g.getFontMetrics().stringWidth(t);
                g.setColor(dim);
                g.drawString(t, right - tw, 22);
                int tx = right - tw - 6;
                if (f.lastMine && !on) {
                    new Tick(f.lastSeen).paintIcon(this, g, tx - 14, 13);
                    tx -= 18;
                }
                nick(g, x, tx, on ? Color.WHITE : p.text);
            } else nick(g, x, right, on ? Color.WHITE : p.text);
            int end = right;
            if (badge > 0) {
                DockUi.badge(g, badge, right, 30, getFont());
                end -= 26;
            }
            g.setFont(UIManager.getFont("Label.font").deriveFont(12f));
            g.setColor(writes ? on ? Color.WHITE : p.accentText : dim);
            g.drawString(cut(g, line, end - x), x, 41);
            g.dispose();
        }

        private void nick(Graphics2D g, int x, int right, Color c) {
            g.setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 13.5f));
            g.setColor(c);
            g.drawString(cut(g, f.nick, right - x), x, 23);
        }

        private String cut(Graphics2D g, String s, int w) {
            FontMetrics fm = g.getFontMetrics();
            if (fm.stringWidth(s) <= w) return s;
            int n = s.length();
            while (n > 0 && fm.stringWidth(s.substring(0, n) + "…") > w) n--;
            if (n > 0 && Character.isHighSurrogate(s.charAt(n - 1))) n--;
            return s.substring(0, n) + "…";
        }
    }

    /** Сьогодні час, інакше день: у списку розмов. */
    private static String when(long at) {
        String t = time(at);
        int sp = t.indexOf(' ');
        return sp < 0 ? t : t.substring(0, sp);
    }

    /** ✓ надіслано, ✓✓ прочитано; годинник: ще в дорозі; червоний знак оклику: не надіслалось. */
    private static final class Tick implements Icon {
        boolean seen;
        Outbox.Item going;

        Tick(boolean seen) {
            this.seen = seen;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            if (going != null && !going.sent) {
                Graphics2D g = DockUi.smooth(g0);
                if (going.failed != null) Outbox.paintFailed(g, x + 1, y - 1, 12);
                else if (going.clock()) Outbox.paintClock(g, x + 2, y + 0.5, 9, c.getForeground());
                g.dispose();
                return;
            }
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(c instanceof JLabel ? c.getForeground() : LookTheme.palette().accentText);
            g.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 0; i < (seen ? 2 : 1); i++) {
                java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
                double dx = x + i * 4.5;
                if (i == 0) {
                    p.moveTo(dx + 1, y + 5.5);
                    p.lineTo(dx + 3.6, y + 8);
                } else p.moveTo(dx + 3.4, y + 8);
                p.lineTo(dx + 8.6, y + 2);
                g.draw(p);
            }
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 15;
        }

        @Override
        public int getIconHeight() {
            return 10;
        }
    }

    /**
     * Порожній діалог: запрошення написати і порада про приватність. 23.12.2026: ширина за панеллю (на вузькій рядок на 420 px
     * зрізався), а порада раніше була лише в окремому вікні, якого вже немає, тож її ніхто не бачив.
     */
    private static JPanel nothingYet(String nick) {
        JPanel p = new JPanel(Mig.of("insets 26 12 20 12, wrap 1, fillx, gap 0 10", "[0:0:,grow,center]", ""));
        p.setOpaque(false);
        p.add(FunIcon.label(FunIcon.Kind.CHAT, 72));
        p.add(KidUi.text(tr("friends.msg.empty", nick), 14f, true), "growx, wmin 0, wmax 420");
        p.add(AccountUi.tip(FunIcon.Kind.SHIELD, tr("friends.msg.privacy")), "growx, wmin 0, wmax 420, gaptop 8");
        return p;
    }

    private void clearThread() {
        thread.removeAll();
        ticks.clear();
        bubbles.clear();
        looks.clear();
    }

    private void readTo(long id) {
        if (id == readTo) return;
        readTo = id;
        for (java.util.Map.Entry<Long, Tick> e : ticks.entrySet()) e.getValue().seen = e.getKey() > 0 && e.getKey() <= readTo;
        thread.repaint();
    }

    private static void onText(JTextField f, final Runnable run) {
        f.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                SwingUtilities.invokeLater(run);
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                SwingUtilities.invokeLater(run);
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        });
    }

    /** Три крапки кольором тексту. */
    static Icon dots() {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                Graphics2D g = DockUi.smooth(g0);
                g.setColor(LookTheme.palette().text2);
                for (int i = 0; i < 3; i++) g.fill(new java.awt.geom.Ellipse2D.Double(x + 1 + i * 6, y + 7, 3.6, 3.6));
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return 18;
            }

            @Override
            public int getIconHeight() {
                return 18;
            }
        };
    }

    private void talkMenu(Component at) {
        final String nick = current;
        final State s = Friends.state();
        if (nick == null || s == null) return;
        JPopupMenu m = DockUi.menu();
        DockUi.item(m, FunIcon.Kind.VIEWS, tr("community.menu.card"), () -> PlayerCard.open(SwingUtilities.getWindowAncestor(this), nick));
        final boolean hide = s.hideRead;
        DockUi.item(m, hide ? FunIcon.Kind.VIEWS : FunIcon.Kind.CHECK, tr(hide ? "friends.msg.readOn" : "friends.msg.readOff"), () -> background(() -> {
            com.gummer.launcher.account.Plus.showRead(hide);
            return null;
        }, r -> {
            s.hideRead = !hide;
            Toasts.done(FunIcon.Kind.CHECK, tr("friends.msg.readTitle"), tr(hide ? "friends.msg.readIsOn" : "friends.msg.readIsOff"));
            if (!loading) load(false);
        }, CommunityDock::toastError));
        PrivateSay.alwaysItem(m, nick, false, on -> { // 25.12.2026
            always = on && nick.equals(current);
            if (!on) {
                List<String> was = new ArrayList<String>();
                for (JsonNode x : shown) was.add(x.path("text").asText(""));
                Say.forget(was);
            }
            translateSeen();
            again();
        });
        DockUi.separator(m);
        DockUi.item(m, FunIcon.Kind.FLAG, tr("friends.msg.report"), this::doReport);
        DockUi.showInside(m, at, at.getWidth() - m.getPreferredSize().width, at.getHeight() + 2);
    }

    // ------------------------------------------------------------------ пошук у розмові

    private void finding(boolean on) {
        if (findBox.isVisible() == on) return;
        findBox.setVisible(on);
        findSeq++;
        if (on) {
            finder.setText("");
            hint(tr("friends.msg.findHint"));
            finder.requestFocusInWindow();
        } else input.requestFocusInWindow();
        revalidate();
        repaint();
    }

    /** 23.12.2026: місце під результатами рівно за вмістом (не більше 210): під «нічого не знайдено» лишалась порожнеча. */
    private void fitFound(int h) {
        foundScroll.setPreferredSize(new Dimension(100, Math.min(210, h)));
        findBox.revalidate();
        findBox.repaint();
    }

    private void hint(String s) {
        foundList.removeAll();
        foundList.add(KidUi.text(s, 12.5f, true));
        fitFound(UIScale.scale(48));
    }

    private void find() {
        final String q = finder.getText().trim(), nick = current;
        final int my = ++findSeq;
        if (!findBox.isVisible() || nick == null) return;
        if (q.length() < 2) {
            hint(tr("friends.msg.findHint"));
            return;
        }
        background(() -> com.gummer.launcher.account.Plus.find(nick, q), got -> {
            if (my != findSeq) return;
            if (got.isEmpty()) {
                hint(tr("friends.msg.findNone", q));
                return;
            }
            foundList.removeAll();
            LookTheme.Palette p = LookTheme.palette();
            for (final JsonNode m : got) {
                String text = ShareCards.plain(m.path("text").asText("")).replace((char) 10, ' ').trim();
                int hit = text.toLowerCase(java.util.Locale.ROOT).indexOf(q.toLowerCase(java.util.Locale.ROOT));
                if (hit > 24) text = "…" + text.substring(hit - 16);
                DockUi.Row r = new DockUi.Row(Mig.of("insets 5 10 5 10, gap 8 0, fillx", "[0:0:,grow,fill][]", "[]0[]"), () -> jump(m.path("id").asLong()));
                r.add(DockUi.plain(m.path("mine").asBoolean() ? tr("friends.msg.me") : nick, 12f, true, p.accentText), "wmin 0");
                r.add(DockUi.plain(time(m.path("at").asLong()), 11f, false, p.text3), "wrap");
                r.add(DockUi.plain(text, 13f, false, p.text), "spanx 2, wmin 0");
                r.setMaximumSize(new Dimension(Integer.MAX_VALUE, r.getPreferredSize().height));
                foundList.add(r);
            }
            fitFound(foundList.getPreferredSize().height + 4);
        }, ex -> {
            if (my == findSeq) hint(FriendsPanel.errorText(ex));
        });
    }

    /** Показати знайдене повідомлення: старіше за завантажене довантажується сторінками. */
    private void jump(final long id) {
        final JComponent b = bubbles.get(id);
        if (b != null) {
            finding(false);
            SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> {
                threadScroll.validate();
                smart.glideTo(b.getY() - Math.max(24, (threadScroll.getViewport().getHeight() - b.getHeight()) / 2));
                b.putClientProperty("gc.flash", Boolean.TRUE);
                b.repaint();
                Timer t = new Timer(1400, e -> {
                    b.putClientProperty("gc.flash", null);
                    b.repaint();
                });
                t.setRepeats(false);
                t.start();
            }));
            return;
        }
        if (!more && rest.isEmpty() || loadingOlder || shown.isEmpty() || shown.get(0).path("id").asLong() <= id) return;
        foundList.removeAll();
        foundList.add(new DockUi.Dots(tr("community.loading")));
        fitFound(UIScale.scale(48));
        loadOlder(() -> jump(id));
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
        background(() -> Friends.ask("msg_list", "nick", nick, "after", String.valueOf(after), "rich", "1"), resp -> {
            loaded();
            if (my != session) return;
            unread = false;
            readTo(resp.path("read_to").asLong(0));
            if (after == 0) more = resp.path("more").asBoolean(false);
            JsonNode list = resp.path("messages");
            if (first && list.size() == 0 && lastId == 0) {
                clearThread();
                thread.add(nothingYet(nick), "growx, wmin 0");
                AccountCache.putThread(nick, loadedAll());
                tail();
                relayout(false);
                gate.settle();
                return;
            }
            List<JsonNode> got = new ArrayList<JsonNode>();
            for (JsonNode m : list) got.add(m);
            boolean low = first || smart.atBottom(), own = false;
            for (JsonNode m : got) own |= m.path("mine").asBoolean();
            boolean hadUnread = false;
            for (JsonNode m : got) hadUnread |= !m.path("mine").asBoolean();
            append(lastId == 0 ? lastOf(got) : got);
            tail();
            if (!low && !own) below += got.size();
            AccountCache.putThread(nick, loadedAll());
            if (got.isEmpty()) {
                relayout(low);
                return;
            }
            relayout(low || own); // читає старе: нове не збиває з місця, лише число на кнопці вниз
            gate.settle();
            // сервер позначив прочитаним: лічильник на «таблетці» оновлюється одразу
            if (hadUnread) Friends.refreshNow();
        }, ex -> {
            loaded();
            if (my != session) return;
            unread = false;
            if (first) error.setText(FriendsPanel.errorText(ex));
        });
    }

    /** 21.12.2026: старші 50 повідомлень над показаними; прокрутка залишається на тому ж повідомленні. */
    private void loadOlder() {
        loadOlder(null);
    }

    private void loadOlder(final Runnable then) {
        if (current == null || shown.isEmpty() || loadingOlder) return;
        if (!rest.isEmpty()) {
            // стільки, щоб над видимим знову був запас на екран; для переходу до знайденого одразу все
            int from = then != null ? 0 : Math.max(0, rest.size() - STEP);
            List<JsonNode> all = new ArrayList<JsonNode>(rest.subList(from, rest.size()));
            rest = new ArrayList<JsonNode>(rest.subList(0, from));
            JScrollBar v = threadScroll.getVerticalScrollBar();
            int fromEnd = v.getMaximum() - v.getValue();
            prepend(all);
            relayout(false);
            if (then != null) then.run();
            else v.setValue(Math.max(0, v.getMaximum() - fromEnd));
            return;
        }
        if (!more) return;
        loadingOlder = true;
        final String nick = current;
        final int my = session;
        final long before = shown.get(0).path("id").asLong();
        background(() -> Friends.ask("msg_list", "nick", nick, "before", String.valueOf(before), "peek", "1", "rich", "1"), resp -> {
            loadingOlder = false;
            if (my != session) return;
            more = resp.path("more").asBoolean(false);
            List<JsonNode> all = new ArrayList<JsonNode>();
            for (JsonNode m : resp.path("messages")) if (m.path("id").asLong() < before) all.add(m);
            if (all.isEmpty()) return;
            final JScrollBar v = threadScroll.getVerticalScrollBar();
            final int fromEnd = v.getMaximum() - v.getValue();
            prepend(all);
            AccountCache.putThread(nick, loadedAll());
            relayout(false);
            if (then != null) {
                then.run();
                return;
            }
            v.setValue(Math.max(0, v.getMaximum() - fromEnd)); // те саме повідомлення на тому самому місці
        }, ex -> loadingOlder = false);
    }

    private void relayout(boolean toBottom) {
        layoutNow(toBottom);
        // вікно ще не розкладене (його саме відкривають): довести, коли розміри вже є
        if (toBottom && threadScroll.getWidth() <= 0) SwingUtilities.invokeLater(() -> layoutNow(true));
    }

    /** Розкладка розмови до кінця (текст з переносом знає висоту лише після першого проходу) і прокрутка, до наступного кадру. */
    private void layoutNow(boolean toBottom) {
        thread.revalidate();
        thread.repaint();
        if (threadScroll.getWidth() <= 0) return;
        threadScroll.validate();
        KidUi.invalidateAll(thread);
        threadScroll.invalidate();
        CommunityDock.settleLayout(threadScroll);
        if (!toBottom) return;
        JScrollBar v = threadScroll.getVerticalScrollBar();
        v.setValue(v.getMaximum());
    }

    /** Бульбашка повідомлення: свої зелені праворуч, друга сірі ліворуч; лише текст, посилання не відкриваються. */
    private JPanel bubble(String own, boolean mine, long at, String img, long id) {
        String text = mine ? own : Say.secret(own);
        if (!img.isEmpty()) { // 21.12.2026: картинка над текстом
            JPanel b = bubble(own, text, mine, at, true, id);
            b.add(ChatPics.pic(img), "cell 0 0, growx 0" + (mine ? ", alignx right" : ""));
            return text.trim().isEmpty() ? b : withMenu(b, own, text, mine);
        }
        return withMenu(bubble(own, text, mine, at, false, id), own, text, mine);
    }

    // ------------------------------------------------------------------ переклад

    /** Скільки останніх повідомлень перекласти ще до появи; решта, коли гравець до них догорне. */
    private static final int LAST = 12;
    /** Цей діалог гравець попросив перекладати завжди. */
    private boolean always;
    /** Яким бульбашку зібрано: переклад, крапки, напис. Змінилось: перебудовується лише вона. */
    private final java.util.Map<Long, String> looks = new java.util.HashMap<Long, String>();
    /** Одне посилання на всі запити: кілька відповідей поспіль перемальовують розмову раз. */
    private final Runnable again = this::again;

    private static String look(JsonNode m) {
        if (m.path("mine").asBoolean()) return "";
        String own = m.path("text").asText("");
        return Say.waiting(own) + "|" + Say.asking(own) + "|" + Say.asked(own) + "|" + Say.secret(own);
    }

    private boolean translate(List<JsonNode> list) {
        List<String> need = new ArrayList<String>();
        for (JsonNode m : list) if (!m.path("mine").asBoolean() && Say.offer(m.path("text").asText(""))) need.add(m.path("text").asText(""));
        return !need.isEmpty() && Say.always(need, again);
    }

    /**
     * Повідомлення на екрані та на один екран вище. Не вся розмова: приватне сервер не зберігає, тож кожне відкриття довгого
     * листування перекладалось би заново і забирало б денний ліміт у всіх.
     */
    private void translateSeen() {
        if (!always || shown.isEmpty() || threadScroll.getHeight() <= 0) return;
        Rectangle r = threadScroll.getViewport().getViewRect();
        r.y -= r.height;
        r.height *= 2;
        List<JsonNode> seen = new ArrayList<JsonNode>();
        for (JsonNode m : shown) {
            JComponent b = bubbles.get(m.path("id").asLong());
            if (b != null && b.getHeight() > 0 && b.getBounds().intersects(r)) seen.add(m);
        }
        if (translate(seen)) SwingUtilities.invokeLater(again);
    }

    /** Бульбашки, вигляд яких змінився, на тих самих місцях; решта розмови не перебудовується. */
    private void again() {
        final boolean low = smart.atBottom();
        final JScrollBar v = threadScroll.getVerticalScrollBar();
        final int fromEnd = v.getMaximum() - v.getValue();
        boolean any = false;
        for (JsonNode m : shown) {
            long id = m.path("id").asLong();
            JComponent old = bubbles.get(id);
            String look = look(m);
            int at = old == null || look.equals(looks.get(id)) ? -1 : thread.getComponentZOrder(old);
            if (at < 0) continue;
            JPanel b = bubble(m.path("text").asText(""), false, m.path("at").asLong(), m.path("img").asText(""), id);
            thread.remove(at);
            thread.add(b, "alignx left", at);
            bubbles.put(id, b);
            looks.put(id, look);
            any = true;
        }
        if (!any) return;
        relayout(low);
        if (!low) v.setValue(Math.max(0, v.getMaximum() - fromEnd));
    }

    /** Під чужим повідомленням: час і, якщо воно іншою мовою, «Перекласти». */
    private JComponent foot(String own, long at, boolean mine, boolean bare, long id) {
        JLabel time = stamp(at, mine, bare, id);
        JLabel link = mine || bare ? null : PrivateSay.link(own, tint(false, null) != null ? Color.WHITE : LookTheme.palette().accentText, 11f, again);
        if (link == null) return time;
        JPanel r = new JPanel(Mig.of("insets 0, gap 9 0", "[][]", "[]"));
        r.setOpaque(false);
        r.add(time);
        r.add(link);
        return r;
    }

    /** Замість тексту крапки того ж розміру, доки йде переклад. */
    private static JComponent orDots(JComponent text, String own, boolean mine, boolean white) {
        return mine || !Say.waiting(own) ? text : new WaitDots(text.getPreferredSize(), white ? Color.WHITE : LookTheme.palette().text2, tr("community.loading"));
    }

    /** Час під бульбашкою, у своїх ще ✓ чи ✓✓. */
    private JLabel stamp(long at, boolean mine, boolean bare, long id) {
        JLabel time = new JLabel(time(at));
        time.setFont(time.getFont().deriveFont(10.5f));
        time.setForeground((mine || tint(false, null) != null) && !bare ? new Color(255, 255, 255, 170) : LookTheme.palette().text3);
        // дробовий шрифт (10,5) малюється на піксель ширше, ніж міряється: запас праворуч, інакше остання цифра обрізана
        time.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, UIScale.scale(3)));
        if (mine) {
            Tick t = new Tick(id > 0 && id <= readTo);
            ticks.put(id, t);
            time.setIcon(t);
            time.setHorizontalTextPosition(SwingConstants.LEFT);
            time.setIconTextGap(4);
        }
        return time;
    }

    /** 23.12.2026: права кнопка по особистому: скопіювати чи переслати (адресу сервера з розмови не було як узяти). */
    private JPanel withMenu(JPanel b, final String own, final String text, final boolean mine) {
        final java.awt.event.MouseAdapter a = new java.awt.event.MouseAdapter() {
            @Override
            public void mousePressed(java.awt.event.MouseEvent e) {
                show(e);
            }

            @Override
            public void mouseReleased(java.awt.event.MouseEvent e) {
                show(e);
            }

            private void show(java.awt.event.MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                javax.swing.text.JTextComponent t = e.getComponent() instanceof javax.swing.text.JTextComponent ? (javax.swing.text.JTextComponent) e.getComponent() : null;
                final String part = t == null ? null : t.getSelectedText(); // виділене важливіше за все повідомлення
                JPopupMenu m = DockUi.menu();
                DockUi.item(m, FunIcon.Kind.COPY, tr("community.menu.copy"), () -> Toolkit.getDefaultToolkit().getSystemClipboard()
                        .setContents(new java.awt.datatransfer.StringSelection(part != null && !part.isEmpty() ? part : BuildShare.plain(text)), null));
                DockUi.item(m, FunIcon.Kind.SEND, tr("community.share.forward"), () -> ShareCards.send(SwingUtilities.getWindowAncestor(MessagesPanel.this), own));
                if (!mine) PrivateSay.menu(m, own, again);
                m.show(e.getComponent(), e.getX(), e.getY());
            }
        };
        listen(b, a);
        return b;
    }

    private static void listen(Component c, java.awt.event.MouseListener a) {
        if (c instanceof AbstractButton) return;
        c.addMouseListener(a);
        if (c instanceof Container) for (Component x : ((Container) c).getComponents()) listen(x, a);
    }

    /** Колір моїх повідомлень чи співрозмовника (Cosmetics), або {@code usual}. */
    private Color tint(boolean mine, Color usual) {
        com.gummer.launcher.account.ServerAccount.Login me = com.gummer.launcher.account.ServerAccount.saved();
        return Trinkets.bubble(com.gummer.launcher.account.Cosmetics.of(mine ? me == null ? null : me.nick : current, com.gummer.launcher.account.Cosmetics.BUBBLE), usual);
    }

    private JPanel bubble(String own, String text, boolean mine, long at, boolean pic, long id) {
        final boolean bare = !pic && ShareCards.onlySticker(text); // наліпка без бульбашки, як у месенджерах
        final Color bg = bare ? new Color(0, true) : tint(mine, mine ? LookTheme.palette().accent : LookTheme.palette().surface2);
        final boolean white = mine || !bare && tint(false, null) != null; // текст на кольоровому тлі білий
        JPanel b = new JPanel(Mig.of("insets 7 11 5 11, wrap 1, gap 0 2", "[grow,fill]", "")) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(bg);
                int r = UIScale.scale(16);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), r, r);
                if (getClientProperty("gc.flash") != null) {
                    g.setColor(new Color(255, 214, 0, 90));
                    g.fillRoundRect(0, 0, getWidth(), getHeight(), r, r);
                }
                g.dispose();
            }
        };
        b.setOpaque(false);
        if (pic) { // місце для картинки першим рядком, далі текст (якщо є) і час
            if (!text.isEmpty()) {
                Font f = UIManager.getFont("Label.font").deriveFont(13.5f);
                b.add(orDots(BuildShare.sized(BuildShare.body(text, f, white ? Color.WHITE : LookTheme.palette().text), UIScale.scale(220)), own, mine, white), "cell 0 1");
            }
            b.add(foot(own, at, mine, false, id), "cell 0 2, " + (mine ? "alignx right, growx 0" : "alignx left, growx 0"));
            return b;
        }
        if (bare) {
            for (JComponent c : ShareCards.cards(text)) b.add(c, mine ? "alignx right, growx 0" : "alignx left, growx 0");
            b.add(stamp(at, mine, true, id), mine ? "alignx right, growx 0" : "alignx left, growx 0");
            return b;
        }
        if (ShareCards.has(text) || Emoji.has(text) || ChatLinks.has(text)) { // 23.12.2026: і просте посилання клікабельне
            // 18.12.2026: кольорові емодзі і картка збірки
            Font f = UIManager.getFont("Label.font").deriveFont(13.5f);
            boolean card = ShareCards.has(text);
            FontMetrics fm = b.getFontMetrics(f);
            int w = 0;
            for (String line : BuildShare.plain(text).split("\n", -1)) w = Math.max(w, DockTabs.wide(fm, line) + fm.getHeight() / 2);
            w = card ? bubbleW() : Math.max(UIScale.scale(40), Math.min(bubbleW(), w + 8));
            b.add(orDots(BuildShare.sized(BuildShare.body(text, f, white ? Color.WHITE : LookTheme.palette().text), w), own, mine || card, white));
            b.add(foot(own, at, mine, false, id), mine ? "alignx right, growx 0" : "alignx left, growx 0");
            return b;
        }
        JTextArea t = KidUi.said(text, 13.5f, false); // слова гравця як є: LookUi.body вирізав «<...>»
        t.setFont(UIManager.getFont("Label.font").deriveFont(13.5f));
        t.setForeground(white ? Color.WHITE : LookTheme.palette().text);
        // ширина за найдовшим рядком, але не ширше BUBBLE_W; висота під перенос на цю ширину одразу
        FontMetrics fm = t.getFontMetrics(t.getFont());
        int w = 0;
        for (String line : t.getText().split("\n", -1)) w = Math.max(w, DockTabs.wide(fm, line)); // із запасом: при масштабі 125% літери ширші
        w = Math.max(UIScale.scale(40), Math.min(bubbleW(), w + 4));
        t.setSize(w, Short.MAX_VALUE);
        t.setPreferredSize(new Dimension(w, t.getPreferredSize().height));
        b.add(orDots(t, own, mine, white));
        b.add(foot(own, at, mine, false, id), mine ? "alignx right, growx 0" : "alignx left, growx 0");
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
        say(input.getText().trim(), new ArrayList<java.io.File>(box.pics), true);
    }

    /** Позначка збірки ({@link BuildShare}) чи наліпка: поле залишається як було. */
    private void sendText(final String text) {
        say(text, new ArrayList<java.io.File>(), false);
    }

    /**
     * Поле вільне одразу, повідомлення вже в розмові, а сервер відповідає у фоні ({@link Outbox}). 21.12.2026: кожна
     * картинка окремим повідомленням, текст іде разом з першою.
     */
    private void say(String text, List<java.io.File> pics, boolean fromInput) {
        final Outbox o = text.isEmpty() && pics.isEmpty() ? null : out();
        if (o == null) return;
        final String nick = current;
        if (pics.isEmpty()) o.add(text, lastId, null);
        for (int i = 0; i < pics.size(); i++) o.add(i == 0 ? text : "", lastId, pics.get(i));
        // розмова одразу піднімається вгору списку, не чекаючи наступного оновлення друзів
        State st = Friends.state();
        if (st != null) for (Friend f : all(st)) if (f.nick.equalsIgnoreCase(nick)) {
            f.last = Math.max(f.last, com.gummer.launcher.account.Community.clock());
            f.lastText = pics.size() > 1 ? "" : text; // 23.12.2026: час у списку був уже новий, а текст ще попереднього повідомлення
            f.lastPic = !pics.isEmpty();
            f.lastMine = true;
            f.lastSeen = false;
        }
        if (fromInput) {
            input.setText("");
            EmojiText.forget(input);
            ChatPics.draft("dm." + nick, "");
            box.clearPics();
        }
        below = 0;
        tail();
        relayout(true);
        oops();
        rebuildFriends();
        input.requestFocusInWindow();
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
