/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.util.Fonts;
import com.skcraft.launcher.Instance;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026 (гаммер: «Потрібне одне місце, де дитина побачить все, що лаунчер вміє ... звідки йому знати що курсфордж?»):
 * усе, що можна додати в гру, і чотири речі, які важко знайти. Плитки «Головної» і Ctrl+K беруть цей самий список.
 */
final class QuickAccess {

    /** Одна дія: значок, назва, пояснення і слова, за якими її знаходить Ctrl+K. */
    static final class Item {
        final FunIcon.Kind icon;
        final String key, title, sub, words;
        final Runnable run;

        Item(FunIcon.Kind icon, String key, Runnable run) {
            this(icon, key, tr("quick.go." + key + ".sub"), run);
        }

        Item(FunIcon.Kind icon, String key, String sub, Runnable run) {
            this.icon = icon;
            this.key = key;
            this.title = tr("quick.go." + key);
            this.sub = sub;
            this.words = plain(title + " " + tr("quick.go." + key + ".words"));
            this.run = run;
        }

        /** Назва і слова вже готові: розділи «Крамнички». */
        Item(FunIcon.Kind icon, String key, String title, String sub, String words, Runnable run) {
            this.icon = icon;
            this.key = key;
            this.title = title;
            this.sub = sub;
            this.words = plain(title + " " + words);
            this.run = run;
        }

        /** Апостроф на клавіатурі буває різний, і його часто пропускають. */
        private static String plain(String s) {
            return s.toLowerCase(Locale.ROOT).replaceAll("['’ʼ`]", "");
        }

        /** Кожне слово запиту є в назві чи серед слів. */
        boolean match(String q) {
            for (String w : plain(q).trim().split("\\s+")) if (!words.contains(w)) return false;
            return true;
        }
    }

    private QuickAccess() {
    }

    /** «Додати у гру». */
    static List<Item> add() {
        List<Item> out = new ArrayList<Item>();
        if (UiHooks.openCatalog != null) {
            out.add(new Item(FunIcon.Kind.MAP, "maps", () -> catalog(ModrinthBrowse.Kind.WORLD)));
            out.add(new Item(FunIcon.Kind.PICKAXE, "mods", () -> catalog(ModrinthBrowse.Kind.MOD)));
            out.add(new Item(FunIcon.Kind.BOX, "packs", () -> catalog(ModrinthBrowse.Kind.MODPACK)));
            out.add(new Item(FunIcon.Kind.SUN, "shaders", () -> catalog(ModrinthBrowse.Kind.SHADER)));
            out.add(new Item(FunIcon.Kind.PALETTE, "rps", () -> catalog(ModrinthBrowse.Kind.RESOURCEPACK)));
        }
        out.add(new Item(FunIcon.Kind.BLUEPRINT, "schems", () -> CommunityDock.openHub(Hub.SCHEM)));
        return out;
    }

    /** Каталог у головному вікні під панеллю. Вона залишається відкритою: «Головна» це роздоріжжя, гравець може проклацати всі плитки. */
    private static void catalog(ModrinthBrowse.Kind kind) {
        if (UiHooks.openCatalog == null) return;
        UiHooks.openCatalog.accept(kind);
    }

    /** «Нова збірка» для Ctrl+K: на «Головній» для неї є своя плитка. */
    static Item build() {
        return new Item(FunIcon.Kind.ROCKET, "build", BuildWizard::open);
    }

    /** «Ще лаунчер вміє». {@code recent}: останні збірки, нова перша; гра з другом і сервер беруть першу, що їм підходить. */
    static List<Item> more(List<Instance> recent) {
        List<Item> out = new ArrayList<Item>();
        if (UiHooks.openSkins != null) out.add(new Item(FunIcon.Kind.PENCIL, "skin", UiHooks.openSkins));
        Instance fit = null;
        for (Instance i : recent) {
            if (FriendPlay.availability(i) == FriendPlay.Availability.LOCKED) continue;
            fit = i;
            break;
        }
        final Instance with = fit;
        if (with != null && UiHooks.friendPlay != null) {
            out.add(new Item(FunIcon.Kind.FRIENDS, "friend", () -> UiHooks.friendPlay.run(CommunityDock.mainWindow(), with)));
        }
        out.add(new Item(FunIcon.Kind.COMPUTER, "myServer", () -> HostShow.openAny(CommunityDock.mainWindow()))); // 30.12.2026
        if (with != null && BuildShare.launcher != null && ServerMaker.available(with)) {
            out.add(new Item(FunIcon.Kind.HOUSE, "server", () -> ServerMakeDialog.open(CommunityDock.mainWindow(), BuildShare.launcher, with)));
        }
        if (UiHooks.importBuilds != null) out.add(new Item(FunIcon.Kind.FOLDER, "import", UiHooks.importBuilds));
        return out;
    }

    // ------------------------------------------------------------------ вигляд

    /** Кнопки сіткою: скільки в ряду, вирішує ширина панелі. */
    static final class Grid extends JPanel implements DockFlow.Tall {
        private static final int SIDE = 14, GAP = 8;
        private final boolean tiles;

        /** {@code tiles}: великі плитки зі значком зверху, інакше низькі кнопки. */
        Grid(List<Item> items, boolean tiles) {
            super(null);
            this.tiles = tiles;
            setOpaque(false);
            for (Item i : items) add(new Cell(i, tiles));
        }

