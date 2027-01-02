/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.util;

import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 02.12.2026 (власник 01.12: «багато хто качає лаунчер в завантажені або хрін зна куди»; 02.12: «.lnk напряму з Java ...
 * ок», «роби»): ярлик лаунчера на робочому столі Windows.
 *
 * <p><b>Куди веде.</b> {@code GummerCraft.exe}, який гравець качає з сайту, лише розпаковувач (Inno Setup): він кладе
 * лаунчер з Java в {@code %LOCALAPPDATA%\GummerCraft\app} і запускає {@code app\GummerCraft.exe}. Шлях до файлу в
 * «Завантаженнях» лаунчер не знає, тож ярлик веде на exe, з якого лаунчер запущено зараз: {@code app\GummerCraft.exe}
 * (або exe портативного zip, або старий exe без вбудованої Java). Нічого не копіюється і не переноситься. Лаунчер з
 * jar (без exe) ярлика не пропонує.</p>
 *
 * <p><b>Як.</b> Файл {@code .lnk} пишеться напряму за специфікацією MS-SHLLINK (заголовок, LinkInfo з локальним шляхом
 * ANSI і Unicode, опис, робоча тека, іконка), без PowerShell і COM: «Java запускає PowerShell, який створює ярлик»
 * антивіруси вважають підозрілим. Без LinkTargetIDList: Windows знаходить ціль за LinkInfo. Ім'я завжди
 * {@code GummerCraft.lnk}, тож повторне натискання перезаписує той самий ярлик, а не плодить дублі.</p>
 */
public final class DesktopShortcut {

    private static final Logger log = Logger.getLogger(DesktopShortcut.class.getName());
    public static final String NAME = "GummerCraft.lnk";

    private DesktopShortcut() {
    }

    /** Своя тека замість робочого столу, щоб проба не клала ярликів на справжній. */
    private static File preview() {
        String p = System.getProperty("gc.preview.desktop", "").trim();
        return p.isEmpty() ? null : new File(p);
    }

