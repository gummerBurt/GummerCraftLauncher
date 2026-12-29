/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.Party;
import com.gummer.launcher.account.PlayingNow;
import com.gummer.launcher.account.Plus;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.WrapRow;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 20.12.2026: «Приватне лоббі» (до 22.12.2026 «Грати разом»), до 8 друзів. Гравці плитками, під ними гра, яку вибрав
 * лідер, «Можу грати» і одна велика кнопка, що веде далі: встановити збірку, відкрити світ, зайти у світ чи на сервер.
 * Нижче чат лоббі. 22.12.2026 (гаммер: «в ідеалі щоб їх було кілька - може я хочу з різними гравцями різні паті»): лоббі до
 * п'яти одночасно, спершу їх список, «Назад» у заголовку повертає до нього. Одне лоббі відкривається одразу.
 */
final class PartyView extends DockView {

    /** Останні побачені повідомлення чату: «лоббі:номер,лоббі:номер». */
    static final String PREF_SEEN = "community.partySeen";

    private final CardLayout cards = new CardLayout();
    private final JPanel pages = new JPanel(cards);
    private final DockFlow lobby = new DockFlow(290, 8, 12);
    private final DockFlow people = new DockFlow(68, 4, 10);
    private final JPanel game = new JPanel(new BorderLayout()), acts = new JPanel(new BorderLayout());
    private final JLabel title = DockUi.plain("", 13.5f, true, LookTheme.palette().text);
    private final CommunityDock.Rows lines = new CommunityDock.Rows();
    private final JScrollPane scroll = scroll(lines);
    /** 23.12.2026: переписка за трьома крапками, доки не прийшла; з'являється одразу внизу. */
    private final DotsGate gate = new DotsGate(scroll);
    private boolean firstLines;
    /** Під яку ширину зібрано рядки переписки. */
    private int builtW;
    private final ChatInput input = new ChatInput(tr("community.party.say"), CommunityDock.CHAT_LEN, this::say, this::sayTag).images(); // 21.12.2026: і картинки
    /** 22.12.2026: «Sonya пише…» над полем вводу. */
    private final JLabel typing = DockUi.plain(" ", 11.5f, false, LookTheme.palette().accentText);
    private final Timer typingTick = new Timer(1000, e -> typing());
    private final Runnable typingListener = () -> SwingUtilities.invokeLater(this::typing);
    /** Що я вже сказав серверу про збірку паті: номер гри і чи вона є. */
    private String haveSent = "";
    private final List<Party.Line> chat = new ArrayList<Party.Line>();
    private String shown, lobbyShown, chatId = "";
    /** Відкрите лоббі (порожньо: список) і те, яке треба відкрити, щойно воно прийде зі станом. */
    private String open = "", wanted;
    /** Лоббі, для якого гравець пішов обирати збірку в спільноту. */
    private static String gameFor;
    private final HeadButton make = new HeadButton(() -> act(Party::create, p -> enter(p.id)));
    private final JButton edit = new DockUi.Round(new FunIcon(FunIcon.Kind.PENCIL, 15), 26, null, tr("community.party.rename"), null, this::rename);
    /** 22.12.2026 (гаммер: «Нашо там ТАКА велика довга кнопка "призначити час"»): годинник біля назви, доки часу немає. */
    private final JButton plan = new DockUi.Round(new FunIcon(FunIcon.Kind.CLOCK, 16), 26, null, tr("community.plan.make"), null, () -> {
        Party p = party();
        if (p != null) planDialog(p);
    });
    private boolean active, loading, busy;
    /** 23.12.2026: чи є на сервері старші рядки; {@code history}: гравець їх гортає, тож верх списку не обрізати. */
    private boolean more, history, loadingOlder;
    /** Дані збірки лідера (номер і моди), щоб знати, чи вона в мене вже є. */
    private Community.Share share;
    private String shareId = "";

    PartyView() {
        setBorder(sheet());
        make.set(FunIcon.Kind.PARTY, tr("community.party.create"));
        pages.setOpaque(false);
        JScrollPane all = scroll(lobby);
        all.setBorder(new EmptyBorder(10, 0, 0, 0));
        pages.add(all, "lobby");

        JPanel top = new JPanel(Mig.of("insets 0, wrap 1, gap 0 8, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
        top.setOpaque(false);
        JPanel head = new JPanel(Mig.of("insets 6 14 0 8, gap 6 0, fillx, hidemode 3", "[pref:pref:,shrink 100][][][grow][][]", "[26!]"));
        head.setOpaque(false);
        head.add(title, "wmin 0");
        head.add(edit, "cell 1 0"); // місця сталі: схований годинник зсував «Вийти з лоббі» вліво
        head.add(plan, "cell 2 0");
        head.add(new JLabel(), "cell 3 0");
        JButton leave = CommunityDock.flat(new JButton(tr("community.party.leave")));
        leave.setFont(leave.getFont().deriveFont(12f));
        leave.setForeground(LookTheme.palette().text2);
        leave.setMargin(new Insets(2, 6, 2, 2));
        leave.addActionListener(e -> {
            if (JOptionPane.showConfirmDialog(window(), tr("community.party.leaveAsk"), tr("community.party.leave"),
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
            final Party p = party();
            if (p != null) act(() -> {
                p.leave();
                ChatPics.draft("party:" + p.id, "");
                return null;
            }, r -> goBack());
        });
        head.add(leave, "cell 4 0");
        final DockUi.Round[] etc = new DockUi.Round[1]; // 25.12.2026: переклад чату лоббі, як у меню особистого діалогу
        etc[0] = new DockUi.Round(MessagesPanel.dots(), 26, null, tr("friends.msg.more"), null, () -> {
            Party p = party();
            if (p == null) return;
            JPopupMenu m = DockUi.menu();
            PrivateSay.alwaysItem(m, "party:" + p.id, true, on -> {
                if (!on) {
                    List<String> was = new ArrayList<String>();
                    for (Party.Line l : chat) was.add(ShareCards.words(l.text));
                    com.gummer.launcher.look.Say.forget(was);
                }
                showChat(false);
            });
            DockUi.showInside(m, etc[0], etc[0].getWidth() - m.getPreferredSize().width, etc[0].getHeight() + 2);
        });
        head.add(etc[0], "cell 5 0");
        top.add(head);
        top.add(people);
        game.setOpaque(false);
        game.setBorder(new EmptyBorder(0, 12, 0, 12));
        top.add(game);
        acts.setOpaque(false);
        acts.setBorder(new EmptyBorder(0, 12, 0, 12));
        top.add(acts);

        scroll.getVerticalScrollBar().addAdjustmentListener(e -> {
            if (atTop()) SwingUtilities.invokeLater(this::loadOlder);
        });
        JPanel room = new JPanel(new BorderLayout(0, 8));
        room.setOpaque(false);
        room.add(top, BorderLayout.NORTH);
        room.add(gate, BorderLayout.CENTER);
        gate.opened = () -> layoutLines(true);
        JPanel south = new JPanel(new BorderLayout(6, 0));
        south.setOpaque(false);
        south.setBorder(new EmptyBorder(0, 12, 12, 12));
        south.add(input, BorderLayout.CENTER);
        input.picLine.setBorder(new EmptyBorder(0, 4, 4, 0));
        south.add(input.picLine, BorderLayout.NORTH);
        typing.setBorder(new EmptyBorder(3, 6, 0, 0));
        south.add(typing, BorderLayout.SOUTH);
        input.area.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                if (input.area.isFocusOwner()) Plus.iType(null, chatId);
                draft();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                draft();
            }

            /** 21.12.2026: чернетка чату живе і після закриття лаунчера, у кожного лоббі своя. */
            private void draft() {
                if (!chatId.isEmpty()) ChatPics.draft("party:" + chatId, input.area.getText());
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        });
        JPanel low = new JPanel(new BorderLayout());
        low.setOpaque(false);
        low.add(new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 18), 38, LookTheme.palette().accent, tr("community.send"), null, this::say), BorderLayout.SOUTH);
        south.add(low, BorderLayout.EAST);
        room.add(south, BorderLayout.SOUTH);
        pages.add(room, "room");
        add(pages, BorderLayout.CENTER);
        gameBar.setOpaque(false);
        gameBar.setBorder(new EmptyBorder(2, 12, 8, 12));
        gameBar.setVisible(false);
        add(gameBar, BorderLayout.NORTH);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Plus.addTypingListener(typingListener);
    }

