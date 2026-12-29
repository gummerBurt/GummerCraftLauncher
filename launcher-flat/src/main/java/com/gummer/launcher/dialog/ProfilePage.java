/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.Profile;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.account.Shots;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 20.12.2026 (гаммер: «розширення сторінки гравця "як в стімі" ... Нік, ім'я, країна/місто, статус, про себе, остання
 * активність - кілька останніх збірок, в які він грав, друзі, скріншоти ..., творчі роботи ..., і коментарі як в стімі»):
 * сторінка гравця. Ліворуч та сама картка, що була ({@link PlayerCard.View}: голова, нік, статус, значки, плитки, кнопки),
 * праворуч розділи з {@link Profile}. Стіна (20.12.2026, гаммер: «стіну посунь вліво, під "поскаржитись" і "приховати"...
 * Глянь як в стімі») під кнопками картки, як коментарі в Steam під головною колонкою. Своя сторінка така сама, лише замість «Додати до друзів» кнопка «Змінити профіль».
 */
final class ProfilePage extends JPanel {

    /** Де сторінка живе ({@link ProfileWindow}). */
    interface Host {
        /** Вікно для діалогів, меню і перегляду скріншотів. */
        Window window();

        /** Чи ця сторінка ще на екрані (відповідь сервера могла прийти запізно). */
        boolean alive(ProfilePage p);

        void close();

        /** Інший гравець на місці цього. */
        void open(String nick);

        /** «Крамничка» на місці сторінки, відкрита на прикрасі {@code id}; null: уся. */
        void shop(String slot, String id);
    }

    /** Ширина розділів у вікні, найвужчий скрін і найвужчі дві колонки. */
    private static final int RIGHT = 500, SHOT_MIN = 124, TWO = PlayerCard.View.W + 24 + 400;

    private final Host host;
    final String nick;
    private final boolean own;
    /** Поля з боків. */
    private final int side;
    private PlayerCard.View card;
    /** Стіна під кнопками картки (в одну колонку: під усіма розділами). */
    private final JPanel wallBox = new JPanel(new BorderLayout());
    private JPanel right;
    /** Ширина розділів і стіни зараз. */
    private int rw, ww, builtFor = -1;
    private Profile.Info info;
    /** Помилка замість розділів (null: немає). */
    private String failed;
    private ChatInput input;
    private boolean sending, asked;
    /** 20.12.2026: серця і числа під скрінами; лайк чи коментар деінде (спільнота, вікно скріна) оновлює їх тут. */
    private final List<Runnable> shotLabels = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();
    private final Runnable shotSync = () -> SwingUtilities.invokeLater(() -> {
        for (Runnable r : shotLabels) r.run();
    });

    ProfilePage(Host host, String nick, int side) {
        this.host = host;
        this.nick = nick;
        this.side = side;
        ServerAccount.Login me = ServerAccount.saved();
        own = me != null && me.nick.equalsIgnoreCase(nick);
        PlayerCard.isMod();
        setOpaque(false);
        wallBox.setOpaque(false);
    }

    /** Ширина вікна зі сторінкою у дві колонки. */
    int windowWidth() {
        return side + PlayerCard.View.W + 18 + RIGHT + side;
    }

    /*
     * 21.12.2026 (гаммер схвалив: «Сторінка гравця ... відкривав її в панелі на два екрани, як збірки: список ліворуч,
     * профіль праворуч, без зайвого вікна»): ширина сторінки тепер яка завгодно. Від TWO картка зі стіною ліворуч і
     * розділи праворуч, як у вікні; вужче все в одну колонку, стіна останньою.
     */
    /** Розкласти під ширину {@code w}; та сама ширина нічого не чіпає. */
    void fit(int w) {
        w = Math.max(260, w);
        if (w == builtFor) return;
        builtFor = w;
        int in = w - 2 * side;
        boolean two = in >= TWO;
        int cw = two ? PlayerCard.View.W : in;
        rw = two ? Math.min(in - cw - 18, 760) : in;
        ww = cw;
        removeAll();
        setLayout(Mig.of("insets 18 " + side + " 16 " + side + ", gap 18 10" + (two ? "" : ", wrap 1"), two ? "[" + cw + "!,fill][" + rw + "!,fill]" : "[" + in + "!,fill]", "[top]"));
        card = new PlayerCard.View(host, Community.known(nick), own, cw);
        Community.Card was = Community.cardNow(nick);
        if (was != null) card.fill(was);
        else if (asked) card.load(); // відповідь пішла в картку попередньої ширини
        right = new JPanel(Mig.of("insets 0, wrap 1, gap 0 10", "[" + rw + "!,fill]", ""));
        right.setOpaque(false);
        if (two) {
            JPanel left = new JPanel(Mig.of("insets 0, wrap 1, gap 0 16", "[" + cw + "!,fill]", ""));
            left.setOpaque(false);
            left.add(card.root);
            left.add(wallBox);
            add(left);
            add(right);
        } else {
            add(card.root);
            add(right);
            add(wallBox);
        }
        // розділи збираються заново під нову ширину
        java.util.Arrays.fill(slots, null);
        java.util.Arrays.fill(shown, null);
        rows.clear();
        posts = null;
        wallBox.removeAll();
        if (info != null) build();
        else if (failed != null) right.add(note(failed));
        else right.add(new DockUi.Dots(tr("community.loading")), "h 96!");
        revalidate();
        repaint();
    }

    String back() {
        return com.gummer.launcher.account.Cosmetics.of(nick, com.gummer.launcher.account.Cosmetics.BG);
    }

    /** Прикраси гравця змінились: картка міняє лише те, що стало іншим. */
    void dress() {
        card.dress();
    }

    /** У гравця є фон сторінки (Cosmetics). */
    boolean hasBack() {
        return back() != null;
    }

    /** Підказка на прикрасі: що це і куди веде клік. */
    static String shopTip(String slot, String id) {
        return tr("cos.shopTip", tr("cos.slot." + (Scenes.has(id) ? Wardrobe.WIDE : slot)), tr("cos.item." + id));
    }

