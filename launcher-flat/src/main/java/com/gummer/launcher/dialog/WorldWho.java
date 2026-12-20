/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Friends.Friend;
import com.gummer.launcher.look.LookUi;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.TreeSet;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 30.11.2026 (власник: «Дороби перемикач: "Зайти можуть усі друзі" та "Зайти можуть лише обрані друзі", і оцих обраних
 * друзів щоб можна було позначити в списку ... бо ще весь френдлист попреться»): кому сервер друзів показує адресу
 * мого відкритого світу ({@link Friends#worldOnlyChosen}). Той самий перемикач у вкладці «Друзі» і у вікні хоста
 * «Граємо з другом». Кого покликали запрошенням, той бачить світ і так.
 */
final class WorldWho {

    private WorldWho() {
    }

    /** Заголовок, два перемикачі і «Обрати друзів (N)». */
    static JPanel panel() {
        return panel(false, null);
    }

    /**
     * @param stacked перемикачі один під одним (вікно приватності)
     * @param changed після кожної зміни
     */
    private static JPanel panel(boolean stacked, Runnable changed) {
        JPanel p = new JPanel(new MigLayout("insets 0, gap 12 2, fillx" + (stacked ? ", wrap 1" : ""), stacked ? "[]" : "[][][grow]", ""));
        p.setOpaque(false);
        JLabel title = new JLabel(tr("worldWho.title"));
        title.setFont(title.getFont().deriveFont(Font.BOLD));
        p.add(title, "span, wrap");
        JRadioButton all = new JRadioButton(tr("worldWho.all"));
        JRadioButton chosen = new JRadioButton(tr("worldWho.chosen"));
        all.setOpaque(false);
        chosen.setOpaque(false);
        ButtonGroup g = new ButtonGroup();
        g.add(all);
        g.add(chosen);
        com.gummer.launcher.look.GroupKeys.install(g);
        boolean only = Friends.worldOnlyChosen();
        (only ? chosen : all).setSelected(true);
        JButton pick = LookUi.secondary(new JButton(pickText()));
        pick.setEnabled(only);
        all.addActionListener(e -> {
            Friends.setWorldWho(false, null);
            pick.setEnabled(false);
            run(changed);
        });
        chosen.addActionListener(e -> {
            Friends.setWorldWho(true, null);
            pick.setEnabled(true);
            // нікого ще не обрано: одразу список, інакше світ не побачить ніхто
            if (chosenCount() == 0) pick(p, () -> pick.setText(pickText()));
            run(changed);
        });
        pick.addActionListener(e -> {
            pick(p, () -> pick.setText(pickText()));
            run(changed);
        });
        p.add(all);
        p.add(chosen);
        p.add(pick, stacked ? "h 30!, gapleft 24, gaptop 4" : "h 30!, wrap");
        return p;
    }

    private static void run(Runnable r) {
        if (r != null) r.run();
    }

    private static String pickText() {
        return tr("worldWho.pick", chosenCount());
    }

    /** Скільки обраних справді є в друзях: видалений друг лишається в списку ніків, та світу вже не бачить. */
    static int chosenCount() {
        Set<String> chosen = Friends.worldChosen();
        Friends.State s = Friends.state();
        if (s == null) return chosen.size();
        int n = 0;
        for (Friend f : s.friends) if (chosen.contains(f.nick.toLowerCase(Locale.ROOT))) n++;
        return n;
    }

    /**
     * 14.12.2026 (тестер Vemchik: «вкладку "хто з друзів бачить світ" винести»): рідкі налаштування вкладки «Друзі»
     * у своєму вікні. Діють одразу, як і раніше.
     */
    static void privacyDialog(Component parent) {
        JPanel body = privacyBody();
        LookUi.freeze(body);
        Object[] options = {tr("serverAccount.close")};
        JOptionPane.showOptionDialog(parent, body, tr("friends.privacy.title"), JOptionPane.DEFAULT_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
    }

    static JPanel privacyBody() {
        JPanel body = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 10", "[380!,fill]", ""));
        JCheckBox playing = new JCheckBox(tr("friends.showPlaying"));
        playing.setOpaque(false);
        playing.setSelected(Friends.showPlaying());
        playing.addActionListener(e -> {
            com.gummer.launcher.prefs.LauncherPrefs.set(Friends.SHOW_PLAYING, playing.isSelected());
            Friends.refreshNow();
        });
        // місце під попередження є завжди: вікно після показу вже не змінює розмір
        JTextArea warn = KidUi.dialogText(tr("friends.privacy.noneText"), 380);
        Color text = warn.getForeground(), none = new Color(0, 0, 0, 0);
        Runnable paint = () -> warn.setForeground(Friends.worldOnlyChosen() && chosenCount() == 0 ? text : none);
        body.add(panel(true, paint));
        body.add(warn);
        body.add(playing);
        paint.run();
        return body;
    }

    /** Список друзів з галочками: кому видно мій світ. */
    static void pick(Component parent, Runnable after) {
        Friends.State s = Friends.state();
        if (s == null || s.friends.isEmpty()) {
            JOptionPane.showMessageDialog(parent, KidUi.dialogText(tr(s == null ? "friends.noNet" : "friends.noFriendsYet"), 380),
                    tr("worldWho.pickTitle"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Set<String> was = Friends.worldChosen();
        List<Friend> sorted = new ArrayList<Friend>(s.friends);
        sorted.sort((a, b) -> a.nick.compareToIgnoreCase(b.nick));
        JPanel list = new JPanel(new MigLayout("insets 4, wrap 1, gap 0 4", "[grow,fill]", ""));
        List<JCheckBox> boxes = new ArrayList<JCheckBox>();
        for (Friend f : sorted) {
            JCheckBox b = new JCheckBox(f.nick);
            b.setSelected(was.contains(f.nick.toLowerCase(Locale.ROOT)));
            b.setOpaque(false);
            boxes.add(b);
            list.add(b);
        }
        JScrollPane scroll = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        int h = Math.min(320, list.getPreferredSize().height + 8);
        scroll.setPreferredSize(new Dimension(320, h));
        JPanel body = new JPanel(new MigLayout("insets 0, wrap 1, gap 0 8", "[grow,fill]", ""));
        body.add(KidUi.dialogText(tr("worldWho.pickText"), 320));
        body.add(scroll);
        // 30.11.2026: розмір наперед, інакше NPE FlatLaf «xTotal is null» і вікно не з'являється (як «Запросити в гру»)
        LookUi.freeze(body);
        int r = JOptionPane.showConfirmDialog(parent, body, tr("worldWho.pickTitle"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE);
        if (r != JOptionPane.OK_OPTION) return;
        Set<String> now = new TreeSet<String>();
        for (JCheckBox b : boxes) if (b.isSelected()) now.add(b.getText());
        Friends.setWorldWho(true, now);
        if (after != null) after.run();
    }
}
