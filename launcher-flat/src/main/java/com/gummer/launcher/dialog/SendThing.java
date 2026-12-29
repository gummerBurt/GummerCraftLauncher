/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Drops;
import com.gummer.launcher.account.FriendTransfer;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.SearchFocus;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModInfo;
import com.gummer.launcher.manage.ModPages;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.ModrinthBrowse.Kind;
import com.gummer.launcher.manage.WorldImport;
import com.gummer.launcher.manage.Worlds;
import com.gummer.launcher.modrinth.MrpackExport;
import com.gummer.launcher.schem.Schem;
import com.gummer.launcher.schem.SchemFiles;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 27.12.2026 (гаммер: «аби гравці могли надіслати окремо моди, шейдери, ресурспаки, схематики, мапи та скіни», «все це
 * варто дозволяти слати і в чат, особливо скіни (окрім світів)»). Мод, шейдер, ресурспак і мапа йдуть посиланням на Modrinth
 * чи CurseForge: чужі файли через наш сервер не передаємо. Скін і схематика йдуть з сервера ГК, без публікації у
 * «Спільноті». Світ лише другу, до 300 МБ на 7 днів.
 */
final class SendThing {

    private SendThing() {
    }

    static FunIcon.Kind icon(Kind k) {
        return k == Kind.SHADER ? FunIcon.Kind.SUN : k == Kind.RESOURCEPACK ? FunIcon.Kind.PALETTE : k == Kind.WORLD ? FunIcon.Kind.MAP
                : k == Kind.MODPACK ? FunIcon.Kind.BOX : FunIcon.Kind.WRENCH;
    }

    static String key(Kind k) {
        return k == Kind.SHADER ? "shader" : k == Kind.RESOURCEPACK ? "rp" : k == Kind.WORLD ? "map" : k == Kind.MODPACK ? "pack" : "mod";
    }

    static String noExt(String name) {
        int dot = name.lastIndexOf('.');
        return dot > 0 ? name.substring(0, dot) : name;
    }

    // ------------------------------------------------------------------ меню біля поля вводу

    /** Решта пунктів після «Збірка». {@code friend} null: загальний чат або паті, світ туди не надсилається. */
    static void items(JPopupMenu menu, final JComponent at, final Consumer<String> send, final String friend) {
        final Window w = SwingUtilities.getWindowAncestor(at);
        for (final Kind k : new Kind[]{Kind.MOD, Kind.RESOURCEPACK, Kind.SHADER}) {
            DockUi.item(menu, icon(k), tr("send.kind." + key(k)), () -> new Pick(w, k, f -> page(w, f.file, k, send)).show());
        }
        if (UiHooks.openCatalog != null) DockUi.item(menu, icon(Kind.WORLD), tr("send.kind.map"), () -> catalog(Kind.WORLD));
        DockUi.item(menu, FunIcon.Kind.SKIN, tr("send.kind.skin"), () -> {
            Launcher l = BuildShare.launcher;
            if (l != null) SkinCatalogWindow.choose(w, l.getBaseDir(), (px, slim) -> CommunityDock.background(() -> skinTag(px, slim), send, CommunityDock::toastError));
        });
        DockUi.item(menu, FunIcon.Kind.BLUEPRINT, tr("send.kind.schem"), () -> schemPick(w, send));
        if (friend != null) DockUi.item(menu, FunIcon.Kind.GRASS, tr("send.kind.world"), () -> new Pick(w, Kind.WORLD, f -> worldTo(w, f.file, friend, send)).show());
    }

    /** «Збірка»: вікно з пошуком по всіх збірках, якими можна поділитись. */
    static void build(final Window w, final Launcher l, final Consumer<String> send) {
        build(w, tr("send.go"), tr("share.goneSub"), in -> FriendInvite.share(w, l, in, send));
    }

    private static long when(Instance in) {
        return in.getLastAccessed() == null ? 0L : in.getLastAccessed().getTime();
    }

    static void build(final Window w, final String go, final String about, final Consumer<Instance> use) {
        CommunityDock.background(() -> things(null, Kind.MODPACK), all -> {
            if (all.isEmpty()) JOptionPane.showMessageDialog(w, KidUi.dialogText(tr("share.none"), 420), tr("share.sendTitle"), JOptionPane.INFORMATION_MESSAGE);
            else {
                Pick p = new Pick(w, all, about, t -> use.accept(t.build));
                p.go.setText(go);
                p.show();
            }
        }, CommunityDock::toastError);
    }

