/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Forum;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.support.SupportClient;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 24.12.2026 (тікет #620, гаммер: «додай можливість кидати скріншоти в підтримку в лаунчері»): рядок «Скріншот» під полем
 * звернення і під полем відповіді. Кнопка показує останні скріншоти з гри і вибір файлу, картинку також можна вставити в
 * текст через Ctrl + V чи перетягнути, як на форумі ({@link ForumCompose}).
 * <p>28.12.2026 (тікет #732): тут також лог чи звіт про виліт (.txt, .log). Адмін просив гравця надіслати crash-...txt, а
 * вибір файлу показував лише картинки.
 */
final class SupportShots extends JPanel {

    /** Більший файл стискається. Чотири таких ще влазять у межу сервера підтримки (nginx, 40 МБ на запит). */
    static final long MAX_BYTES = 9L * 1024 * 1024;

    /** Довший лог іде початком і кінцем: причина вильоту буває і там, і там. */
    static final int LOG_HEAD = 256 * 1024, LOG_TAIL = 768 * 1024;

    /** Файл зник, пошкоджений або занадто великий, щоб його стиснути; текст для гравця. */
    static final class Unreadable extends IOException {
        Unreadable(String file, Throwable why) {
            super(tr("support.shotUnreadable", file), why);
        }
    }

    private final List<File> files = new ArrayList<File>();
    private final JPanel rows = new JPanel(Mig.of("insets 0, wrap 1, gap 0 0", "[0:0:,grow,fill]", ""));
    private final JButton button = LookUi.secondary(new JButton(tr("community.forum.attachShot")));
    private final JButton browse = LookUi.secondary(new JButton(tr("support.shotFile")));
    private final Runnable changed;

    /** {@code changed}: кількість рядків змінилась, вікну може бути потрібна інша висота. */
    SupportShots(final Window owner, Runnable changed) {
        this(() -> owner, changed);
    }

    /** {@code owner}: вікно стає відомим пізніше (розділ в оверлеї). */
    SupportShots(final java.util.function.Supplier<Window> owner, Runnable changed) {
        super(Mig.of("insets 0, gap 8 4, hidemode 3", "[][][0:0:,grow,fill]", ""));
        this.changed = changed;
        setOpaque(false);
        rows.setOpaque(false);
        rows.setVisible(false);
        KidUi.iconButton(button, FunIcon.Kind.CAMERA);
        button.addActionListener(e -> ForumCompose.shotMenu(button, owner.get(), false, this::add));
        // 24.12.2026 (гаммер: «зроби ще через провідник віндовс, не всі зрозуміють контрл в»): файл був лише в меню «Скріншот»
        KidUi.iconButton(browse, FunIcon.Kind.FOLDER);
        browse.addActionListener(e -> add(chooseFile(owner.get())));
        add(browse, "hmin 30");
        add(button, "hmin 30");
        JTextArea tip = KidUi.text(tr("support.shotTip", Forum.SHOTS), 12f, true);
        add(tip, "wmin 0, wrap");
        add(rows, "span, growx, wmin 0");
    }

    void accept(JTextArea area) {
        ForumCompose.acceptImages(area, this::add, "support.notPicture", true);
    }

    void add(File f) {
        if (f == null || !button.isEnabled()) return; // саме надсилається
        if (!isPicture(f) && !isLog(f)) {
            Toasts.show(FunIcon.Kind.CONFUSED, tr("support.notPictureTitle"), tr("support.notPicture"), null);
            return;
        }
        if (ForumCompose.addShot(files, f, "support.shotsMax")) shown();
    }

    List<File> files() {
        return new ArrayList<File>(files);
    }

    void set(List<File> l) {
        files.clear();
        files.addAll(l);
        shown();
    }

    void clear() {
        if (files.isEmpty()) return;
        files.clear();
        shown();
    }

    @Override
    public void setEnabled(boolean on) {
        super.setEnabled(on);
        button.setEnabled(on);
        browse.setEnabled(on);
        for (Component c : rows.getComponents()) c.setEnabled(on);
    }

    private void shown() {
        rows.removeAll();
        for (final File f : files) {
            ForumCompose.attached(rows, tr(logName(f) ? "community.forum.attLog" : "community.forum.attShot", f.getName()), () -> {
                files.remove(f);
                shown();
            });
        }
        rows.setVisible(!files.isEmpty());
        revalidate();
        repaint();
        changed.run();
    }

    /** Системне вікно вибору: картинки, логи і звіти про виліт. */
    private static File chooseFile(Window owner) {
        com.gummer.launcher.swing.NativeFileDialog fd = new com.gummer.launcher.swing.NativeFileDialog(owner).title(tr("support.shotFile"))
                .filter(tr("support.files"), "png", "jpg", "jpeg", "webp", "gif", "bmp", "txt", "log");
        List<File> last = GameFiles.shots(1);
        if (!last.isEmpty()) fd.folder(last.get(0).getParentFile());
        return fd.openFile(); // завеликий файл відхилить addShot
    }

    static boolean logName(File f) {
        String n = f.getName().toLowerCase(Locale.ROOT);
        return n.endsWith(".txt") || n.endsWith(".log");
    }

    /** Лог за назвою, і всередині справді текст (без нульових байтів на початку). */
    static boolean isLog(File f) {
        if (!logName(f) || !f.isFile() || f.length() == 0) return false;
        byte[] b = new byte[4096];
        try (InputStream in = new FileInputStream(f)) {
            int n = in.read(b);
            for (int i = 0; i < n; i++) if (b[i] == 0) return false;
            return n > 0;
        } catch (IOException e) {
            return false;
        }
    }

    /** Текст лога без токенів входу та імені користувача Windows; з довгого початок і кінець. */
    static byte[] readLog(File f) throws IOException {
        String s;
        try (java.io.RandomAccessFile r = new java.io.RandomAccessFile(f, "r")) {
            long len = r.length();
            if (len <= LOG_HEAD + LOG_TAIL) {
                s = part(r, 0, (int) len);
            } else {
                String cut = System.lineSeparator();
                s = part(r, 0, LOG_HEAD) + cut + "... [" + (len - LOG_HEAD - LOG_TAIL) + " B] ..." + cut + part(r, len - LOG_TAIL, LOG_TAIL);
            }
        }
        return ForumCompose.clean(s).getBytes(java.nio.charset.StandardCharsets.UTF_8);
    }

    private static String part(java.io.RandomAccessFile r, long from, int n) throws IOException {
        byte[] b = new byte[n];
        r.seek(from);
        r.readFully(b);
        return new String(b, java.nio.charset.StandardCharsets.UTF_8);
    }

    /** Перші байти файлу це картинка (назву міг мати будь-яку). */
    static boolean isPicture(File f) {
        byte[] b = new byte[32];
        try (InputStream in = new FileInputStream(f)) {
            int n = 0, r;
            while (n < b.length && (r = in.read(b, n, b.length - n)) > 0) n += r;
        } catch (IOException e) {
            return false;
        }
        return SupportClient.imageType(b) != null;
    }

    /** Назва і вміст кожного файлу для сервера. Не з потоку інтерфейсу. */
    static List<Map.Entry<String, byte[]>> read(List<File> files) throws Unreadable {
        List<Map.Entry<String, byte[]>> out = new ArrayList<Map.Entry<String, byte[]>>();
        for (File f : files) {
            byte[] b;
            try {
                if (isLog(f)) {
                    out.add(new AbstractMap.SimpleEntry<String, byte[]>(f.getName(), readLog(f)));
                    continue;
                }
                b = ForumCompose.readShot(f, MAX_BYTES);
            } catch (IOException | RuntimeException | OutOfMemoryError e) {
                throw new Unreadable(f.getName(), e);
            }
            String type = SupportClient.imageType(b);
            if (type == null) throw new Unreadable(f.getName(), null);
            out.add(new AbstractMap.SimpleEntry<String, byte[]>(named(f.getName(), type), b));
        }
        return out;
    }

    /** Стиснутий PNG стає JPEG: назва за вмістом, інакше браузер адміна може не показати картинку. */
    static String named(String file, String type) {
        String ext = "image/jpeg".equals(type) ? "jpg" : type.substring(type.indexOf('/') + 1);
        String low = file.toLowerCase(Locale.ROOT);
        if (low.endsWith("." + ext) || ext.equals("jpg") && low.endsWith(".jpeg")) return file;
        int dot = file.lastIndexOf('.');
        return (dot > 0 ? file.substring(0, dot) : file) + "." + ext;
    }

    /** Чи посилання вкладення веде на картинку (Chatwoot лишає назву файлу в кінці адреси). */
    static boolean picture(String url) {
        String u = url.toLowerCase(Locale.ROOT);
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        return u.matches(".*[.](png|jpe?g|webp|gif|bmp)");
    }
}