        private int cols(int w) {
            int n = Math.max(1, getComponentCount()), room = w - 2 * SIDE;
            if (tiles) return room >= n * (Cell.WIDE + GAP) - GAP ? n : Math.min(n, 3);
            int widest = 0;
            for (Component c : getComponents()) widest = Math.max(widest, c.getPreferredSize().width);
            int fit = Math.max(1, (room + GAP) / (widest + GAP));
            return fit >= n ? n : n == 4 && fit == 3 ? 2 : fit;
        }

        private int cell(int w) {
            int n = cols(w);
            return (w - 2 * SIDE - GAP * (n - 1)) / n;
        }

        private int high(int w) {
            return tiles ? cell(w) >= Cell.WIDE ? Cell.TALL : Cell.LOW : Cell.LINE;
        }

        @Override
        public int heightFor(int w) {
            int lines = (getComponentCount() + cols(w) - 1) / cols(w);
            return Math.max(0, lines * (high(w) + GAP) - GAP);
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(100, heightFor(Math.max(200, getWidth())));
        }

        @Override
        public void doLayout() {
            int w = getWidth(), n = cols(w), c = cell(w), h = high(w);
            for (int i = 0; i < getComponentCount(); i++) getComponent(i).setBounds(SIDE + i % n * (c + GAP), i / n * (h + GAP), c, h);
        }
    }

    /** Справжня кнопка (Tab, Enter, диктор), лише намальована як картка «Головної». */
    private static final class Cell extends JButton {
        /** Ширша за WIDE плитка ще й пояснює, вужча показує значок і назву. */
        static final int WIDE = 132, TALL = 112, LOW = 78, LINE = 44;
        private static final int PAD = 12, ARC = 18;
        private final boolean tile;
        private final String title, sub;
        private final Icon icon;
        private final Font bold, small;
        private List<String> lines;
        private int linesFor = -1;

        Cell(Item i, boolean tile) {
            this.tile = tile;
            this.title = i.title;
            this.sub = i.sub;
            this.icon = new FunIcon(i.icon, tile ? 32 : 24);
            Font f = UIManager.getFont("Label.font");
            this.bold = Fonts.derive(f, Font.BOLD, tile ? 13.5f : 13f);
            this.small = f.deriveFont(12f);
            setFont(f);
            setOpaque(false);
            setContentAreaFilled(false);
            setBorderPainted(false);
            setFocusPainted(false);
            setRequestFocusEnabled(false); // рамка фокуса лише від клавіатури, не від кліку
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(sub);
            getAccessibleContext().setAccessibleName(title);
            getAccessibleContext().setAccessibleDescription(sub);
            addActionListener(e -> i.run.run());
        }

        @Override
        public Dimension getPreferredSize() {
            return tile ? new Dimension(WIDE, TALL) : new Dimension(PAD + 24 + 8 + getFontMetrics(bold).stringWidth(title) + PAD, LINE);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int w = getWidth(), h = getHeight();
            boolean on = getModel().isRollover() || getModel().isPressed();
            com.gummer.launcher.look.RoundBg.paint(g, w, h, ARC, DockUi.alpha(Color.WHITE, on ? 32 : 16), isFocusOwner() ? p.accent : null, 1);
            FontMetrics b = g.getFontMetrics(bold);
            if (!tile) {
                icon.paintIcon(this, g, PAD, (h - 24) / 2);
                g.setFont(bold);
                g.setColor(p.text);
                g.drawString(HubView.cut(title, b, w - PAD - 24 - 8 - 6), PAD + 24 + 8, (h - b.getHeight()) / 2 + b.getAscent());
            } else if (h < TALL) {
                icon.paintIcon(this, g, (w - 32) / 2, 9);
                Font fit = bold; // «Resource packs» ширша за вузьку плитку: трохи менші літери замість трьох крапок
                while (b.stringWidth(title) > w - 6 && fit.getSize2D() > 10f) b = g.getFontMetrics(fit = fit.deriveFont(fit.getSize2D() - 0.5f));
                String t = HubView.cut(title, b, w - 6);
                g.setFont(fit);
                g.setColor(p.text);
                g.drawString(t, (w - b.stringWidth(t)) / 2, 9 + 32 + 6 + b.getAscent());
            } else {
                icon.paintIcon(this, g, PAD, 10);
                int y = 10 + 32 + 5 + b.getAscent();
                g.setFont(bold);
                g.setColor(p.text);
                g.drawString(HubView.cut(title, b, w - 2 * PAD), PAD, y);
                g.setFont(small);
                g.setColor(p.text2);
                FontMetrics s = g.getFontMetrics();
                for (String l : lines(s, w - 2 * PAD)) g.drawString(l, PAD, y += 16);
            }
            g.dispose();
        }

        /** Пояснення у два рядки. */
        private List<String> lines(FontMetrics fm, int w) {
            if (w == linesFor) return lines;
            linesFor = w;
            lines = new ArrayList<String>();
            String first = "", rest = "";
            for (String word : sub.split(" ")) {
                String more = first.isEmpty() ? word : first + " " + word;
                if (rest.isEmpty() && (first.isEmpty() || fm.stringWidth(more) <= w)) first = more;
                else rest = rest.isEmpty() ? word : rest + " " + word;
            }
            lines.add(HubView.cut(first, fm, w));
            if (!rest.isEmpty()) lines.add(HubView.cut(rest, fm, w));
            return lines;
        }
    }
}
