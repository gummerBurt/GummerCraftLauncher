/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Drops;
import com.gummer.launcher.account.Forum;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.Lobby;
import com.gummer.launcher.account.Party;
import com.gummer.launcher.account.Shots;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.ProjectLink;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Matcher;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав: «Поділитись будь-чим у розмову»): позначки в повідомленнях ({@link Community#MARK}) живими
 * картками і вікно «Поділитись» (друзі та чат паті).
 */
final class ShareCards {
    /** Найбільше карток під одним повідомленням. */
    private static final int MAX = 3;

    private ShareCards() {
    }

    static boolean has(String text) {
        return text.contains("[gc") && Community.MARK.matcher(text).find() || ProjectLink.has(text);
    }

    /** Текст без позначок і без адрес проєктів окремим рядком: їх показують картки. */
    static String words(String text) {
        text = ProjectLink.strip(text);
        return text.contains("[gc") ? Community.MARK.matcher(text).replaceAll("").trim() : text.trim();
    }

    /** У повідомленні лише наліпка: малюється без бульбашки. */
    static boolean onlySticker(String text) {
        Matcher m = Community.MARK.matcher(text.trim());
        return m.matches() && "st".equals(m.group(1));
    }

    /** Одним рядком: для сповіщень, списку розмов і цитат. */
    static String plain(String text) {
        if (!text.contains("[gc")) return text;
        Matcher m = Community.MARK.matcher(text);
        StringBuffer b = new StringBuffer();
        while (m.find()) m.appendReplacement(b, Matcher.quoteReplacement("pack".equals(m.group(1)) ? tr("share.inText")
                : "file".equals(m.group(1)) ? tr("share.in.file" + (Drops.kindOf(m.group(2)).isEmpty() ? "" : "." + Drops.kindOf(m.group(2)))) : tr("share.in." + m.group(1), m.group(2))));
        return m.appendTail(b).toString().trim();
    }

    /** Картка фіксованої ширини: висота одразу під неї (вузька картка збірки має кнопку під текстом). */
    static String wide(JComponent card, int w) {
        if (card instanceof JLabel) return ""; // наліпка
        card.setSize(w, 1);
        return "w " + w + "!";
    }

    /** Картки повідомлення, до {@link #MAX}. */
    static List<JComponent> cards(String text) {
        List<JComponent> out = new ArrayList<JComponent>();
        for (ProjectLink l : ProjectLink.in(text)) if (out.size() < MAX) out.add(project(l));
        if (!text.contains("[gc")) return out;
        Matcher m = Community.MARK.matcher(text);
        List<String> had = new ArrayList<String>();
        while (m.find() && out.size() < MAX) {
            if (had.contains(m.group())) continue;
            had.add(m.group());
            JComponent c = card(m.group(1), m.group(2));
            if (c != null) out.add(c);
        }
        return out;
    }

    private static JComponent card(String kind, String ref) {
        switch (kind) {
            case "pack":
                return BuildShare.card(ref);
            case "st":
                return Stickers.has(ref) ? Stickers.view(Integer.parseInt(ref)) : null;
            case "pub":
                return new Card(FunIcon.Kind.ROCKET, "pub:" + ref, () -> {
                    Hub.Item i = Hub.info(ref).item;
                    boolean look = Hub.LOOK.equals(i.kind);
                    return new Data(i.title, i.isSchem() || i.isSkin() ? HubView.one(i.kind) + " · " + i.by.nick : look ? tr("community.share.look", i.by.nick) : tr("community.share.build", HubView.version(i.loader, i.mc), i.by.nick), i, null);
                }, () -> CommunityDock.openPub(ref));
            case "shot":
                return new Card(FunIcon.Kind.CAMERA, "shot:" + ref, () -> {
                    Shots.Shot s = Shots.info(ref).shot;
                    Data d = new Data(tr("community.share.shot"), s.by.nick, null, ref);
                    d.pack = s.pack;
                    d.mine = s.by.mine();
                    return d;
                }, () -> CommunityDock.openShotPage(ref));
            case "topic":
                return new Card(FunIcon.Kind.FORUM, "topic:" + ref, () -> {
                    Forum.Topic t = Forum.topic(Long.parseLong(ref), 0).topic;
                    Data d = new Data(t.title, tr(Forum.NEWS.equals(t.board) ? "community.share.news" : "community.share.topic"), null, null);
                    d.topic = true;
                    d.mine = t.by.mine();
                    return d;
                }, () -> CommunityDock.openTopic(Long.parseLong(ref)));
            case "lobby": // 22.12.2026: покликати в лоббі з чату
                return new Card(FunIcon.Kind.GLOBE, "lobby:" + ref, () -> {
                    Lobby.World w = Lobby.peek(ref);
                    return new Data(w.title, tr("community.share.lobby", LobbyView.about(w), w.by.nick), w);
                }, () -> LobbyView.openPage(ref));
            case "file":
                return SendThing.card(ref);
            case "user":
                Card c = new Card(null, "user:" + ref, () -> user(ref), () -> PlayerCard.open(CommunityDock.mainWindow(), ref));
                c.face.setIcon(new AccountUi.Avatar(ref, 34, null, false));
                return c;
            default:
                return null;
        }
    }

    /** 27.12.2026: мод, шейдер, ресурспак, мапа чи модпак за адресою. Клік відкриває його в каталозі, а там і «Встановити». */
    private static JComponent project(final ProjectLink l) {
        final ModrinthBrowse.Hit[] hit = {null};
        String key = l.key();
        ModrinthBrowse.Hit had = PROJECTS.get(key);
        if (had != null) hit[0] = had;
        return new Card(SendThing.icon(l.kind), Card.PIC_H, key, () -> {
            ModrinthBrowse.Hit h = l.find(BuildShare.launcher);
            if (h == null) throw com.gummer.launcher.account.FriendTransfer.error("project_gone");
            PROJECTS.put(key, h);
            hit[0] = h;
            Data d = new Data(LookUi.plainText(h.title), tr("send.card." + SendThing.key(h.kind), l.curse ? "CurseForge" : "Modrinth"), null, null);
            d.mine = true; // назву мода не перекладаємо
            d.icon = ModrinthBrowse.icon(h.iconUrl);
            return d;
        }, () -> {
            ModrinthBrowse.Hit h = hit[0];
            com.gummer.launcher.ui.UiHooks.OpenProject open = com.gummer.launcher.ui.UiHooks.openProject;
            if (h != null && (open == null || !open.open(h, h.kind, l.curse))) com.skcraft.launcher.swing.SwingHelper.openURL(ModrinthBrowse.projectUrl(h.kind, h), CommunityDock.mainWindow());
        }).act(tr("send.card.add"), tr("send.card.tip"));
    }

    private static final Map<String, ModrinthBrowse.Hit> PROJECTS = new ConcurrentHashMap<String, ModrinthBrowse.Hit>();

    /** Нік не перекладається. */
    private static Data user(String nick) {
        Data d = new Data(nick, tr("community.share.user"), null, null);
        d.mine = true;
        return d;
    }

    /** Що показує картка: назва, другий рядок, картинка публікації чи скріншота. */
    static final class Data {
        final String title, sub, shot;
        final Hub.Item pub;
        Lobby.World lobby;
        /** Іконка проєкту: видно цілою, а не обрізаною під скріншот. */
        BufferedImage icon;
        /** Збірка, у якій зроблено скрін. */
        String pack = "";
        /** Тема форуму: її назва перекладається в обох мовах, як на форумі; решта назв лише в англійському лаунчері. */
        boolean topic, mine;

        /** Що перекласти до показу. */
        List<String> words() {
            if (mine) return new ArrayList<String>();
            if (topic) return new ArrayList<String>(java.util.Collections.singletonList(title));
            return com.gummer.launcher.look.Say.titles(title, pack);
        }

        String title() {
            return topic && !mine ? com.gummer.launcher.look.Say.now(title, com.gummer.launcher.manage.DescTranslate.POST) : com.gummer.launcher.look.Say.title(title, mine);
        }

        String sub() {
            return pack.isEmpty() ? sub : sub + " · " + com.gummer.launcher.look.Say.title(pack, mine);
        }

        Data(String title, String sub, Lobby.World lobby) {
            this(title, sub, null, null);
            this.lobby = lobby;
            mine = lobby.mine;
        }

        Data(String title, String sub, Hub.Item pub, String shot) {
            this.title = title;
            this.sub = sub;
            this.pub = pub;
            this.shot = shot;
            mine = pub != null && pub.by.mine();
        }
    }

    /** Те саме посилання в розмові трапляється не раз: дані з першого показу. */
    private static final Map<String, Data> KNOWN = new ConcurrentHashMap<String, Data>();

    static final class Card extends JPanel {
        private static final int PIC_W = 72, PIC_H = 42;
        /** Вужча картка без кнопки: назві потрібне місце, а відкриває її клік будь-де. */
        private static final int WITH_BUTTON = 380;
        final JLabel face = new JLabel();
        private final JButton b;
        private Data data;
        /** Ширина картинки: скріншот широкий, іконка проєкту квадратна, і назві з сайтом більше місця. */
        private final int pw;

        Card(FunIcon.Kind icon, final String key, final java.util.concurrent.Callable<Data> load, final Runnable open) {
            this(icon, PIC_W, key, load, open);
        }

        Card(FunIcon.Kind icon, int pw, final String key, final java.util.concurrent.Callable<Data> load, final Runnable open) {
            super(Mig.of("insets 8 10 8 10, gap 10 0, fillx, hidemode 3", "[" + (icon == null ? "34" : String.valueOf(pw)) + "!][0:0:,grow,fill][]", "[]1[]"));
            this.pw = pw;
            setOpaque(false);
            LookTheme.Palette pal = LookTheme.palette();
            if (icon != null) face.setIcon(new Pic(icon));
            add(face, "cell 0 0 1 2, aligny center"); // клітинки явно: схована кнопка не має зсувати рядки
            final JLabel title = DockUi.plain(tr("share.loading"), 13f, true, pal.text), sub = DockUi.plain(" ", 11.5f, false, pal.text3);
            add(title, "cell 1 0, wmin 0");
            b = LookUi.secondary(new JButton(tr("community.share.open")));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            java.awt.event.MouseAdapter tap = new java.awt.event.MouseAdapter() {
                @Override
                public void mouseReleased(java.awt.event.MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && b.isEnabled() && e.getComponent().contains(e.getPoint())) open.run();
                }
            };
            addMouseListener(tap);
            title.addMouseListener(tap); // підказка на назві забирає клік собі
            b.setFont(b.getFont().deriveFont(12f));
            b.setMargin(new Insets(4, 9, 4, 9));
            b.addActionListener(e -> open.run());
            add(b, "cell 2 0 1 2");
            add(sub, "cell 1 1, wmin 0");
            setMaximumSize(new Dimension(Integer.MAX_VALUE, 64));
            java.util.function.Consumer<Data> set = d -> {
                KNOWN.put(key, d);
                com.gummer.launcher.look.Say.once(d.words(), () -> {
                    data = d;
                    title.setText(d.title());
                    title.setToolTipText(d.title());
                    sub.setText(d.sub());
                    repaint();
                });
            };
            if (KNOWN.containsKey(key)) set.accept(KNOWN.get(key));
            else CommunityDock.background(load, set, ex -> {
                title.setText(tr("community.share.gone"));
                sub.setText(CommunityDock.errorText(ex));
                setToolTipText(sub.getText()); // у вузькій розмові рядок обрізається
                title.setToolTipText(sub.getText());
                b.setEnabled(false);
            });
        }

        /** Інший напис на кнопці, ніж «Відкрити», і підказка картки. */
        Card act(String text, String tip) {
            b.setText(text);
            setToolTipText(tip);
            return this;
        }

        @Override
        public void setBounds(int x, int y, int w, int h) {
            b.setVisible(w >= WITH_BUTTON);
            super.setBounds(x, y, w, h);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette pal = LookTheme.palette();
            com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 12, pal.surface2, pal.line);
            g.dispose();
        }

        private final class Pic implements Icon {
            private final FunIcon stand;

            Pic(FunIcon.Kind k) {
                stand = new FunIcon(k, 28);
            }

            @Override
            public void paintIcon(Component c, Graphics g0, int x, int y) {
                BufferedImage im = data == null ? null : data.pub != null && data.pub.shots.length > 0 ? HubView.Pics.get(data.pub, data.pub.shots[0], true, Card.this)
                        : data.shot != null ? ShotPage.Pics.get(data.shot, true, Card.this)
                        : data.lobby != null && data.lobby.has(0) ? HubView.Pics.get(data.lobby, 0, true, Card.this) : data.icon;
                if (im == null) {
                    stand.paintIcon(c, g0, x + (pw - 28) / 2, y + (PIC_H - 28) / 2);
                    return;
                }
                Graphics2D g = DockUi.smooth(g0);
                boolean whole = data.icon != null;
                if (!whole) { // готова картинка: у чаті її малює кожен кадр прокрутки
                    com.gummer.launcher.look.DevicePixels.draw(g, HubView.Round.cover(im, pw, PIC_H, 10, com.gummer.launcher.look.DevicePixels.scale(g)), x, y, pw, PIC_H);
                    g.dispose();
                    return;
                }
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
                g.clip(whole ? new java.awt.geom.RoundRectangle2D.Double(x + (pw - PIC_H) / 2.0, y, PIC_H, PIC_H, 10, 10) : new java.awt.geom.RoundRectangle2D.Double(x, y, pw, PIC_H, 10, 10));
                double k = whole ? Math.min(PIC_H / (double) im.getWidth(), PIC_H / (double) im.getHeight()) : Math.max(pw / (double) im.getWidth(), PIC_H / (double) im.getHeight());
                int w = (int) Math.ceil(im.getWidth() * k), h = (int) Math.ceil(im.getHeight() * k);
                g.drawImage(im, x + (pw - w) / 2, y + (PIC_H - h) / 2, w, h, null);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return pw;
            }

            @Override
            public int getIconHeight() {
                return PIC_H;
            }
        }
    }

    // ------------------------------------------------------------------ «Поділитись»

    /** Надіслати другу {@code nick} або в чат лоббі {@code party} (тоді nick null). Не потік Swing. */
    interface To {
        void go(String nick, Party party) throws Exception;
    }

    /** Переслати друзям чи в паті повідомлення з чату. */
    static void send(Window owner, final String text) {
        send(owner, plain(text), to(text), null);
    }

    /** 22.12.2026 (гаммер: «додай варіант "Надіслати в чат"»): поділитись карткою з усіма в чаті, з друзями чи з паті. */
    static void share(Window owner, final String tag) {
        share(owner, tag, "");
    }

    /** {@code title}: назва того, чим діляться, під заголовком вікна; порожня: «Скріншот», «Лоббі». */
    static void share(Window owner, final String tag, String title) {
        String what = title == null ? "" : title.trim();
        if (what.isEmpty()) {
            what = plain(tag).trim();
            if (what.length() > 2 && what.startsWith("[") && what.endsWith("]")) what = Character.toUpperCase(what.charAt(1)) + what.substring(2, what.length() - 1);
        }
        send(owner, what, to(tag), () -> tag);
    }

    /**
     * 27.12.2026: спершу файл на сервер, потім повідомлення. {@code tag} працює у фоні один раз, скільком би друзям не
     * надсилали; з помилкою її видно в рядку, і можна спробувати ще.
     */
    static void share(Window owner, final java.util.concurrent.Callable<String> tag, String title) {
        final String[] got = {null};
        final java.util.concurrent.Callable<String> once = () -> {
            synchronized (got) {
                return got[0] != null ? got[0] : (got[0] = tag.call());
            }
        };
        send(owner, title, (nick, party) -> to(once.call()).go(nick, party), once);
    }

    private static To to(final String text) {
        return (nick, party) -> {
            if (nick == null) party.say(text);
            else Friends.act("msg_send", "nick", nick, "text", text);
        };
    }

    static void send(Window owner, String what, To to) {
        send(owner, what, to, null);
    }

    /** Кому надіслати: чат, паті та друзі, спершу ті, з ким листувались останніми. {@code what}: що саме, під заголовком; {@code chat}: текст для загального чату (null: туди не пропонуємо). */
    private static void send(Window owner, String what, final To to, final java.util.concurrent.Callable<String> chat) {
        if (!CommunityDock.needLogin()) return;
        Friends.State s = Friends.state();
        final JDialog d = DockUi.dialog(owner, tr("community.share.title"), false);
        final int w = 360;
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.SEND, tr("community.share.title"), what.length() > 160 ? what.substring(0, 160) + "…" : what, w));
        CommunityDock.Rows list = new CommunityDock.Rows();
        LookTheme.Palette p = LookTheme.palette();
        if (chat != null) {
            list.add(row(FunIcon.label(FunIcon.Kind.CHAT, 32), tr("community.share.all"), p.text, tr("community.share.toChat"), () -> {
                Community.send(chat.call(), 0);
                return null;
            }));
        }
        boolean nobody = true;
        if (s != null) for (final Party in : s.parties) {
            nobody = false;
            list.add(row(FunIcon.label(FunIcon.Kind.PARTY, 32), tr("community.share.party", PartyView.title(in)), p.text, tr("friends.msg.send"), () -> {
                to.go(null, in);
                return null;
            }));
        }
        List<Friends.Friend> fs = s == null ? new ArrayList<Friends.Friend>() : MessagesPanel.byLast(s.friends);
        for (final Friends.Friend f : fs) {
            list.add(row(new JLabel(new AccountUi.Avatar(f, 32, f.online, false)), f.nick, p.text, tr("friends.msg.send"), () -> {
                to.go(f.nick, null);
                return null;
            }));
        }
        if (nobody && fs.isEmpty()) {
            list.add(DockView.empty(FunIcon.Kind.FRIENDS, tr("community.share.none"), DockView.primary(FunIcon.Kind.LINK, tr("community.people.invite"), () -> {
                d.dispose();
                PeopleView.codeDialog(CommunityDock.mainWindow());
            })));
        }
        JScrollPane sp = DockView.scroll(list);
        c.add(sp, "h " + Math.max(120, Math.min(360, list.getPreferredSize().height + 6)) + "!");
        JButton ok = LookUi.secondary(new JButton(tr("serverAccount.close")));
        ok.addActionListener(e -> d.dispose());
        c.add(DockUi.buttons(ok));
        DockUi.show(d, c, owner);
    }

    private static JPanel row(JComponent face, String name, Color fg, String act, final java.util.concurrent.Callable<?> work) {
        JPanel r = new JPanel(Mig.of("insets 5 4 5 8, gap 10 0, fillx", "[][0:0:,grow,fill][]", ""));
        r.setOpaque(false);
        r.setBorder(new EmptyBorder(0, 0, 0, 0));
        r.add(face);
        r.add(DockUi.plain(name, 13.5f, true, fg), "wmin 0");
        final JButton b = LookUi.secondary(new JButton(act));
        b.setFont(b.getFont().deriveFont(12f));
        b.setMargin(new Insets(3, 10, 3, 10));
        b.addActionListener(e -> {
            b.setEnabled(false);
            CommunityDock.background(work, x -> b.setText(tr("community.share.sent")), ex -> {
                b.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        r.add(b);
        r.setMaximumSize(new Dimension(Integer.MAX_VALUE, r.getPreferredSize().height));
        return r;
    }
}
