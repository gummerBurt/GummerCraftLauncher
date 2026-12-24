/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;

import javax.swing.RepaintManager;
import javax.swing.Timer;
import java.awt.*;
import java.awt.event.*;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.lang.reflect.Field;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 19.12.2026 (гаммер, тест 67: «якщо переносити з монітора на монітор і змінювати повноекранний/віконний, лаунчер рано чи
 * пізно зависне»). Вада самої Java: коли вікно переходить на інший монітор, вона створює для нього поверхню на другому
 * пристрої Direct3D, і драйвер назавжди зупиняє потік вікна Windows (замків Java там немає, перевірено рідними стеками).
 *
 * <p>Спершу через це вимикали Direct3D на всіх ПК з кількома моніторами, і анімації втратили плавність (перехід фону 41
 * кадр став 9-14). Тепер він вимкнений лише на мить переходу: вікно одразу після зміни монітора малюється звичайним
 * шляхом Windows, а коли {@link #SETTLE_MS} мс нічого не рухається, знову через Direct3D. Проба: 182 переходи з Direct3D
 * без зависань, без захисту зависає на 2-24-му.</p>
 *
 * <p>Перемикач у Java прихований ({@code WindowsFlags.d3dOnScreenEnabled}), тому через Unsafe. Не вийшло (інша Java):
 * {@link #install} повертає false, і діє старий спосіб ({@code JavaSecurity.launcherD3dForScreens}).</p>
 */
public final class ScreenGuard {
    private static final Logger log = Logger.getLogger(ScreenGuard.class.getName());
    private static final int SETTLE_MS = 300;

    private static sun.misc.Unsafe unsafe;
    private static Object base;
    private static long offset;
    private static MethodHandle peerOf, replace;
    private static boolean installed;
    /** Вікна, які зараз малюються без Direct3D. */
    private static final java.util.Set<Window> away = java.util.Collections.newSetFromMap(new java.util.WeakHashMap<Window, Boolean>());
    private static Timer back;

    private ScreenGuard() {
    }

    /** Увімкнути для всіх вікон лаунчера. true: захист діє або не потрібен (не Windows, Direct3D вимкнено). */
    public static synchronized boolean install() {
        if (installed || Environment.getInstance().getPlatform() != Platform.WINDOWS) return true;
        try {
            Field u = sun.misc.Unsafe.class.getDeclaredField("theUnsafe");
            u.setAccessible(true);
            unsafe = (sun.misc.Unsafe) u.get(null);
            Field f = Class.forName("sun.java2d.windows.WindowsFlags").getDeclaredField("d3dOnScreenEnabled");
            base = unsafe.staticFieldBase(f);
            offset = unsafe.staticFieldOffset(f);
            if (!onScreen()) return true; // NVIDIA чи рядок гравця: Direct3D і так немає
            Field l = MethodHandles.Lookup.class.getDeclaredField("IMPL_LOOKUP");
            MethodHandles.Lookup k = (MethodHandles.Lookup) unsafe.getObject(unsafe.staticFieldBase(l), unsafe.staticFieldOffset(l));
            peerOf = k.findGetter(Component.class, "peer", Class.forName("java.awt.peer.ComponentPeer"));
            replace = k.findVirtual(Class.forName("sun.awt.windows.WComponentPeer"), "replaceSurfaceData", MethodType.methodType(void.class));
        } catch (Throwable e) {
            log.log(Level.WARNING, "Screen guard is not available", e);
            return false;
        }
        back = new Timer(SETTLE_MS, e -> settled());
        back.setRepeats(false);
        Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
            if (e.getID() == WindowEvent.WINDOW_OPENED && e.getSource() instanceof Window) watch((Window) e.getSource());
        }, AWTEvent.WINDOW_EVENT_MASK);
        installed = true;
        log.info("Screen guard is on");
        return true;
    }

    private static void watch(final Window w) {
        w.addPropertyChangeListener("graphicsConfiguration", e -> {
            GraphicsConfiguration a = (GraphicsConfiguration) e.getOldValue(), b = (GraphicsConfiguration) e.getNewValue();
            if (a != null && b != null && a.getDevice() != b.getDevice()) moved(w);
        });
        w.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentMoved(ComponentEvent e) {
                if (!away.isEmpty()) back.restart();
            }

            @Override
            public void componentResized(ComponentEvent e) {
                if (!away.isEmpty()) back.restart();
            }
        });
    }

    /** Вікно зараз переходить на інший монітор: нічого нового у відеопам'яті не створювати. */
    static boolean moving() {
        return !away.isEmpty();
    }

    /** Чи виводить Java вікна через Direct3D насправді (властивість d3d.onscreen=false ставить FlatLaf запізно і ні на що не впливає). */
    static String state() {
        return unsafe == null || base == null ? "?" : String.valueOf(onScreen());
    }

    private static boolean onScreen() {
        return unsafe.getBooleanVolatile(base, offset);
    }

    private static void moved(Window w) {
        unsafe.putBooleanVolatile(base, offset, false);
        away.add(w);
        renew(w);
        back.restart();
    }

    private static void settled() {
        unsafe.putBooleanVolatile(base, offset, true);
        java.util.List<Window> all = new java.util.ArrayList<Window>(away);
        away.clear();
        // буфер Swing, створений посеред переходу, лежить у звичайній пам'яті і таким лишався б: кожен кадр тягнув би картинки
        // з відеопам'яті назад (30 кадрів замість 48 до перезапуску). Викинути: наступне малювання створить новий
        if (!all.isEmpty()) {
            RepaintManager rm = RepaintManager.currentManager(all.get(0));
            rm.setDoubleBufferMaximumSize(null); // null: викинути все і повернути звичайну межу
        }
        for (Window w : all) if (w.isShowing()) renew(w);
    }

    /** Нова поверхня вікна за теперішнім станом перемикача. */
    private static void renew(Window w) {
        try {
            Object peer = peerOf.invoke((Component) w);
            if (peer != null) replace.invoke(peer);
            w.repaint();
        } catch (Throwable e) {
            log.log(Level.WARNING, "Window surface was not renewed", e);
        }
    }
}