    /** Каталог, де «Надіслати» є під кожною назвою. */
    private static void catalog(Kind k) {
        UiHooks.openCatalog.accept(k);
        Toasts.done(icon(k), tr("send.catalog"), tr("send.catalogText"));
    }

    // ------------------------------------------------------------------ посилання

    /** «Надіслати» в рядку мода, ресурспака чи шейдера збірки: спершу шукаємо його сторінку, потім питаємо, кому. */
    static void file(final Window owner, File f, String title, Kind k) {
        if (!CommunityDock.needLogin()) return;
        page(owner, f, k, url -> ShareCards.share(owner, url, title));
    }

    private static void page(final Window owner, final File f, final Kind k, final Consumer<String> use) {
        final JComponent at = owner instanceof RootPaneContainer ? ((RootPaneContainer) owner).getRootPane() : null;
        if (at != null) at.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
        CommunityDock.background(() -> {
            String url = ModPages.resolve(Collections.singletonList(f)).get(f);
            return new String[]{url == null || url.isEmpty() ? null : url};
        }, r -> {
            if (at != null) at.setCursor(null);
            if (r[0] != null) use.accept(r[0]);
            else JOptionPane.showMessageDialog(owner, KidUi.dialogText(tr("send.noPage." + key(k), f.getName()), 420), tr("send.title"), JOptionPane.INFORMATION_MESSAGE);
        }, ex -> {
            if (at != null) at.setCursor(null);
            CommunityDock.toastError(ex);
        });
    }

    // ------------------------------------------------------------------ скін

    private static String skinTag(int[] px, boolean slim) throws IOException {
        return Drops.tag(Drops.SKIN, Drops.sendSkin(SkinPaint.png(px), slim));
    }

    static void skin(Window owner, final int[] px, final boolean slim) {
        if (px != null && CommunityDock.needLogin()) ShareCards.share(owner, () -> skinTag(px, slim), tr("send.kind.skin"));
    }

    // ------------------------------------------------------------------ схематика

    private static final class Ready {
        final File file;
        final Schem schem;
        final String title, mc;

        Ready(SchemFiles.Found f, Schem s) {
            file = f.file;
            schem = s;
            title = SchemUi.Pick.title(f, s);
            mc = SchemUi.game(s, f.in);
        }

        String tag() throws IOException, InterruptedException {
            Launcher l = BuildShare.launcher;
            File gz = SchemUi.packed(file, l.getTemporaryDir());
            try {
                return Drops.tag(Drops.SCHEM, Drops.sendSchem(gz, title, mc, schem));
            } finally {
                if (!gz.equals(file)) gz.delete(); // своя тимчасова копія
            }
        }
    }

    /** «Надіслати» в рядку схематики збірки. */
    static void schem(final Window owner, final File f, final Instance in) {
        if (!CommunityDock.needLogin()) return;
        CommunityDock.background(() -> {
            if (f.length() > Schem.MAX_BYTES) throw FriendTransfer.error("schem_big");
            try {
                return new Ready(new SchemFiles.Found(f, in), Schem.read(f));
            } catch (IOException e) {
                throw FriendTransfer.error("schem_bad");
            }
        }, r -> ShareCards.share(owner, r::tag, r.title), CommunityDock::toastError);
    }

