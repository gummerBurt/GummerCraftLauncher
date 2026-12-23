/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.launcher.Instance;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав: «Оверлей як домашній екран гри»): перший розділ оверлею. Скільки вже граєш, котра година, друзі в
 * мережі, скріншоти цієї гри і нотатки збірки. У самому лаунчері розділу немає.
 */
final class GameHome extends DockView {
    private static final int NOTES_MAX = 4000;
    private final DockFlow list = new DockFlow(330, 10, 12);
    private final JLabel title = DockUi.plain(" ", 18f, true, LookTheme.palette().text);
    private final JLabel played = DockUi.plain(" ", 13f, false, LookTheme.palette().text2);
    private final JLabel clock = DockUi.plain(" ", 30f, true, LookTheme.palette().text);
    private final JPanel friends = new CommunityDock.Rows(), shots = new JPanel(new GridLayout(0, 3, 8, 8));
    private final JTextArea notes = new JTextArea(5, 20);
    /** 22.12.2026: моє лоббі, поки світ відкрито: хто зайшов, що питають, сторінка і «Покликати». */
    private final DockUi.Box lobby = box("[][0:0:,grow,fill]", "[]2[]");
    private final Pair lobbyRow = new Pair(lobby, null);
    private final JButton world = secondary(FunIcon.Kind.GLOBE, tr("myWorld.button"), () -> WorldWho.privacyDialog(this));
    private String lobbyKey;
    private final JButton pin = LookUi.secondary(new JButton(tr("overlay.home.pin")));
    private final Timer tick = new Timer(1000, e -> tick());
    private final Timer save = new Timer(800, e -> saveNotes());
    private RunningGame game;
    private String friendsKey, shotsKey;
    private boolean filling;

