/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;
import com.skcraft.launcher.util.SharedLocale;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.IntFunction;

/**
 * 16.12.2026 (гаммер: «додай відкривання скріншотів всередині лаунчера і можливість клацати між ними стрілками»): перегляд
 * скріншотів збірки. Гортати: кнопки по боках, стрілки клавіатури, коліщатко. Після останнього знову перший. У пам'яті
 * лише поточний і два сусідні, зменшені до розміру екрана; файли читаються у фоні.
 */
final class ScreenshotViewer {

    private static final Color BACK = new Color(0x0B0C0F);

    private final File[] files;
    private final IntFunction<BufferedImage> thumbs;
    private final LookTheme.Palette pal = LookTheme.palette();
    final JDialog d;
    private final View view = new View();
    private final JLabel name = new JLabel();
    private final JLabel count = new JLabel();
    private final JButton copy = KidUi.iconButton(LookUi.secondary(new JButton(tr("manage.shots.copy"))), FunIcon.Kind.COPY);
    private final Dimension screenPx;

    /** Лише в потоці інтерфейсу: готові картинки, null: файл не читається. */
    private final Map<Integer, BufferedImage> ready = new HashMap<Integer, BufferedImage>();
    private volatile int index;
    private volatile boolean closed;
    private final ExecutorService loader = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "Screenshot viewer");
        t.setDaemon(true);
        return t;
    });

    /** @param thumbs мініатюра за номером файла, або null: показується, поки читається сам файл */
    static void show(Window owner, File[] files, int index, IntFunction<BufferedImage> thumbs) {
        ScreenshotViewer v = new ScreenshotViewer(owner, files, index, thumbs, false);
        v.d.setVisible(true);
    }

    /** Скріни збірки гравця: ще й кнопка «Показувати в профілі». */
    static void showOwn(Window owner, File[] files, int index, IntFunction<BufferedImage> thumbs) {
        ScreenshotViewer v = new ScreenshotViewer(owner, files, index, thumbs, true);
        v.d.setVisible(true);
    }

    /**
     * 20.12.2026 (гаммер: «в скріншотах окремо має бути на кожному скріні кнопка "показувати в профілі"»): лише у своїх скрінах
     * збірки. null у {@link #shared}: ще не відомо (рахується ключ файлу чи питаємо сервер).
     */
    private final boolean own;
    private final JButton profile = KidUi.iconButton(LookUi.secondary(new JButton(tr("profile.shot.show"))), FunIcon.Kind.FRIENDS);
    private final Map<Integer, String> shared = new HashMap<Integer, String>();
    private boolean profileBusy;

    /**
     * 21.12.2026 (гаммер: «Коли я в гравця на сторінці відкриваю скріншоти - я не можу там поставити лайк і лишити комент. Це
     * перше шо там шукатиме гравець»): скріни гравців, праворуч від картинки автор, лайк і коментарі ({@link ShotPage}). null:
     * звичайні файли.
     */
    private final java.util.List<String> sids;
    private final JPanel side = new JPanel(new BorderLayout());
    private final Map<String, ShotPage> talks = new HashMap<String, ShotPage>();
    private Runnable gone;

    /** {@code gone}: скрін прибрали (своя дія), вікно вже закрите. */
    static void shared(Window owner, java.util.List<String> sids, int index, Runnable gone) {
        com.skcraft.launcher.Launcher l = BuildShare.launcher;
        if (l == null || sids.isEmpty()) return;
        File dir = new File(l.getTemporaryDir(), "profile-shots");
        File[] fs = new File[sids.size()];
        for (int n = 0; n < fs.length; n++) fs[n] = new File(dir, sids.get(n) + ".jpg");
        ScreenshotViewer v = new ScreenshotViewer(owner, fs, index, null, false, new java.util.ArrayList<String>(sids));
        v.gone = gone;
        v.d.setVisible(true);
    }

    ScreenshotViewer(Window owner, File[] files, int index, IntFunction<BufferedImage> thumbs) {
        this(owner, files, index, thumbs, false, null);
    }

    ScreenshotViewer(Window owner, File[] files, int index, IntFunction<BufferedImage> thumbs, boolean own) {
        this(owner, files, index, thumbs, own, null);
    }

    private ScreenshotViewer(Window owner, File[] files, int index, IntFunction<BufferedImage> thumbs, boolean own, java.util.List<String> sids) {
        this.files = files;
        this.sids = sids;
        this.thumbs = sids == null ? thumbs : i -> ShotPage.Pics.get(sids.get(i), true, view);
        this.own = own;
        // з коментарями не модальне: звідси відкриваються вхід в акаунт, скарга і сторінка гравця
        // 29.12.2026: і без коментарів теж не модальне, лаунчер поруч працює; картинка відкрита одна
        this.d = new com.gummer.launcher.look.SizedDialog(owner, tr(sids == null ? "manage.shots.title" : "community.hub.shots"), Dialog.ModalityType.MODELESS);
        if (sids == null) DockUi.single(d, tr("manage.shots.title"));
        GraphicsConfiguration gc = owner != null ? owner.getGraphicsConfiguration()
                : GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        Rectangle screen = gc.getBounds();
        double scale = gc.getDefaultTransform().getScaleX();
        this.screenPx = new Dimension((int) Math.round(screen.width * scale), (int) Math.round(screen.height * scale));

        JPanel root = new JPanel(Mig.of("insets 0, gap 0, fill", sids == null ? "[grow,fill]" : "[grow,fill][360!,fill]", "[grow,fill][]"));
        root.setBackground(pal.bg);
        root.add(view, "grow, wmin 0, hmin 0" + (sids == null ? ", wrap" : ""));
        if (sids != null) {
            side.setOpaque(false);
            side.setBorder(BorderFactory.createEmptyBorder(14, 0, 0, 0));
            root.add(side, "grow, spany 2, hmin 0, wrap");
        }
        root.add(foot(), "growx, wmin 0");
        d.setContentPane(root);
        keys(root);

        Rectangle work = LookUi.work(gc);
        int w = work.width, h = work.height;
        d.setMinimumSize(new Dimension(Math.min(sids == null ? 640 : 900, w), Math.min(440, h)));
        LookUi.decorate(d, owner);
        d.setSize(Math.min(1500, w * 88 / 100), Math.min(940, h * 88 / 100));
        d.setLocation(work.x + (w - d.getWidth()) / 2, work.y + (h - d.getHeight()) / 2);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                closed = true;
                loader.shutdownNow();
                ready.clear();
            }
        });
        go(index);
    }

    private static String tr(String key, Object... args) {
        return args.length == 0 ? SharedLocale.tr(key) : SharedLocale.tr(key, args);
    }

    private JPanel foot() {
        JPanel foot = new JPanel(Mig.of("insets 10 16 12 16, gap 10, fillx", "[][grow,fill][][][][]", "[34!]"));
        foot.setOpaque(false);
        count.setForeground(pal.text);
        count.setFont(Fonts.derive(count.getFont(), Font.BOLD, 14f));
        name.setForeground(pal.text3);
        JButton folder = KidUi.iconButton(LookUi.secondary(new JButton(tr("manage.shots.reveal"))), FunIcon.Kind.FOLDER);
        JButton close = LookUi.primary(new JButton(tr("manage.close")));
        copy.addActionListener(e -> copyImage());
        folder.addActionListener(e -> reveal());
        close.addActionListener(e -> d.dispose());
        foot.add(count);
        foot.add(name, "wmin 0");
        profile.setToolTipText(tr("profile.shot.tip"));
        profile.addActionListener(e -> toggleProfile());
        profile.setVisible(own);
        for (JButton b : new JButton[]{profile, copy, folder, close}) {
            b.putClientProperty("FlatLaf.styleClass", null);
            b.setFocusable(false); // стрілки і пробіл лишаються для гортання
            foot.add(b, b == profile ? "h 34!, hidemode 3" : "h 34!");
        }
        return foot;
    }

    private void keys(JComponent root) {
        bind(root, KeyEvent.VK_LEFT, () -> go(index - 1));
        bind(root, KeyEvent.VK_RIGHT, () -> go(index + 1));
        bind(root, KeyEvent.VK_SPACE, () -> go(index + 1));
        bind(root, KeyEvent.VK_HOME, () -> go(0));
        bind(root, KeyEvent.VK_END, () -> go(files.length - 1));
        bind(root, KeyEvent.VK_ESCAPE, d::dispose);
    }

    private static void bind(JComponent c, final int key, final Runnable action) {
        c.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(key, 0), "shot" + key);
        c.getActionMap().put("shot" + key, new AbstractAction() {
            /** У полі коментаря стрілки, пробіл, Home і End належать тексту. */
            @Override
            public boolean isEnabled() {
                return key == KeyEvent.VK_ESCAPE || !(KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner() instanceof javax.swing.text.JTextComponent);
            }

            @Override
            public void actionPerformed(ActionEvent e) {
                action.run();
            }
        });
    }

    /** Показати скріншот за номером; за краєм списку починає з іншого боку. */
    void go(int to) {
        index = Math.floorMod(to, files.length);
        count.setText(tr("manage.shots.count", index + 1, files.length));
        name.setText(sids == null ? files[index].getName() : "");
        ready.keySet().removeIf(i -> !near(i));
        load(index);
        load(Math.floorMod(index + 1, files.length));
        load(Math.floorMod(index - 1, files.length));
        view.repaint();
        profileState();
        talk();
    }

    /** Автор, лайк і коментарі цього скріна; недописаний коментар лишається при своєму скріні. */
    private void talk() {
        if (sids == null) return;
        final String sid = sids.get(index);
        ShotPage p = talks.get(sid);
        if (p == null) {
            p = new ShotPage(sid, null, () -> {
                d.dispose();
                if (gone != null) gone.run();
            }, nick -> {
                // сторінка гравця закриває попередню, а з нею і це вікно, тож її власник: головне вікно
                Window top = d.getOwner();
                while (top instanceof JDialog && top.getOwner() != null) top = top.getOwner();
                d.dispose();
                PlayerCard.open(top, nick);
            });
            talks.put(sid, p);
        }
        if (p.getParent() != side) {
            side.removeAll();
            side.add(p);
            side.revalidate();
            side.repaint();
        }
        p.load();
    }

    /** Скрін гравця ще не завантажено: з сервера у тимчасову теку. */
    private void fetch(int i) throws IOException {
        if (sids == null || files[i].isFile()) return;
        byte[] b = com.gummer.launcher.account.Profile.image(sids.get(i), false);
        java.nio.file.Files.createDirectories(files[i].getParentFile().toPath());
        java.nio.file.Path part = java.nio.file.Files.createTempFile(files[i].getParentFile().toPath(), "shot", ".part");
        java.nio.file.Files.write(part, b);
        java.nio.file.Files.move(part, files[i].toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
    }

    /** Чи цей скрін уже в профілі: ключ файлу і список моїх скрінів з сервера (один раз на вікно). */
    private void profileState() {
        if (!own) return;
        final int i = index;
        if (shared.containsKey(i)) {
            showProfile(shared.get(i));
            return;
        }
        profile.setEnabled(false);
        profile.setText(tr("profile.shot.show"));
        if (com.gummer.launcher.account.ServerAccount.saved() == null) {
            profile.setEnabled(true); // клік попросить увійти
            return;
        }
        final File f = files[i];
        loader.execute(() -> {
            String sid = "";
            try {
                sid = com.gummer.launcher.account.Profile.mine(false).shots.getOrDefault(com.gummer.launcher.account.Profile.key(f), "");
            } catch (IOException | RuntimeException ignored) {
                // немає мережі: кнопка просто «Показувати в профілі»
            }
            final String got = sid;
            SwingUtilities.invokeLater(() -> {
                if (closed) return;
                shared.put(i, got);
                if (i == index) showProfile(got);
            });
        });
    }

    private void showProfile(String sid) {
        boolean on = sid != null && !sid.isEmpty();
        profile.setText(tr(on ? "profile.shot.shown" : "profile.shot.show"));
        profile.setIcon(new FunIcon(on ? FunIcon.Kind.CHECK : FunIcon.Kind.FRIENDS, 18));
        profile.setEnabled(!profileBusy);
    }

    private void toggleProfile() {
        if (profileBusy || !CommunityDock.needLogin()) return;
        final int i = index;
        final File f = files[i];
        final String sid = shared.get(i);
        profileBusy = true;
        profile.setEnabled(false);
        CommunityDock.background(() -> {
            if (sid != null && !sid.isEmpty()) {
                com.gummer.launcher.account.Profile.unshare(sid);
                return "";
            }
            com.gummer.launcher.account.Profile.mine(false);
            return HubView.share(f);
        }, now -> {
            profileBusy = false;
            shared.put(i, now);
            if (i == index) showProfile(now);
            else profile.setEnabled(true);
            if (!now.isEmpty()) Toasts.done(FunIcon.Kind.FRIENDS, tr("profile.shot.shownTitle"), tr("profile.shot.shownText"));
        }, ex -> {
            profileBusy = false;
            profile.setEnabled(true);
            CommunityDock.toastError(ex);
        });
    }

    int index() {
        return index;
    }

    /** Чи вже готовий поточний скріншот (для проби). */
    boolean loaded() {
        return ready.containsKey(index);
    }

    private boolean near(int i) {
        int far = Math.floorMod(i - index, files.length);
        return far <= 1 || far == files.length - 1;
    }

    private void load(final int i) {
        if (ready.containsKey(i)) return;
        loader.execute(() -> {
            if (closed || !near(i)) return; // поки черга дійшла, вже пролистали далі
            BufferedImage img = null;
            try {
                fetch(i);
                img = fit(ImageIO.read(files[i]));
            } catch (IOException | RuntimeException | OutOfMemoryError ignored) {
                // зіпсований чи щойно видалений файл: напис замість картинки
            }
            final BufferedImage done = img;
            SwingUtilities.invokeLater(() -> {
                if (closed || !near(i) || ready.containsKey(i)) return;
                ready.put(i, done);
                if (i == index) view.repaint();
            });
        });
    }

    /** Не більше за екран: 4K-скріншот на Full HD займав би вчетверо більше пам'яті, ніж видно. */
    private BufferedImage fit(BufferedImage img) {
        if (img == null) return null;
        double k = Math.min(1, Math.min((double) screenPx.width / img.getWidth(), (double) screenPx.height / img.getHeight()));
        if (k >= 1) return img;
        return DevicePixels.resize(img, Math.max(1, (int) Math.round(img.getWidth() * k)),
                Math.max(1, (int) Math.round(img.getHeight() * k)), false);
    }

    private void reveal() {
        File f = files[index];
        try {
            // 16.12.2026: Провідник над лаунчером, а не під ним (ForegroundGrant сам виводить його вікно наперед)
            if (f.isFile() && com.gummer.launcher.util.ForegroundGrant.revealFile(f)) return;
            if (f.isFile() && Environment.getInstance().getPlatform() == Platform.WINDOWS) {
                new ProcessBuilder("explorer.exe", "/select,", f.getAbsolutePath()).start();
                return;
            }
        } catch (IOException ignored) {
            // нижче просто тека
        }
        SwingHelper.browseDir(f.getParentFile(), d);
    }

    /** Скріншот у повному розмірі в буфер: вставити в Discord чи Telegram. */
    private void copyImage() {
        final File f = files[index];
        copy.setEnabled(false);
        new SwingWorker<BufferedImage, Void>() {
            @Override
            protected BufferedImage doInBackground() throws Exception {
                BufferedImage img = ImageIO.read(f);
                if (img == null) throw new IOException("not an image: " + f.getName());
                // без прозорості: з нею Windows кладе в буфер чорну картинку
                BufferedImage rgb = new BufferedImage(img.getWidth(), img.getHeight(), BufferedImage.TYPE_INT_RGB);
                Graphics2D g = rgb.createGraphics();
                g.drawImage(img, 0, 0, null);
                g.dispose();
                return rgb;
            }

            @Override
            protected void done() {
                copy.setEnabled(true);
                String text;
                try {
                    Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new Picture(get()), null);
                    text = tr("friends.copied");
                } catch (Exception e) {
                    text = tr("manage.shots.copyFailed");
                }
                copy.setText(text);
                Timer t = new Timer(1800, e -> copy.setText(tr("manage.shots.copy")));
                t.setRepeats(false);
                t.start();
            }
        }.execute();
    }

    private static final class Picture implements Transferable {
        private final BufferedImage img;

        Picture(BufferedImage img) {
            this.img = img;
        }

        @Override
        public DataFlavor[] getTransferDataFlavors() {
            return new DataFlavor[]{DataFlavor.imageFlavor};
        }

        @Override
        public boolean isDataFlavorSupported(DataFlavor f) {
            return DataFlavor.imageFlavor.equals(f);
        }

        @Override
        public Object getTransferData(DataFlavor f) throws UnsupportedFlavorException {
            if (!isDataFlavorSupported(f)) throw new UnsupportedFlavorException(f);
            return img;
        }
    }

    /** Сам скріншот і дві круглі кнопки по боках. */
    private final class View extends JComponent {
        private static final int R = 26, EDGE = 18;
        private int hover;

        View() {
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    if (e.getButton() != MouseEvent.BUTTON1) return;
                    int s = side(e);
                    if (s != 0) go(index + s);
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    hover(side(e));
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hover(0);
                }

                @Override
                public void mouseWheelMoved(java.awt.event.MouseWheelEvent e) {
                    if (e.getWheelRotation() != 0) go(index + (e.getWheelRotation() > 0 ? 1 : -1));
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            addMouseWheelListener(m);
        }

        private void hover(int s) {
            if (hover == s) return;
            hover = s;
            setCursor(Cursor.getPredefinedCursor(s == 0 ? Cursor.DEFAULT_CURSOR : Cursor.HAND_CURSOR));
            repaint();
        }

        /** -1 ліва смуга, 1 права, 0 середина: влучати точно в коло не треба. */
        private int side(MouseEvent e) {
            if (files.length < 2) return 0;
            int zone = EDGE * 2 + R * 2;
            return e.getX() < zone ? -1 : e.getX() >= getWidth() - zone ? 1 : 0;
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            int w = getWidth(), h = getHeight();
            g.setColor(BACK);
            g.fillRect(0, 0, w, h);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            boolean done = ready.containsKey(index);
            BufferedImage img = done ? ready.get(index) : thumbs != null ? thumbs.apply(index) : null; // 20.12.2026: без мініатюр (скріни профілю)
            if (img != null) {
                double k = Math.min((double) w / img.getWidth(), (double) h / img.getHeight());
                int iw = (int) Math.round(img.getWidth() * k), ih = (int) Math.round(img.getHeight() * k);
                g.drawImage(img, (w - iw) / 2, (h - ih) / 2, iw, ih, null);
            } else if (done) {
                g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g.setFont(getFont() != null ? getFont().deriveFont(15f) : name.getFont().deriveFont(15f));
                g.setColor(new Color(0xC8CCD4));
                String s = tr("manage.shots.broken");
                g.drawString(s, (w - g.getFontMetrics().stringWidth(s)) / 2, h / 2);
            }
            if (files.length > 1) {
                arrow(g, EDGE + R, h / 2, -1);
                arrow(g, w - EDGE - R, h / 2, 1);
            }
            g.dispose();
        }

        private void arrow(Graphics2D g, int x, int y, int dir) {
            boolean on = hover == dir;
            g.setColor(new Color(0, 0, 0, on ? 205 : 140));
            g.fillOval(x - R, y - R, R * 2, R * 2);
            g.setColor(new Color(255, 255, 255, on ? 255 : 215));
            g.setStroke(new BasicStroke(3.4f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.drawPolyline(new int[]{x - dir * 4, x + dir * 5, x - dir * 4}, new int[]{y - 10, y, y + 10}, 3);
        }
    }
}
