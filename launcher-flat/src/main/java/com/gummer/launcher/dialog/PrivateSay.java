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

    /** Діалоги, які гравець попросив перекладати завжди: «мій нік>нік друга» чи «мій нік>party:номер», по одному в рядку. */
    private static final String PREF = "talk.translate";
    /** Тексти, переклад яких гравець щойно попросив: напис під ними не клацається вдруге. */
    private static final java.util.Set<String> BUSY = new java.util.HashSet<String>();

    private PrivateSay() {
    }

    // 25.12.2026 (гаммер на макбуку вирішив, що перекладу в особистих немає: права кнопка його ховала): видимий напис

    /** «Перекласти» чи «Показати оригінал» під чужим повідомленням; null: воно мовою лаунчера. */
    static javax.swing.JLabel link(final String text, java.awt.Color color, float size, final Runnable redraw) {
        if (BUSY.contains(text)) return Say.link(tr("say.translating"), color, size, null);
        if (Say.asking(text)) return Say.link(" ", color, size, null); // місце під напис: бульбашка не росте, коли переклад прийде
        if (Say.asked(text)) {
            javax.swing.JLabel l = Say.link(tr(Say.original(text) ? "desc.showTranslation" : "desc.showOriginal"), color, size, () -> {
                Say.flip(text);
                redraw.run();
            });
            l.setToolTipText(tr("desc.autoTip"));
            return l;
        }
        if (!Say.offer(text)) return null;
        final javax.swing.JLabel[] l = new javax.swing.JLabel[1];
        l[0] = Say.link(tr("say.translate"), color, size, () -> {
            if (!BUSY.add(text)) return;
            l[0].setText(tr("say.translating"));
            l[0].setCursor(null);
            ask(text, redraw);
        });
        l[0].setToolTipText(tr("say.translateTip"));
        return l[0];
    }

    private static void ask(final String text, final Runnable redraw) {
        Say.ask(text, () -> {
            BUSY.remove(text);
            if (!Say.asked(text)) Toasts.done(FunIcon.Kind.CONFUSED, tr("say.failed"), tr("say.failedText"));
            redraw.run();
        });
    }

    private static String key(String talk) {
        return (com.gummer.launcher.account.ServerAccount.savedNick() + ">" + talk).toLowerCase(java.util.Locale.ROOT);
    }

    private static java.util.List<String> kept() {
        return new java.util.ArrayList<String>(java.util.Arrays.asList(com.gummer.launcher.prefs.LauncherPrefs.getString(PREF, "").split("\n")));
    }

    /** Чи перекладати цей діалог завжди. {@code talk}: нік або «party:номер». */
    static boolean always(String talk) {
        return talk != null && kept().contains(key(talk));
    }

    /** Перемикач у меню «…»; {@code changed} отримує новий стан. */
    static void alwaysItem(JPopupMenu m, final String talk, boolean party, final java.util.function.Consumer<Boolean> changed) {
        final boolean on = always(talk);
        DockUi.item(m, on ? FunIcon.Kind.CHECK : FunIcon.Kind.GLOBE, tr(party ? on ? "say.alwaysPartyOff" : "say.alwaysParty" : on ? "say.alwaysOff" : "say.always"), () -> {
            java.util.List<String> l = kept();
            l.remove("");
            l.remove(key(talk));
            if (!on) l.add(key(talk));
            while (l.size() > 200) l.remove(0);
            com.gummer.launcher.prefs.LauncherPrefs.set(PREF, String.join("\n", l));
            Toasts.done(FunIcon.Kind.GLOBE, tr(on ? "say.alwaysOffTitle" : "say.alwaysTitle"), tr(on ? "say.alwaysOffText" : "say.alwaysText"));
            changed.accept(!on);
        });
    }

    /** Пункт у готове меню; {@code redraw}, коли текст на екрані має бути інший. */
    static void menu(JPopupMenu m, final String text, final Runnable redraw) {
        if (Say.asked(text)) {
            DockUi.item(m, FunIcon.Kind.CHAT, tr(Say.original(text) ? "desc.showTranslation" : "desc.showOriginal"), () -> {
                Say.flip(text);
                redraw.run();
            });
        } else if (Say.canAsk(text)) {
            DockUi.item(m, FunIcon.Kind.CHAT, tr("say.translate"), () -> ask(text, redraw));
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
