package com.gummer.launcher.util;

import lombok.Getter;

public class SplashLoader {

    @Getter
    public static String[] splashScreenClientDismissals = {
        "OpenGL Vendor",
        "OpenGL Version",
        "LWJGL Version",
        "LWJGL version",
        "EARLYDISPLAY",
        // 14.12.2026, «Vanilla (Rust)»: Horizon не пише рядків OpenGL і LWJGL, і смужка «Minecraft запускається» лишалась
        // поверх гри (гаммер). Його вікно вже показує екран завантаження чи перший кадр
        "Horizon: loading screen shown",
        "Horizon: first frame"
    };

}
