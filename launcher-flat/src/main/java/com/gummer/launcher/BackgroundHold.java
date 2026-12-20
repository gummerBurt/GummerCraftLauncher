/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher;

import com.gummer.launcher.manage.AutoBackground;
import com.skcraft.launcher.Instance;

import javax.swing.Timer;
import java.awt.Image;

/**
 * 17.12.2026 (тест 1.46, гаммер: після перенесення збірки «є один перескок через стандартний бекграунд ванілі ... одразу
 * поставити новий»): фон нової збірки (скріншот чи панорама) готується у фоні кілька сотень мілісекунд, і досі вікно
 * спершу показувало стандартний фон її завантажувача, а потім новий. Тепер, поки фон готується вперше, лишається
 * поточний, і одразу ставиться готовий. Якщо за {@link #MS} не готовий (панорама качається з мережі), стандартний.
 */
final class BackgroundHold {

    static final int MS = 1200;

    private String waiting, gaveUp;
    private Timer timer;

    /**
     * true: фон не міняти, чекати (коли буде готовий чи вийде час, {@code again} покличеться на потоці вікна).
     *
     * @param art   фон збірки, якщо вже готовий
     * @param first перший показ після старту: там чекати нічого, одразу показати
     */
    boolean keep(Instance selected, Image art, boolean first, Runnable again) {
        String name = selected == null ? null : selected.getName();
        if (art != null || first || name == null || name.equals(gaveUp) || !AutoBackground.preparing(selected)) {
            stop();
            if (name != null && !name.equals(gaveUp)) gaveUp = null;
            return false;
        }
        if (timer == null || !name.equals(waiting)) {
            stop();
            waiting = name;
            timer = new Timer(MS, e -> {
                gaveUp = waiting;
                stop();
                again.run();
            });
            timer.setRepeats(false);
            timer.start();
        }
        return true;
    }

    private void stop() {
        if (timer != null) timer.stop();
        timer = null;
        waiting = null;
    }
}
