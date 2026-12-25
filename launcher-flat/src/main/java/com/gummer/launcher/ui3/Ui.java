/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.ui3;

import com.gummer.launcher.util.Fonts;
import javax.swing.*;
import java.awt.*;

/**
 * Редизайн 3 (тест, 16.11.2026): спільні розміри, відступи, кольори і шрифти головного вікна.
 *
 * <p>Сітка: фон вибраної збірки на все вікно, верхня панель ({@link #TOPBAR_H}), полиця збірок унизу ({@link #SHELF_H}),
 * між ними герой: логотип, опис і дії ліворуч унизу, повідомлення праворуч. Відступи лише з кроку 4: 4, 8, 12, 16, 24, 32.</p>
 *
 * <p>Кольори: нейтральні темні поверхні і один акцент (зелений «Грати»), щоб головна дія була одна. Білий текст на
 * {@link #ACCENT} має контраст понад 4.5:1, другорядний {@link #TEXT_2} на {@link #SURFACE} понад 7:1,
 * найтьмяніший {@link #TEXT_3} понад 4.5:1.</p>
 */
public final class Ui {

    private Ui() {
    }

    // ---------------------------------------------------------------- сітка
    /** Верхня панель (спільнота, навігація, профіль) і полиця збірок унизу. */
    public static final int TOPBAR_H = 64;
    public static final int SHELF_H = 152;

    public static final int S1 = 4, S2 = 8, S3 = 12, S4 = 16, S5 = 24, S6 = 32;
    public static final int RADIUS = 8;

    // ---------------------------------------------------------------- кольори
    public static final Color BG = new Color(0x0F1013);
    public static final Color SURFACE = new Color(0x16171B);
    public static final Color SURFACE_2 = new Color(0x1F2126);
    public static final Color SURFACE_3 = new Color(0x292C33);
    public static final Color LINE = new Color(0x2A2D33);

    public static final Color TEXT = new Color(0xF2F3F5);
    public static final Color TEXT_2 = new Color(0xB0B5BD);
    public static final Color TEXT_3 = new Color(0x868C96);

    /** Зелений трави: лише головна дія (Грати) і позначка вибору. */
    public static final Color ACCENT = new Color(0x3C8A2A);
    public static final Color ACCENT_HOVER = new Color(0x45A031);
    public static final Color ACCENT_PRESSED = new Color(0x33781F);
    /** Нижній край кнопки «Грати»: «блок» на 4 px, натиснута кнопка осідає на нього. */
    public static final Color ACCENT_EDGE = new Color(0x245A17);
    /** Світліший зелений для тексту і рамок на темному (контраст понад 7:1). */
    public static final Color ACCENT_TEXT = new Color(0x8FD16F);

    public static final Color ONLINE = new Color(0x7FD36A);
    public static final Color WARN = new Color(0xE3B24F);
    public static final Color DANGER = new Color(0xEF5A50);
    public static final Color FOCUS = new Color(0x8FD16F);

    // ---------------------------------------------------------------- шрифт
    /** Системний шрифт FlatLaf (Segoe UI на Windows) потрібного розміру; розміри шкали: 11, 12, 13, 14, 18, 22. */
    public static Font font(int style, float size) {
        Font base = UIManager.getFont("Label.font");
        if (base == null) base = new Font(Font.SANS_SERIF, Font.PLAIN, 13);
        return Fonts.derive(base, style, size);
    }

    public static Graphics2D smooth(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
        com.gummer.launcher.look.TextAA.apply(g2);
        g2.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
        return g2;
    }

    public static Color alpha(Color c, int a) {
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, a)));
    }

    /** Рамка фокусу клавіатури: 2 px акцентом навколо елемента. */
    public static void focusRing(Graphics2D g2, int w, int h, int arc) {
        if (!com.gummer.launcher.look.FocusVisible.on()) return; // лише коли ходять клавіатурою (20.11.2026)
        // 20.11.2026: по фізичних пікселях (look.Edge), раніше знизу лишався зазор 1 px, а зверху ні
        com.gummer.launcher.look.Edge.pill(g2, 0, 0, w, h, arc + 2, null, FOCUS, 2.0);
    }

    /**
     * 22.11.2026 (власник: «пошукай де ще щось недоназване, в кінці слова крапки»): текст в один рядок, якщо влазить,
     * інакше у два з розривом на пробілі або після дефіса (назви модпаків на кшталт «mrpack-the-scp»), так щоб довший
     * рядок був найкоротшим. «…» лише в кінці другого рядка, коли й двох не досить.
     */
    public static String[] fit2(String text, FontMetrics fm, int width) {
        if (text == null) return new String[]{""};
        if (fm.stringWidth(text) <= width) return new String[]{text};
        String a = null, b = null;
        int best = Integer.MAX_VALUE;
        for (int i = 1; i < text.length(); i++) {
            char ch = text.charAt(i - 1);
            if (ch != ' ' && ch != '-') continue;
            String l1 = text.substring(0, i).trim(), l2 = text.substring(i).trim();
            if (l1.isEmpty() || l2.isEmpty()) continue;
            int w1 = fm.stringWidth(l1);
            if (w1 > width) break;
            int w = Math.max(w1, fm.stringWidth(l2));
            if (w < best) {
                best = w;
                a = l1;
                b = l2;
            }
        }
        if (a == null) return new String[]{fit(text, fm, width)};
        return new String[]{a, fit(b, fm, width)};
    }

    /** Текст, що не влазить у ширину, обрізається з «…». */
    public static String fit(String text, FontMetrics fm, int width) {
        if (text == null) return "";
        if (fm.stringWidth(text) <= width) return text;
        String dots = "…";
        int end = 0, over = text.length(); // 24.12.2026: поділом навпіл, а не по літері з кінця: довгі тексти у списках
        while (over - end > 1) {
            int mid = (end + over) >>> 1;
            if (fm.stringWidth(text.substring(0, mid) + dots) > width) over = mid;
            else end = mid;
        }
        if (end > 0 && Character.isHighSurrogate(text.charAt(end - 1))) end--; // не лишати пів емодзі
        return text.substring(0, end).trim() + dots;
    }
}
