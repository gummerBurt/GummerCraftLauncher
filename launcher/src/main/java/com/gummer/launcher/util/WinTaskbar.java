package com.gummer.launcher.util;

import com.skcraft.launcher.Launcher;
import com.sun.jna.Library;
import com.sun.jna.Memory;
import com.sun.jna.Native;
import com.sun.jna.Pointer;
import com.sun.jna.WString;
import com.sun.jna.platform.win32.WinDef;
import com.sun.jna.ptr.PointerByReference;

import java.awt.*;
import java.awt.event.WindowEvent;
import java.io.File;
import java.util.Collections;
import java.util.Map;
import java.util.WeakHashMap;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * «Закріпити на панелі завдань» для вікна лаунчера на Windows (06.12.2026, прохання гравця, знімок: у меню значка лише
 * «Завершити завдання» і «Закрити вікно»).
 *
 * <p>Чому пункту не було: вікно належить {@code javaw.exe} з вбудованої Java, а не {@code GummerCraft.exe} (Launch4j
 * запускає Java окремим процесом), тож Windows не знає, що закріплювати. Тут лаунчер каже Windows свій ідентифікатор
 * застосунку ({@value #APP_ID}) і кожному головному вікну ставить властивості «перезапуску»: команду (сам exe), назву і
 * значок з exe. Тоді «Закріпити» закріплює {@code GummerCraft.exe}, а запущений лаунчер стає на місце закріпленого значка.
 *
 * <p>Лише Windows. Якщо не видно, чим лаунчер запущено (запуск jar напряму, розробка), нічого не міняється: ідентифікатор
 * без команди перезапуску лише сховав би пункт так само, як зараз. Будь-яка помилка тут лише в лог, вікно працює як раніше.
 */
public final class WinTaskbar {

    private static final Logger log = Logger.getLogger(WinTaskbar.class.getName());

    public static final String APP_ID = "GummerCraft.Launcher";
    private static final String NAME = "GummerCraft";

    /** {9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3}: набір властивостей System.AppUserModel.* */
    private static final String FMTID_APP_USER_MODEL = "9F4C2855-9F79-4B39-A8D0-E1D42DE1D5F3";
    private static final int PID_RELAUNCH_COMMAND = 2;
    private static final int PID_RELAUNCH_ICON = 3;
    private static final int PID_RELAUNCH_NAME = 4;
    private static final int PID_ID = 5;
    /** IID_IPropertyStore {886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99} */
    private static final String IID_PROPERTY_STORE = "886D8EEB-8CF2-4446-8D02-CDBA1DBDCF99";
    private static final short VT_LPWSTR = 31;
    // vtable IPropertyStore: QueryInterface, AddRef, Release, GetCount, GetAt, GetValue, SetValue, Commit
    private static final int VT_RELEASE = 2, VT_SET_VALUE = 6, VT_COMMIT = 7;

    private static volatile String command, icon;
    private static final Map<Window, Boolean> done = Collections.synchronizedMap(new WeakHashMap<Window, Boolean>());

    private interface Shell extends Library {
        int SetCurrentProcessExplicitAppUserModelID(WString id);
        int SHGetPropertyStoreForWindow(WinDef.HWND hwnd, Pointer riid, PointerByReference ppv);
    }

    private interface Ole extends Library {
        int CoInitializeEx(Pointer reserved, int coInit);
    }

    private WinTaskbar() {
    }

    /** Викликати якомога раніше, до першого вікна. Безпечно на будь-якій ОС. */
    public static void install() {
        try {
            if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")) return;
            if ("off".equalsIgnoreCase(System.getProperty("gummer.taskbar"))) return;
            String[] cmd = relaunch();
            if (cmd == null) {
                log.info("Taskbar pin: no launcher exe or bootstrap jar found, leaving the window as is");
                return;
            }
            command = cmd[0];
            icon = cmd[1];
            Shell shell = Native.load("shell32", Shell.class);
            int hr = shell.SetCurrentProcessExplicitAppUserModelID(new WString(APP_ID));
            if (hr != 0) {
                log.info("Taskbar pin: SetCurrentProcessExplicitAppUserModelID returned 0x" + Integer.toHexString(hr));
                return;
            }
            registerName();
            OpenLink.register(command);
            Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
                if (e.getID() == WindowEvent.WINDOW_OPENED && e.getSource() instanceof Frame) {
                    apply((Window) e.getSource());
                }
            }, AWTEvent.WINDOW_EVENT_MASK);
            for (Frame f : Frame.getFrames()) {
                if (f.isDisplayable()) apply(f);
            }
            log.info("Taskbar pin: app id " + APP_ID + ", relaunch " + command);
        } catch (Throwable t) {
            log.log(Level.INFO, "Taskbar pin: not available", t);
        }
    }

    /*
     * 21.12.2026 (гаммер, скрін сповіщення «test написав тобі» з заголовком «Zulu Platform x64 Architecture»): сповіщення
     * Windows підписує програму за ідентифікатором {@link #APP_ID}, а для нього ніде не записано назви, тому Windows брала
     * опис файлу javaw.exe з Java від Azul. Назва для ідентифікатора записується в реєстр поточного користувача
     * (HKCU\Software\Classes\AppUserModelId\GummerCraft.Launcher, DisplayName), як це роблять програми без ярлика в «Пуску».
     */
    private static void registerName() {
        try {
            String key = "Software\\Classes\\AppUserModelId\\" + APP_ID;
            com.sun.jna.platform.win32.WinReg.HKEY hk = com.sun.jna.platform.win32.WinReg.HKEY_CURRENT_USER;
            if (!com.sun.jna.platform.win32.Advapi32Util.registryKeyExists(hk, key)) com.sun.jna.platform.win32.Advapi32Util.registryCreateKey(hk, key);
            if (!NAME.equals(com.sun.jna.platform.win32.Advapi32Util.registryValueExists(hk, key, "DisplayName")
                    ? com.sun.jna.platform.win32.Advapi32Util.registryGetStringValue(hk, key, "DisplayName") : null)) {
                com.sun.jna.platform.win32.Advapi32Util.registrySetStringValue(hk, key, "DisplayName", NAME);
                log.info("Notifications: app name " + NAME + " registered for " + APP_ID);
            }
        } catch (Throwable t) {
            log.log(Level.INFO, "Notifications: app name not registered", t);
        }
    }

    /**
     * Команда перезапуску і значок: той самий exe, що в ярлика на робочому столі ({@link DesktopShortcut#target()}:
     * {@code app\GummerCraft.exe}, exe портативного zip чи старий exe), інакше exe чи jar бутстрапера (як {@link SelfRestart}).
     */
    static String[] relaunch() {
        File known = DesktopShortcut.target();
        if (known != null && known.isFile()) {
            return new String[]{quote(known.getAbsolutePath()), known.getAbsolutePath() + ",0"};
        }
        String exe = System.getProperty("launch4j.exefile");
        if (exe == null || !new File(exe).isFile()) {
            String first = System.getProperty("java.class.path", "").split(java.util.regex.Pattern.quote(File.pathSeparator))[0];
            exe = first.isEmpty() ? null : first;
        }
        if (exe == null) return null;
        File entry = new File(exe).getAbsoluteFile();
        if (!entry.isFile()) return null;
        try {
            File self = new File(Launcher.class.getProtectionDomain().getCodeSource().getLocation().toURI()).getAbsoluteFile();
            if (self.equals(entry)) return null; // лаунчер без бутстрапера
        } catch (Exception e) {
            return null;
        }
        String name = entry.getName().toLowerCase(java.util.Locale.ROOT);
        if (name.endsWith(".exe")) {
            return new String[]{quote(entry.getPath()), entry.getPath() + ",0"};
        }
        if (name.endsWith(".jar")) {
            File javaw = new File(System.getProperty("java.home"), "bin" + File.separator + "javaw.exe");
            if (!javaw.isFile()) return null;
            return new String[]{quote(javaw.getPath()) + " -jar " + quote(entry.getPath()), javaw.getPath() + ",0"};
        }
        return null;
    }

    private static String quote(String s) {
        return "\"" + s + "\"";
    }

    private static void apply(Window w) {
        if (command == null || done.put(w, Boolean.TRUE) != null) return;
        try {
            Pointer hwnd = Native.getWindowPointer(w);
            if (hwnd == null) {
                done.remove(w);
                return;
            }
            try {
                Native.load("ole32", Ole.class).CoInitializeEx(null, 0x2); // COINIT_APARTMENTTHREADED; S_FALSE і зміна режиму не біда
            } catch (Throwable ignored) {
                // без COM спробуємо однаково
            }
            Shell shell = Native.load("shell32", Shell.class);
            PointerByReference ref = new PointerByReference();
            int hr = shell.SHGetPropertyStoreForWindow(new WinDef.HWND(hwnd), guid(IID_PROPERTY_STORE), ref);
            Pointer store = ref.getValue();
            if (hr != 0 || store == null) {
                log.info("Taskbar pin: SHGetPropertyStoreForWindow returned 0x" + Integer.toHexString(hr));
                return;
            }
            try {
                set(store, PID_ID, APP_ID);
                set(store, PID_RELAUNCH_COMMAND, command);
                set(store, PID_RELAUNCH_NAME, NAME);
                set(store, PID_RELAUNCH_ICON, icon);
                call(store, VT_COMMIT);
            } finally {
                call(store, VT_RELEASE);
            }
        } catch (Throwable t) {
            log.log(Level.INFO, "Taskbar pin: window properties not set", t);
        }
    }

    private static void set(Pointer store, int pid, String value) {
        Memory key = new Memory(20);
        key.clear();
        key.write(0, guid(FMTID_APP_USER_MODEL).getByteArray(0, 16), 0, 16);
        key.setInt(16, pid);
        Memory text = new Memory((value.length() + 1L) * 2);
        text.setWideString(0, value);
        Memory pv = new Memory(24); // PROPVARIANT: vt (2 байти) + 3 резервні WORD, далі значення з 8-го байта
        pv.clear();
        pv.setShort(0, VT_LPWSTR);
        pv.setPointer(8, text);
        int hr = call(store, VT_SET_VALUE, key, pv);
        if (hr != 0) throw new IllegalStateException("IPropertyStore.SetValue(" + pid + ") = 0x" + Integer.toHexString(hr));
    }

    private static int call(Pointer obj, int index, Object... args) {
        Pointer vtbl = obj.getPointer(0);
        com.sun.jna.Function f = com.sun.jna.Function.getFunction(vtbl.getPointer((long) index * Native.POINTER_SIZE),
                com.sun.jna.Function.ALT_CONVENTION);
        Object[] all = new Object[args.length + 1];
        all[0] = obj;
        System.arraycopy(args, 0, all, 1, args.length);
        return f.invokeInt(all);
    }

    /** GUID у пам'яті Windows: Data1 (4 байти), Data2, Data3 (по 2, little-endian), Data4 (8 байт як є). */
    static Memory guid(String s) {
        String h = s.replace("-", "").replace("{", "").replace("}", "");
        Memory m = new Memory(16);
        m.setInt(0, (int) Long.parseLong(h.substring(0, 8), 16));
        m.setShort(4, (short) Integer.parseInt(h.substring(8, 12), 16));
        m.setShort(6, (short) Integer.parseInt(h.substring(12, 16), 16));
        for (int i = 0; i < 8; i++) {
            m.setByte(8 + i, (byte) Integer.parseInt(h.substring(16 + i * 2, 18 + i * 2), 16));
        }
        return m;
    }
}
