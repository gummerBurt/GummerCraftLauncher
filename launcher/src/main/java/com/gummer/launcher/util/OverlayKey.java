/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.util;

import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 21.12.2026: комбінація клавіш, що відкриває спільноту поверх гри. Зберігається рядком «SHIFT+TAB»; {@link #mods} і
 * {@link #vk} у вигляді, який розуміє {@code RegisterHotKey} Windows. Код клавіші не залежить від розкладки (укр., англ.).
 */
public final class OverlayKey {

    public static final int ALT = 1, CTRL = 2, SHIFT = 4;
    /** Як у Steam. */
    public static final OverlayKey DEFAULT = new OverlayKey(SHIFT, 0x09);

    public final int mods, vk;

    private OverlayKey(int mods, int vk) {
        this.mods = mods;
        this.vk = vk;
    }

    /** Збережений рядок; незрозумілий чи порожній: типова комбінація. */
    public static OverlayKey parse(String s) {
        if (s == null || s.trim().isEmpty()) return DEFAULT;
        int mods = 0, vk = 0;
        for (String part : s.toUpperCase(Locale.ROOT).split("\\+")) {
            String p = part.trim();
            if ("SHIFT".equals(p)) mods |= SHIFT;
            else if ("CTRL".equals(p)) mods |= CTRL;
            else if ("ALT".equals(p)) mods |= ALT;
            else if (vk != 0) return DEFAULT;
            else vk = vkOf(p);
        }
        return allowed(mods, vk) ? new OverlayKey(mods, vk) : DEFAULT;
    }

    /** Натиснута в лаунчері комбінація; null: така не годиться (лише Shift, буква без Ctrl чи Alt, Alt + Tab). */
    public static OverlayKey of(int modifiersEx, int javaKey) {
        int mods = ((modifiersEx & InputEvent.SHIFT_DOWN_MASK) != 0 ? SHIFT : 0) | ((modifiersEx & InputEvent.CTRL_DOWN_MASK) != 0 ? CTRL : 0)
                | ((modifiersEx & InputEvent.ALT_DOWN_MASK) != 0 ? ALT : 0);
        int vk = fromJava(javaKey);
        return allowed(mods, vk) ? new OverlayKey(mods, vk) : null;
    }

    /**
     * Чи можна таку. Одна лише буква чи Shift + буква забрала б її в гри (ходьба, чат), тож без Ctrl чи Alt годяться лише
     * службові клавіші; F1-F12 у Minecraft зайняті (F2 знімок, F3 налагодження, F11 екран), тож і вони лише з
     * Shift, Ctrl чи Alt. Комбінації самої Windows (Alt + Tab, Alt + F4, Alt + пробіл, Ctrl + Shift + Esc) недоступні.
     */
    static boolean allowed(int mods, int vk) {
        if (vk == 0) return false;
        boolean fn = vk >= 0x70 && vk <= 0x7B, letter = vk >= 'A' && vk <= 'Z' || vk >= '0' && vk <= '9' || vk == 0x20;
        if ((mods & ALT) != 0 && (vk == 0x09 || vk == 0x73 || vk == 0x20)) return false;
        if (letter) return (mods & (CTRL | ALT)) != 0;
        if (fn || vk == 0x09 || vk == 0xC0) return mods != 0;
        return true; // Insert, Home, End, Page Up, Page Down
    }

    private static final Object[][] NAMED = {{"TAB", 0x09, KeyEvent.VK_TAB}, {"SPACE", 0x20, KeyEvent.VK_SPACE}, {"INSERT", 0x2D, KeyEvent.VK_INSERT},
            {"HOME", 0x24, KeyEvent.VK_HOME}, {"END", 0x23, KeyEvent.VK_END}, {"PGUP", 0x21, KeyEvent.VK_PAGE_UP}, {"PGDN", 0x22, KeyEvent.VK_PAGE_DOWN},
            {"`", 0xC0, KeyEvent.VK_BACK_QUOTE}};

    private static int vkOf(String name) {
        for (Object[] n : NAMED) if (n[0].equals(name)) return (Integer) n[1];
        if (name.length() == 1) {
            char c = name.charAt(0);
            return c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' ? c : 0;
        }
        if (name.matches("F([1-9]|1[0-2])")) return 0x70 + Integer.parseInt(name.substring(1)) - 1;
        return 0;
    }

    private static int fromJava(int key) {
        for (Object[] n : NAMED) if ((Integer) n[2] == key) return (Integer) n[1];
        if (key >= KeyEvent.VK_A && key <= KeyEvent.VK_Z || key >= KeyEvent.VK_0 && key <= KeyEvent.VK_9) return key;
        if (key >= KeyEvent.VK_F1 && key <= KeyEvent.VK_F12) return 0x70 + key - KeyEvent.VK_F1;
        return 0;
    }

    private String key() {
        for (Object[] n : NAMED) if ((Integer) n[1] == vk) return (String) n[0];
        if (vk >= 0x70 && vk <= 0x7B) return "F" + (vk - 0x70 + 1);
        return String.valueOf((char) vk);
    }

    /** Для збереження: «CTRL+SHIFT+G». */
    @Override
    public String toString() {
        return join("+", false);
    }

    /** Для людей: «Shift + Tab». */
    public String label() {
        return join(" + ", true);
    }

    private String join(String sep, boolean nice) {
        List<String> out = new ArrayList<String>();
        if ((mods & CTRL) != 0) out.add(nice ? "Ctrl" : "CTRL");
        if ((mods & ALT) != 0) out.add(nice ? "Alt" : "ALT");
        if ((mods & SHIFT) != 0) out.add(nice ? "Shift" : "SHIFT");
        String k = key();
        out.add(nice && k.length() > 2 && k.charAt(0) != 'F' ? k.charAt(0) + k.substring(1).toLowerCase(Locale.ROOT) : k);
        return String.join(sep, out);
    }

    @Override
    public boolean equals(Object o) {
        return o instanceof OverlayKey && ((OverlayKey) o).mods == mods && ((OverlayKey) o).vk == vk;
    }

    @Override
    public int hashCode() {
        return mods * 1000 + vk;
    }
}
