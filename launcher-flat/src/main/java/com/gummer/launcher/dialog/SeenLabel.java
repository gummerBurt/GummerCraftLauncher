/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.look.ScreenMetrics;

import javax.swing.JLabel;
import java.awt.Font;
import java.awt.FontMetrics;

/** 27.12.2026: рядок статусу гравця з точною шириною тексту на екрані з масштабом. */
class SeenLabel extends JLabel {
    SeenLabel() {
    }

    SeenLabel(String text) {
        super(text);
    }

    @Override
    public FontMetrics getFontMetrics(Font f) { // остання крапка довгої назви збірки зрізалась на 125%
        return ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration());
    }
}
