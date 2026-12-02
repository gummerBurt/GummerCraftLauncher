/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.prefs.LauncherPrefs;
import lombok.extern.java.Log;
import net.miginfocom.swing.MigLayout;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioSystem;
import javax.sound.sampled.SourceDataLine;
import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.geom.RoundRectangle2D;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;
import java.util.logging.Level;

/**
 * 29.11.2026: сповіщення лаунчера поверх усіх вікон, також поверх гри (власник: «Сповіщення поверх гри від лаунчера?
 * З текстом. Навіть коли гравець в грі, він побачить флажок зі сповіщенням та звук сповіщення»).
 *
 * <p>Картка в правому нижньому куті екрана, над панеллю задач, до трьох одна над одною. Не забирає фокус у гри
 * ({@code setFocusableWindowState(false)}), тож гравець не вилітає з гри і клавіші далі йдуть у гру. Звук: короткий
 * дзвіночок, згенерований на місці (без файлу), вимикається ключем {@value #SOUND} у налаштуваннях лаунчера.</p>
 *
 * <p>Чесно: поверх гри в режимі «на весь екран» (виключний повний екран Windows) вікно може бути не видно, лише
 * звук; у вікні і в «вікні без рамки» видно завжди.</p>
 */
@Log
public final class Toasts {

    public static final String SOUND = "notify.sound";
    static final int WIDTH = 360;
    private static final int GAP = 10, MAX = 3;
    private static final List<JWindow> shown = new ArrayList<JWindow>();

    private Toasts() {
    }

    /** Звичайне сповіщення: зникає саме за 8 с, клік відкриває {@code onClick} (може бути null). */
    public static JWindow show(FunIcon.Kind icon, String title, String text, Runnable onClick) {
        return show(icon, title, text, 8000, onClick, null, null);
    }

    /**
     * 30.11.2026: та сама картка, але без дзвіночка (зведення «Поки тебе не було» на старті: власник «головне щоб його
     * не заспамило звуковими сповіщеннями»). Висить 12 с.
     */
    public static JWindow quiet(FunIcon.Kind icon, String title, String text, Runnable onClick) {
        return show(icon, title, text, 12000, onClick, null, null, false);
    }

    /** 02.12.2026: тиха картка з кнопками (пропозиція ярлика на старті, ShortcutOffer). */
    public static JWindow quiet(FunIcon.Kind icon, String title, String text, int ms, String[] buttons, IntConsumer onButton) {
        return show(icon, title, text, ms, null, buttons, onButton, false);
    }

    /**
     * @param ms       скільки висіти (0: поки не натиснуть)
     * @param buttons  кнопки під текстом (null: без кнопок), {@code onButton} отримує номер натиснутої
     */
    public static JWindow show(FunIcon.Kind icon, String title, String text, int ms, Runnable onClick, String[] buttons, IntConsumer onButton) {
        return show(icon, title, text, ms, onClick, buttons, onButton, true);
    }