    GameHome() {
        setBorder(sheet());
        LookTheme.Palette p = LookTheme.palette();
        DockUi.Box head = box("[][0:0:,grow,fill][]", "[]2[]");
        head.add(FunIcon.label(FunIcon.Kind.GAMEPAD, 44), "spany 2");
        head.add(title, "wmin 0");
        head.add(clock, "spany 2, aligny center, wrap");
        head.add(played, "wmin 0, wrap");
        JButton back = primary(FunIcon.Kind.PLAY, tr("overlay.return"), GameOverlay::close);
        world.setToolTipText(tr("friends.privacy.tip"));
        head.add(new AdaptRow(null, 36, back, world).even(), "spanx 3, growx, w 0:0:, gaptop 8"); // бажана ширина 0: інакше ряд розсуває останній стовпець

        DockUi.Box who = box("[0:0:,grow,fill]", "");
        who.add(caption(tr("overlay.home.friends")), "wrap");
        who.add(friends, "wmin 0");

        DockUi.Box note = box("[0:0:,grow,fill][]", "");
        note.add(caption(tr("overlay.home.notes")), "wmin 0");
        pin.setFont(pin.getFont().deriveFont(12f));
        pin.setMargin(new Insets(3, 9, 3, 9));
        pin.setToolTipText(tr("overlay.home.pinTip"));
        pin.addActionListener(e -> {
            saveNotes();
            GamePin.set(!GamePin.on());
            pinText();
        });
        note.add(pin, "wrap");
        notes.setLineWrap(true);
        notes.setWrapStyleWord(true);
        notes.setOpaque(false);
        notes.setForeground(p.text);
        notes.setCaretColor(p.text);
        notes.setFont(UIManager.getFont("Label.font").deriveFont(13.5f));
        notes.getAccessibleContext().setAccessibleName(tr("overlay.home.notes"));
        ((javax.swing.text.AbstractDocument) notes.getDocument()).setDocumentFilter(new CommunityDock.Limit(NOTES_MAX));
        JScrollPane ns = scroll(notes);
        ns.setBorder(new EmptyBorder(6, 8, 6, 4));
        DockUi.Box paper = new DockUi.Box(new BorderLayout(), DockUi.alpha(Color.BLACK, 50), 12, null);
        paper.add(ns);
        note.add(paper, "spanx 2, growx, w 0:0:, h 120!, wrap");
        note.add(DockUi.plain(tr("overlay.home.notesHint"), 11.5f, false, p.text3), "spanx 2, growx, w 0:0:");
        save.setRepeats(false);
        notes.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                if (!filling) save.restart();
            }

            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                if (!filling) save.restart();
            }

            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        });

        DockUi.Box pics = box("[0:0:,grow,fill]", "");
        pics.add(caption(tr("overlay.home.shots")), "wrap");
        shots.setOpaque(false);
        pics.add(shots, "wmin 0");

        List<Component> rows = new ArrayList<Component>();
        rows.add(DockFlow.full(new Pair(head, null)));
        lobbyRow.setVisible(false);
        rows.add(DockFlow.full(lobbyRow));
        rows.add(DockFlow.full(new Pair(who, note)));
        rows.add(DockFlow.full(new Pair(pics, null)));
        list.setBorder(new EmptyBorder(12, 0, 12, 0));
        list.show(rows);
        add(scroll(list), BorderLayout.CENTER);
    }

    /** Картки з полями збоку: дві поруч, коли вікно широке, або одна під одною. */
    private static final class Pair extends JPanel implements DockFlow.Tall {
        private static final int SIDE = 12, GAP = 10, WIDE = 640;
        private final JComponent a, b;

        Pair(JComponent a, JComponent b) {
            super(null);
            this.a = a;
            this.b = b;
            setOpaque(false);
            add(a);
            if (b != null) add(b);
        }

        private boolean wide(int w) {
            return b != null && w >= WIDE;
        }

        @Override
        public int heightFor(int w) {
            int ha = a.getPreferredSize().height, hb = b == null ? 0 : b.getPreferredSize().height;
            return (b == null ? ha : wide(w) ? Math.max(ha, hb) : ha + GAP + hb) + GAP;
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, heightFor(getWidth()));
        }

        @Override
        public void doLayout() {
            int in = getWidth() - 2 * SIDE, h = getHeight() - GAP;
            if (b == null) a.setBounds(SIDE, 0, in, h);
            else if (wide(getWidth())) {
                int cw = (in - GAP) / 2;
                a.setBounds(SIDE, 0, cw, h);
                b.setBounds(SIDE + in - cw, 0, cw, h);
            } else {
                int ha = a.getPreferredSize().height;
                a.setBounds(SIDE, 0, in, ha);
                b.setBounds(SIDE, ha + GAP, in, h - ha - GAP);
            }
        }
    }

    private static DockUi.Box box(String cols, String rows) {
        return new DockUi.Box(new MigLayout("insets 14 16 14 16, gap 12 6, fillx", cols, rows), DockUi.alpha(Color.WHITE, 16), 18, null);
    }

    private static JLabel caption(String s) {
        return DockUi.plain(s, 14f, true, LookTheme.palette().text);
    }

    @Override
    void opened() {
        RunningGame g = GameOverlay.game();
        if (g != game) {
            game = g;
            loadNotes();
        }
        shotsKey = null;
        pinText();
        refresh();
        tick();
        tick.start();
        loadShots();
    }

    @Override
    void closed() {
        tick.stop();
        if (save.isRunning()) saveNotes();
    }

    private void pinText() {
        pin.setText(tr(GamePin.on() ? "overlay.home.unpin" : "overlay.home.pin"));
    }

    private void tick() {
        clock.setText(new SimpleDateFormat("HH:mm").format(new Date()));
        title.setText(game == null || game.title.isEmpty() ? "Minecraft" : game.title);
        played.setText(game == null ? " " : played(game));
    }

    /** «У грі 1 год 12 хв». */
    static String played(RunningGame g) {
        long min = Math.max(0, (System.currentTimeMillis() - g.startedAt) / 60_000);
        return min >= 60 ? tr("overlay.home.timeH", min / 60, min % 60) : tr("overlay.home.timeM", min);
    }

    // ------------------------------------------------------------------ друзі

    @Override
    void refresh() {
        Friends.State s = ServerAccount.saved() == null ? null : Friends.state();
        lobby(s);
        StringBuilder k = new StringBuilder(ServerAccount.saved() == null ? "login" : "");
        List<Friends.Friend> on = new ArrayList<Friends.Friend>();
        if (s != null) for (Friends.Friend f : s.friends) if (f.online) {
            on.add(f);
            k.append(f.nick).append(PeopleView.status(s, f)).append('|');
        }
        if (k.toString().equals(friendsKey)) return;
        friendsKey = k.toString();
        friends.removeAll();
        LookTheme.Palette p = LookTheme.palette();
        for (final Friends.Friend f : on.subList(0, Math.min(8, on.size()))) {
            JPanel r = new JPanel(new MigLayout("insets 4 0 4 0, gap 9 0, fillx", "[][0:0:,grow,fill][]", "[]0[]"));
            r.setOpaque(false);
            r.add(new JLabel(new AccountUi.Avatar(f, 32, true, false)), "spany 2");
            r.add(DockUi.plain(f.nick, 13.5f, true, p.text), "wmin 0");
            r.add(call(f), "spany 2, wrap");
            r.add(PeopleView.statusLabel(PeopleView.status(s, f), true), "wmin 0");
            r.setMaximumSize(new Dimension(Integer.MAX_VALUE, r.getPreferredSize().height));
            friends.add(r);
        }
        if (on.isEmpty()) friends.add(KidUi.text(tr(s == null ? "community.people.login" : "overlay.home.noFriends"), 12.5f, true));
        friends.revalidate();
        friends.repaint();
    }

    private void lobby(final Friends.State s) {
        boolean opened = Friends.myWorld() != null;
        world.setText(tr(opened ? "myWorld.buttonOpen" : "myWorld.button"));
        final String id = s == null || !opened ? "" : s.lobby.open;
        StringBuilder who = new StringBuilder();
        int asked = 0;
        if (!id.isEmpty()) {
            for (com.gummer.launcher.account.Lobby.Event e : s.lobby.joined) if (e.id.equals(id)) who.append(who.length() == 0 ? "" : ", ").append(e.nick);
            for (com.gummer.launcher.account.Lobby.Event e : s.lobby.said) if (e.id.equals(id)) asked++;
        }
        String k = id + "|" + who + "|" + asked;
        if (k.equals(lobbyKey)) return;
        lobbyKey = k;
        lobby.removeAll();
        if (!id.isEmpty()) {
            LookTheme.Palette p = LookTheme.palette();
            lobby.add(FunIcon.label(FunIcon.Kind.GLOBE, 34), "spany 2");
            lobby.add(DockUi.plain(tr("overlay.home.lobby"), 14f, true, p.text), "wmin 0, wrap");
            String line = who.length() == 0 ? tr("overlay.home.lobbyNobody") : tr("overlay.home.lobbyWho", who);
            if (asked > 0) line += " · " + tr("overlay.home.lobbyAsked", asked);
            JLabel l = DockUi.plain(line, 12.5f, false, p.text2);
            l.setToolTipText(line);
            lobby.add(l, "wmin 0, wrap");
            lobby.add(new AdaptRow(null, 34, secondary(FunIcon.Kind.DOOR, tr("myWorld.page"), () -> LobbyView.openPage(id)),
                    secondary(FunIcon.Kind.SEND, tr("community.lobby.call"), () -> ShareCards.share(window(), LobbyPage.tag(id)))).even(), "spanx 2, growx, w 0:0:, gaptop 6");
        }
        lobbyRow.setVisible(!id.isEmpty());
        list.revalidate();
        list.repaint();
    }

    /** Кличе в ту збірку, що вже запущена: вибирати її в грі не потрібно. */
    private JButton call(final Friends.Friend f) {
        final Instance in = game == null ? null : game.instance;
        JButton b = LookUi.secondary(new JButton(tr("friends.invite")));
        b.addActionListener(e -> {
            if (in != null && com.gummer.launcher.modrinth.MrpackExport.canExport(in)) FriendInvite.send(window(), BuildShare.launcher, in, f.nick, null);
            else CommunityDock.openMail(f.nick); // сервери GummerCraft: туди заходять самі, досить написати
        });
        b.setFont(b.getFont().deriveFont(12f));
        b.setMargin(new Insets(3, 9, 3, 9));
        return b;
    }

    // ------------------------------------------------------------------ скріншоти

    private void loadShots() {
        final RunningGame g = game;
        if (g == null || g.instance == null) {
            fillShots(Collections.<File>emptyList());
            return;
        }
        CommunityDock.background(() -> SessionShots.list(g.instance, g.startedAt), this::fillShots, ex -> fillShots(Collections.<File>emptyList()));
    }

    private void fillShots(final List<File> files) {
        if (files.toString().equals(shotsKey)) return;
        shotsKey = files.toString();
        shots.removeAll();
        shots.setLayout(files.isEmpty() ? new BorderLayout() : new GridLayout(0, 3, 8, 8));
        for (final File f : files.subList(0, Math.min(6, files.size()))) {
            final SessionShots.Thumb t = new SessionShots.Thumb(f, false);
            t.changed = () -> {
                JPopupMenu m = DockUi.menu();
                DockUi.item(m, FunIcon.Kind.VIEWS, tr("notify.act.open"), () -> SessionShots.view(window(), files, f));
                DockUi.item(m, FunIcon.Kind.SEND, tr("shots.after.send"), () -> SessionShots.send(window(), Collections.singletonList(f)));
                DockUi.item(m, FunIcon.Kind.CAMERA, tr("shots.after.mine"), () -> {
                    if (!CommunityDock.needLogin()) return;
                    CommunityDock.background(() -> {
                        com.gummer.launcher.account.Profile.mine(false);
                        return HubView.share(f);
                    }, r -> Toasts.done(FunIcon.Kind.CAMERA, tr("profile.shot.shownTitle"), tr("profile.shot.shownText")), CommunityDock::toastError);
                });
                DockUi.showInside(m, t, 0, t.getHeight() + 2);
            };
            shots.add(t);
        }
        if (files.isEmpty()) shots.add(KidUi.text(tr("overlay.home.noShots"), 12.5f, true));
        revalidate();
        repaint();
    }

    // ------------------------------------------------------------------ нотатки

    /** Файл поруч зі збіркою: переживає переустановку лаунчера і йде з бекапом збірки, нікуди не надсилається. */
    static File notesFile(Instance in) {
        return in == null ? null : new File(in.getDir(), "gummercraft-notes.txt");
    }

    static String readNotes(Instance in) {
        File f = notesFile(in);
        try {
            return f == null || !f.isFile() ? "" : new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return "";
        }
    }

    private void loadNotes() {
        save.stop();
        filling = true;
        try {
            notes.setText(readNotes(game == null ? null : game.instance));
            notes.setCaretPosition(0);
        } finally {
            filling = false;
        }
        notes.setEnabled(game != null && game.instance != null);
    }

    private void saveNotes() {
        save.stop();
        File f = notesFile(game == null ? null : game.instance);
        if (f == null) return;
        String t = notes.getText();
        try {
            if (t.isEmpty() && !f.isFile()) return;
            Files.write(f.toPath(), t.getBytes(StandardCharsets.UTF_8));
        } catch (java.io.IOException e) {
            CommunityDock.toastError(e);
        }
        GamePin.changed();
    }
}
