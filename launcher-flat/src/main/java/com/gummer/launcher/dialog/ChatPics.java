/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Forum;
import com.gummer.launcher.prefs.LauncherPrefs;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 21.12.2026 (гаммер: «картинки в особисті повідомлення слати дозволь, а також в чаті паті - там це буде особливо
 * актуально»): картинка в повідомленні і чернетки полів вводу.
 *
 * <p>Картинка вантажиться тим самим forum_att, що й скріншоти в «Обговоренні», а віддає її лише дія chat_file з
 * токеном: сервер перевіряє, що гравець учасник цієї розмови чи паті. Клік відкриває повний розмір у переглядачі
 * скріншотів.</p>
 *
 * <p>25.12.2026 (гаммер: «Гравці дуже просять дозволити кидати скріни в загальний чат ... Лише переконайся, шо скріни не
 * наїбнуть перформенс»): картинка загального чату ({@link #open}) вантажиться, лише коли її справді малюють, тобто
 * видно на екрані, по дві одразу, а розмір знає від сервера наперед, тож чат від неї не зсувається і не чекає. У пам'яті
 * мініатюри лежать уже зменшеними під розмір на екрані і разом займають до {@link #KEEP} байт.</p>
 */
final class ChatPics {

    /** Скільки картинок можна додати до одного надсилання (кожна йде окремим повідомленням). */
    static final int MAX = 4;
    private static final int W = 220, H = 140;

    private ChatPics() {
    }

    /** Скільки пам'яті займають мініатюри всіх розмов разом (одна на звичайному екрані до 120 КБ, на 200% до 500 КБ). */
    static final long KEEP = 16L << 20;
    private static final Map<String, BufferedImage> THUMBS = new java.util.LinkedHashMap<String, BufferedImage>(64, 0.75f, true);
    private static long kept;

    private static synchronized BufferedImage thumb(String aid) {
        return THUMBS.get(aid);
    }

    private static synchronized void keep(String aid, BufferedImage i) {
        BufferedImage was = THUMBS.put(aid, i);
        kept += bytes(i) - (was == null ? 0 : bytes(was));
        java.util.Iterator<BufferedImage> old = THUMBS.values().iterator();
        while (kept > KEEP && THUMBS.size() > 1 && old.hasNext()) {
            kept -= bytes(old.next());
            old.remove();
        }
    }

    private static long bytes(BufferedImage i) {
        return 4L * i.getWidth() * i.getHeight();
    }

    /** Для проби: скільки мініатюр у пам'яті і скільки байтів. */
    static synchronized long[] kept() {
        return new long[]{THUMBS.size(), kept};
    }

    /** По дві одразу: гортання чату зі скрінами не відкриває сотню з'єднань. Останні запитані першими: їх зараз видно. */
    private static final java.util.concurrent.ThreadPoolExecutor POOL = new java.util.concurrent.ThreadPoolExecutor(2, 2, 20, java.util.concurrent.TimeUnit.SECONDS,
            new java.util.concurrent.LinkedBlockingDeque<Runnable>() {
                @Override
                public boolean offer(Runnable r) {
                    return offerFirst(r);
                }
            }, r -> {
        Thread t = new Thread(r, "chat-pics");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        return t;
    });

    static {
        POOL.allowCoreThreadTimeOut(true);
    }

    /** Найбільший масштаб серед екранів: картинка особистих вантажиться ще до першого малювання. */
    private static double screenScale() {
        double k = 1;
        for (GraphicsDevice d : GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) k = Math.max(k, d.getDefaultConfiguration().getDefaultTransform().getScaleX());
        return k;
    }

    /** Мініатюра з мережі, вже зменшена під розмір на екрані; рахується у фоні. */
    private static BufferedImage load(String aid, boolean open, double sc) throws IOException {
        BufferedImage i = aid.startsWith(LOCAL) ? ImageIO.read(new File(aid.substring(LOCAL.length()))) : ImageIO.read(new ByteArrayInputStream(open ? Forum.chatPic(aid, true, 2 * 1024 * 1024) : Forum.chatFile(aid, true, 2 * 1024 * 1024)));
        if (i == null) return null;
        Dimension d = fit(i.getWidth(), i.getHeight());
        int w = com.gummer.launcher.look.DevicePixels.px(d.width, sc), h = com.gummer.launcher.look.DevicePixels.px(d.height, sc);
        return w >= i.getWidth() || h >= i.getHeight() ? i : com.gummer.launcher.look.DevicePixels.resize(i, w, h, false);
    }

    /** Місце картинки в повідомленні за її пропорціями: висока не розтягується на всю ширину. */
    static Dimension fit(int iw, int ih) {
        int w = com.formdev.flatlaf.util.UIScale.scale(W), h = com.formdev.flatlaf.util.UIScale.scale(H);
        if (iw <= 0 || ih <= 0) return new Dimension(w, h);
        double k = Math.min(w / (double) iw, h / (double) ih);
        return new Dimension(Math.max(40, (int) (iw * k)), Math.max(30, (int) (ih * k)));
    }

    /** Текст повідомлення загального чату одним рядком для цитат і сповіщень; лише картинка: «Картинка». */
    static String said(com.gummer.launcher.account.Community.Message m) {
        String s = BuildShare.plain(m.text);
        return s.trim().isEmpty() && !m.img.isEmpty() ? com.skcraft.launcher.util.SharedLocale.tr("friends.msg.pic") : s;
    }

    /** Вивантажити картинку; її номер. Мініатюра з повідомлення в дорозі дістається і справжньому: вдруге не вантажиться. */
    static String upload(File f) throws IOException {
        String aid = Forum.attach(false, ForumCompose.readShot(f));
        BufferedImage i = thumb(LOCAL + f.getAbsolutePath());
        if (i != null) keep(aid, i);
        return aid;
    }

    /** Кілька картинок; номери по порядку. */
    static List<String> upload(List<File> files) throws IOException {
        List<String> out = new ArrayList<String>();
        for (File f : files) out.add(upload(f));
        return out;
    }

    /** Картинка з диска в повідомленні, яке ще в дорозі. */
    private static final String LOCAL = "file:";

    /** 29.12.2026: файл видно в чаті одразу, ще до вивантаження. */
    static JComponent local(File f, int iw, int ih) {
        return new Pic(LOCAL + f.getAbsolutePath(), true, iw, ih);
    }

    /** Розмір картинки з заголовка файла, без її читання; 0x0: невідомо. */
    static Dimension size(File f) {
        try (javax.imageio.stream.ImageInputStream in = ImageIO.createImageInputStream(f)) {
            java.util.Iterator<javax.imageio.ImageReader> r = in == null ? Collections.<javax.imageio.ImageReader>emptyIterator() : ImageIO.getImageReaders(in);
            if (r.hasNext()) {
                javax.imageio.ImageReader x = r.next();
                try {
                    x.setInput(in);
                    return new Dimension(x.getWidth(0), x.getHeight(0));
                } finally {
                    x.dispose();
                }
            }
        } catch (IOException | RuntimeException e) {
            // розмір стане відомий разом з картинкою
        }
        return new Dimension();
    }

    /** Картинка з повідомлення: мініатюра, клік відкриває повний розмір. */
    static JComponent pic(final String aid) {
        return new Pic(aid, false, 0, 0);
    }

    /** 25.12.2026: картинка загального чату; {@code iw}, {@code ih}: розмір мініатюри від сервера. */
    static JComponent open(String aid, int iw, int ih) {
        return new Pic(aid, true, iw, ih);
    }

    private static final class Pic extends JComponent {
        private final String aid;
        /** Загальний чат: розмір відомий наперед, вантажиться з першим малюванням. */
        private final boolean open;
        private boolean wait;
        /** Не завантажилась: коли, щоб не питати на кожне малювання. */
        private long failed;

        Pic(final String aid, final boolean open, int iw, int ih) {
            this.aid = aid;
            this.open = open;
            setPreferredSize(ChatPics.fit(iw, ih));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            if (!open) {
                if (thumb(aid) != null) fit();
                else fetch(screenScale());
            }
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || BuildShare.launcher == null) return;
                    e.consume();
                    CommunityDock.background(() -> {
                        if (aid.startsWith(LOCAL)) return new File[]{new File(aid.substring(LOCAL.length()))};
                        File dir = new File(BuildShare.launcher.getTemporaryDir(), "chat-pics");
                        dir.mkdirs();
                        File f = new File(dir, aid + ".jpg");
                        if (!f.isFile()) java.nio.file.Files.write(f.toPath(), open ? Forum.chatPic(aid, false, 8 * 1024 * 1024) : Forum.chatFile(aid, false, 8 * 1024 * 1024));
                        return new File[]{f};
                    }, fs -> ScreenshotViewer.show(SwingUtilities.getWindowAncestor(Pic.this), fs, 0, n -> thumb(aid)), CommunityDock::toastError);
                }
            });
        }

        /** Потік Swing. */
        private void fetch(final double sc) {
            if (wait || System.currentTimeMillis() - failed < 30_000) return;
            wait = true;
            POOL.execute(() -> {
                BufferedImage got = thumb(aid);
                try {
                    // чат прогорнули далі, доки черга дійшла: картинка попроситься знову, коли її видно
                    if (got == null && (!open || inView())) {
                        got = load(aid, open, sc);
                        if (got != null) keep(aid, got);
                        else failed = System.currentTimeMillis();
                    }
                } catch (Exception | OutOfMemoryError e) {
                    failed = System.currentTimeMillis(); // немає мережі чи повідомлення сховали: лишиться порожня рамка
                }
                final boolean ok = got != null;
                SwingUtilities.invokeLater(() -> {
                    wait = false;
                    // 23.12.2026: картинка, яку вже видно, не міняє свого місця, інакше вся розмова під нею зсувалась
                    if (open || ok && isShowing() && !hidden()) repaint();
                    else if (ok) fit();
                });
            });
        }

        /** Чи картинка зараз у видимій частині чату. Не з потоку Swing. */
        private boolean inView() throws Exception {
            final boolean[] on = {false};
            SwingUtilities.invokeAndWait(() -> on[0] = isShowing() && !getVisibleRect().isEmpty());
            return on[0];
        }

        /** Розмова ще за трьома крапками ({@link DotsGate}). */
        private boolean hidden() {
            DotsGate g = (DotsGate) SwingUtilities.getAncestorOfClass(DotsGate.class, this);
            return g != null && g.held();
        }

        /** Пропорції як у картинки: висока не розтягується на всю ширину. */
        private void fit() {
            BufferedImage img = thumb(aid);
            if (img == null || img.getWidth() <= 0) return;
            setPreferredSize(ChatPics.fit(img.getWidth(), img.getHeight()));
            revalidate();
            repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth(), h = getHeight();
            BufferedImage img = thumb(aid);
            if (wait && !open) Loads.pending(() -> !wait); // загальний чат картинок не чекає: місце під них вже є
            if (img == null) fetch(com.gummer.launcher.look.DevicePixels.scale(g));
            if (img != null) {
                double k = Math.min(w / (double) img.getWidth(), h / (double) img.getHeight());
                w = Math.min(w, Math.max(40, (int) Math.round(img.getWidth() * k)));
                h = Math.min(h, Math.max(30, (int) Math.round(img.getHeight() * k)));
                com.gummer.launcher.look.DevicePixels.draw(g, HubView.Round.of(img, w, h, 12, com.gummer.launcher.look.DevicePixels.scale(g), FunIcon.Kind.CAMERA), 0, 0, w, h);
            } else {
                g.setColor(DockUi.alpha(Color.WHITE, 20));
                g.fillRoundRect(0, 0, w, h, 12, 12);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ чернетки

    /*
     * 21.12.2026 (гаммер про чернетки як у Telegram: «ок, це норм»): недописане в полі вводу зберігається і після
     * закриття лаунчера. Ключ: розмова (dm.<нік>, party, chat, topic.<номер>).
     */
    private static final String DRAFT = "draft.";

    static String draft(String key) {
        return LauncherPrefs.getString(com.gummer.launcher.account.ServerAccount.own(DRAFT + key.toLowerCase(java.util.Locale.ROOT)), "");
    }

    /** Поле з чернеткою: відновити текст і зберігати кожну зміну. */
    static void keepDraft(final JTextArea a, final String key) {
        if (a.getText().isEmpty()) a.setText(draft(key));
        a.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            public void insertUpdate(javax.swing.event.DocumentEvent e) { draft(key, a.getText()); }
            public void removeUpdate(javax.swing.event.DocumentEvent e) { draft(key, a.getText()); }
            public void changedUpdate(javax.swing.event.DocumentEvent e) { }
        });
    }

    static void draft(String key, String text) {
        String k = com.gummer.launcher.account.ServerAccount.own(DRAFT + key.toLowerCase(java.util.Locale.ROOT));
        String t = text == null ? "" : text;
        if (t.trim().isEmpty() && LauncherPrefs.getString(k, "").isEmpty()) return;
        LauncherPrefs.set(k, t.trim().isEmpty() ? "" : t);
    }
}