    private static void schemPick(Window owner, final Consumer<String> send) {
        final int w = 440;
        final JDialog d = DockUi.dialog(owner, tr("send.kind.schem"), true);
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.BLUEPRINT, tr("send.kind.schem"), tr("send.schem.sub"), w));
        final JButton go = LookUi.primary(new JButton(tr("send.go")));
        go.setEnabled(false);
        final Ready[] now = {null};
        final SchemUi.Pick pick = new SchemUi.Pick(w, null, (f, s, img) -> {
            now[0] = new Ready(f, s);
            go.setEnabled(true);
        }, () -> DockUi.refit(d));
        c.add(pick);
        go.addActionListener(e -> {
            final Ready r = pick.found == null ? null : now[0]; // обрана інша, яку ще читаємо
            if (r == null) return;
            go.setEnabled(false);
            CommunityDock.background(r::tag, tag -> {
                d.dispose();
                send.accept(tag);
            }, ex -> {
                go.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        c.add(DockUi.buttons(cancel, go));
        DockUi.show(d, c, owner);
    }

    // ------------------------------------------------------------------ світ

    /** «Надіслати другу» зі «Світів» збірки. */
    static void world(final Window owner, final File world) {
        if (!CommunityDock.needLogin() || open(owner, world)) return;
        Friends.State s = Friends.state();
        List<Friends.Friend> fs = s == null ? new ArrayList<Friends.Friend>() : MessagesPanel.byLast(s.friends);
        final int w = 360;
        final JDialog d = DockUi.dialog(owner, tr("send.world.tile"), true);
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.GRASS, tr("send.world.who"), tr("send.world.sub", world.getName()), w));
        CommunityDock.Rows list = new CommunityDock.Rows();
        for (final Friends.Friend f : fs) {
            JPanel r = new JPanel(Mig.of("insets 5 4 5 8, gap 10 0, fillx", "[][0:0:,grow,fill][]", ""));
            r.setOpaque(false);
            r.add(new JLabel(new AccountUi.Avatar(f, 32, f.online, false)));
            r.add(DockUi.plain(f.nick, 13.5f, true, LookTheme.palette().text), "wmin 0");
            JButton b = LookUi.secondary(new JButton(tr("friends.msg.send")));
            b.setFont(b.getFont().deriveFont(12f));
            b.setMargin(new Insets(3, 10, 3, 10));
            b.addActionListener(e -> {
                d.dispose();
                worldTo(owner, world, f.nick, tag -> CommunityDock.background(() -> Friends.act("msg_send", "nick", f.nick, "text", tag),
                        x -> Toasts.done(FunIcon.Kind.GRASS, tr("community.share.sent"), tr("send.world.sent", world.getName(), f.nick)), CommunityDock::toastError));
            });
            r.add(b);
            r.setMaximumSize(new Dimension(Integer.MAX_VALUE, r.getPreferredSize().height));
            list.add(r);
        }
        if (fs.isEmpty()) list.add(DockView.empty(FunIcon.Kind.FRIENDS, tr("community.share.none"), null));
        c.add(DockView.scroll(list), "h " + Math.max(120, Math.min(360, list.getPreferredSize().height + 6)) + "!");
        JButton close = LookUi.secondary(new JButton(tr("button.cancel")));
        close.addActionListener(e -> d.dispose());
        c.add(DockUi.buttons(close));
        DockUi.show(d, c, owner);
    }

    /** Гра саме пише цей світ: копія вийшла б битою. */
    private static boolean open(Window owner, File world) {
        if (!WorldImport.isOpen(world)) return false;
        JOptionPane.showMessageDialog(owner, KidUi.dialogText(tr("send.world.open", world.getName()), 420), tr("send.world.tile"), JOptionPane.INFORMATION_MESSAGE);
        return true;
    }

    /** Зібрати і вивантажити світ для {@code nick}; {@code send} дістає позначку. */
    private static void worldTo(final Window owner, final File world, final String nick, Consumer<String> send) {
        final Launcher l = BuildShare.launcher;
        if (l == null || open(owner, world)) return;
        HubPublish.run(owner, new HubPublish.Job<String>() {
            @Override
            public String call() throws Exception {
                String mc = "", loader = "";
                List<WorldImport.Found> found = WorldImport.fromFolder(world);
                if (found.size() == 1) {
                    mc = found.get(0).mc();
                    loader = found.get(0).loader();
                }
                final File zip = Worlds.pack(world, l.getTemporaryDir());
                if (zip == null) throw FriendTransfer.error("world_big");
                try {
                    return Drops.tag(Drops.WORLD, Drops.sendWorld(zip, nick, world.getName(), mc, loader, n -> {
                        status = tr("send.world.up", FriendInvite.mb(n), FriendInvite.mb(zip.length()));
                        progress = (double) n / zip.length();
                    }));
                } finally {
                    zip.delete(); // своя тимчасова копія
                }
            }
        }, tr("send.world.tile"), tr("send.world.packing", world.getName()), send);
    }

    /** Світ від друга: скачати, перевірити і далі те саме вікно «В яку збірку?», що і в перенесенні світу. */
    private static void takeWorld(final Window owner, final Drops.Drop w) {
        final Launcher l = BuildShare.launcher;
        if (l == null || !CommunityDock.needLogin()) return;
        HubPublish.run(owner, new HubPublish.Job<File>() {
            @Override
            public File call() throws Exception {
                String name = w.title.replaceAll("[^\\p{L}\\p{N} ._()-]+", "_").trim();
                File dir = new File(l.getTemporaryDir(), "drop-" + w.id);
                dir.mkdirs();
                File f = new File(dir, (name.isEmpty() ? "world" : name) + ".zip");
                Drops.download(w, f, n -> {
                    status = tr("send.world.down", FriendInvite.mb(n), FriendInvite.mb(w.size));
                    progress = w.size > 0 ? (double) n / w.size : -1;
                });
                f.deleteOnExit();
                return f;
            }
        }, tr("send.world.get"), tr("send.world.getting", w.title, w.from), f -> {
            WorldImportDialog.showFile(owner, l, f, name -> {
                NewBuildQuiz.moved(l, name, 0, true);
                if (UiHooks.installNew != null) UiHooks.installNew.accept(name, () -> {
                });
            });
        });
    }

    // ------------------------------------------------------------------ картка в повідомленні

    /** Картка надісланого файла за {@code <вид>_<id>}. */
    static JComponent card(String ref) {
        final String kind = Drops.kindOf(ref), id = Drops.idOf(ref);
        if (kind.equals(Drops.SKIN)) return new SkinCard(id);
        if (kind.isEmpty()) { // вид, який додасть новіша версія
            ShareCards.Card c = new ShareCards.Card(FunIcon.Kind.BOX, 42, "file:" + id, () -> new ShareCards.Data(tr("send.newer"), tr("send.newerSub"), null, null), () -> {
            });
            c.setCursor(null);
            return c.act(tr("community.share.open"), tr("send.newerSub"));
        }
        final boolean world = kind.equals(Drops.WORLD);
        final Drops.Drop[] got = {null};
        return new ShareCards.Card(world ? FunIcon.Kind.GRASS : FunIcon.Kind.BLUEPRINT, 42, "file:" + id, () -> {
            Drops.Drop d = Drops.info(id);
            if (!d.ready) return data(d, tr("send.notReady", d.from));
            got[0] = d;
            if (!world) {
                Hub.Item i = d.item();
                return data(d, SchemUi.facts(i.w, i.h, i.l, i.blocks, i.mc));
            }
            String on = (d.loader.isEmpty() ? "Minecraft" : BuildShare.cap(d.loader)) + (d.mc.isEmpty() ? "" : " " + d.mc);
            return data(d, tr("send.world.card", on, FriendInvite.mb(d.size)));
        }, () -> {
            Window owner = CommunityDock.mainWindow();
            final Drops.Drop d = got[0] != null ? got[0] : Drops.known(id); // картку вже показували: дані в пам'яті
            if (d == null) return;
            if (world) takeWorld(owner, d);
            else SchemUi.add(owner, d.item(), (f, progress) -> Drops.download(d, f, progress), null);
        }).act(tr(world ? "send.world.get" : "community.schem.go"), world ? tr("send.world.getTip") : null);
    }

    private static ShareCards.Data data(Drops.Drop d, String sub) {
        ShareCards.Data x = new ShareCards.Data(d.title, sub, null, null);
        x.mine = d.mine();
        return x;
    }

    /** Байти показаних скінів: розмова малюється наново з кожним відкриттям. */
    private static final Map<String, Object[]> SKINS = new ConcurrentHashMap<String, Object[]>();

    /** Скін: фігурка, «Вдягнути» і вікно, де її можна покрутити. */
    private static final class SkinCard extends JPanel {
        private static final int K = 3;
        private final String id;
        private final JLabel title = DockUi.plain(tr("share.loading"), 13f, true, LookTheme.palette().text), sub = DockUi.plain(" ", 11.5f, false, LookTheme.palette().text3);
        private final JButton wear = LookUi.primary(new JButton(tr("skinCatalog.wear"))), more = LookUi.secondary(new JButton(tr("send.skin.look")));
        private BufferedImage front;
        private Drops.Drop drop;
        private byte[] png;

        SkinCard(String id) {
            super(Mig.of("insets 8 12 8 12, gap 14 0, fillx", "[" + 16 * K + "!][0:0:,grow,fill]", "push[]1[]8[]6[]push"));
            this.id = id;
            setOpaque(false);
            JComponent face = new JComponent() {
                @Override
                protected void paintComponent(Graphics g0) {
                    if (front == null) return;
                    Graphics2D g = (Graphics2D) g0.create();
                    g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                    g.drawImage(front, 0, 0, getWidth(), getHeight(), null);
                    g.dispose();
                }
            };
            add(face, "spany 4, w " + 16 * K + "!, h " + 32 * K + "!");
            add(title, "wmin 0, wrap");
            add(sub, "wmin 0, wrap");
            for (JButton b : new JButton[]{wear, more}) {
                b.setFont(b.getFont().deriveFont(12f));
                b.setMargin(new Insets(3, 9, 3, 9));
                b.setEnabled(false);
                add(b, "growx, wmin 0, wmax 170, h 28!, wrap");
            }
            wear.addActionListener(e -> SkinWear.wear(CommunityDock.mainWindow(), () -> png, drop.slim, null));
            more.addActionListener(e -> look(drop, png));
            face.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            face.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && more.isEnabled()) look(drop, png);
                }
            });
            Object[] had = SKINS.get(id);
            if (had != null) set(had);
            else CommunityDock.background(() -> {
                Drops.Drop d = Drops.info(id);
                byte[] b = Drops.skin(id);
                int[] px = SkinCatalogWindow.pixels(b);
                if (px == null) throw FriendTransfer.error("drop_gone");
                return new Object[]{d, b, SkinRender.front(SkinModel.image(px), d.slim, 1)};
            }, r -> {
                if (SKINS.size() > 300) SKINS.clear();
                SKINS.put(id, r);
                set(r);
            }, ex -> {
                // без порожньої фігурки і мертвих кнопок; висота та сама, бульбашку вже розкладено
                boolean gone = ex instanceof com.gummer.launcher.account.ServerAccount.AccountException && "drop_gone".equals(((com.gummer.launcher.account.ServerAccount.AccountException) ex).code);
                Dimension keep = getPreferredSize();
                removeAll();
                setLayout(Mig.of("insets 8 12 8 12, gap 0 1, wrap 1, fillx", "[0:0:,grow,fill]", "push[][]push"));
                title.setText(gone ? tr("send.skin.gone") : tr("send.kind.skin"));
                add(title, "wmin 0");
                add(KidUi.text(gone ? tr("send.skin.goneSub") : CommunityDock.errorText(ex), 11.5f, true), "wmin 0");
                setPreferredSize(keep);
                revalidate();
                repaint();
            });
        }

        private void set(Object[] r) {
            drop = (Drops.Drop) r[0];
            png = (byte[]) r[1];
            front = (BufferedImage) r[2];
            title.setText(tr("send.kind.skin"));
            sub.setText(tr("send.from", drop.from));
            wear.setEnabled(true);
            more.setEnabled(true);
            repaint();
        }

        @Override
        public Dimension getMaximumSize() {
            return new Dimension(Integer.MAX_VALUE, getPreferredSize().height);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette pal = LookTheme.palette();
            com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), 12, pal.surface2, pal.line);
            g.dispose();
        }
    }

    /** Скін з повідомлення великим: покрутити, вдягнути, домалювати, скачати, забрати собі. */
    private static void look(final Drops.Drop s, final byte[] png) {
        final Window owner = CommunityDock.mainWindow();
        final int[] px = SkinCatalogWindow.pixels(png);
        final int w = 320;
        final JDialog d = DockUi.dialog(owner, tr("send.kind.skin"), false);
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.SKIN, tr("send.kind.skin"), tr("send.from", s.from), w));
        SkinFigure figure = new SkinFigure(w - 12, 300, 1);
        figure.setToolTipText(tr("skinCatalog.turn"));
        figure.getAccessibleContext().setAccessibleName(tr("send.kind.skin"));
        figure.skin(px, s.slim);
        JPanel stage = LookUi.card("insets 6, fill", "[grow,fill]", "[grow,fill]");
        stage.add(figure);
        c.add(stage);
        JButton wear = LookUi.primary(new JButton(tr("skinCatalog.wear")));
        wear.addActionListener(e -> SkinWear.wear(d, () -> png, s.slim, d::dispose));
        c.add(wear, "h 38!");
        JPanel two = new JPanel(Mig.of("insets 0, gap 8 8, wrap 2, fillx", "[0:0:,grow,fill,sg b][0:0:,grow,fill,sg b]", "[34!]"));
        two.setOpaque(false);
        two.add(DockView.secondary(FunIcon.Kind.PENCIL, tr("skinCatalog.edit"), () -> {
            d.dispose();
            SkinWear.paint(owner, px, s.slim);
        }));
        two.add(DockView.secondary(FunIcon.Kind.DOWNLOAD, tr("skin.download"), () -> {
            try {
                String f = SkinWear.save(d, png, "skin-" + s.id.substring(0, 6) + ".png");
                if (f != null) Toasts.done(FunIcon.Kind.DOWNLOAD, tr("skinCatalog.saved"), f);
            } catch (IOException ex) {
                Toasts.done(FunIcon.Kind.SKIN, tr("send.kind.skin"), tr("serverAccount.skinSaveFailed", String.valueOf(ex.getMessage())));
            }
        }));
        two.add(DockView.secondary(FunIcon.Kind.FOLDER, tr("mySkins.to"), () -> CommunityDock.background(() -> MySkins.add(BuildShare.launcher.getBaseDir(), px, s.slim),
                x -> Toasts.done(FunIcon.Kind.SKIN, tr("mySkins.added"), tr("send.from", s.from)), CommunityDock::toastError)));
        two.add(DockView.secondary(FunIcon.Kind.SEND, tr("send.link"), () -> ShareCards.share(d, Drops.tag(Drops.SKIN, s.id), tr("send.kind.skin"))));
        c.add(two);
        if (s.mine() || PlayerCard.isMod()) {
            JButton off = AccountUi.link(tr("send.skin.off"));
            off.setToolTipText(tr(s.mine() ? "send.skin.offTip" : "send.skin.offMod"));
            off.addActionListener(e -> {
                off.setEnabled(false);
                CommunityDock.background(() -> {
                    Drops.off(s.id);
                    return s.id;
                }, x -> {
                    SKINS.remove(s.id);
                    d.dispose();
                    Toasts.done(FunIcon.Kind.SKIN, tr("send.kind.skin"), tr("send.skin.offDone"));
                }, ex -> {
                    off.setEnabled(true);
                    CommunityDock.toastError(ex);
                });
            });
            c.add(off, "growx 0, alignx center");
        }
        DockUi.show(d, c, owner);
    }

    // ------------------------------------------------------------------ вибір зі збірки

    /** Рядок вікна вибору: файл (або тека світу), назва і дрібний підпис. */
    private static final class Thing {
        final File file;
        final String name, about;
        /** Сама збірка, коли обирають її. */
        Instance build;
        Icon icon;

        Thing(File file, String name, String about) {
            this.file = file;
            this.name = name;
            this.about = about;
        }

        Thing(Instance in) {
            this(null, LaunchBar.titleOf(in), about(in));
            build = in;
        }

        private static String about(Instance in) {
            String[] ld = ModrinthBrowse.loadersOf(Kind.MOD, in);
            return FriendsPanel.gameLine(ModrinthBrowse.gameVersionOf(in), ld == null || ld.length == 0 ? "" : ld[0]);
        }

        boolean has(String q) {
            return name.toLowerCase(Locale.ROOT).contains(q) || about.toLowerCase(Locale.ROOT).contains(q) && build != null
                    || file != null && file.getName().toLowerCase(Locale.ROOT).contains(q);
        }
    }

    /** Моди, ресурспаки, шейдери чи світи збірки. Не потік Swing: читає файли. */
    private static List<Thing> things(Instance in, Kind k) {
        List<Thing> out = new ArrayList<Thing>();
        if (k == Kind.MODPACK) { // остання запущена вгорі
            for (Instance i : new ArrayList<Instance>(BuildShare.launcher.getInstances().getInstances())) if (MrpackExport.canExport(i)) out.add(new Thing(i));
            Collections.sort(out, (a, b) -> Long.compare(when(b.build), when(a.build)));
            return out;
        }
        if (k == Kind.MOD) {
            for (InstanceMods.Mod m : InstanceMods.list(in)) {
                ModInfo i = ModInfo.of(m.file);
                out.add(new Thing(m.file, i.name, i.version == null ? "" : i.version));
            }
            Collections.sort(out, (a, b) -> a.name.compareToIgnoreCase(b.name));
            return out;
        }
        File[] fs = new File(in.getContentDir(), k == Kind.WORLD ? "saves" : k.folder).listFiles();
        if (fs == null) return out;
        final Map<File, Long> at = new java.util.HashMap<File, Long>();
        for (File f : fs) at.put(f, k == Kind.WORLD ? new File(f, "level.dat").lastModified() : 0L);
        Arrays.sort(fs, (a, b) -> at.get(a).equals(at.get(b)) ? a.getName().compareToIgnoreCase(b.getName()) : Long.compare(at.get(b), at.get(a)));
        for (File f : fs) {
            if (k == Kind.WORLD) {
                if (at.get(f) > 0) out.add(new Thing(f, f.getName(), new java.text.SimpleDateFormat("dd.MM.yyyy").format(new java.util.Date(at.get(f)))));
            } else if (f.isFile() && f.getName().toLowerCase(Locale.ROOT).endsWith(k.extension)) {
                out.add(new Thing(f, noExt(f.getName()), tr("community.hub.size", FriendInvite.mb(f.length()))));
            }
        }
        return out;
    }

    /** Вікно «що надіслати»: збірка, пошук і список. */
    private static final class Pick {
        private static final int W = 440, ROW = 40;
        private final Window owner;
        private final Kind kind;
        private final Consumer<Thing> use;
        private final JDialog d;
        private final JComboBox<Instance> box = new JComboBox<Instance>();
        private final JTextField find;
        private final DefaultListModel<Thing> model = new DefaultListModel<Thing>();
        private final JList<Thing> list = new JList<Thing>(model) {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true; // інакше одна довга назва розтягує весь список, і версії праворуч за краєм вікна
            }
        };
        private final JLabel say = DockUi.plain(" ", 12.5f, false, LookTheme.palette().text3);
        private final JButton go = LookUi.primary(new JButton(tr("send.go")));
        private List<Thing> all = new ArrayList<Thing>();
        private int seq;

        Pick(Window owner, Kind kind, Consumer<Thing> use) {
            this(owner, kind, null, null, use);
        }

        /** Вибір самої збірки. */
        Pick(Window owner, List<Thing> builds, String about, Consumer<Thing> use) {
            this(owner, Kind.MODPACK, builds, about, use);
        }

        private Pick(Window owner, Kind kind, List<Thing> builds, String about, Consumer<Thing> use) {
            this.owner = owner;
            this.kind = kind;
            this.use = use;
            String what = kind == Kind.WORLD ? "world" : builds != null ? "build" : key(kind);
            d = DockUi.dialog(owner, tr("send.kind." + what), true);
            find = SearchFocus.of(AccountUi.field(new JTextField(), tr("send.find")));
            JPanel c = DockUi.column(W);
            c.add(DockUi.head(kind == Kind.WORLD ? FunIcon.Kind.GRASS : icon(kind), tr("send.kind." + what), builds != null ? about : tr(kind == Kind.WORLD ? "send.world.limits" : "send.linkNote"), W));
            Launcher l = BuildShare.launcher;
            for (Instance in : l == null || builds != null ? Collections.<Instance>emptyList() : SchemUi.builds(l)) box.addItem(in);
            box.setRenderer(new DefaultListCellRenderer() {
                @Override
                public Component getListCellRendererComponent(JList<?> x, Object v, int i, boolean sel, boolean focus) {
                    JLabel c = (JLabel) super.getListCellRendererComponent(x, "", i, sel, focus);
                    c.putClientProperty("html.disable", Boolean.TRUE);
                    c.setText(v == null ? " " : LaunchBar.titleOf((Instance) v));
                    return c;
                }
            });
            box.setMaximumRowCount(12);
            if (builds == null) c.add(box, "h 36!, wmin 0");
            c.add(find, "h 34!, wmin 0");
            list.setOpaque(false);
            list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
            list.setFixedCellHeight(ROW);
            list.setCellRenderer(new Row());
            list.addListSelectionListener(e -> go.setEnabled(list.getSelectedValue() != null));
            list.addMouseListener(new MouseAdapter() {
                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) run();
                }
            });
            JScrollPane sp = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            sp.setBorder(BorderFactory.createEmptyBorder());
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.getVerticalScrollBar().setUnitIncrement(ROW / 2);
            c.add(sp, "h " + ROW * 7 + "!, wmin 0");
            c.add(say, "wmin 0");
            JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
            cancel.addActionListener(e -> d.dispose());
            go.setEnabled(false);
            go.addActionListener(e -> run());
            JButton more = null;
            if (kind != Kind.WORLD && builds == null && UiHooks.openCatalog != null) {
                more = LookUi.secondary(new JButton(tr("send.fromCatalog")));
                more.addActionListener(e -> {
                    d.dispose();
                    catalog(kind);
                });
            }
            c.add(more == null ? DockUi.buttons(cancel, go) : DockUi.buttons(more, cancel, go));
            d.getRootPane().setDefaultButton(go);
            find.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    filter();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    filter();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                }
            });
            content = c;
            if (builds == null) first();
            else fill(builds);
        }

        private final JPanel content;

        void show() {
            DockUi.show(d, content, owner);
        }

        /** Остання запущена збірка, у якій щось є. */
        private void first() {
            final List<Instance> in = new ArrayList<Instance>();
            for (int i = 0; i < box.getItemCount(); i++) in.add(box.getItemAt(i));
            say.setText(tr("community.loading"));
            CommunityDock.background(() -> {
                for (Instance i : in) {
                    List<Thing> l = things(i, kind);
                    if (!l.isEmpty()) return new Object[]{i, l};
                }
                return null;
            }, r -> {
                if (r != null) box.setSelectedItem(r[0]);
                box.addActionListener(e -> load());
                @SuppressWarnings("unchecked") List<Thing> l = r == null ? new ArrayList<Thing>() : (List<Thing>) r[1];
                fill(l);
            }, ex -> say.setText(CommunityDock.errorText(ex)));
        }

        private void load() {
            final Instance in = (Instance) box.getSelectedItem();
            final int my = ++seq;
            if (in == null) return;
            fill(new ArrayList<Thing>());
            say.setText(tr("community.loading"));
            CommunityDock.background(() -> things(in, kind), l -> {
                if (my == seq) fill(l);
            }, ex -> {
                if (my == seq) say.setText(CommunityDock.errorText(ex));
            });
        }

        private void fill(List<Thing> l) {
            all = l;
            filter();
        }

        private void filter() {
            String q = find.getText().trim().toLowerCase(Locale.ROOT);
            model.clear();
            for (Thing t : all) if (q.isEmpty() || t.has(q)) model.addElement(t);
            say.setText(!model.isEmpty() ? " " : tr(all.isEmpty() ? "send.empty" : "manage.mods.notFound"));
            if (model.size() == 1) list.setSelectedIndex(0);
        }

        private void run() {
            Thing t = list.getSelectedValue();
            if (t == null) return;
            d.dispose();
            use.accept(t);
        }

        private final class Row extends JPanel implements ListCellRenderer<Thing> {
            private final JLabel name = DockUi.plain(" ", 13.5f, true, LookTheme.palette().text), about = DockUi.plain(" ", 12f, false, LookTheme.palette().text3);
            private boolean on;

            Row() {
                super(new BorderLayout(10, 0));
                setOpaque(false);
                setBorder(new EmptyBorder(0, 12, 4, 12));
                add(name);
                add(about, BorderLayout.EAST);
            }

            @Override
            public Component getListCellRendererComponent(JList<? extends Thing> l, Thing v, int i, boolean sel, boolean focus) {
                name.setText(v.name);
                if (v.build != null && v.icon == null) v.icon = LaunchBar.iconOf(v.build);
                name.setIcon(v.icon);
                about.setText(v.about);
                about.setPreferredSize(null);
                int most = v.build != null ? 200 : 130;
                if (about.getPreferredSize().width > most) about.setPreferredSize(new Dimension(most, about.getPreferredSize().height));
                on = sel;
                return this;
            }

            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                g.setColor(on ? DockUi.alpha(LookTheme.palette().accent, 70) : DockUi.alpha(LookTheme.palette().text, 14));
                g.fillRoundRect(0, 0, getWidth(), getHeight() - 4, 14, 14);
                g.dispose();
            }
        }
    }
}
