/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.skcraft.launcher.swing;

import javax.swing.Icon;

/** 22.12.2026: іконка, яка вміє намалювати себе в іншому розмірі (і зі значком: кружечок малюється заново, а не з картинки). */
public interface SizedIcon extends Icon {
    Icon resized(int w, int h);
}
