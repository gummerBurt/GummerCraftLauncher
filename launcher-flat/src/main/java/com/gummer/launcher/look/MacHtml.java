package com.gummer.launcher.look;

import javax.swing.JEditorPane;
import java.util.Locale;

/**
 * 14.12.2026 (гаммер, знімок «Що нового» з Mac): звичайний текст налазив на кінець жирного перед ним. Swing міряє
 * шматок тексту цілими пікселями на літеру, а на Retina Java малює його з дробовими ширинами, тож довгий жирний
 * початок рядка виходив ширшим за своє місце. З властивістю документа «i18n» Swing розкладає абзац через TextLayout:
 * літери стають рівно туди, де їх виміряно. Лише macOS, на інших системах усе як було.
 */
public final class MacHtml {

    private MacHtml() {
    }

    /** Викликати для панелі text/html до {@code setText}: уже розкладений текст властивість не змінює. */
    public static void prepare(JEditorPane pane) {
        if (System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac")) {
            pane.getDocument().putProperty("i18n", Boolean.TRUE);
        }
    }
}
