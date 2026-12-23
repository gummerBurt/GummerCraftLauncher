/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Party;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.RunningGame;
import com.skcraft.launcher.Instance;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав: «Скрін одразу друзям»): скріншоти, зроблені під час цієї гри. Гра закрилась і є нові: тиха картка
 * «Нові скріншоти: N», далі вікно, де їх можна надіслати другові чи додати на свою сторінку. Ті самі скріни видно і в
 * оверлеї ({@link GameHome}).
 */
final class SessionShots {
    /** Вимикається кнопкою «Не показувати» і в налаштуваннях сповіщень. */
    static final String ON = NotifyPrefs.SHOTS;
    private static List<RunningGame> before = Collections.emptyList();
    private static boolean started;

    private SessionShots() {
    }

    static synchronized void install() {
        if (started) return;
        started = true;
        before = RunningGame.list();
        RunningGame.addListener(() -> SwingUtilities.invokeLater(SessionShots::changed));
    }

    private static void changed() {
        List<RunningGame> now = RunningGame.list();
        for (final RunningGame g : before) {
            if (now.contains(g) || g.instance == null) continue;
            // головне вікно з'являється після гри, а останній скрін може ще писатись на диск
            Timer t = new Timer(2500, e -> CommunityDock.background(() -> list(g.instance, g.startedAt), l -> offer(l), ex -> {
            }));
            t.setRepeats(false);
            t.start();
        }
        before = now;
    }

