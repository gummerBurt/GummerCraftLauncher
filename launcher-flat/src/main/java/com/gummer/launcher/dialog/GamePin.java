/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.util.GameScreen;
import com.gummer.launcher.util.RunningGame;
import com.sun.jna.platform.win32.WinDef;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.text.SimpleDateFormat;
import java.util.Date;

/**
 * 22.12.2026: закріплені поверх гри нотатки збірки, годинник і час у грі. Маленьке вікно в правому верхньому куті гри, фокус і
 * клавіші не бере. Лише коли гра у вікні чи без рамки: над справжнім повним екраном чуже вікно його б згорнуло.
 */
final class GamePin {
    private static final String ON = "overlay.pin";
    private static final int W = 230, MAX_H = 260;

    private static JWindow win;
    private static JLabel clock;
    private static JTextArea text;
    private static RunningGame shownFor;
    private static long checkedAt;
    private static boolean exclusive;

    private GamePin() {
    }

    static boolean on() {
        return LauncherPrefs.getBoolean(ON, false);
    }

    static void set(boolean on) {
        LauncherPrefs.set(ON, on);
        if (!on) hide();
    }

    /** Нотатки змінились: наступний показ прочитає їх знову. */
    static void changed() {
        shownFor = null;
    }

    /** Кличе потік оверлею ~10 разів на секунду. {@code g} null: гра не на передньому плані або відкрито оверлей. */
    static void watch(final RunningGame g, WinDef.HWND w) {
        if (g == null || w == null || !on()) {
            if (win != null && win.isVisible()) SwingUtilities.invokeLater(GamePin::hide);
            return;
        }
        final Rectangle px = GameScreen.bounds(w);
        if (px == null) return;
        long now = System.currentTimeMillis();
        if (now - checkedAt > 2000) {
            checkedAt = now;
            exclusive = GameScreen.coversMonitor(w) && fullscreen(g);
        }
        final boolean no = exclusive;
        SwingUtilities.invokeLater(() -> {
            if (no || GameOverlay.showing() || !on()) hide();
            else show(g, px);
        });
    }

    /** У налаштуваннях гри ввімкнено справжній повний екран (F11). */
    private static boolean fullscreen(RunningGame g) {
        if (g.instance == null) return true;
        File f = new File(g.instance.getContentDir(), "options.txt");
        try {
            return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8).contains("fullscreen:true");
        } catch (java.io.IOException e) {
            return true;
        }
    }

    static void hide() {
        if (win != null) win.setVisible(false);
    }

    private static void show(RunningGame g, Rectangle px) {
        LookTheme.Palette p = LookTheme.palette();
        if (win == null) {
            win = new JWindow();
            win.setAlwaysOnTop(true);
            win.setFocusableWindowState(false);
            win.setType(Window.Type.UTILITY);
            JPanel c = new JPanel(new MigLayout("insets 8 12 8 12, wrap 1, gap 0 4, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
            c.setBackground(p.surface);
            c.setBorder(BorderFactory.createLineBorder(p.line));
            clock = DockUi.plain(" ", 13f, true, p.text);
            text = KidUi.text(" ", 12.5f, false);
            c.add(clock, "wmin 0");
            c.add(text, "wmin 0");
            win.setContentPane(c);
            try {
                win.setOpacity(0.86f);
            } catch (RuntimeException ignored) {
                // система не вміє напівпрозорих вікон: буде звичайне
            }
        }
        if (shownFor != g) {
            shownFor = g;
            String t = GameHome.readNotes(g.instance).trim();
            text.setText(t);
            text.setVisible(!t.isEmpty());
        }
        String now = new SimpleDateFormat("HH:mm").format(new Date()) + " · " + GameHome.played(g);
        if (!now.equals(clock.getText())) clock.setText(now);
        GameOverlay.Screen s = GameOverlay.Screen.of(px);
        Rectangle at = s.logical(px);
        text.setSize(W - 26, Short.MAX_VALUE);
        int h = Math.min(MAX_H, win.getContentPane().getPreferredSize().height);
        Rectangle want = new Rectangle(at.x + at.width - W - 14, at.y + 44, W, h);
        if (!want.equals(win.getBounds())) win.setBounds(want);
        if (!win.isVisible()) win.setVisible(true);
    }

    /** Усі ігри закрито. */
    static void drop() {
        if (win == null) return;
        win.dispose();
        win = null;
        shownFor = null;
    }
}