    /** Exe, на який вести ярлик, або null (не Windows, лаунчер з jar). */
    public static File target() {
        try {
            if (Environment.getInstance().getPlatform() != Platform.WINDOWS) return null;
            if (preview() != null) return new File(preview(), "GummerCraft.exe"); // проба і тестовий лаунчер «як новачок»
            if (JavaKind.isBundled()) {
                File jre = new File(System.getProperty("java.home", "")).getCanonicalFile();
                File exe = new File(jre.getParentFile(), "GummerCraft.exe");
                if (exe.isFile()) return exe;
            }
            return LauncherJreUpdate.oldExe();
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Тека робочого столу (з OneDrive теж: її знає оболонка Windows), або null. */
    public static File desktop() {
        try {
            if (Environment.getInstance().getPlatform() != Platform.WINDOWS) return null;
            if (preview() != null) return preview();
            File d = javax.swing.filechooser.FileSystemView.getFileSystemView().getHomeDirectory();
            if (d != null && d.isDirectory()) return d;
            d = new File(System.getProperty("user.home"), "Desktop");
            return d.isDirectory() ? d : null;
        } catch (RuntimeException e) {
            return null;
        }
    }

    /** Наш ярлик на робочому столі (може не існувати), або null. */
    public static File file() {
        File d = desktop();
        return d == null ? null : new File(d, NAME);
    }

    /** Чи можна поставити ярлик: Windows, відомий exe і є робочий стіл. */
    public static boolean available() {
        return target() != null && desktop() != null;
    }

    /**
     * Чи лаунчер уже є на робочому столі: наш ярлик або будь-який файл з «gummercraft» у назві (свій ярлик гравця,
     * сам exe, як у власника). Тоді пропонувати не треба.
     */
    public static boolean onDesktop() {
        File d = desktop();
        if (d == null) return false;
        File[] fs = d.listFiles((dir, n) -> {
            String l = n.toLowerCase(Locale.ROOT);
            return l.contains("gummercraft") && (l.endsWith(".lnk") || l.endsWith(".exe") || l.endsWith(".url"));
        });
        return fs != null && fs.length > 0;
    }

    /** Поставити (чи перезаписати) ярлик. @return файл ярлика */
    public static File create(String description) throws IOException {
        File exe = target(), d = desktop();
        if (exe == null || d == null) throw new IOException("no launcher exe or desktop");
        File lnk = new File(d, NAME);
        File tmp = new File(d, NAME + ".tmp");
        Files.write(tmp.toPath(), build(exe, description));
        Files.move(tmp.toPath(), lnk.toPath(), StandardCopyOption.REPLACE_EXISTING);
        log.info("Desktop shortcut: " + lnk + " -> " + exe);
        return lnk;
    }

    /** Тихо: true, якщо вдалося. */
    public static boolean tryCreate(String description) {
        try {
            create(description);
            return true;
        } catch (IOException | RuntimeException e) {
            log.log(Level.INFO, "Desktop shortcut failed", e);
            return false;
        }
    }

    // ------------------------------------------------------------------ MS-SHLLINK

    private static final int HAS_LINK_INFO = 0x2, HAS_NAME = 0x4, HAS_WORKING_DIR = 0x10, HAS_ICON_LOCATION = 0x40,
            IS_UNICODE = 0x80, HAS_EXP_STRING = 0x200;

    /** {@code b} у поле рівно {@code n} байт (довше обрізається, решта нулі). */
    private static byte[] fixed(byte[] b, int n) {
        byte[] out = new byte[n];
        System.arraycopy(b, 0, out, 0, Math.min(b.length, n - 2));
        return out;
    }

    /** Байти {@code .lnk} на {@code exe}: робоча тека його тека, іконка з нього ж, вікно звичайне. */
    static byte[] build(File exe, String description) throws IOException {
        String path = exe.getAbsolutePath();
        String dir = exe.getParentFile() != null ? exe.getParentFile().getAbsolutePath() : path;
        boolean name = description != null && !description.isEmpty();
        Out o = new Out();
        // ShellLinkHeader, 76 байт
        o.i32(0x4C);
        o.raw(new byte[]{0x01, 0x14, 0x02, 0x00, 0x00, 0x00, 0x00, 0x00, (byte) 0xC0, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x46});
        o.i32(HAS_LINK_INFO | HAS_WORKING_DIR | HAS_ICON_LOCATION | IS_UNICODE | HAS_EXP_STRING | (name ? HAS_NAME : 0));
        o.i32(0x20); // FILE_ATTRIBUTE_ARCHIVE
        o.raw(new byte[24]); // час створення, доступу, запису: 0 (Windows оновить сам)
        o.i32((int) Math.min(exe.length(), 0xFFFFFFFFL));
        o.i32(0); // IconIndex
        o.i32(1); // SW_SHOWNORMAL
        o.i16(0); // HotKey
        o.raw(new byte[10]); // Reserved1, 2, 3
        // LinkInfo
        byte[] ansi = ansi(path);
        byte[] uni = (path + "\0").getBytes(StandardCharsets.UTF_16LE);
        int headerSize = 0x24, volumeSize = 17;
        int volumeOff = headerSize, baseOff = volumeOff + volumeSize, suffixOff = baseOff + ansi.length;
        int baseUniOff = suffixOff + 1, suffixUniOff = baseUniOff + uni.length;
        int size = suffixUniOff + 2;
        o.i32(size);
        o.i32(headerSize);
        o.i32(0x1); // VolumeIDAndLocalBasePath
        o.i32(volumeOff);
        o.i32(baseOff);
        o.i32(0); // CommonNetworkRelativeLink
        o.i32(suffixOff);
        o.i32(baseUniOff);
        o.i32(suffixUniOff);
        // VolumeID: локальний диск, без серійного номера і мітки
        o.i32(volumeSize);
        o.i32(3); // DRIVE_FIXED
        o.i32(0);
        o.i32(0x10);
        o.raw(new byte[]{0});
        o.raw(ansi);
        o.raw(new byte[]{0}); // CommonPathSuffix ""
        o.raw(uni);
        o.raw(new byte[]{0, 0}); // CommonPathSuffixUnicode ""
        // StringData (Unicode, без нуля в кінці): опис, робоча тека, іконка
        if (name) o.str(description);
        o.str(dir);
        o.str(path);
        // ExtraData: EnvironmentVariableDataBlock з повним шляхом (за ним Windows і знаходить ціль: без LinkTargetIDList
        // самого LinkInfo оболонці замало, перевірено 02.12), потім завершальний блок
        o.i32(0x314);
        o.i32(0xA0000001);
        o.raw(fixed(ansi, 260));
        o.raw(fixed((path + "\0").getBytes(StandardCharsets.UTF_16LE), 520));
        o.i32(0);
        return o.bytes();
    }

    /** Шлях у кодовій сторінці ANSI Windows (для старих читачів; Windows бере Unicode-копію). */
    private static byte[] ansi(String path) {
        Charset cs;
        try {
            cs = Charset.forName(System.getProperty("sun.jnu.encoding", "windows-1252"));
        } catch (RuntimeException e) {
            cs = StandardCharsets.US_ASCII;
        }
        byte[] b = path.getBytes(cs);
        byte[] out = new byte[b.length + 1];
        System.arraycopy(b, 0, out, 0, b.length);
        return out;
    }

    private static final class Out {
        private final ByteArrayOutputStream b = new ByteArrayOutputStream();

        void i32(int v) {
            b.write(v);
            b.write(v >>> 8);
            b.write(v >>> 16);
            b.write(v >>> 24);
        }

        void i16(int v) {
            b.write(v);
            b.write(v >>> 8);
        }

        void raw(byte[] x) {
            b.write(x, 0, x.length);
        }

        void str(String s) {
            if (s.length() > 0xFFFF) s = s.substring(0, 0xFFFF);
            i16(s.length());
            raw(s.getBytes(StandardCharsets.UTF_16LE));
        }

        byte[] bytes() {
            return b.toByteArray();
        }
    }
}