    @Override
    public void removeNotify() {
        Plus.removeTypingListener(typingListener);
        typingTick.stop();
        super.removeNotify();
    }

    private void typing() {
        List<String> who = party() == null ? new ArrayList<String>() : Plus.typingInParty(open);
        typing.setText(who.isEmpty() ? " " : who.size() == 1 ? tr("community.party.typing", who.get(0)) : tr("community.party.typingMany", who.size()));
        if (who.isEmpty()) typingTick.stop();
        else if (!typingTick.isRunning()) typingTick.start();
    }

    // ------------------------------------------------------------------ оверлей: мод для гри разом у запущеній збірці

    /*
     * 21.12.2026 (гаммер: «Грати разом в оверлеї нехай показує якшо на цій збірці вже є мод для гри разом (якщо нема - то
     * грати разом в оверлеї перекине гравця на установку потрібного моду і перезапустить збірку)»). Лише в оверлеї, над
     * паті: картка про збірку, що зараз запущена. Збірки GummerCraft і StalDayZ грають разом на сервері, там картки немає.
     */
    private final JPanel gameBar = new JPanel(new BorderLayout());
    private long gameBarPid;

    private void gameBar() {
        final com.gummer.launcher.util.RunningGame g = GameOverlay.game();
        if (g == null || g.instance == null || window() == null || window() != GameOverlay.window()) {
            gameBar.setVisible(false);
            gameBarPid = 0;
            return;
        }
        if (gameBarPid == g.pid && gameBar.isVisible()) return; // мод під час гри не з'являється, перевіряти раз
        gameBarPid = g.pid;
        final Instance in = g.instance;
        CommunityDock.background(() -> {
            FriendPlay.Availability a = FriendPlay.availability(in);
            if (a == FriendPlay.Availability.LOCKED) return 3;
            if (!FriendPlay.playable(in)) return 2;
            if (com.gummer.launcher.lan.FriendNet.armed(in)) return 6; // 27.12.2026: світ відкривається без перезапуску гри
            if (FriendPlay.hasFriendMod(in)) return 1;
            // 21.12.2026 (перевірка на 26.4): мода під цю версію може ще не бути ні на Modrinth, ні на CurseForge, і тоді
            // гра закривалась даремно, а встановлення падало з «Запрошення не надіслано». Спершу пошук, потім кнопка
            return FriendPlay.netModExists(in) ? 0 : FriendPlay.netModOff(in) ? 5 : 4;
        }, state -> showGameBar(g, state), ex -> gameBar.setVisible(false));
    }

    /**
     * state: 0 збірку ще не налаштовано, 1 готова, 2 ваніль без модлоадера, 3 збірка сервера (картки немає), 4 мода під цю
     * версію немає, 5 мод вимкнено, 6 світ можна відкрити одразу, 7 його попрошено відкрити.
     */
    private void showGameBar(com.gummer.launcher.util.RunningGame g, int state) {
        gameBar.removeAll();
        if (state == 3 || GameOverlay.game() != g) {
            gameBar.setVisible(false);
            gameBarPid = state == 3 ? g.pid : 0;
            return;
        }
        LookTheme.Palette pal = LookTheme.palette();
        DockUi.Box c = new DockUi.Box(Mig.of("insets 10 12 10 12, gap 10 0, fillx, hidemode 3", "[][0:0:,grow,fill]", "[]0[]"),
                DockUi.alpha(Color.WHITE, 16), 18, null);
        String key = state == 1 ? "overlay.party.has" : state == 2 ? "overlay.party.vanilla" : state == 4 ? "overlay.party.noMod" : state == 5 ? "overlay.party.off"
                : state == 6 ? "overlay.party.ready" : state == 7 ? "overlay.party.opening" : "overlay.party.none";
        c.add(FunIcon.label(state == 1 || state == 7 ? FunIcon.Kind.CHECK : state == 0 || state == 6 ? FunIcon.Kind.PARTY : FunIcon.Kind.CONFUSED, 30), "spany 2");
        c.add(DockUi.plain(tr(key, g.title), 13f, true, pal.text), "wmin 0, wrap");
        JTextArea sub = new JTextArea(tr(key + "Sub"));
        sub.setLineWrap(true);
        sub.setWrapStyleWord(true);
        sub.setEditable(false);
        sub.setFocusable(false);
        sub.setOpaque(false);
        sub.setFont(UIManager.getFont("Label.font").deriveFont(12f));
        sub.setForeground(pal.text3);
        c.add(sub, "wmin 0, wrap");
        if (state == 0) {
            JButton go = primary(FunIcon.Kind.PARTY, tr("overlay.party.install"), () -> GameOverlay.restartWithFriendMod(g));
            c.add(go, "skip 1, gaptop 8, h 34!, wmin 0");
        }
        if (state == 6) {
            c.add(primary(FunIcon.Kind.GLOBE, tr("overlay.party.open"), () -> {
                if (com.gummer.launcher.lan.LanAgent.openNow(g.instance)) showGameBar(g, 7);
                else Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.joinManualTitle"), tr("notify.joinManual"), null);
            }), "skip 1, gaptop 8, h 34!, wmin 0");
        }
        gameBar.add(c, BorderLayout.CENTER);
        gameBar.setVisible(true);
        revalidate();
        repaint();
    }

    /** Лічильник на смузі: скільки кличуть; -1 крапка, бо в чаті паті нове. */
    static int news() {
        Friends.State s = Friends.state();
        if (s == null) return 0;
        if (!s.partyIn.isEmpty()) return s.partyIn.size();
        for (Party p : s.parties) if (p.last > seen(p.id)) return -1;
        return 0;
    }

    private static long seen(String pid) {
        for (String x : LauncherPrefs.getString(PREF_SEEN, "").split(",")) {
            if (!x.startsWith(pid + ":")) continue;
            try {
                return Long.parseLong(x.substring(pid.length() + 1));
            } catch (NumberFormatException e) {
                return 0;
            }
        }
        return 0;
    }

    /** Лоббі, що зараз відкрите, або null. */
    private Party party() {
        Friends.State s = Friends.state();
        return s == null ? null : s.party(open);
    }

    // ------------------------------------------------------------------ список і одне лоббі (22.12.2026)

    /** Відкрити лоббі {@code pid} (сповіщення, прийняте запрошення): щойно воно є в стані. */
    static void open(String pid) {
        PartyView v = (PartyView) CommunityDock.openView(CommunityDock.Section.PARTY); // 28.12.2026: «останній» міг бути з оверлею минулої гри
        if (v != null && pid != null) v.enter(pid);
    }

    private void enter(String pid) {
        wanted = pid;
        refresh();
    }

    /** Назва лоббі: своя, інакше ніки тих, хто в ньому зі мною. */
    static String title(Party p) {
        if (!p.name.isEmpty()) return p.name;
        StringBuilder sb = new StringBuilder();
        for (Party.Member m : p.members) if (!m.me) sb.append(sb.length() == 0 ? "" : ", ").append(m.nick);
        return sb.length() == 0 ? tr("community.party.alone") : sb.toString();
    }

    @Override
    boolean compactHead() {
        return true; // 22.12.2026 (гаммер: «"Грати разом" має світліший бекграунд ніж все інще»): рівне тло, як у решти
    }

    @Override
    HeadButton headAction() {
        return make;
    }

    @Override
    boolean canBack() {
        return !open.isEmpty();
    }

    /** «Створити лоббі» видно і в самому лоббі: інакше про друге лоббі ніхто не здогадається. */
    @Override
    boolean listShown() {
        return true;
    }

