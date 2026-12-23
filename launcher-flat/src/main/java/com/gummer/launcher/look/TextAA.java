package com.gummer.launcher.look;

import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.Toolkit;
import java.util.Map;

/**
 * Згладжування тексту в намальованих вручну компонентах: те саме, що в системі (на Windows ClearType), а не примусово
 * сіре. 20.11.2026: сіре згладжування разом з масштабом Windows 125% стискало Segoe UI 12.5-13 px і робило нерівні
 * відступи між літерами («текст мерехтить»). Якщо система нічого не каже, лишається сіре.
 */
public final class TextAA {

    /**
     * 22.12.2026 (фото гаммера з Mac: літери чату навскоси, прокрутиш, і стає добре): Java на Mac завжди просить згладжування
     * LCD, а її малювання через Metal (типове з Java 19) ламає такі літери: ширину рядка картинки літери рахує без
     * вирівнювання (JDK-8349701 і JDK-8367873, виправлено лише в Java 28). Сама macOS з 10.14 LCD не вживає, тож на Mac
     * згладжування звичайне сіре, як в інших програмах, і до зламаного коду Java діло не доходить.
     */
    public static final boolean GRAY = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac")
            || Boolean.getBoolean("gummer.text.gray");

    private TextAA() {
    }

    /** Для написів Swing (кнопки, поля, повідомлення); до створення вікон. */
    public static void install() {
        if (GRAY) javax.swing.UIManager.put(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
    }

    public static void apply(Graphics2D g) {
        Object hints = GRAY ? null : Toolkit.getDefaultToolkit().getDesktopProperty("awt.font.desktophints");
        if (hints instanceof Map) {
            g.addRenderingHints((Map<?, ?>) hints);
        } else {
            // 20.11.2026, 1.36.6: тут був виклик самого себе (переповнення стеку там, де система підказок не дає, напр. Linux)
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
        }
    }
}