    private static JWindow show(FunIcon.Kind icon, String title, String text, int ms, Runnable onClick, String[] buttons, IntConsumer onButton,
                                boolean sound) {
        if (!SwingUtilities.isEventDispatchThread()) {
            JWindow[] out = new JWindow[1];
            try {
                SwingUtilities.invokeAndWait(() -> out[0] = show(icon, title, text, ms, onClick, buttons, onButton, sound));
            } catch (Exception e) {
                log.log(Level.INFO, "Toast failed", e);
            }
            return out[0];
        }
        LookTheme.Palette p = LookTheme.palette();
        final JWindow w = new JWindow();
        w.setType(Window.Type.POPUP); // без кнопки на панелі задач
        w.setAlwaysOnTop(true);
        w.setFocusableWindowState(false);
        JPanel card = new JPanel(new MigLayout("insets 12 14 12 14, gap 12 4, wrap 2", "[][" + TEXT_W + "!]", "")) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(p.surface);
                g2.fillRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
                g2.setColor(p.accent);
                g2.drawRoundRect(0, 0, getWidth() - 1, getHeight() - 1, 18, 18);
                g2.dispose();
            }
        };
        card.setOpaque(false);
        card.add(FunIcon.label(icon, 40), "spany " + (buttons == null ? 2 : 3) + ", aligny top");
        JTextArea headArea = wrapped(title, p.text, Font.BOLD, 14f), bodyArea = wrapped(text == null ? "" : text, p.text2, Font.PLAIN, 12.5f);
        card.add(headArea, "w " + TEXT_W + "!");
        card.add(bodyArea, "w " + TEXT_W + "!");
        if (buttons != null) {
            JPanel row = new JPanel(new MigLayout("insets 6 0 0 0, gap 8", "", ""));
            row.setOpaque(false);
            for (int i = 0; i < buttons.length; i++) {
                final int k = i;
                JButton b = i == 0 ? com.gummer.launcher.look.LookUi.primary(new JButton(buttons[i])) : com.gummer.launcher.look.LookUi.secondary(new JButton(buttons[i]));
                b.setFocusable(false);
                b.addActionListener(e -> {
                    close(w);
                    if (onButton != null) onButton.accept(k);
                });
                row.add(b, "h 32!");
            }
            card.add(row, "wmin 0");
        }
        MouseAdapter click = new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (buttons != null) return; // з кнопками клік по картці нічого не робить
                close(w);
                if (onClick != null) onClick.run();
            }
        };
        Cursor cur = Cursor.getPredefinedCursor(buttons == null ? Cursor.HAND_CURSOR : Cursor.DEFAULT_CURSOR);
        for (JComponent c : new JComponent[]{card, headArea, bodyArea}) {
            c.addMouseListener(click); // текст ловить мишу сам, тож слухач і на ньому
            c.setCursor(cur);
        }
        w.setContentPane(card);
        w.pack();
        try {
            w.setShape(new RoundRectangle2D.Double(0, 0, w.getWidth(), w.getHeight(), 18, 18));
        } catch (RuntimeException ignored) {
            // без форми: прямі кути
        }
        synchronized (shown) {
            while (shown.size() >= MAX) close(shown.get(0));
            shown.add(w);
        }
        layout();
        w.setVisible(true);
        if (ms > 0) {
            Timer t = new Timer(ms, e -> close(w));
            t.setRepeats(false);
            t.start();
        }
        if (sound) chime();
        return w;
    }

    /** Закрити картку (і зсунути решту вниз). */
    public static void close(JWindow w) {
        if (w == null) return;
        Runnable r = () -> {
            synchronized (shown) {
                shown.remove(w);
            }
            w.dispose();
            layout();
        };
        if (SwingUtilities.isEventDispatchThread()) r.run();
        else SwingUtilities.invokeLater(r);
    }

    /** Картки знизу вгору в правому нижньому куті робочої області основного екрана. */
    private static void layout() {
        GraphicsConfiguration gc = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        Rectangle b = gc.getBounds();
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int right = b.x + b.width - in.right - 16;
        int y = b.y + b.height - in.bottom - 16;
        synchronized (shown) {
            for (int i = shown.size() - 1; i >= 0; i--) {
                JWindow w = shown.get(i);
                y -= w.getHeight();
                w.setLocation(right - w.getWidth(), y);
                y -= GAP;
            }
        }
    }

    static final int TEXT_W = WIDTH - 90;

    /** Текст з перенесенням рядків по словах (JLabel з html у вузькій колонці обрізав рядок). */
    private static JTextArea wrapped(String s, Color color, int style, float size) {
        JTextArea a = new JTextArea(s);
        a.setEditable(false);
        a.setFocusable(false);
        a.setOpaque(false);
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        // 02.12.2026: запас справа для перенесення. При масштабі екрана 100% шрифт 12,5 малюється ширше, ніж його міряє
        // перенесення (до ~7%), і рядок, що за розрахунком ледве влазить, вилазив за край картки («лаунчер» обрізано)
        a.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 16));
        a.setForeground(color);
        a.setFont(UIManager.getFont("Label.font").deriveFont(style, size));
        a.setSize(TEXT_W, Short.MAX_VALUE); // щоб висота порахувалась під цю ширину ще до pack
        return a;
    }

    // ------------------------------------------------------------------ звук

    private static volatile long lastChime;
    /** Для проб: без звуку. */
    static volatile boolean muted;

    /** Два м'які тони (~0,3 с), не частіше разу на 2 с; у фоні. */
    static void chime() {
        if (muted || !LauncherPrefs.getBoolean(SOUND, true)) return;
        long now = System.currentTimeMillis();
        if (now - lastChime < 2000) return;
        lastChime = now;
        Thread t = new Thread(() -> {
            float rate = 44100f;
            byte[] pcm = tones(rate, new double[]{880, 1318.5}, 0.15, 0.25);
            try (SourceDataLine line = AudioSystem.getSourceDataLine(new AudioFormat(rate, 16, 1, true, false))) {
                line.open(new AudioFormat(rate, 16, 1, true, false), pcm.length);
                line.start();
                line.write(pcm, 0, pcm.length);
                line.drain();
            } catch (Exception | LinkageError e) {
                log.log(Level.FINE, "No notification sound", e);
            }
        }, "GummerCraft toast sound");
        t.setDaemon(true);
        t.start();
    }

    /** 16-біт моно: тони один за одним, кожен з м'яким наростанням і згасанням. */
    static byte[] tones(float rate, double[] freqs, double seconds, double volume) {
        int per = (int) (rate * seconds);
        byte[] out = new byte[per * freqs.length * 2];
        int k = 0;
        for (double f : freqs) {
            for (int i = 0; i < per; i++) {
                double env = Math.min(1.0, i / (rate * 0.01)) * Math.exp(-4.0 * i / per);
                short v = (short) (Math.sin(2 * Math.PI * f * i / rate) * env * volume * Short.MAX_VALUE);
                out[k++] = (byte) v;
                out[k++] = (byte) (v >> 8);
            }
        }
        return out;
    }
}