    @Override
    void goBack() {
        open = "";
        wanted = null;
        refresh();
        headChanged.run();
    }

    private void rename() {
        final Party p = party();
        if (p == null) return;
        JTextField f = AccountUi.field(new JTextField(p.name, 22), tr("community.party.nameHint"));
        ((javax.swing.text.AbstractDocument) f.getDocument()).setDocumentFilter(new CommunityDock.Limit(40));
        SwingUtilities.invokeLater(f::requestFocusInWindow);
        if (JOptionPane.showConfirmDialog(window(), f, tr("community.party.rename"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;
        final String t = f.getText().trim();
        if (!t.equals(p.name)) act(() -> p.rename(t));
    }

    @Override
    void opened() {
        active = true;
        only();
        gameBar();
        refresh();
        if (!chat.isEmpty() && scroll.getWidth() > 0 && builtW != scroll.getWidth()) showChat(true); // прочитано наперед, коли ширини ще не було
        gate.settle();
    }

    /** Лоббі одне: одразу воно, а не список з одного рядка. */
    private void only() {
        Friends.State s = Friends.state();
        if (open.isEmpty() && wanted == null && s != null && s.parties.size() == 1 && s.partyIn.isEmpty()) open = s.parties.get(0).id;
    }

    @Override
    void prewarm() {
        only();
        refresh();
        if (!chatId.isEmpty() && chat.isEmpty() && !loading) loadLines();
    }

    @Override
    void closed() {
        active = false;
    }

    @Override
    void rewidth() {
        shown = null;
        showChat(false);
        refresh();
    }

    @Override
    void refresh() {
        Friends.State s = Friends.state();
        boolean in = ServerAccount.saved() != null && s != null;
        if (in && wanted != null && s.party(wanted) != null) {
            open = wanted;
            wanted = null;
        }
        Party p = in ? s.party(open) : null;
        make.on(in && !s.parties.isEmpty());
        if (p == null) {
            if (!open.isEmpty()) open = ""; // вийшов, прибрали чи лоббі розпалось
            lobby(s);
            headChanged.run();
            return;
        }
        if (!p.id.equals(chatId)) {
            chatId = ""; // текст змінюємо самі: чернетку іншого лоббі не чіпати
            input.area.setText(ChatPics.draft("party:" + p.id));
            input.clearPics();
            chatId = p.id;
            chat.clear();
            more = history = loadingOlder = false;
            lines.removeAll();
            lines.repaint();
            loading = false;
            shown = null;
            firstLines = p.last > 0;
            if (firstLines) gate.hold(() -> !firstLines);
        }
        cards.show(pages, "room");
        headChanged.run();
        room(p, s);
        if (active && p.last > lastLine() && !loading) loadLines();
        else seenAll();
        // не надіслане минулого разу в лоббі, де ще ніхто не писав
        if (p.last == 0 && chat.isEmpty() && going.isEmpty() && !out(p).items().isEmpty()) showChat(true);
    }

    // ------------------------------------------------------------------ список лоббі

    private void lobby(Friends.State s) {
        cards.show(pages, "lobby");
        shown = null;
        StringBuilder key = new StringBuilder();
        List<Component> rows = new ArrayList<Component>();
        if (ServerAccount.saved() == null) {
            key.append("login");
            rows.add(DockFlow.full(login(FunIcon.Kind.PARTY, tr("community.party.login"))));
        } else {
            if (s != null) for (Party.Call c : s.partyIn) {
                key.append(c.id).append(c.count).append(c.game == null ? "" : c.game.title).append(';');
                rows.add(new CallCard(c));
            }
            if (s != null) for (Party p : s.parties) {
                key.append(p.id).append(title(p)).append(p.last > seen(p.id)).append(p.game == null ? "" : gameText(p.game));
                for (Party.Member m : p.members) key.append(m.nick).append(m.online).append(m.avatar);
                if (p.plan != null) key.append(p.plan.at);
                rows.add(new RoomRow(p));
            }
            if (s == null || s.parties.isEmpty()) {
                key.append("new");
                rows.add(DockFlow.full(empty(FunIcon.Kind.PARTY, tr("community.party.empty"),
                        primary(FunIcon.Kind.PARTY, tr("community.party.create"), () -> act(Party::create, p -> enter(p.id))))));
            }
        }
        if (key.toString().equals(lobbyShown)) return;
        lobbyShown = key.toString();
        lobby.show(rows);
        lobby.revalidate();
        lobby.repaint();
    }

    /** Одне моє лоббі в списку: обличчя, назва, гра і хто зараз у мережі. */
    private final class RoomRow extends DockUi.Box {
        RoomRow(final Party p) {
            super(new BorderLayout(), DockUi.alpha(Color.WHITE, 16), 18, null);
            LookTheme.Palette pal = LookTheme.palette();
            DockUi.Row r = new DockUi.Row(Mig.of("insets 11 14 11 14, gap 12 0, fillx, hidemode 3", "[][0:0:,grow,fill][]", "[]0[]"), () -> enter(p.id));
            List<Party.Member> who = new ArrayList<Party.Member>();
            int on = 0;
            for (Party.Member m : p.members) {
                if (!m.me) who.add(m);
                if (m.online) on++;
            }
            if (who.isEmpty() && p.me() != null) who.add(p.me());
            r.add(new JLabel(new Faces(who)), "spany 2");
            JLabel n = DockUi.plain(title(p), 14f, true, pal.text);
            r.setToolTipText(title(p));
            r.add(n, "wmin 0");
            boolean fresh = p.last > seen(p.id);
            r.add(DockUi.plain(fresh ? "●" : "›", fresh ? 12f : 18f, false, fresh ? pal.accentText : pal.text3), "spany 2, wrap");
            StringBuilder sub = new StringBuilder(p.game == null ? tr("community.party.noGame") : gameText(p.game));
            sub.append(" · ").append(tr("community.party.on", on, p.members.size()));
            if (p.plan != null && p.plan.at > System.currentTimeMillis() / 1000L) sub.append(" · ").append(day(p.plan.at));
            JLabel l = DockUi.plain(sub.toString(), 12f, false, pal.text2);
            r.add(l, "wmin 0");
            add(r);
        }
    }

    /** До трьох облич внапуск. */
    private static final class Faces implements Icon {
        private static final int SIZE = 34, STEP = 20;
        private final List<Icon> faces = new ArrayList<Icon>();

        Faces(List<Party.Member> who) {
            for (Party.Member m : who.subList(0, Math.min(3, who.size()))) faces.add(new AccountUi.Avatar(m.nick, SIZE, null, !m.online, m.uuid, m.avatar));
        }

        @Override
        public void paintIcon(Component c, Graphics g, int x, int y) {
            for (int i = faces.size() - 1; i >= 0; i--) faces.get(i).paintIcon(c, g, x + i * STEP, y);
        }

        @Override
        public int getIconWidth() {
            return SIZE + STEP * Math.max(0, faces.size() - 1);
        }

        @Override
        public int getIconHeight() {
            return SIZE;
        }
    }

    /** «Sonya запрошує в лоббі»: прийти чи відмовитись. */
    private final class CallCard extends DockUi.Box {
        CallCard(final Party.Call c) {
            super(Mig.of("insets 12 14 12 14, gap 10 4, fillx", "[][0:0:,grow,fill]", "[]0[]8[]"), DockUi.alpha(LookTheme.palette().accentText, 34), 18, null);
            LookTheme.Palette p = LookTheme.palette();
            add(FunIcon.label(FunIcon.Kind.PARTY, 36), "spany 2, aligny top");
            add(DockUi.plain(tr("community.party.call", c.from), 13.5f, true, p.text), "wrap, wmin 0");
            add(DockUi.plain(c.game == null ? tr("community.party.callCount", c.count) : tr("community.party.callGame", gameText(c.game), c.count), 12f, false, p.text2), "wrap, wmin 0");
            JButton yes = LookUi.primary(new JButton(tr("community.party.join"))), no = LookUi.secondary(new JButton(tr("community.party.no")));
            yes.addActionListener(e -> act(() -> Party.answer(c.id, true), x -> enter(c.id)));
            no.addActionListener(e -> act(() -> Party.answer(c.id, false)));
            add(yes, "skip 1, split 2, h 32!");
            add(no, "h 32!");
        }
    }

    /** Дія на сервері, поки одна не закінчилась, друга не починається; стан прийде сам, перемальовуємо одразу. */
    private <T> void act(Callable<T> work) {
        act(work, null);
    }

    private <T> void act(Callable<T> work, final java.util.function.Consumer<T> ok) {
        if (busy || !CommunityDock.needLogin()) return;
        busy = true;
        CommunityDock.background(work, r -> {
            busy = false;
            Friends.refreshNow();
            if (ok != null) ok.accept(r);
        }, ex -> {
            busy = false;
            CommunityDock.toastError(ex);
            Friends.refreshNow();
        });
    }

    // ------------------------------------------------------------------ паті

    static String gameText(Party.Game g) {
        if ("main".equals(g.kind)) return g.ver.isEmpty() ? "Main" : "Main " + g.ver;
        if ("staldayz".equals(g.kind)) return "StalDayZ";
        return g.title;
    }

    private void room(Party p, Friends.State s) {
        loadShare(p.game);
        StringBuilder key = new StringBuilder(p.id).append(p.name).append('|').append(p.invited).append('|').append(share != null);
        if (p.game != null) key.append('|').append(p.game.kind).append(p.game.title).append(p.game.ver).append(p.game.share).append(p.game.pub).append(mine(p.game) != null);
        for (Party.Member m : p.members) {
            key.append('|').append(m.nick).append(m.online).append(m.ready).append(m.leader).append(m.avatar)
                    .append(m.playing == null ? "" : m.playing.title).append(m.world == null ? "" : m.world.address);
        }
        key.append(Friends.myPlaying() != null).append(p.invited);
        for (Party.Member m : p.members) key.append(m.rsvp).append(',').append(m.have).append(';');
        if (p.plan != null) {
            key.append(p.plan.at);
            for (Plus.Option o : p.plan.options) key.append('/').append(o.at).append(o.votes).append(o.mine);
            key.append(System.currentTimeMillis() / 60_000); // «за 40 хв» рахується щохвилини
        }
        tellHave(p);
        if (key.toString().equals(shown)) return;
        shown = key.toString();
        lobbyShown = null;

        title.setText(title(p));
        title.setToolTipText(title(p) + ", " + tr("community.party.count", p.members.size(), p.max));
        edit.setVisible(p.iLead());
        plan.setVisible(p.iLead() && p.plan == null);
        List<Component> tiles = new ArrayList<Component>();
        for (Party.Member m : p.members) tiles.add(new Tile(p, m));
        for (String n : p.invited) tiles.add(new Tile(p, n));
        if (p.members.size() + p.invited.size() < p.max) tiles.add(new Tile(p, (String) null));
        people.show(tiles);
        people.revalidate();
        people.repaint();

        game.removeAll();
        JPanel cards = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[0:0:,grow,fill]", ""));
        cards.setOpaque(false);
        cards.add(gameCard(p));
        JComponent when = planCard(p);
        if (when != null) cards.add(when);
        game.add(cards);
        acts.removeAll();
        buttons(p);
        revalidate();
        repaint();
    }

    /** Гравець, покликаний чи вільне місце. */
    private final class Tile extends JComponent {
        private final Party.Member m;
        private final String call;
        private final Icon face;
        private boolean hover;

        Tile(Party p, Party.Member m) {
            this(p, m, null);
        }

        Tile(Party p, String invited) {
            this(p, null, invited);
        }

        private Tile(final Party p, final Party.Member m, final String call) {
            this.m = m;
            this.call = call;
            face = m == null ? new FunIcon(call == null ? FunIcon.Kind.FRIENDS : FunIcon.Kind.SEND, 26)
                    : new AccountUi.Avatar(m.nick, 42, null, !m.online, m.uuid, m.avatar);
            setPreferredSize(new Dimension(68, 78));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(m == null ? call == null ? tr("community.party.inviteTip") : tr("community.party.waiting", call)
                    : m.nick + ": " + state(m) + (p.plan == null || p.plan.at == 0 || m.rsvp < 0 ? "" : ", " + tr(m.rsvp > 0 ? "community.plan.willCome" : "community.plan.wontCome")));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hover = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover = false;
                    repaint();
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!contains(e.getPoint())) return;
                    if (m == null && call == null) pickFriends(p);
                    else menu(p, m == null ? call : m.nick, m);
                }
            });
        }