    /** Скріншоти збірки, новіші за {@code since} (мс), новий перший. Читає диск. */
    static List<File> list(Instance in, final long since) {
        File[] all = new File(in.getContentDir(), "screenshots").listFiles((dir, n) -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".png"));
        List<File> out = new ArrayList<File>();
        if (all != null) for (File f : all) if (f.lastModified() >= since) out.add(f);
        final Map<File, Long> at = new HashMap<File, Long>(); // час читається раз: під час сортування файл може змінитись
        for (File f : out) at.put(f, f.lastModified());
        out.sort((a, b) -> Long.compare(at.get(b), at.get(a)));
        return out;
    }

    private static void offer(final List<File> files) {
        if (files.isEmpty() || RunningGame.any() || ServerAccount.saved() == null || !NotifyPrefs.on(ON)) return;
        Toasts.done(FunIcon.Kind.CAMERA, tr("shots.after.title", files.size()), tr("shots.after.text"), 20_000,
                new String[]{tr("shots.after.see"), tr("shots.after.off")}, k -> {
                    if (k == 0) open(CommunityDock.mainWindow(), files);
                    else {
                        LauncherPrefs.set(ON, false);
                        Toasts.done(FunIcon.Kind.CAMERA, tr("shots.after.offTitle"), tr("shots.after.offText"));
                    }
                });
    }

    /** Вікно з новими скрінами: клік обирає, далі «Надіслати другові» чи «На мою сторінку». */
    static void open(final Window owner, final List<File> files) {
        final JDialog d = DockUi.dialog(owner, tr("shots.after.title", files.size()), false);
        final int w = 460;
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.CAMERA, tr("shots.after.title", files.size()), tr("shots.after.pick"), w));
        JPanel grid = new JPanel(new GridLayout(0, 3, 8, 8));
        grid.setOpaque(false);
        final List<Thumb> all = new ArrayList<Thumb>();
        final JButton send = LookUi.primary(new JButton(tr("shots.after.send"))), mine = LookUi.secondary(new JButton(tr("shots.after.mine")));
        final Runnable count = () -> {
            int n = 0;
            for (Thumb t : all) if (t.on) n++;
            send.setEnabled(n > 0);
            mine.setEnabled(n > 0);
        };
        for (File f : files.subList(0, Math.min(30, files.size()))) {
            Thumb t = new Thumb(f, true);
            t.on = all.isEmpty(); // останній скрін обрано одразу
            t.changed = count;
            all.add(t);
            grid.add(t);
        }
        JPanel top = new JPanel(new BorderLayout());
        top.setOpaque(false);
        top.add(grid, BorderLayout.NORTH);
        JScrollPane s = DockView.scroll(top);
        int rows = (all.size() + 2) / 3;
        c.add(s, "h " + (Math.min(3, rows) * 92 + 6) + "!");
        final java.util.function.Supplier<List<File>> chosen = () -> {
            List<File> out = new ArrayList<File>();
            for (Thumb t : all) if (t.on) out.add(t.file);
            return out;
        };
        send.addActionListener(e -> send(d, chosen.get()));
        mine.addActionListener(e -> {
            final List<File> fs = chosen.get();
            mine.setEnabled(false);
            CommunityDock.background(() -> {
                com.gummer.launcher.account.Profile.mine(false);
                for (File f : fs) HubView.share(f);
                return null;
            }, r -> Toasts.done(FunIcon.Kind.CAMERA, tr("profile.shot.shownTitle"), tr("profile.shot.shownText")), ex -> {
                mine.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        count.run();
        c.add(new AdaptRow(null, 36, send, mine).even(), "growx");
        DockUi.show(d, c, owner);
    }

    /** Кому надіслати: друзі та чат паті. */
    static void send(Window owner, final List<File> files) {
        if (files.isEmpty()) return;
        ShareCards.send(owner, tr("shots.after.count", files.size()), (nick, party) -> {
            for (String aid : ChatPics.upload(files)) {
                if (nick == null) party.say("", aid);
                else Friends.ask("msg_send", "nick", nick, "text", "", "img", aid);
            }
        });
    }

    // ------------------------------------------------------------------ мініатюра

    private static final Map<String, BufferedImage> MADE = Collections.synchronizedMap(new java.util.LinkedHashMap<String, BufferedImage>(64, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, BufferedImage> e) {
            return size() > 60;
        }
    });

    /** Скріншот 16:9; з {@code pick} клік обирає, інакше {@link #changed} на клік. */
    static final class Thumb extends JComponent {
        final File file;
        private final boolean pick;
        boolean on;
        Runnable changed;
        private boolean hover;

        Thumb(final File file, boolean pick) {
            this.file = file;
            this.pick = pick;
            setPreferredSize(new Dimension(148, 84));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(file.getName());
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
                    if (!SwingUtilities.isLeftMouseButton(e) || !contains(e.getPoint())) return;
                    if (Thumb.this.pick) on = !on;
                    repaint();
                    if (changed != null) changed.run();
                }
            });
            if (!MADE.containsKey(key())) CommunityDock.background(() -> small(file), im -> {
                if (im != null) MADE.put(key(), im);
                repaint();
            }, ex -> {
            });
        }

        private String key() {
            return file.getPath();
        }

        private static BufferedImage small(File f) throws java.io.IOException {
            BufferedImage im = javax.imageio.ImageIO.read(f);
            if (im == null) return null;
            int w = 400, h = Math.max(1, im.getHeight() * w / im.getWidth());
            BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
            Graphics2D g = out.createGraphics();
            g.drawImage(im.getScaledInstance(w, h, Image.SCALE_AREA_AVERAGING), 0, 0, null);
            g.dispose();
            return out;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            java.awt.geom.RoundRectangle2D r = new java.awt.geom.RoundRectangle2D.Double(1, 1, w - 2, h - 2, 14, 14);
            g.setColor(p.surface2);
            g.fill(r);
            BufferedImage im = MADE.get(key());
            if (im != null) {
                // 22.12.2026 (гаммер: «Головна скролиться в 3 фпс»): готова картинка в пікселях екрана, а не масштаб на кожен кадр
                com.gummer.launcher.look.DevicePixels.draw(g, HubView.Round.of(im, w - 2, h - 2, 14, com.gummer.launcher.look.DevicePixels.scale(g), FunIcon.Kind.CAMERA), 1, 1, w - 2, h - 2);
            }
            if (hover) {
                g.setColor(DockUi.alpha(Color.WHITE, 30));
                g.fill(r);
            }
            if (on) {
                g.setColor(p.accent);
                g.setStroke(new BasicStroke(3f));
                g.draw(r);
                new FunIcon(FunIcon.Kind.CHECK, 22).paintIcon(this, g, w - 28, 6);
            }
            g.dispose();
        }
    }

    /** Переглядач лаунчера з усіма скрінами цієї гри. */
    static void view(Window owner, List<File> files, File at) {
        ScreenshotViewer.showOwn(owner, files.toArray(new File[0]), Math.max(0, files.indexOf(at)), i -> i < 0 || i >= files.size() ? null : MADE.get(files.get(i).getPath()));
    }

    static List<File> of(File... f) {
        return Arrays.asList(f);
    }
}