    /** 28.12.2026: у точці {@code q} сторінки видно фон, а не картку чи напис. Широкий фон видно лише обабіч сторінки. */
    boolean onBack(Point q) {
        if (!hasBack() || !Trinkets.known(back())) return false;
        if (q.x < 0 || q.x >= getWidth()) return wide() || q.y < SKY;
        if (wide() || q.y >= SKY) return false;
        for (Component c = q.y < 0 ? this : SwingUtilities.getDeepestComponentAt(this, q.x, q.y); c != null && c != this; c = c.getParent()) {
            if (c.getClass() != JPanel.class) return false; // картка малює себе сама, тож вона вже не простий JPanel
        }
        return true;
    }

    /** Фон широкий: вікно ширше за сторінку, а малюнок обабіч неї. */
    boolean wide() {
        return Scenes.has(String.valueOf(back()));
    }

    /** Фон сторінки гравця на все {@code root}, прокручений на {@code scroll}; без нього прозоро, як і було. */
    void paintBack(Graphics g0, JComponent root, int scroll) {
        String bg = back();
        if (bg == null) return;
        Graphics2D g = (Graphics2D) g0.create();
        if (Scenes.has(bg)) { // сцена стоїть, їде лише колонка вмісту на майже непрозорому тлі
            int w = root.getWidth(), h = root.getHeight(), cw = Math.min(w, builtFor), x = SwingUtilities.convertPoint(this, 0, 0, root).x;
            final int tone = LookTheme.palette().bg.getRGB();
            Scenes.paint(g, bg, w, h, x, cw, Alive.now(), x + "," + cw + "," + h + "," + tone, b -> {
                for (int i = 0; i < 14; i++) { // тінь від колонки
                    b.setColor(new Color(0, 0, 0, 5 + i * 4));
                    b.fillRect(x - 14 + i, 0, 1, h);
                    b.fillRect(x + cw + 13 - i, 0, 1, h);
                }
                b.setColor(DockUi.alpha(new Color(tone), 232));
                b.fillRect(x, 0, cw, h);
            });
            Alive.ask(root, 0, 0, x, h);
            Alive.ask(root, x + cw, 0, w - x - cw, h);
            g.dispose();
            return;
        }
        int w = root.getWidth(), h = Math.min(Math.max(root.getHeight(), getHeight()), SKY);
        if (scroll < h && w > 0) {
            List<Rectangle> busy = new java.util.ArrayList<Rectangle>();
            Point at = SwingUtilities.convertPoint(this, 0, 0, root);
            busy(this, at.x, at.y + scroll, h, busy);
            boolean flies = Trinkets.flies(bg);
            double scale = DevicePixels.scale(g);
            // 23.12.2026: пікселі, що падають, рахувались на кожен кадр прокрутки (4,3 мс), хоча рухаються раз на 90 мс
            List<Object> key = java.util.Arrays.<Object>asList(bg, w, h, scale, flies ? Alive.now() : 0L, LookTheme.palette().text, busy);
            if (sky == null || !key.equals(skyKey)) {
                int pw = DevicePixels.px(w, scale), ph = DevicePixels.px(h, scale);
                if (sky == null || sky.getWidth() != pw || sky.getHeight() != ph) sky = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB_PRE);
                Graphics2D s = sky.createGraphics();
                s.setComposite(AlphaComposite.Clear);
                s.fillRect(0, 0, pw, ph);
                s.setComposite(AlphaComposite.SrcOver);
                s.scale(scale, scale);
                Trinkets.back(s, bg, w, h, busy, null);
                s.dispose();
                skyKey = key;
            }
            DevicePixels.draw(g, sky, 0, -scroll, w, h);
            if (flies) Alive.ask(root, 0, 0, w, h - scroll);
        }
        g.dispose();
    }

    /** Висота звичайного фону; його готова картинка і з чого вона складена. */
    private static final int SKY = 460;
    private BufferedImage sky;
    private List<Object> skyKey;

    /** Картки й написи, де пікселів фону немає: у точках сторінки, від її верху. */
    private static void busy(Container c, int dx, int dy, int h, List<Rectangle> out) {
        for (Component x : c.getComponents()) {
            if (!x.isVisible() || dy + x.getY() >= h) continue;
            if (x instanceof DockUi.Box || x instanceof JLabel || x instanceof javax.swing.text.JTextComponent || x instanceof AbstractButton) {
                out.add(new Rectangle(dx + x.getX(), dy + x.getY(), x.getWidth(), x.getHeight()));
            } else if (x instanceof Container) busy((Container) x, dx + x.getX(), dy + x.getY(), h, out);
        }
    }

    /** Скільки відповідей сервера ще чекає перше відкриття: розділи, соцмережі, іконки збірок. */
    private int waits;

    private boolean loadedOnce;

    /** Усе, що має з'явитись на сторінці, вже прийшло (або не прийде). */
    boolean ready() {
        return loadedOnce && waits == 0 && card.loaded;
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Shots.listen(shotSync);
    }

    @Override
    public void removeNotify() {
        Shots.unlisten(shotSync);
        super.removeNotify();
    }

    /** Свіже з сервера: картка і розділи. */
    void reload() {
        asked = true;
        if (card != null) card.load();
        load();
    }

    void load() {
        CommunityDock.background(() -> {
            try {
                Shots.loadLiked(); // серця під скрінами
            } catch (Exception e) {
                // без входу чи без мережі серця просто порожні
            }
            return Profile.get(nick);
        }, i -> {
            if (!host.alive(this)) return;
            info = i;
            failed = null;
            loadedOnce = true;
            waits++;
            com.gummer.launcher.look.Say.once(foreign(i), () -> {
                waits--;
                if (!host.alive(this) || info != i) return;
                build();
                moreSoc(i);
            });
        }, ex -> {
            if (!host.alive(this)) return;
            loadedOnce = true;
            if (info != null) return; // сторінка вже на екрані: не вдалось лише оновити
            failed = CommunityDock.errorText(ex);
            right.removeAll();
            right.add(note(failed));
            right.revalidate();
            right.repaint();
        });
    }

    /** 21.12.2026: соцмережі, які сервер без входу не дав (лише друзям; свої), а мені їх видно. */
    private java.util.Map<String, String> soc = java.util.Collections.emptyMap();

    private void moreSoc(final Profile.Info i) {
        if (!own && !i.socMore || com.gummer.launcher.account.ServerAccount.saved() == null) {
            // 23.12.2026: сторінку вже зібрано, тож без цього соцмережі «для всіх» не з'являлись, а прибрані лишались
            soc = i.soc;
            build();
            return;
        }
        waits++;
        CommunityDock.background(() -> Profile.soc(nick), m -> {
            waits--;
            if (!host.alive(this) || info != i) return;
            soc = m.isEmpty() ? i.soc : m;
            build();
        }, ex -> {
            waits--;
            if (!host.alive(this) || info != i) return;
            soc = i.soc;
            build();
        });
    }

    // ------------------------------------------------------------------ розділи

    /**
     * 21.12.2026 (гаммер: «Коли я пишу на стіні, скріншоти перезагружаються (підозрюю не тільки вони)»): після запису на
     * стіні, лайка чи видалення сторінка збиралась заново вся. Тепер кожен розділ пам'ятає, що показує, і міняється лише той,
     * де щось справді інше.
     */
    private final JPanel[] slots = new JPanel[5];
    private final String[] shown = new String[5];

    private void part(int n, String key, java.util.function.Supplier<JPanel> make) {
        if (slots[n] == null) {
            slots[n] = new JPanel(new BorderLayout());
            slots[n].setOpaque(false);
            right.add(slots[n]);
        }
        if (key.equals(shown[n])) return;
        shown[n] = key;
        slots[n].removeAll();
        slots[n].add(make.get());
        slots[n].revalidate();
        slots[n].repaint();
    }

    /** 25.12.2026: чужі слова на сторінці мовою лаунчера. */
    private static String say(Hub.By by, String text) {
        return by.mine() ? text : com.gummer.launcher.look.Say.now(text, com.gummer.launcher.manage.DescTranslate.POST);
    }

    private String bioText() {
        return own ? info.bio : com.gummer.launcher.look.Say.now(info.bio, com.gummer.launcher.manage.DescTranslate.POST);
    }

    /** Усе, що треба перекласти до показу. */
    private java.util.List<String> foreign(Profile.Info i) {
        java.util.List<String> l = HubView.names(i.works);
        if (!own) {
            l.add(i.bio);
            l.addAll(com.gummer.launcher.look.Say.titles(i.place));
            for (Profile.Recent r : i.recent) l.addAll(com.gummer.launcher.look.Say.titles(r.title));
        }
        for (Profile.Post p : i.wall) {
            if (!p.by.mine()) l.add(p.text);
            for (Hub.Comment c : p.comments) if (!c.by.mine()) l.add(c.text);
        }
        return l;
    }

    private void build() {
        if (slots[0] == null) right.removeAll(); // крапки завантаження
        if (form == null) part(0, info.name + "|" + info.place + "|" + bioText() + "|" + soc, this::bio);
        StringBuilder k = new StringBuilder();
        for (Profile.Recent r : info.recent) k.append(com.gummer.launcher.look.Say.title(r.title, own)).append('|').append(r.ver).append('|').append(r.sec).append(FriendsPanel.ago(Math.max(0, info.now - r.at))).append(';');
        part(1, k.toString(), this::recent);
        k = new StringBuilder(info.friends == null ? "-" : String.valueOf(info.friendCount));
        if (info.friends != null) for (Hub.By f : info.friends) k.append('|').append(f.nick).append(f.avatar).append(f.badges);
        part(2, k.append(allFriends).toString(), this::friends);
        part(3, String.valueOf(info.shots), this::shots);
        k = new StringBuilder();
        for (Hub.Item i : info.works) k.append(i.id).append(HubView.name(i)).append('|').append(i.likes).append('|').append(i.got).append(';');
        part(4, k.toString(), this::works);
        wall();
        right.revalidate();
        right.repaint();
        if (toWall) showWall();
    }

    private boolean toWall;

    /** 28.12.2026: сторінка одразу на стіні: щойно вона є на екрані. */
    void toWall() {
        toWall = true;
        if (loadedOnce && info != null) load();
    }

    private void showWall() {
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> {
            JViewport v = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, wallBox);
            if (v == null) return;
            v.validate();
            int y = SwingUtilities.convertPoint(wallBox, 0, 0, v.getView()).y;
            v.setViewPosition(new Point(0, Math.max(0, Math.min(y - 8, v.getView().getHeight() - v.getHeight()))));
        }));
        toWall = false;
    }

    private static JPanel section(String title) {
        JPanel c = LookUi.card("insets 12 14 14 14, wrap 1, fillx, gap 0 6", "[0:0:,grow,fill]", "");
        c.add(DockUi.plain(title, 15f, true, LookTheme.palette().text), "wmin 0, gapbottom 4");
        return c;
    }

    private JComponent note(String text) {
        return note(text, rw - 28);
    }

    private static JComponent note(String text, int w) {
        JTextArea t = DockUi.fixed(KidUi.text(text, 13f, false), w);
        t.setForeground(LookTheme.palette().text3);
        return t;
    }

    private static JComponent body(String text, int w) {
        return DockUi.fixed(KidUi.said(text, 13.5f, false), w);
    }

    private JPanel bio() {
        JPanel c = section(tr("profile.section.bio"));
        if (own) {
            // 22.12.2026: правка прямо на сторінці, без довгого вікна
            JPanel top = new JPanel(new BorderLayout(8, 0));
            top.setOpaque(false);
            Component title = c.getComponent(0);
            c.remove(title);
            top.add(title, BorderLayout.CENTER);
            JButton pen = CommunityDock.flat(new JButton(tr("profile.bio.edit"), new FunIcon(FunIcon.Kind.PENCIL, 16)));
            pen.setMargin(new Insets(2, 6, 2, 6));
            pen.setIconTextGap(6);
            pen.addActionListener(e -> edit());
            top.add(pen, BorderLayout.EAST);
            c.add(top, "wmin 0, gapbottom 2");
        }
        String place = com.gummer.launcher.look.Say.title(info.place, own);
        String who = info.name.isEmpty() ? place : place.isEmpty() ? info.name : info.name + " · " + place;
        if (!who.isEmpty()) c.add(DockUi.plain(who, 13.5f, true, LookTheme.palette().text2), "wmin 0");
        c.add(info.bio.isEmpty() ? note(tr(own ? "profile.bio.emptyMine" : "profile.bio.empty")) : body(bioText(), rw - 28), "wmin 0");
        JPanel auto = own || info.bio.isEmpty() ? null : com.gummer.launcher.look.Say.note(com.gummer.launcher.manage.DescTranslate.POST, this::build, info.bio);
        if (auto != null) c.add(auto, "wmin 0");
        JComponent links = SocialLinks.row(soc);
        if (links != null) c.add(links, "wmin 0, gaptop 6");
        return c;
    }

    /** Форма «Про себе» на місці розділу, поки її відкрито; відповідь сервера її не чіпає. */
    private JPanel form;

    private void edit() {
        CommunityDock.background(() -> {
            Profile.Mine m = Profile.mineNow();
            return m != null ? m : Profile.mine(true);
        }, m -> {
            if (host.alive(this) && slots[0] != null && form == null) put(form = form(m));
        }, CommunityDock::toastError);
    }

    /** Вміст розділу «Про себе»: форма чи знову текст (null). */
    private void put(JPanel p) {
        slots[0].removeAll();
        shown[0] = null;
        if (p != null) slots[0].add(p);
        else build();
        slots[0].revalidate();
        slots[0].repaint();
    }

    private JPanel form(final Profile.Mine m) {
        JPanel c = section(tr("profile.section.bio"));
        JPanel two = new JPanel(Mig.of("insets 0, wrap 2, fillx, gap 8 5", "[0:0:,grow,fill,sg p][0:0:,grow,fill,sg p]", ""));
        two.setOpaque(false);
        two.add(AccountUi.label(tr("profile.edit.name")));
        two.add(AccountUi.label(tr("profile.edit.place")));
        final JTextField name = limited(m.name, tr("profile.edit.nameHint"), Profile.NAME), place = limited(m.place, tr("profile.edit.placeHint"), Profile.PLACE);
        two.add(name, "h 36!, wmin 0");
        two.add(place, "h 36!, wmin 0");
        c.add(two, "wmin 0");
        final JTextArea bio = Emoji.area(m.bio, 5, 20);
        bio.setLineWrap(true);
        bio.setWrapStyleWord(true);
        bio.setMargin(new Insets(7, 10, 7, 10));
        bio.setFont(name.getFont());
        ((javax.swing.text.AbstractDocument) bio.getDocument()).setDocumentFilter(new CommunityDock.Limit(Profile.BIO));
        bio.setCaretPosition(0);
        c.add(AccountUi.label(tr("profile.edit.bio")), "gaptop 4");
        c.add(new JScrollPane(bio, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER), "h 104!, wmin 0");
        c.add(AccountUi.label(tr("profile.soc.title")), "gaptop 4");
        final SocialLinks.Fields links = new SocialLinks.Fields();
        links.fill(m.soc);
        c.add(links, "wmin 0");
        c.add(note(SocialLinks.who(m.socShow)), "wmin 0, gaptop 4");
        final JTextArea error = KidUi.text(" ", 12.5f, false);
        error.setForeground(LookTheme.palette().danger);
        error.setVisible(false);
        c.add(error, "hidemode 3, wmin 0");
        final JButton save = LookUi.primary(new JButton(tr("community.profile.save")));
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> {
            form = null;
            put(null);
        });
        save.addActionListener(e -> {
            save.setEnabled(false);
            final String n = name.getText().trim(), pl = place.getText().trim(), b = bio.getText().trim();
            final java.util.Map<String, String> so = links.values();
            CommunityDock.background(() -> {
                Profile.set(n, pl, b, m.friends, m.wall, so);
                return null;
            }, r -> {
                form = null;
                if (host.alive(this)) load();
            }, ex -> {
                save.setEnabled(true);
                error.setText(links.error(ex));
                DockUi.fixed(error, rw - 28);
                error.setVisible(true);
                revalidate();
            });
        });
        c.add(DockUi.buttons(cancel, save), "wmin 0");
        return c;
    }

    private static JTextField limited(String text, String hint, int max) {
        JTextField f = AccountUi.field(Emoji.field(text), hint);
        ((javax.swing.text.AbstractDocument) f.getDocument()).setDocumentFilter(new CommunityDock.Limit(max));
        f.setCaretPosition(0);
        return f;
    }

    /** Моя збірка з «Недавніх» у цьому лаунчері або null (чужа сторінка, збірку видалено). */
    private com.skcraft.launcher.Instance local(Profile.Recent r) {
        com.skcraft.launcher.Launcher from = own ? BuildShare.launcher : null;
        if (from == null) return null;
        for (int i = 0; i < from.getInstances().size(); i++) {
            com.skcraft.launcher.Instance in = from.getInstances().get(i);
            if (in.isInstalled() && r.title.equals(in.getTitle())) return in;
        }
        return null;
    }

    /**
     * 22.12.2026: справжня іконка: на своїй сторінці тієї самої збірки з цього лаунчера, в інших модпака Modrinth чи
     * CurseForge (за номером проєкту), а решті значок модлоадера чи GummerCraft.
     */
    private void face(final JLabel l, final Profile.Recent r, com.skcraft.launcher.Instance local) {
        Icon mine = local == null ? null : LaunchBar.iconOf(local);
        if (mine != null) {
            l.setIcon(LaunchBar.sized(mine, 34));
            return;
        }
        Icon k = LaunchBar.kindIcon(r.kind, r.loader);
        l.setIcon(k == null ? new FunIcon(FunIcon.Kind.BOX, 34) : LaunchBar.sized(k, 34));
        if (!com.gummer.launcher.manage.PackSource.known(r.src)) return;
        waits++;
        CommunityDock.background(() -> com.gummer.launcher.manage.PackSource.icon(BuildShare.launcher, r.src), img -> {
            waits--;
            if (img != null) l.setIcon(new com.skcraft.launcher.swing.CrispIcon(img, 34, 34));
        }, ex -> {
            waits--; // без мережі залишається значок модлоадера
        });
    }

    private JPanel recent() {
        JPanel c = section(tr("profile.section.recent"));
        if (info.recent.isEmpty()) c.add(note(tr(own ? "profile.recent.emptyMine" : "profile.recent.empty")), "wmin 0");
        for (Profile.Recent r : info.recent) {
            JPanel row = new JPanel(Mig.of("insets 2 0 2 0, gap 10 0, fillx", "[][0:0:,grow,fill]", "[]0[]"));
            row.setOpaque(false);
            JLabel pic = new JLabel();
            com.skcraft.launcher.Instance local = local(r);
            face(pic, r, local);
            row.add(pic, "w 34!, h 34!, spany 2, aligny center");
            String title = com.gummer.launcher.look.Say.title(r.title, own);
            row.add(DockUi.plain(r.ver.isEmpty() || title.endsWith(r.ver) ? title : title + " " + r.ver, 13.5f, true, LookTheme.palette().text), "wrap, wmin 0");
            String v = r.mc.isEmpty() && r.loader.isEmpty() ? "" : HubView.version(r.loader, r.mc);
            String when = FriendsPanel.ago(Math.max(0, info.now - r.at));
            String played = com.gummer.launcher.util.PlayTime.label(own && local != null ? Math.max(com.gummer.launcher.util.PlayTime.shown(local), r.sec) : r.sec); // сервер знає і час до перевстановлення збірки
            row.add(DockUi.plain((played.isEmpty() ? "" : played + " · ") + (v.isEmpty() ? when : v + " · " + when), 12f, false, LookTheme.palette().text3), "wmin 0");
            // 27.12.2026 (гаммер: «Закриється профіль і відкриється збірка»)
            if (com.gummer.launcher.manage.PackSource.known(r.src)) {
                row.setToolTipText(PackOpen.tip(r.src));
                PackOpen.on(row, r.src, host::close);
            }
            c.add(row, "wmin 0");
        }
        return c;
    }

    /** Друзів одразу видно два рядки, решта за кнопкою (21.12.2026, гаммер: «шоб цей список друзів можна було розкрити»). */
    private boolean allFriends;

    /** Розкрити або згорнути друзів; після згортання видно початок списку, а не те, що було під ним. */
    private void toggleFriends() {
        allFriends = !allFriends;
        build();
        if (!allFriends) SwingUtilities.invokeLater(() -> {
            JPanel s = slots[2];
            JViewport view = (JViewport) SwingUtilities.getAncestorOfClass(JViewport.class, s);
            if (view == null) return;
            int y = SwingUtilities.convertPoint(s.getParent(), s.getLocation(), view.getView()).y;
            if (y < view.getViewPosition().y) s.scrollRectToVisible(new Rectangle(0, 0, 1, 1));
        });
    }

    private JPanel friends() {
        JPanel c = section(info.friends == null ? tr("profile.section.friendsHidden") : tr("profile.section.friends", info.friendCount));
        if (info.friends == null) {
            c.add(note(tr("profile.friends.hidden")), "wmin 0");
            return c;
        }
        if (info.friends.isEmpty()) {
            c.add(note(tr("profile.friends.empty")), "wmin 0");
            return c;
        }
        JPanel grid = new JPanel(Mig.of("insets 0, wrap " + Math.max(2, (rw - 28 + 5) / 79) + ", gap 5 8", "[74!,center]", ""));
        grid.setOpaque(false);
        final int first = 2 * Math.max(2, (rw - 28 + 5) / 79);
        boolean more = info.friends.size() > first;
        for (final Hub.By f : more && !allFriends ? info.friends.subList(0, first) : info.friends) {
            JLabel l = new JLabel(f.nick, new AccountUi.Avatar(f.nick, 46, null, false, f.uuid, f.avatar), SwingConstants.CENTER);
            l.putClientProperty("html.disable", Boolean.TRUE);
            l.setVerticalTextPosition(SwingConstants.BOTTOM);
            l.setHorizontalTextPosition(SwingConstants.CENTER);
            l.setFont(l.getFont().deriveFont(11.5f));
            l.setForeground(ProfileBadges.nickColor(f.badges, LookTheme.palette().text2));
            l.setToolTipText(f.nick);
            click(l, () -> host.open(f.nick));
            grid.add(l, "w 74!");
        }
        c.add(grid, "wmin 0");
        if (more) c.add(DockView.secondary(null, tr(allFriends ? "profile.friends.less" : "profile.friends.all"), this::toggleFriends), "growx 0, alignx center, gaptop 6");
        return c;
    }

    private JPanel shots() {
        JPanel c = section(tr("profile.section.shots"));
        shotLabels.clear();
        if (info.shots.isEmpty()) {
            c.add(note(tr(own ? "profile.shots.emptyMine" : "profile.shots.empty")), "wmin 0");
            return c;
        }
        final int cols = Math.max(1, Math.min(3, (rw - 28 + 8) / (SHOT_MIN + 8))), sw = (rw - 28 - 8 * (cols - 1)) / cols, sh = sw * 9 / 16;
        JPanel grid = new JPanel(Mig.of("insets 0, wrap " + cols + ", gap 8 10", "[" + sw + "!]", "[]"));
        grid.setOpaque(false);
        for (int n = 0; n < info.shots.size(); n++) {
            final int at = n;
            final String sid = info.shots.get(n);
            final JComponent cell = new ShotCell(sid);
            cell.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            cell.addMouseListener(new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isRightMouseButton(e)) shotMenu(sid).show(cell, e.getX(), e.getY());
                    else if (e.getButton() == MouseEvent.BUTTON1) ScreenshotViewer.shared(host.window(), info.shots, at, ProfilePage.this::load);
                }
            });
            // 20.12.2026 (гаммер: «лайкати та коментувати скріншоти можна було і прямо в гравця, під кожним скріншотом»):
            // ті самі лайки і коментарі, що в «Скріншотах спільноти»
            JPanel one = new JPanel(Mig.of("insets 0, gap 0 2, wrap 1", "[" + sw + "!]", "[" + sh + "!][]"));
            one.setOpaque(false);
            one.add(cell, "w " + sw + "!, h " + sh + "!");
            one.add(shotBar(sid), "w " + sw + "!");
            grid.add(one);
        }
        c.add(grid, "wmin 0");
        return c;
    }

    /** Скрін цілком, мініатюра з того самого кешу, що в «Скріншотах спільноти». */
    private static final class ShotCell extends JComponent {
        private final String sid;

        ShotCell(String sid) {
            this.sid = sid;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth(), h = getHeight();
            BufferedImage img = ShotPage.Pics.get(sid, true, this);
            if (img != null) {
                DevicePixels.draw(g, HubView.Round.of(img, w, h, 10, DevicePixels.scale(g), FunIcon.Kind.CAMERA), 0, 0, w, h);
            } else {
                g.setColor(LookTheme.palette().surface2);
                g.fillRoundRect(0, 0, w, h, 10, 10);
                Icon i = new FunIcon(FunIcon.Kind.CAMERA, 26);
                i.paintIcon(this, g, (w - i.getIconWidth()) / 2, (h - i.getIconHeight()) / 2);
            }
            g.dispose();
        }
    }

    /** Серце і коментарі під скріном; клік по коментарях відкриває скрін з коментарями окремим вікном. */
    private JPanel shotBar(final String sid) {
        JPanel bar = new JPanel(Mig.of("insets 0, gap 1 0", "[pref!][pref!][pref!]push", "[28!]"));
        bar.setOpaque(false);
        final FeedView.HeartButton heart = new FeedView.HeartButton(Shots.liked(sid), Shots.likes(sid, 0), on -> CommunityDock.background(
                () -> Shots.like(sid, on), x -> {
                }, CommunityDock::toastError));
        heart.setMargin(new Insets(2, 4, 2, 4)); // 22.12.2026: з числом біля серця п'ята зірка обрізалась
        heart.setToolTipText(tr("profile.shot.likeTip"));
        final JButton talk = CommunityDock.flat(new JButton(new FunIcon(FunIcon.Kind.CHAT, 16)));
        talk.setMargin(new Insets(2, 4, 2, 4));
        talk.setIconTextGap(5);
        talk.setFont(Fonts.derive(talk.getFont(), Font.BOLD, 12f));
        talk.setToolTipText(tr("profile.shot.commentsTip"));
        talk.addActionListener(e -> ScreenshotViewer.shared(host.window(), info.shots, Math.max(0, info.shots.indexOf(sid)), this::load));
        final FeedView.StarsBar stars = new FeedView.StarsBar(Shots.rating(sid, 0, 0), !own, n -> CommunityDock.background(
                () -> Shots.rate(sid, n), x -> {
                }, CommunityDock::toastError));
        Runnable upd = () -> {
            heart.set(Shots.liked(sid), Shots.likes(sid, 0));
            talk.setText(String.valueOf(Shots.comments(sid, 0)));
            stars.set(Shots.rating(sid, 0, 0));
        };
        upd.run();
        shotLabels.add(upd);
        bar.add(heart);
        bar.add(talk);
        bar.add(stars.small());
        return bar;
    }

    private JPopupMenu shotMenu(final String sid) {
        JPopupMenu m = new JPopupMenu();
        if (own || PlayerCard.isMod()) {
            JMenuItem rm = new JMenuItem(tr(own ? "profile.shot.remove" : "profile.delete"));
            rm.addActionListener(e -> {
                if (!own) {
                    ModTools.remove(host.window(), "shot", sid, tr("community.mod.removeShot"), tr("community.mod.removeShotAsk", nick), null, this::load);
                    return;
                }
                CommunityDock.background(() -> {
                    Profile.unshare(sid);
                    return null;
                }, r -> load(), CommunityDock::toastError);
            });
            m.add(rm);
        }
        if (!own) {
            JMenuItem rep = new JMenuItem(tr("profile.report"));
            rep.addActionListener(e -> report(tr("profile.reportShot", nick), why -> Profile.reportShot(sid, why)));
            m.add(rep);
        }
        return m;
    }

    private JPanel works() {
        JPanel c = section(tr("profile.section.works"));
        if (info.works.isEmpty()) c.add(note(tr(own ? "profile.works.emptyMine" : "profile.works.empty")), "wmin 0");
        for (final Hub.Item i : info.works) {
            JPanel row = new JPanel(Mig.of("insets 4 0 4 0, gap 10 0, fillx", "[][0:0:,grow,fill]", "[]0[]"));
            row.setOpaque(false);
            row.add(FunIcon.label(HubView.icon(i.kind), 28), "spany 2, aligny center");
            row.add(DockUi.plain(HubView.name(i), 13.5f, true, LookTheme.palette().accentText), "wrap, wmin 0");
            String what = HubView.one(i.kind);
            row.add(DockUi.plain(what + " · " + tr("profile.works.sub", i.likes, i.got), 12f, false, LookTheme.palette().text3), "wmin 0");
            row.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            row.setToolTipText(tr("profile.works.open"));
            click(row, () -> {
                host.close();
                CommunityDock.openPub(i.id, i.kind);
            });
            c.add(row, "wmin 0");
        }
        return c;
    }

    // ------------------------------------------------------------------ стіна

    private JPanel posts;
    private String wallWhy;
    private final java.util.Map<Long, JPanel> rows = new java.util.HashMap<Long, JPanel>();
    /** Під якими записами поле коментаря відкрите (недописане лишається) і де показано всі коментарі. */
    private final java.util.Map<Long, ChatInput> replies = new java.util.HashMap<Long, ChatInput>();
    private final java.util.Set<Long> unfolded = new java.util.HashSet<Long>();
    /** Скільки останніх коментарів видно одразу. */
    private static final int SAID = 3;

    /** Поле вводу і вже показані записи залишаються на місці, додаються чи зникають лише самі записи. */
    private void wall() {
        String why = writeBlock();
        if (posts == null || !java.util.Objects.equals(why, wallWhy)) {
            wallWhy = why;
            JPanel c = section(tr("profile.section.wall"));
            if (why == null) {
                if (input == null) input = new ChatInput(tr("profile.wall.hint"), Profile.WALL, this::send); // недописане переживає іншу ширину панелі
                JPanel say = new JPanel(new BorderLayout(8, 0));
                say.setOpaque(false);
                say.add(input, BorderLayout.CENTER);
                JPanel low = new JPanel(new BorderLayout());
                low.setOpaque(false);
                low.add(new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 18), 38, LookTheme.palette().accent, tr("community.send"), null, this::send), BorderLayout.SOUTH);
                say.add(low, BorderLayout.EAST);
                c.add(say, "wmin 0, gapbottom 6");
            } else {
                c.add(note(why, ww - 28), "wmin 0, gapbottom 6");
            }
            posts = new JPanel(Mig.of("insets 0, wrap 1, fillx, gap 0 6", "[0:0:,grow,fill]", ""));
            posts.setOpaque(false);
            c.add(posts, "wmin 0");
            wallBox.removeAll();
            wallBox.add(c);
        }
        posts.removeAll();
        java.util.Set<Long> live = new java.util.HashSet<Long>();
        // 23.12.2026: де писати не можна (стіну закрито, лише друзі), «Можеш написати першим!» не показувати: досить причини вище
        if (info.wall.isEmpty() && (own || why == null)) posts.add(note(tr(own ? "profile.wall.emptyMine" : "profile.wall.empty"), ww - 28), "wmin 0");
        // нові вгорі, як на стіні
        for (int n = info.wall.size() - 1; n >= 0; n--) {
            Profile.Post p = info.wall.get(n);
            live.add(p.wid);
            JPanel row = rows.get(p.wid);
            // 24.12.2026: інші коментарі, інакше право писати чи відкрите поле: цей запис складається заново, решта лишається
            StringBuilder k = new StringBuilder().append(why == null).append(replies.containsKey(p.wid)).append(unfolded.contains(p.wid)).append(p.said).append(say(p.by, p.text));
            for (Hub.Comment c : p.comments) k.append('|').append(c.cid).append(say(c.by, c.text)).append(FriendsPanel.ago(Math.max(0, info.now - c.at)));
            if (row == null || !k.toString().equals(row.getClientProperty("gc.said"))) {
                rows.put(p.wid, row = post(p));
                row.putClientProperty("gc.said", k.toString());
            } else ((JLabel) row.getClientProperty("gc.when")).setText(FriendsPanel.ago(Math.max(0, info.now - p.at)));
            posts.add(row, "wmin 0");
        }
        rows.keySet().retainAll(live);
        replies.keySet().retainAll(live);
        if (info.wallMore) posts.add(note(tr("profile.wall.more"), ww - 28), "wmin 0");
        wallBox.revalidate();
        wallBox.repaint();
    }

    /** null: можна писати; інакше чому ні. */
    private String writeBlock() {
        if (ServerAccount.saved() == null) return tr("profile.wall.login");
        if (own) return null;
        if (Profile.WALL_OFF.equals(info.wallMode)) return tr("profile.wall.off");
        if (Profile.WALL_FRIENDS.equals(info.wallMode) && CommunityDock.relation(Friends.state(), nick) != CommunityDock.Rel.FRIEND) {
            return tr("profile.wall.friendsOnly");
        }
        return null;
    }

    private JPanel post(final Profile.Post p) {
        final JPanel row = LookUi.card("insets 8 10 8 10, gap 10 2, fillx", "[][0:0:,grow,fill]", "[]2[]");
        AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(p.by.nick, 34, null, false, p.by.uuid, p.by.avatar), () -> host.open(p.by.nick));
        row.add(face, "spany 2, aligny top, " + face.at());
        JPanel head = new JPanel(Mig.of("insets 0, gap 8 0", "[][grow]", "[]"));
        head.setOpaque(false);
        JLabel who = DockUi.plain(p.by.nick, 13f, true, ProfileBadges.nickColor(p.by.badges, LookTheme.palette().text));
        who.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        click(who, () -> host.open(p.by.nick));
        head.add(who);
        JLabel when = DockUi.plain(FriendsPanel.ago(Math.max(0, info.now - p.at)), 11.5f, false, LookTheme.palette().text3);
        row.putClientProperty("gc.when", when);
        head.add(when);
        row.add(head, "wrap, wmin 0");
        row.add(body(say(p.by, p.text), ww - 28 - 20 - 44), "wrap, wmin 0");
        JPanel auto = p.by.mine() ? null : com.gummer.launcher.look.Say.note(com.gummer.launcher.manage.DescTranslate.POST, this::wall, p.text);
        if (auto != null) row.add(auto, "skip 1, wrap, wmin 0");
        JComponent talk = talk(p, ww - 28 - 20 - 44);
        if (talk != null) row.add(talk, "skip 1, wmin 0, gaptop 4");
        final JPopupMenu m = postMenu(p);
        if (m.getComponentCount() > 0) {
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isRightMouseButton(e)) m.show(e.getComponent(), e.getX(), e.getY());
                }
            };
            row.addMouseListener(ma);
            for (Component x : row.getComponents()) if (x != talk) x.addMouseListener(ma);
        }
        return row;
    }

    /** 24.12.2026 (гаммер: «додай коментарі до написів на стінах»): останні коментарі, кнопка і поле вводу під записом. */
    private JComponent talk(final Profile.Post p, int w) {
        final boolean may = wallWhy == null;
        if (p.comments.isEmpty() && !may) return null;
        JPanel c = new JPanel(Mig.of("insets 0, wrap 1, fillx, gap 0 5", "[0:0:,grow,fill]", ""));
        c.setOpaque(false);
        int from = unfolded.contains(p.wid) ? 0 : Math.max(0, p.comments.size() - SAID);
        if (from > 0) {
            c.add(small(tr("profile.wall.allComments", p.said), () -> {
                unfolded.add(p.wid);
                wall();
            }), "growx 0, wmin 0");
        }
        for (Hub.Comment x : p.comments.subList(from, p.comments.size())) c.add(said(x, w), "wmin 0");
        if (!may) return c;
        final ChatInput in = replies.get(p.wid);
        if (in == null) {
            c.add(small(tr("profile.wall.comment"), () -> {
                final ChatInput fresh = new ChatInput(tr("community.hub.commentHint"), Profile.WALL, () -> reply(p.wid));
                replies.put(p.wid, fresh);
                wall();
                SwingUtilities.invokeLater(() -> {
                    fresh.area.requestFocusInWindow();
                    fresh.scrollRectToVisible(new Rectangle(0, 0, fresh.getWidth(), fresh.getHeight() + 12));
                });
            }), "growx 0, wmin 0");
        } else {
            JPanel say = new JPanel(new BorderLayout(6, 0));
            say.setOpaque(false);
            say.add(in, BorderLayout.CENTER);
            JPanel low = new JPanel(new BorderLayout());
            low.setOpaque(false);
            low.add(new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 16), 34, LookTheme.palette().accent, tr("community.send"), null, () -> reply(p.wid)), BorderLayout.SOUTH);
            say.add(low, BorderLayout.EAST);
            c.add(say, "wmin 0");
        }
        return c;
    }

    private static JButton small(String text, final Runnable r) {
        JButton b = CommunityDock.flat(new JButton(text));
        b.setFont(Fonts.derive(b.getFont(), Font.BOLD, 12f));
        b.setForeground(LookTheme.palette().accentText);
        b.setMargin(new Insets(1, 0, 1, 0));
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.addActionListener(e -> r.run());
        return b;
    }

    /** Коментар під записом: кошик (свій, на своїй стіні, модератор) або прапорець для скарги. */
    private JPanel said(final Hub.Comment x, int w) {
        JPanel r = new JPanel(Mig.of("insets 0, gap 8 0, fillx", "[][0:0:,grow,fill][pref!]", "[]0[]"));
        r.setOpaque(false);
        AccountUi.Face face = new AccountUi.Face(new AccountUi.Avatar(x.by.nick, 24, null, false, x.by.uuid, x.by.avatar), () -> host.open(x.by.nick));
        r.add(face, "spany 2, aligny top, gaptop 2, " + face.at());
        JPanel head = new JPanel(Mig.of("insets 0, gap 8 0", "[][grow]", "[]"));
        head.setOpaque(false);
        JLabel who = DockUi.plain(x.by.nick, 12.5f, true, ProfileBadges.nickColor(x.by.badges, LookTheme.palette().text));
        click(who, () -> host.open(x.by.nick));
        head.add(who);
        head.add(DockUi.plain(FriendsPanel.ago(Math.max(0, info.now - x.at)), 11f, false, LookTheme.palette().text3));
        r.add(head, "wmin 0");
        final boolean may = x.by.mine() || own || PlayerCard.isMod();
        JButton b = CommunityDock.flat(new JButton(new FunIcon(may ? FunIcon.Kind.TRASH : FunIcon.Kind.FLAG, 14)));
        b.setMargin(new Insets(0, 2, 0, 2));
        b.setToolTipText(tr(may ? "community.hub.commentDelete" : "community.menu.report"));
        b.addActionListener(e -> {
            if (!CommunityDock.needLogin()) return;
            if (!may) {
                report(tr("community.report.titleMsg", x.by.nick), why -> Profile.reportComment(x.cid, why));
                return;
            }
            if (JOptionPane.showConfirmDialog(host.window(), tr("community.hub.commentDeleteAsk"), tr("community.hub.commentDelete"),
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
            CommunityDock.background(() -> {
                Profile.deleteComment(x.cid);
                return null;
            }, v -> load(), CommunityDock::toastError);
        });
        r.add(b, "wrap");
        r.add(DockUi.fixed(KidUi.said(say(x.by, x.text), 13f, false), w - 32), "spanx 2, wmin 0");
        JPanel auto = x.by.mine() ? null : com.gummer.launcher.look.Say.note(com.gummer.launcher.manage.DescTranslate.POST, this::wall, x.text);
        if (auto != null) r.add(auto, "newline, skip 1, spanx 2, wmin 0");
        return r;
    }

    private void reply(final long wid) {
        final ChatInput in = replies.get(wid);
        if (sending || in == null) return;
        final String text = in.area.getText().trim();
        if (text.isEmpty()) return;
        sending = true;
        CommunityDock.background(() -> {
            Profile.comment(wid, text);
            return null;
        }, r -> {
            sending = false;
            replies.remove(wid);
            load();
        }, ex -> {
            sending = false;
            CommunityDock.toastError(ex);
        });
    }

    private JPopupMenu postMenu(final Profile.Post p) {
        JPopupMenu m = new JPopupMenu();
        boolean mine = p.by.mine();
        if (mine || own || PlayerCard.isMod()) {
            JMenuItem del = new JMenuItem(tr("profile.delete"));
            del.addActionListener(e -> CommunityDock.background(() -> {
                Profile.deletePost(p.wid);
                return null;
            }, r -> load(), CommunityDock::toastError));
            m.add(del);
        }
        if (!mine && ServerAccount.saved() != null) {
            JMenuItem rep = new JMenuItem(tr("profile.report"));
            rep.addActionListener(e -> report(tr("profile.reportPost", nick), why -> Profile.reportPost(p.wid, why)));
            m.add(rep);
        }
        return m;
    }

    private void send() {
        if (sending || input == null) return;
        final String text = input.area.getText().trim();
        if (text.isEmpty()) return;
        sending = true;
        CommunityDock.background(() -> {
            Profile.write(nick, text);
            return null;
        }, r -> {
            sending = false;
            input.area.setText("");
            load();
        }, ex -> {
            sending = false;
            CommunityDock.toastError(ex);
        });
    }

    // ------------------------------------------------------------------ дрібниці

    private interface Report {
        void send(String why) throws Exception;
    }

    private void report(String title, final Report r) {
        if (!CommunityDock.needLogin()) return;
        final String why = CommunityDock.askReason(host.window(), title, null);
        if (why == null) return;
        CommunityDock.background(() -> {
            r.send(why);
            return null;
        }, x -> Toasts.done(FunIcon.Kind.SHIELD, tr("community.report.sentTitle"), tr("community.report.sent")), CommunityDock::toastError);
    }

    private static void click(JComponent c, final Runnable r) {
        c.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        c.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getButton() == MouseEvent.BUTTON1) r.run();
            }
        });
    }
}