        private void menu(final Party p, final String nick, Party.Member who) {
            JPopupMenu menu = DockUi.menu();
            DockUi.item(menu, FunIcon.Kind.VIEWS, tr("community.menu.card"), () -> PlayerCard.open(window(), nick));
            if (p.iLead() && (who == null || !who.me)) {
                DockUi.separator(menu);
                if (who != null) DockUi.item(menu, FunIcon.Kind.STAR, tr("community.party.makeLeader"), () -> act(() -> p.lead(nick)));
                DockUi.item(menu, FunIcon.Kind.TRASH, tr(who == null ? "community.party.cancelCall" : "community.party.kick"), () -> act(() -> p.kick(nick)));
            }
            DockUi.showInside(menu, this, 0, getHeight() + 2);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), cx = w / 2;
            if (hover) {
                g.setColor(DockUi.alpha(Color.WHITE, 18));
                g.fillRoundRect(0, 0, w, getHeight(), 16, 16);
            }
            if (m == null) com.gummer.launcher.look.Edge.pill(g, cx - 21, 6, 42, 42, 14, DockUi.alpha(Color.WHITE, 14), p.line);
            face.paintIcon(this, g, cx - face.getIconWidth() / 2, 27 - face.getIconHeight() / 2);
            if (m != null && m.leader) new FunIcon(FunIcon.Kind.STAR, 17).paintIcon(this, g, cx - 30, 0);
            if (m != null && m.ready) new FunIcon(FunIcon.Kind.CHECK, 18).paintIcon(this, g, cx + 12, 33);
            String t = m != null ? m.nick : call != null ? call : tr("community.party.invite");
            g.setFont(Fonts.derive(UIManager.getFont("Label.font"), m != null && m.me ? Font.BOLD : Font.PLAIN, 11.5f));
            FontMetrics fm = g.getFontMetrics();
            while (t.length() > 2 && fm.stringWidth(t) > w - 4) t = t.substring(0, t.endsWith("…") ? t.length() - 2 : t.length() - 1) + "…";
            g.setColor(m != null && m.online ? p.text : p.text3);
            g.drawString(t, cx - fm.stringWidth(t) / 2, 66);
            g.dispose();
        }
    }

    private static String state(Party.Member m) {
        if (!m.online) return FriendsPanel.offlineSince(m.lastSeen);
        if (m.world != null) return tr("community.party.worldOpen");
        if (m.playing != null) return FriendJoinFlow.playingText(m.playing);
        return tr(m.ready ? "community.party.isReady" : "community.party.notReady");
    }

    private JComponent gameCard(final Party p) {
        LookTheme.Palette pal = LookTheme.palette();
        DockUi.Box c = new DockUi.Box(Mig.of("insets 10 12 10 12, gap 10 0, fillx", "[][0:0:,grow,fill][]", "[]0[]"), DockUi.alpha(Color.WHITE, 16), 18, null);
        Party.Game g = p.game;
        boolean server = g != null && ("main".equals(g.kind) || "staldayz".equals(g.kind));
        c.add(FunIcon.label(g == null ? FunIcon.Kind.CONFUSED : server ? FunIcon.Kind.GLOBE : FunIcon.Kind.BOX, 32), "spany 2");
        String head = g == null ? tr("community.party.noGame") : gameText(g);
        Party.Member boss = p.leader();
        String sub = g == null ? p.iLead() ? tr("community.party.pickHint") : tr("community.party.pickWait", boss == null ? "" : boss.nick)
                : server ? tr("community.party.onServer") : HubView.version(g.loader, g.mc);
        JLabel h = DockUi.plain(head, 14f, true, pal.text);
        h.setToolTipText(head);
        c.add(h, "wmin 0" + (p.iLead() ? "" : ", wrap"));
        if (p.iLead()) {
            final JButton b = LookUi.secondary(new JButton(tr(g == null ? "community.party.pick" : "community.party.change")));
            b.setFont(b.getFont().deriveFont(12f));
            b.setMargin(new Insets(4, 10, 4, 10));
            b.addActionListener(e -> pickGame(p, b));
            c.add(b, "spany 2, wrap");
        }
        c.add(DockUi.plain(sub, 12f, false, pal.text3), "wmin 0" + (g != null && !server ? ", wrap" : ""));
        if (g != null && !server && p.members.size() > 1) {
            int has = 0;
            for (Party.Member m : p.members) if (m.have >= 100) has++;
            c.add(DockUi.plain(tr("community.party.have", has, p.members.size()), 12f, false, has == p.members.size() ? AccountUi.ONLINE : pal.text2), "skip 1, spanx 2, wmin 0");
        }
        return c;
    }

    /** Чи є в мене збірка паті: решта бачить, на кого ще чекати. */
    private void tellHave(final Party p) {
        if (p.game == null || "own".equals(p.game.kind) && share == null) return;
        if ("main".equals(p.game.kind) || "staldayz".equals(p.game.kind)) return;
        final boolean yes = mine(p.game) != null;
        String k = p.id + '|' + p.game.share + p.game.pub + '|' + yes;
        if (k.equals(haveSent)) return;
        haveSent = k;
        CommunityDock.background(() -> {
            Plus.have(p, yes);
            return null;
        }, r -> {
        }, ex -> haveSent = "");
    }

    // ------------------------------------------------------------------ вечір гри

    /*
     * 22.12.2026 (гаммер вибрав: «Вечір гри»): лідер призначає день і час або дає кілька варіантів, решта голосує; коли
     * час обрано, кожен каже, чи буде. За 15 хв лаунчер нагадає (FriendNotices).
     */
    private JComponent planCard(final Party p) {
        LookTheme.Palette pal = LookTheme.palette();
        if (p.plan == null) return null;
        DockUi.Box c = new DockUi.Box(Mig.of("insets 10 12 10 12, gap 10 3, fillx", "[shrink 0][0:400:,grow,fill][shrink 0]", ""), DockUi.alpha(pal.accentText, 30), 18, null);
        c.add(FunIcon.label(FunIcon.Kind.CLOCK, 30), "spany 2, aligny top");
        if (p.plan.at > 0) {
            c.add(DockUi.plain(day(p.plan.at), 14f, true, pal.text), "wmin 0");
        } else c.add(DockUi.plain(tr("community.plan.when"), 14f, true, pal.text), "wmin 0");
        if (p.iLead()) {
            final DockUi.Round[] r = new DockUi.Round[1];
            r[0] = new DockUi.Round(new FunIcon(FunIcon.Kind.PENCIL, 16), 28, null, tr("community.plan.change"), null, () -> {
                JPopupMenu m = DockUi.menu();
                DockUi.item(m, FunIcon.Kind.PENCIL, tr("community.plan.change"), () -> planDialog(p));
                DockUi.item(m, FunIcon.Kind.TRASH, tr("community.plan.cancel"), () -> act(() -> Plus.plan(p, new ArrayList<Long>())));
                DockUi.showInside(m, r[0], 0, r[0].getHeight() + 2);
            });
            c.add(r[0], "alignx right, wrap");
        } else c.add(new JLabel(), "wrap");
        if (p.plan.at > 0) {
            int yes = 0;
            StringBuilder no = new StringBuilder();
            for (Party.Member m : p.members) {
                if (m.rsvp > 0) yes++;
                else if (m.rsvp == 0) no.append(no.length() == 0 ? "" : ", ").append(m.nick);
            }
            String line = tr("community.plan.coming", yes, p.members.size());
            if (no.length() > 0) line += " · " + tr("community.plan.not", no);
            c.add(DockUi.plain(line, 12f, false, pal.text2), "spanx 2, wmin 0, wrap");
            final Party.Member me = p.me();
            if (me != null) {
                JButton come = me.rsvp > 0 ? LookUi.primary(new JButton(tr("community.plan.yes"))) : LookUi.secondary(new JButton(tr("community.plan.yes")));
                JButton skip = LookUi.secondary(new JButton(tr("community.plan.no")));
                if (me.rsvp == 0) skip.setForeground(pal.danger);
                come.addActionListener(e -> act(() -> Plus.come(p, true)));
                skip.addActionListener(e -> act(() -> Plus.come(p, false)));
                c.add(new AdaptRow(null, 32, come, skip).even(), "spanx 3, growx, gaptop 4");
            }
        } else {
            c.add(DockUi.plain(tr(p.iLead() ? "community.plan.pickHint" : "community.plan.voteHint"), 12f, false, pal.text2), "spanx 2, wmin 0, wrap");
            for (int i = 0; i < p.plan.options.size(); i++) {
                final int n = i;
                final Plus.Option o = p.plan.options.get(i);
                JButton v = o.mine ? LookUi.primary(new JButton(day(o.at) + " · " + o.votes)) : LookUi.secondary(new JButton(day(o.at) + " · " + o.votes));
                v.setToolTipText(tr("community.plan.votes", o.votes));
                v.setFont(v.getFont().deriveFont(12.5f));
                v.addActionListener(e -> act(() -> Plus.vote(p, n, !o.mine)));
                c.add(v, "skip 1, " + (p.iLead() ? "" : "spanx 2, ") + "h 30!, growx, wmin 0" + (p.iLead() ? "" : ", wrap"));
                if (p.iLead()) {
                    JButton pick = CommunityDock.flat(new JButton(tr("community.plan.pick")));
                    pick.setFont(pick.getFont().deriveFont(12f));
                    pick.setForeground(pal.accentText);
                    pick.addActionListener(e -> act(() -> Plus.pick(p, n)));
                    c.add(pick, "wrap");
                }
            }
        }
        return c;
    }

    /** «Сьогодні о 19:00», «Завтра о 18:30», «пт, 25.12 о 20:00». */
    static String day(long at) {
        java.util.Calendar c = java.util.Calendar.getInstance(), n = java.util.Calendar.getInstance();
        c.setTimeInMillis(at * 1000L);
        String t = new java.text.SimpleDateFormat("HH:mm").format(c.getTime());
        if (same(c, n)) return tr("community.plan.today", t);
        n.add(java.util.Calendar.DAY_OF_MONTH, 1);
        if (same(c, n)) return tr("community.plan.tomorrow", t);
        return tr("community.plan.day", new java.text.SimpleDateFormat("EE, dd.MM", com.skcraft.launcher.util.SharedLocale.getLocale()).format(c.getTime()), t);
    }

    private static boolean same(java.util.Calendar a, java.util.Calendar b) {
        return a.get(java.util.Calendar.YEAR) == b.get(java.util.Calendar.YEAR) && a.get(java.util.Calendar.DAY_OF_YEAR) == b.get(java.util.Calendar.DAY_OF_YEAR);
    }

    /** День протягом двох тижнів і година через пів години (вечір гри, «Коли відкрию світ»). */
    static final class DayHour extends JPanel {
        private final List<java.util.Calendar> days = new ArrayList<java.util.Calendar>();
        private final JComboBox<String> day, hour;

        DayHour() {
            super(Mig.of("insets 0, gap 8 0, fillx", "[0:0:,grow,fill][90!,fill]", ""));
            setOpaque(false);
            List<String> names = new ArrayList<String>();
            for (int i = 0; i < 14; i++) {
                java.util.Calendar x = java.util.Calendar.getInstance();
                x.add(java.util.Calendar.DAY_OF_MONTH, i);
                days.add(x);
                names.add(i == 0 ? tr("community.plan.d0") : i == 1 ? tr("community.plan.d1")
                        : new java.text.SimpleDateFormat("EEEE, dd.MM", com.skcraft.launcher.util.SharedLocale.getLocale()).format(x.getTime()));
            }
            day = new JComboBox<String>(names.toArray(new String[0]));
            List<String> hours = new ArrayList<String>();
            for (int m = 8 * 60; m < 24 * 60; m += 30) hours.add(String.format("%02d:%02d", m / 60, m % 60));
            hour = new JComboBox<String>(hours.toArray(new String[0]));
            hour.setSelectedItem("19:00");
            add(day, "h 34!");
            add(hour, "h 34!");
        }

        /** Обраний час, с. */
        long at() {
            java.util.Calendar x = (java.util.Calendar) days.get(day.getSelectedIndex()).clone();
            String[] t = String.valueOf(hour.getSelectedItem()).split(":");
            x.set(java.util.Calendar.HOUR_OF_DAY, Integer.parseInt(t[0]));
            x.set(java.util.Calendar.MINUTE, Integer.parseInt(t[1]));
            x.set(java.util.Calendar.SECOND, 0);
            return x.getTimeInMillis() / 1000L;
        }
    }

    private void planDialog(final Party p) {
        if (DockUi.raise(tr("community.plan.title"))) return;
        final Window owner = window();
        final JDialog d = DockUi.dialog(owner, tr("community.plan.title"), false);
        final int w = 380;
        LookTheme.Palette pal = LookTheme.palette();
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.CLOCK, tr("community.plan.title"), tr("community.plan.sub"), w));
        final List<Long> times = new ArrayList<Long>();
        final JPanel chosen = WrapRow.panel();
        final DayHour pick = new DayHour();
        final JButton add = LookUi.secondary(new JButton(tr("community.plan.add")));
        JPanel line = new JPanel(Mig.of("insets 0, gap 8 0, fillx", "[0:0:,grow,fill][]", ""));
        line.setOpaque(false);
        line.add(pick);
        line.add(add, "h 34!");
        c.add(line, "growx");
        c.add(chosen, "growx");
        final JButton ok = LookUi.primary(new JButton(tr("community.plan.make")));
        final Runnable[] draw = new Runnable[1];
        draw[0] = () -> {
            chosen.removeAll();
            for (final Long t : times) {
                JButton b = LookUi.secondary(new JButton(day(t) + "  ×"));
                b.setFont(b.getFont().deriveFont(12f));
                b.addActionListener(e -> {
                    times.remove(t);
                    draw[0].run();
                });
                chosen.add(b);
            }
            add.setEnabled(times.size() < 4);
            chosen.revalidate();
            chosen.repaint();
            if (d.isShowing()) DockUi.refit(d);
            else d.pack();
        };
        add.addActionListener(e -> {
            Long t = pick.at();
            if (t * 1000L < System.currentTimeMillis()) {
                Toasts.done(FunIcon.Kind.CLOCK, tr("community.plan.title"), tr("community.err.plan_time"));
                return;
            }
            if (!times.contains(t)) times.add(t);
            java.util.Collections.sort(times);
            draw[0].run();
        });
        c.add(DockUi.fixed(KidUi.text(tr("community.plan.many"), 12.5f, true), w));
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        ok.addActionListener(e -> {
            final List<Long> all = times.isEmpty() ? java.util.Collections.singletonList(pick.at()) : new ArrayList<Long>(times);
            ok.setEnabled(false);
            CommunityDock.background(() -> Plus.plan(p, all), r -> {
                d.dispose();
                Friends.refreshNow();
            }, ex -> {
                ok.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        c.add(DockUi.buttons(cancel, ok));
        DockUi.show(d, c, owner);
    }

    // ------------------------------------------------------------------ вибір гри

    private void pickGame(final Party p, JButton at) {
        final Launcher l = BuildShare.launcher;
        if (l == null) return;
        JPopupMenu menu = DockUi.menu();
        DockUi.item(menu, FunIcon.Kind.GLOBE, "Main", () -> act(() -> p.setGame(new Party.Game("main", "Main", "", "", "", "", "", ""))));
        DockUi.item(menu, FunIcon.Kind.GLOBE, "StalDayZ", () -> act(() -> p.setGame(new Party.Game("staldayz", "StalDayZ", "", "", "", "", "", ""))));
        DockUi.separator(menu);
        // 29.12.2026: у меню вміщалось 20 збірок, тепер вікно з пошуком по всіх, як у чаті
        DockUi.item(menu, FunIcon.Kind.BOX, tr("send.kind.build"), () -> SendThing.build(window(), tr("host.buildPick"), null, in -> setOwn(p, l, in)));
        DockUi.item(menu, FunIcon.Kind.ROCKET, tr("community.party.fromHub"), () -> {
            gameFor = p.id;
            CommunityDock.openSection(CommunityDock.Section.HUB);
        });
        DockUi.showInside(menu, at, 0, at.getHeight() + 2);
    }

    /** Своя збірка лідера: файл на сервер, і в решти лоббі з'являється «Встановити». */
    private void setOwn(final Party to, Launcher l, final Instance in) {
        FriendInvite.shareForParty(window(), l, in, tag -> {
            java.util.regex.Matcher m = Community.SHARE.matcher(tag);
            if (!m.find()) return;
            final String id = m.group(1);
            haveSent = "";
            FriendJoin.rememberInvite(id, in.getName()); // у лідера ця збірка вже є
            Friends.Playing p = PlayingNow.of(in);
            final Party.Game g = new Party.Game("own", in.getTitle(), "", p == null ? "" : p.mc, p == null ? "" : p.loader, id, "", "");
            act(() -> to.setGame(g));
        });
    }

    /** Зі сторінки публікації: грою лоббі, з якого прийшли обирати збірку, інакше нового лоббі, стає ця збірка. */
    static void playPub(final Hub.Item i) {
        if (!CommunityDock.needLogin()) return;
        Friends.State s = Friends.state();
        Party at = gameFor == null || s == null ? null : s.party(gameFor);
        gameFor = null;
        final Party p = at != null && at.iLead() ? at : null;
        CommunityDock.background(() -> (p == null ? Party.create() : p).setGame(new Party.Game("hub", i.title, "", i.mc, i.loader, "", i.id, "")), r -> {
            Friends.refreshNow();
            open(r == null ? null : r.id);
        }, CommunityDock::toastError);
    }

    // ------------------------------------------------------------------ кнопки

    private void loadShare(Party.Game g) {
        final String id = g == null ? "" : g.share;
        if (id.equals(shareId)) return;
        shareId = id;
        share = null;
        if (id.isEmpty()) return;
        CommunityDock.background(() -> Community.shareInfo(id), s -> {
            if (!id.equals(shareId)) return;
            share = s;
            refresh();
        }, ex -> {
            if (id.equals(shareId)) shareId = "?"; // не вийшло: спробувати з наступним станом
        });
    }

    /** Моя збірка для гри паті або null. */
    private Instance mine(Party.Game g) {
        Launcher l = BuildShare.launcher;
        if (l == null) return null;
        if ("hub".equals(g.kind)) return HubView.installed(l, g.pub);
        return share == null ? null : FriendInvite.installedFor(l, share.toInvite());
    }

    private void buttons(final Party p) {
        final Party.Member me = p.me();
        if (me == null) return;
        JButton ready = LookUi.secondary(new JButton(tr(me.ready ? "community.party.unready" : "community.party.ready")));
        ready.setToolTipText(tr("community.party.readyTip"));
        ready.addActionListener(e -> act(() -> p.ready(!me.ready)));
        final Party.Game g = p.game;
        JButton go = null;
        if (g != null) go = goButton(p, g);
        acts.add(go == null ? new AdaptRow(null, 36, ready) : new AdaptRow(null, 36, ready, go).even());
    }

    private JButton goButton(Party p, final Party.Game g) {
        final Launcher l = BuildShare.launcher;
        Party.Member boss = p.leader();
        final String who = boss == null ? "" : boss.nick;
        if ("main".equals(g.kind) || "staldayz".equals(g.kind)) {
            return primary(FunIcon.Kind.PLAY, tr("community.party.play"),
                    () -> FriendJoinFlow.joinServer(window(), l, who, new Friends.Playing(g.kind, g.title, g.ver, g.mc, g.loader)));
        }
        if ("own".equals(g.kind) && share == null) return wait(tr("community.loading"));
        final Instance in = mine(g);
        if (in == null) return primary(FunIcon.Kind.BOX, tr("share.install"), () -> install(g));
        if (p.iLead()) {
            return primary(FunIcon.Kind.PLAY, tr("community.party.host"), () -> host(l, in));
        }
        for (final Party.Member m : p.members) {
            if (m.me || m.world == null) continue;
            return primary(FunIcon.Kind.PLAY, tr("community.party.enter"), () -> FriendInvite.join(null, in, m.world.address));
        }
        JButton w = wait(tr("community.party.waitWorld"));
        w.setToolTipText(tr("community.party.waitWorldTip", who));
        return w;
    }

    private static JButton wait(String text) {
        JButton b = LookUi.secondary(new JButton(text));
        b.setEnabled(false);
        return b;
    }

    private void install(final Party.Game g) {
        final Launcher l = BuildShare.launcher;
        if (l == null) return;
        if ("own".equals(g.kind)) {
            if (share != null) FriendInvite.installShare(window(), l, share.toInvite(), null, in -> refresh());
            return;
        }
        CommunityDock.background(() -> Hub.info(g.pub), i -> HubView.install(window(), i.item, in -> refresh()), CommunityDock::toastError);
    }

    /** Лідер запускає збірку: світ відкриється для друзів сам, адресу паті побачить від сервера. */
    private void host(Launcher l, Instance in) {
        host(window(), l, in);
    }

    static void host(final Window owner, final Launcher l, final Instance in) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return;
        java.util.function.Consumer<Instance> launch = UiHooks.launchInstance;
        if (launch == null) return;
        if (!FriendPlay.readyForInternet(in)) {
            // збірка зі спільноти: мод для гри через інтернет ставиться тут, решта паті вже має збірку без нього, і це не заважає
            FriendInvite.prepareHost(owner, l, in, () -> host(owner, l, in));
            return;
        }
        com.gummer.launcher.lan.LanAgent.hostOnNextLaunch(in.getName(), true);
        launch.accept(in);
        FriendWait.host(owner, l, in, false);
    }

    // ------------------------------------------------------------------ кого покликати

    private void pickFriends(final Party p) {
        Friends.State s = Friends.state();
        if (s == null || DockUi.raise(tr("community.party.inviteTitle"))) return;
        final Window owner = window();
        final JDialog d = DockUi.dialog(owner, tr("community.party.inviteTitle"), false);
        final int w = 360;
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.PARTY, tr("community.party.inviteTitle"), tr("community.party.inviteSub"), w));
        List<Friends.Friend> fs = new ArrayList<Friends.Friend>();
        for (Friends.Friend f : s.friends) {
            boolean in = false;
            for (Party.Member m : p.members) in |= m.nick.equalsIgnoreCase(f.nick);
            if (!in) fs.add(f);
        }
        fs.sort((a, b) -> a.online != b.online ? a.online ? -1 : 1 : a.nick.compareToIgnoreCase(b.nick));
        CommunityDock.Rows list = new CommunityDock.Rows();
        LookTheme.Palette pal = LookTheme.palette();
        for (final Friends.Friend f : fs) {
            JPanel r = new JPanel(Mig.of("insets 5 4 5 8, gap 10 0, fillx", "[][0:0:,grow,fill][]", "[]0[]"));
            r.setOpaque(false);
            r.add(new JLabel(new AccountUi.Avatar(f, 32, f.online, false)), "spany 2");
            r.add(DockUi.plain(f.nick, 13.5f, true, pal.text), "wmin 0");
            boolean called = false;
            for (String n : p.invited) called |= n.equalsIgnoreCase(f.nick);
            final JButton b = LookUi.primary(new JButton(tr(called ? "community.party.called" : "community.party.callBtn")));
            b.setEnabled(!called);
            b.setFont(b.getFont().deriveFont(12f));
            b.setMargin(new Insets(3, 10, 3, 10));
            b.addActionListener(e -> {
                b.setEnabled(false);
                CommunityDock.background(() -> p.invite(f.nick), x -> {
                    b.setText(tr("community.party.called"));
                    Friends.refreshNow();
                }, ex -> {
                    b.setEnabled(true);
                    CommunityDock.toastError(ex);
                });
            });
            r.add(b, "spany 2, wrap");
            r.add(AccountUi.status(f.playing != null ? FriendJoinFlow.playingText(f.playing) : f.online ? tr("community.inLauncher") : PeopleView.status(Friends.state(), f), f.online), "wmin 0");
            r.setMaximumSize(new Dimension(Integer.MAX_VALUE, r.getPreferredSize().height));
            list.add(r);
        }
        if (fs.isEmpty()) {
            list.add(empty(FunIcon.Kind.FRIENDS, tr("community.party.noFriends"), primary(FunIcon.Kind.FRIENDS, tr("community.feed.find"), () -> {
                d.dispose();
                CommunityDock.openPlayers();
            })));
        }
        JScrollPane sp = scroll(list);
        c.add(sp, "h " + Math.max(120, Math.min(340, list.getPreferredSize().height + 6)) + "!");
        JButton ok = LookUi.secondary(new JButton(tr("serverAccount.close")));
        ok.addActionListener(e -> d.dispose());
        c.add(DockUi.buttons(ok));
        DockUi.show(d, c, owner);
    }

    // ------------------------------------------------------------------ чат паті

    private long lastLine() {
        return chat.isEmpty() ? 0 : chat.get(chat.size() - 1).id;
    }

    private void loadLines() {
        loading = true;
        final String id = chatId;
        final long after = lastLine();
        CommunityDock.background(() -> Party.lines(id, after), got -> {
            if (!id.equals(chatId)) return;
            loading = false;
            boolean fresh = false;
            if (after == 0) more = got.size() >= 100; // перша порція сервера
            for (Party.Line l : got) if (l.id > lastLine()) fresh |= chat.add(l);
            while (!history && chat.size() > 200) {
                chat.remove(0);
                more = true;
            }
            boolean first = firstLines;
            firstLines = false;
            if (fresh || first) showChat(true);
            gate.settle();
            seenAll();
        }, ex -> {
            if (!id.equals(chatId)) return;
            loading = false;
            firstLines = false;
        });
    }

    private boolean atTop() {
        JScrollBar b = scroll.getVerticalScrollBar();
        return more && !loadingOlder && !chat.isEmpty() && !b.getValueIsAdjusting() && b.getValue() < com.formdev.flatlaf.util.UIScale.scale(60);
    }

    /** 23.12.2026 (гаммер про історію чатів: «має НЕ ВИДАЛЯТИСЬ ВЗАГАЛІ!»): старші 50 над показаними, прокрутка на тому ж рядку. */
    private void loadOlder() {
        if (!atTop()) return; // щойно відкрите лоббі вже прокрутилось донизу
        loadingOlder = true;
        final String id = chatId;
        final long before = chat.get(0).id;
        CommunityDock.background(() -> Party.older(id, before), got -> {
            if (!id.equals(chatId)) return;
            more = got.size() >= 50;
            if (got.isEmpty() || chat.isEmpty() || chat.get(0).id != before) {
                loadingOlder = false;
                return;
            }
            history = true;
            final JScrollBar b = scroll.getVerticalScrollBar();
            final int fromEnd = b.getMaximum() - b.getValue();
            chat.addAll(0, got);
            showChat(false);
            b.setValue(Math.max(0, b.getMaximum() - fromEnd));
            loadingOlder = false;
        }, ex -> {
            if (id.equals(chatId)) loadingOlder = false;
        });
    }

    private void seenAll() {
        Party p = party();
        if (!active || p == null || !p.id.equals(chatId) || Math.max(p.last, lastLine()) <= seen(p.id)) return;
        StringBuilder sb = new StringBuilder(p.id).append(':').append(Math.max(p.last, lastLine()));
        for (Party o : Friends.state().parties) if (!o.id.equals(p.id) && seen(o.id) > 0) sb.append(',').append(o.id).append(':').append(seen(o.id));
        LauncherPrefs.set(PREF_SEEN, sb.toString());
        CommunityDock.badgesChanged();
    }

    /** Одне посилання на всі запити перекладу: кілька відповідей поспіль перемальовують чат раз. */
    private final Runnable again = () -> showChat(false);

    private void showChat(boolean down) {
        final JScrollBar b = scroll.getVerticalScrollBar();
        boolean atEnd = b.getValue() + b.getVisibleAmount() >= b.getMaximum() - 30;
        builtW = scroll.getWidth();
        if (!chatId.isEmpty() && PrivateSay.always("party:" + chatId)) {
            // останні рядки, а не всі 200: приватне сервер не зберігає, тож лоббі щоразу перекладалось би заново
            List<String> need = new ArrayList<String>();
            for (Party.Line l : chat.subList(Math.max(0, chat.size() - 30), chat.size())) {
                String own = ShareCards.words(l.text);
                if (!l.mine && com.gummer.launcher.look.Say.offer(own)) need.add(own);
            }
            com.gummer.launcher.look.Say.always(need, again);
        }
        lines.removeAll();
        going.clear();
        Party.Line was = null;
        for (Party.Line l : chat) {
            lines.add(line(l, was, null));
            was = l;
        }
        tail();
        layoutLines(down && (atEnd || was != null && was.mine));
    }

    // ------------------------------------------------------------------ в дорозі

    /*
     * 29.12.2026 (гаммер: «Після ентер нехай пвд одразу покажеться в чаті, а всі обробки серверні йдуть на фоні»): мої ще не
     * доставлені стоять у кінці чату з годинником ({@link Outbox}).
     */
    private Outbox out;
    private final Runnable outChanged = () -> {
        if (out == null) return;
        for (Outbox.Item i : out.items()) if (i.sent) {
            if (!loading) loadLines();
            break;
        }
        JScrollBar b = scroll.getVerticalScrollBar();
        boolean low = b.getValue() + b.getVisibleAmount() >= b.getMaximum() - 30;
        tail();
        layoutLines(low);
    };
    private final List<Component> going = new ArrayList<Component>();

    /** Черга відкритого лоббі. */
    private Outbox out(final Party p) {
        Outbox o = p == null || !p.id.equals(chatId) ? null : Outbox.of("party." + p.id, i -> p.say(i.text, i.aid));
        if (o == out) return o;
        if (out != null) out.unlisten(outChanged);
        out = o;
        if (o != null) o.listen(outChanged);
        return o;
    }

    /** Повідомлення в дорозі в кінець чату; розкладку робить той, хто кличе. */
    private void tail() {
        for (Component c : going) lines.remove(c);
        going.clear();
        Outbox o = out(party());
        if (o == null || o.items().isEmpty()) return;
        List<Outbox.Real> own = new ArrayList<Outbox.Real>();
        for (int k = chat.size() - 1; k >= 0 && chat.get(k).id > o.since(); k--) if (chat.get(k).mine) own.add(0, new Outbox.Real(chat.get(k).id, chat.get(k).text, chat.get(k).img));
        o.settle(own, lastLine());
        Party.Line was = chat.isEmpty() ? null : chat.get(chat.size() - 1);
        for (Outbox.Item i : o.items()) {
            Party.Line l = new Party.Line(i.id, i.at, com.gummer.launcher.account.ServerAccount.savedNick(), i.text);
            JComponent r = line(l, was, i);
            o.hook(i, r);
            going.add(r);
            lines.add(r);
            was = l;
        }
    }

    /** Рядок чату; {@code was}: попередній (кілька підряд від одного стоять щільніше), {@code i}: ще в дорозі або null. */
    private JComponent line(Party.Line l, Party.Line was, Outbox.Item i) {
        int max = Math.max(160, Math.min(520, builtW - 90));
        LookTheme.Palette p = LookTheme.palette();
        Font f = UIManager.getFont("Label.font").deriveFont(13.5f);
        boolean same = was != null && was.nick.equals(l.nick) && l.at - was.at < 300;
        JPanel r = new JPanel(Mig.of("insets " + (same ? 1 : 7) + " 14 1 6, gap 0 2, wrap 1, fillx", l.mine ? "[grow,right]" : "[grow,left]", ""));
        r.setOpaque(false);
        if (!same && !l.mine) r.add(DockUi.plain(l.nick, 11.5f, true, p.accentText));
        final String own = ShareCards.words(l.text), words = l.mine ? own : com.gummer.launcher.look.Say.secret(own);
        boolean pic = !l.img.isEmpty() || i != null && i.pic != null;
        String at = i == null ? "" : "id b"; // позначка ліворуч від бульбашки (чи наліпки), поза її місцем
        if (pic || !words.isEmpty()) {
            DockUi.Box box = new DockUi.Box(Mig.of("insets 6 11 6 11", "", ""), l.mine ? p.accent : p.surface2, 16, null);
            if (pic) box.add(i != null ? ChatPics.local(i.pic, i.picW, i.picH) : ChatPics.pic(l.img), words.isEmpty() ? "" : "wrap"); // 21.12.2026
            JLabel link = l.mine || own.isEmpty() ? null : PrivateSay.link(own, p.accentText, 11f, again);
            if (!words.isEmpty()) {
                JComponent t = DockUi.text(words, f, l.mine ? Color.WHITE : p.text, max - 22);
                boolean wait = !l.mine && com.gummer.launcher.look.Say.waiting(own);
                box.add(wait ? new WaitDots(t.getPreferredSize(), p.text2, tr("community.loading")) : t, link == null ? "" : "wrap");
            }
            if (link != null) box.add(link);
            box.setToolTipText(CommunityDock.time(l.at));
            if (!l.mine) PrivateSay.on(box, own, again);
            r.add(box, at);
            at = "";
        }
        for (JComponent card : ShareCards.cards(l.text)) {
            r.add(card, ShareCards.wide(card, Math.min(400, max)) + (at.isEmpty() ? "" : ", " + at));
            at = "";
        }
        if (i != null) r.add(Outbox.mark(i), "pos (b.x - 18) (b.y2 - 20)");
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, r.getPreferredSize().height));
        return r;
    }

    /** Розкладка до кінця і прокрутка вниз, до наступного кадру (раніше переписка ставала на місце вже на екрані). */
    private void layoutLines(boolean down) {
        lines.revalidate();
        lines.repaint();
        if (scroll.getWidth() <= 0) return;
        CommunityDock.settleLayout(scroll);
        if (down) scroll.getVerticalScrollBar().setValue(scroll.getVerticalScrollBar().getMaximum());
    }

    /** Наліпка чи картка: поле вводу залишається як було. */
    private void sayTag(final String tag) {
        say(tag, new ArrayList<java.io.File>(), false);
    }

    private void say() {
        say(input.area.getText().trim(), new ArrayList<java.io.File>(input.pics), true);
    }

    private void say(String t, List<java.io.File> pics, boolean fromInput) {
        Party to = party();
        Outbox o = t.isEmpty() && pics.isEmpty() ? null : out(to);
        if (o == null) return;
        if (pics.isEmpty()) o.add(t, lastLine(), null);
        for (int i = 0; i < pics.size(); i++) o.add(i == 0 ? t : "", lastLine(), pics.get(i));
        if (fromInput) {
            input.area.setText("");
            EmojiText.forget(input.area);
            ChatPics.draft("party:" + to.id, "");
            input.clearPics();
        }
        tail();
        layoutLines(true);
        input.area.requestFocusInWindow();
    }
}
