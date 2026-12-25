package com.gummer.launcher.dialog;

import com.gummer.launcher.look.Say;

import javax.swing.JPopupMenu;
import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026: «Перекласти» у правій кнопці по чужому приватному повідомленню та повідомленню в паті. Перекладач стороння
 * служба, тому приватне йде до неї лише тоді, коли гравець попросив (рішення гаммера).
 */
final class PrivateSay {

    private PrivateSay() {
    }

    /** Пункт у готове меню; {@code redraw}, коли текст на екрані має бути інший. */
    static void menu(JPopupMenu m, final String text, final Runnable redraw) {
        if (Say.asked(text)) {
            DockUi.item(m, FunIcon.Kind.CHAT, tr(Say.original(text) ? "desc.showTranslation" : "desc.showOriginal"), () -> {
                Say.flip(text);
                redraw.run();
            });
        } else if (Say.canAsk(text)) {
            DockUi.item(m, FunIcon.Kind.CHAT, tr("say.translate"), () -> Say.ask(text, () -> {
                if (Say.asked(text)) redraw.run();
                else Toasts.done(FunIcon.Kind.CONFUSED, tr("say.failed"), tr("say.failedText"));
            }));
        }
    }

    /** Те саме меню там, де своєї правої кнопки немає (паті). */
    static void on(Component c, final String text, final Runnable redraw) {
        if (!Say.asked(text) && !Say.canAsk(text)) return;
        listen(c, new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                show(e);
            }

            @Override
            public void mouseReleased(MouseEvent e) {
                show(e);
            }

            private void show(MouseEvent e) {
                if (!e.isPopupTrigger()) return;
                JPopupMenu m = DockUi.menu();
                menu(m, text, redraw);
                m.show(e.getComponent(), e.getX(), e.getY());
            }
        });
    }

    private static void listen(Component c, MouseAdapter a) {
        c.addMouseListener(a);
        if (c instanceof Container) for (Component x : ((Container) c).getComponents()) listen(x, a);
    }
}
