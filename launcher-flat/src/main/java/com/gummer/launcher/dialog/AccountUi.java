/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.formdev.flatlaf.util.UIScale;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.List;

/**
 * 29.11.2026 (власник: «редизайни все де "аккаунт ГК" ... свіжий, оновлений юзер-френдлі дизайн "для дітей"»): спільні
 * шматки вікна «Акаунт ГК» ({@link ServerAccountDialog}, {@link FriendsPanel}) у стилі «Гри з другом» і імпорту
 * ({@link KidUi}): аватар з першою літерою ніку і кружечком онлайну, «таблетки» розділів з лічильником, плитка факту,
 * порожній стан з великою іконкою, підзаголовок розділу.
 */
final class AccountUi {

    static final Color ONLINE = new Color(0x2EB872);
    static final Color OFFLINE = new Color(0x8A9099);
    static final Color BADGE = new Color(0xEF5A50);

    private AccountUi() {
    }

    // ------------------------------------------------------------------ аватар

    /** Колір аватара за ніком: той самий нік завжди того самого кольору. */
    private static final int[] AVATAR = {0x5AA9E6, 0xE3B24F, 0x9B7BE0, 0xE07B9B, 0x4FC3B0, 0xE08A4F, 0x7BC46A, 0x6A8CE0};

    /**
     * 22.12.2026 (гаммер: «Дай "помічника клацання" аватаркам гравців - трішки більший радіус для клацу і відкриття
     * сторінки, як ми нині давали емодзі»): аватарка, що ловить мишу і на {@link #PAD} px навколо. Запас виходить за її
     * місце в розкладці ({@link #at}), тож ніщо не зсувається.
     */
    static final class Face extends JLabel {
        static final int PAD = 8;

        /** {@code open}: що відкрити лівою кнопкою (null: лише запас, клік слухає хтось інший). */
        Face(Icon icon, final Runnable open) {
            super(icon);
            setBorder(new javax.swing.border.EmptyBorder(PAD, PAD, PAD, PAD));
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            if (open == null) return;
            addMouseListener(new java.awt.event.MouseAdapter() {
                @Override
                public void mouseReleased(java.awt.event.MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) open.run();
                }
            });
        }

        /** Обмеження MigLayout: місце завбільшки з саму картинку, запас поверх сусідів. */
        String at() {
            return "w " + getIcon().getIconWidth() + "!, h " + getIcon().getIconHeight() + "!, pad -" + PAD + " -" + PAD + " " + PAD + " " + PAD;
        }
    }

    /**
     * Кругла «голова» друга: кольорове коло з першою літерою ніку; {@code online} не null: кружечок онлайну знизу
     * праворуч (зелений: лаунчер відкритий, сірий: закритий).
     */
    static final class Avatar implements Icon {
        private final String nick;
        private final int size;
        private final Boolean online;
        private final boolean dim;
        /** 30.11.2026: для голови скіна друга ({@link com.gummer.launcher.account.FriendHeads}); null: лише літера. */
        private final String uuid, choice;
        /** Де чекають на голову: перемалювати, щойно вона завантажиться (слабкі посилання, без витоку). */
        private static final java.util.Map<Component, java.util.Set<String>> waiting = new java.util.WeakHashMap<Component, java.util.Set<String>>();
        /** Мої шапка і рамка, з якими аватарки намальовано. */
        private static String mine = "";

        static {
            com.gummer.launcher.account.FriendHeads.addListener(() -> SwingUtilities.invokeLater(() -> {
                List<Component> all;
                synchronized (waiting) {
                    all = new ArrayList<Component>(waiting.keySet());
                }
                for (Component c : all) c.repaint();
            }));
            com.gummer.launcher.account.Cosmetics.addListener(() -> SwingUtilities.invokeLater(Avatar::dressed));
        }

        /**
         * 24.12.2026 (гаммер: «Коли я в прикрасах змінюю шапку, перемальовується вся публічна сторінка. Для чого?»): моя шапка
         * чи рамка змінилась: перемалювати лише мої аватарки, у якому б вікні вони не були.
         */
        private static void dressed() {
            com.gummer.launcher.account.ServerAccount.Login me = com.gummer.launcher.account.ServerAccount.saved();
            if (me == null) return;
            String now = com.gummer.launcher.account.Cosmetics.of(me.nick, com.gummer.launcher.account.Cosmetics.HAT) + "|"
                    + com.gummer.launcher.account.Cosmetics.of(me.nick, com.gummer.launcher.account.Cosmetics.FRAME);
            if (now.equals(mine)) return;
            mine = now;
            List<Component> all = new ArrayList<Component>();
            synchronized (waiting) {
                for (java.util.Map.Entry<Component, java.util.Set<String>> e : waiting.entrySet()) {
                    if (e.getKey() != null && e.getValue().contains(me.nick.toLowerCase(java.util.Locale.ROOT))) all.add(e.getKey());
                }
            }
            for (Component c : all) c.repaint();
        }

        /** Уже відоме обличчя ({@code own}: 8 на 8 пікселів), з шапкою і рамкою гравця. */
        private java.awt.image.BufferedImage own;

        Avatar(String nick, int size, java.awt.image.BufferedImage own) {
            this(nick, size, null, false, null, null);
            this.own = own;
        }

        Avatar(String nick, int size, Boolean online, boolean dim) {
            this(nick, size, online, dim, null, null);
        }

        /**
         * 30.11.2026 (власник: «в повідомленнях нехай аватаркою буде мініатюра голови скіна, а якої - щоб гравець міг сам
         * обрати в "мій аккаунт"»): голова скіна друга з того сервера, який він обрав; поки вантажиться чи скіна немає,
         * літера, як раніше.
         */
        Avatar(com.gummer.launcher.account.Friends.Friend f, int size, Boolean online, boolean dim) {
            this(f.nick, size, online, dim, f.uuid, f.avatar);
        }

        /** З uuid гравця, який не друг (18.12.2026, «Спільнота»); {@code choice}: чию голову скіна він обрав. */
        Avatar(String nick, int size, Boolean online, boolean dim, String uuid, String choice) {
            this.nick = nick == null || nick.isEmpty() ? "?" : nick;
            this.size = size;
            this.online = online;
            this.dim = dim;
            this.uuid = uuid == null || uuid.isEmpty() ? null : uuid;
            this.choice = choice;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            int d = getIconWidth();
            // 22.12.2026: рамка і шапка (Cosmetics); без них обличчя на весь значок, як і було
            String hat = com.gummer.launcher.account.Cosmetics.of(nick, com.gummer.launcher.account.Cosmetics.HAT);
            String frame = com.gummer.launcher.account.Cosmetics.of(nick, com.gummer.launcher.account.Cosmetics.FRAME);
            java.awt.geom.Rectangle2D.Double at = Trinkets.face(hat, frame, x, y, d);
            Trinkets.frame(g, hat, frame, x, y, d, c);
            java.awt.image.BufferedImage face = own != null ? own : uuid == null ? null : com.gummer.launcher.account.FriendHeads.face(nick, uuid, choice);
            if (face == null && uuid != null && !com.gummer.launcher.account.FriendHeads.known(uuid, choice)) {
                Loads.pending(() -> com.gummer.launcher.account.FriendHeads.known(uuid, choice));
            }
            if (c != null) {
                synchronized (waiting) { // і після першої голови: друг може змінити аватарку
                    java.util.Set<String> who = waiting.get(c);
                    if (who == null) waiting.put(c, who = new java.util.HashSet<String>(2));
                    who.add(nick.toLowerCase(java.util.Locale.ROOT));
                }
            }
            if (face != null) {
                face(g, face, at);
                if (dim) {
                    g.setColor(new Color(LookTheme.palette().surface.getRGB() & 0xFFFFFF | 0x8C000000, true));
                    g.fill(new java.awt.geom.RoundRectangle2D.Double(at.x, at.y, at.width, at.height, at.width * .34, at.width * .34));
                }
            } else {
                letter(g, nick, at, dim);
            }
            Trinkets.hat(g, hat, at, y, d, c);
            if (online != null) {
                int s = Math.max(8, d / 3);
                int sx = x + d - s, sy = y + d - s;
                g.setColor(LookTheme.palette().surface);
                g.fillOval(sx - 2, sy - 2, s + 4, s + 4);
                g.setColor(online ? ONLINE : OFFLINE);
                g.fillOval(sx, sy, s, s);
            }
            g.dispose();
        }

        /** Піксельне обличчя без розмиття, у квадраті з круглими кутами (коло зрізало б очі). */
        private static void face(Graphics2D g, java.awt.image.BufferedImage face, java.awt.geom.Rectangle2D.Double at) {
            Shape old = g.getClip();
            g.clip(new java.awt.geom.RoundRectangle2D.Double(at.x, at.y, at.width, at.height, at.width * .34, at.width * .34));
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            int x0 = (int) Math.floor(at.x), y0 = (int) Math.floor(at.y);
            g.drawImage(face, x0, y0, (int) Math.ceil(at.x + at.width) - x0, (int) Math.ceil(at.y + at.height) - y0, null);
            g.setClip(old);
        }

        /** Гравець без скіна: літера на кольоровому колі, колір за ніком. */
        private static void letter(Graphics2D g, String nick, java.awt.geom.Rectangle2D.Double at, boolean dim) {
            Color base = new Color(AVATAR[Math.abs(nick.toLowerCase(java.util.Locale.ROOT).hashCode()) % AVATAR.length]);
            if (dim) base = KidUi.blend(base, LookTheme.palette().surface, .55f);
            String letter = nick.substring(0, nick.offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
            java.awt.geom.AffineTransform t = g.getTransform();
            double ds = t.getScaleX();
            if (t.getShearX() != 0 || t.getShearY() != 0 || ds <= 0 || ds != t.getScaleY() || at.width * ds > 200) {
                letter(g, letter, at, base);
                return;
            }
            // 23.12.2026: готова картинка для того самого місця на пікселі: коло, градієнт і літера щокадру це чверть прокрутки «Гравців»
            double px = at.x * ds + t.getTranslateX(), py = at.y * ds + t.getTranslateY();
            int ox = (int) Math.floor(px + 1e-6), oy = (int) Math.floor(py + 1e-6), fx = (int) Math.round((px - ox) * 8), fy = (int) Math.round((py - oy) * 8);
            String key = letter + '|' + base.getRGB() + '|' + at.width * ds + '|' + at.height * ds + '|' + fx + '|' + fy;
            java.awt.image.BufferedImage img = LETTERS.get(key);
            if (img == null) {
                img = new java.awt.image.BufferedImage((int) Math.ceil(at.width * ds) + 3, (int) Math.ceil(at.height * ds) + 3, java.awt.image.BufferedImage.TYPE_INT_ARGB_PRE);
                Graphics2D b = img.createGraphics();
                b.setRenderingHints(g.getRenderingHints());
                b.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                b.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON); // на прозорому LCD немає
                b.scale(ds, ds);
                letter(b, letter, new java.awt.geom.Rectangle2D.Double((1 + fx / 8.0) / ds, (1 + fy / 8.0) / ds, at.width, at.height), base);
                b.dispose();
                LETTERS.put(key, img);
            }
            g.setTransform(new java.awt.geom.AffineTransform());
            g.drawImage(img, ox - 1, oy - 1, null);
            g.setTransform(t);
        }

        private static final java.util.Map<String, java.awt.image.BufferedImage> LETTERS = java.util.Collections.synchronizedMap(new java.util.LinkedHashMap<String, java.awt.image.BufferedImage>(64, .75f, true) {
            @Override
            protected boolean removeEldestEntry(java.util.Map.Entry<String, java.awt.image.BufferedImage> e) {
                return size() > 300;
            }
        });

        private static void letter(Graphics2D g, String letter, java.awt.geom.Rectangle2D.Double at, Color base) {
            g.setPaint(new GradientPaint((float) at.x, (float) at.y, LookTheme.lighter(base, 28), (float) at.x, (float) at.getMaxY(), base));
            g.fill(new java.awt.geom.Ellipse2D.Double(at.x, at.y, at.width, at.height));
            g.setColor(Color.WHITE);
            FunIcon.centerText(g, Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, (float) (at.width * .46)), letter, at.getCenterX(), at.getCenterY());
        }

        /** Лише обличчя, без прикрас гравця (плитки «Прикрас»). */
        static void bare(Graphics2D g, String nick, String uuid, String choice, java.awt.geom.Rectangle2D.Double at) {
            java.awt.image.BufferedImage f = uuid == null || uuid.isEmpty() ? null : com.gummer.launcher.account.FriendHeads.face(nick, uuid, choice);
            if (f != null) face(g, f, at);
            else letter(g, nick == null || nick.isEmpty() ? "?" : nick, at, false); // 22.12.2026: як у чаті, а не порожній квадрат
        }

        @Override
        public int getIconWidth() {
            return UIScale.scale(size);
        }

        @Override
        public int getIconHeight() {
            return getIconWidth();
        }
    }

    // ------------------------------------------------------------------ таблетки розділів

    /**
     * Ряд «таблеток» розділів (як вкладки, але великі, з іконкою і червоним лічильником нового). Вибрана зелена.
     */
    static final class Pills extends JPanel {
        private final List<Pill> pills = new ArrayList<Pill>();
        private final ButtonGroup group = new ButtonGroup();
        private final java.util.function.IntConsumer onSelect;

        /**
         * 30.11.2026 (власник, знімок Vemchik у вікні: «Повідомлення» обрізано праворуч): ряд був MigLayout в один рядок
         * з фіксованою шириною, тож у вузькому вікні (чи з ширшим шрифтом Linux) останні таблетки вилазили за край.
         * Тепер: влазять звичайні, то звичайні; ні, то компактні (без запасу під порожній лічильник, менший зазор);
         * і так ні, то перенос у другий ряд. Звичайна ширина рахується завжди напряму, тож режим не гойдається.
         */
        private boolean compact;
        /** Висота, про яку вже попросили батьківську панель. */
        private int asked = -1;

        Pills(java.util.function.IntConsumer onSelect) {
            setLayout(new Flow());
            setOpaque(false);
            this.onSelect = onSelect;
        }

        private static String style() {
            LookTheme.Palette pal = LookTheme.palette();
            return "arc: 999; font: bold; margin: 7,14,7,16; selectedBackground: "
                    + LookUi.hex(pal.accent) + "; selectedForeground: #FFFFFF; background: " + LookUi.hex(pal.surface2)
                    + "; hoverBackground: " + LookUi.hex(pal.surface3) + "; borderWidth: 0; focusWidth: 0";
        }

        boolean compact() {
            return compact;
        }

        private int gap() {
            return gap(compact);
        }

        private static int gap(boolean compact) {
            return UIScale.scale(compact ? 5 : 8);
        }

        private final class Flow implements LayoutManager {
            @Override
            public void addLayoutComponent(String name, Component comp) {
            }

            @Override
            public void removeLayoutComponent(Component comp) {
            }

            /** Рядки для ширини: індекси першої таблетки кожного рядка. */
            private List<Integer> breaks(int avail) {
                List<Integer> b = new ArrayList<Integer>();
                b.add(0);
                int x = 0;
                for (int i = 0; i < pills.size(); i++) {
                    int w = pills.get(i).getPreferredSize().width;
                    if (x > 0 && x + gap() + w > avail) {
                        b.add(i);
                        x = w;
                    } else {
                        x += (x > 0 ? gap() : 0) + w;
                    }
                }
                if (b.size() == 2) {
                    // два ряди: ділимо рівніше (3 + 2, а не 4 + 1), щоб одна таблетка не стирчала сама
                    int bestK = b.get(1), best = Integer.MAX_VALUE;
                    for (int k = 1; k < pills.size(); k++) {
                        int a = rowWidth(0, k), c = rowWidth(k, pills.size());
                        if (a <= avail && c <= avail && Math.max(a, c) < best) {
                            best = Math.max(a, c);
                            bestK = k;
                        }
                    }
                    b.set(1, bestK);
                }
                return b;
            }

            private int rowWidth(int from, int to) {
                int w = 0;
                for (int i = from; i < to; i++) w += (i > from ? gap() : 0) + pills.get(i).getPreferredSize().width;
                return w;
            }

            private int rowHeight() {
                int h = UIScale.scale(38);
                for (Pill p : pills) h = Math.max(h, p.getPreferredSize().height);
                return h;
            }

            private int oneRowWidth() {
                int w = 0;
                for (Pill p : pills) w += p.getPreferredSize().width;
                return w + Math.max(0, pills.size() - 1) * gap();
            }

            @Override
            public Dimension preferredLayoutSize(Container parent) {
                int n = parent.getWidth() > 0 ? breaks(parent.getWidth()).size() : 1;
                return new Dimension(oneRowWidth(), n * rowHeight() + (n - 1) * UIScale.scale(6));
            }

            @Override
            public Dimension minimumLayoutSize(Container parent) {
                int w = 0;
                for (Pill p : pills) w = Math.max(w, p.getPreferredSize().width);
                Dimension pref = preferredLayoutSize(parent);
                return new Dimension(w, pref.height);
            }

            @Override
            public void layoutContainer(Container parent) {
                int avail = parent.getWidth();
                if (avail <= 0 || pills.isEmpty()) return;
                // ширина в звичайному вигляді (з компактного перераховуємо поля назад)
                int normal = Math.max(0, pills.size() - 1) * gap(false);
                for (Pill p : pills) normal += p.width(true);
                boolean want = normal > avail;
                if (want != compact) {
                    compact = want;
                    for (Pill p : pills) p.invalidate();
                }
                List<Integer> b = breaks(avail);
                int rh = rowHeight(), y = 0;
                for (int r = 0; r < b.size(); r++) {
                    int from = b.get(r), to = r + 1 < b.size() ? b.get(r + 1) : pills.size(), x = 0;
                    for (int i = from; i < to; i++) {
                        Pill p = pills.get(i);
                        int w = Math.min(p.getPreferredSize().width, avail);
                        p.setBounds(x, y, w, rh);
                        x += w + gap();
                    }
                    y += rh + UIScale.scale(6);
                }
                int need = b.size() * rh + (b.size() - 1) * UIScale.scale(6);
                if (need != parent.getHeight() && need != asked) {
                    // висота рядів інша, ніж дала батьківська панель (змінилась кількість рядів чи режим): просимо
                    // перекласти вікно один раз на кожну нову висоту, щоб не зациклитись, якщо панель не може дати
                    asked = need;
                    SwingUtilities.invokeLater(Pills.this::revalidateUp);
                }
            }
        }

        private void revalidateUp() {
            revalidate();
            repaint();
        }

        void add(FunIcon.Kind icon, String text) {
            add(icon, text, false);
        }

        /**
         * @param badgeRoom 29.11.2026: місце під лічильник є завжди (на одну цифру), навіть коли він 0, тож лічильник,
         *                  що прийшов із запізненням, не зсуває «таблетки»
         */
        void add(FunIcon.Kind icon, String text, boolean badgeRoom) {
            final int index = pills.size();
            Pill p = new Pill(text);
            p.badgeRoom = badgeRoom;
            p.setIcon(new FunIcon(icon, 20));
            p.setIconTextGap(UIScale.scale(8));
            p.setFocusable(true);
            p.setHorizontalAlignment(SwingConstants.LEADING);
            p.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            p.putClientProperty("FlatLaf.style", style());
            p.addActionListener(e -> onSelect.accept(index));
            group.add(p);
            pills.add(p);
            add(p);
        }

        void select(int index) {
            if (index < 0 || index >= pills.size()) return;
            pills.get(index).setSelected(true);
            onSelect.accept(index);
        }

        ButtonGroup group() {
            return group;
        }

        int selected() {
            for (int i = 0; i < pills.size(); i++) if (pills.get(i).isSelected()) return i;
            return 0;
        }

        /** Лічильник (0: сховати), підказка (null: без) і колір кружечка. */
        void setBadge(int index, int count, String tip, Color color) {
            if (index < 0 || index >= pills.size()) return;
            Pill p = pills.get(index);
            // те саме: не чіпати (кожна перекомпоновка «таблеток» зсуває їх на око)
            if (p.badge == count && java.util.Objects.equals(p.badgeColor, color) && java.util.Objects.equals(p.getToolTipText(), tip)) return;
            p.badge = count;
            p.badgeColor = color;
            p.setToolTipText(tip);
            p.revalidate();
            p.repaint();
        }

        int count() {
            return pills.size();
        }
    }

    static final class Pill extends JToggleButton {
        int badge;
        Color badgeColor = BADGE;
        /** Місце під лічильник завжди (див. {@link Pills#add(FunIcon.Kind, String, boolean)}). */
        boolean badgeRoom;

        Pill(String text) {
            super(text);
        }

        /** Місце під лічильник праворуч: текст ліворуч (LEADING), лічильник у доданій ширині, щоб не налазив на текст. */
        @Override
        public Dimension getPreferredSize() {
            Dimension d = super.getPreferredSize();
            boolean compact = getParent() instanceof Pills && ((Pills) getParent()).compact();
            d.width = width(!compact);
            return d;
        }

        /** Ширина: з запасом під порожній лічильник ({@code withRoom}) чи лише під справжній. */
        int width(boolean withRoom) {
            int w = super.getPreferredSize().width;
            if (badge > 0 || (badgeRoom && withRoom)) w += badgeWidth() + UIScale.scale(6);
            return w;
        }

        private int badgeWidth() {
            Font f = Fonts.derive(getFont(), Font.BOLD, getFont().getSize2D() * .85f);
            return Math.max(UIScale.scale(18), badge <= 0 ? 0 : getFontMetrics(f).stringWidth(badgeText()) + UIScale.scale(10));
        }

        private String badgeText() {
            // нового понад 99 рахувати нема сенсу, а скільки людей онлайн (зелений), цікаво точно
            return badge > 99 && badgeColor == BADGE ? "99+" : String.valueOf(badge);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            if (badge <= 0) return;
            Graphics2D g = (Graphics2D) g0.create();
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            String s = badgeText();
            Font f = Fonts.derive(getFont(), Font.BOLD, getFont().getSize2D() * .85f);
            int h = UIScale.scale(18), w = badgeWidth();
            int x = getWidth() - w - UIScale.scale(14), y = (getHeight() - h) / 2;
            g.setColor(isSelected() ? Color.WHITE : badgeColor);
            g.fillRoundRect(x, y, w, h, h, h);
            g.setColor(isSelected() ? LookTheme.palette().accent : Color.WHITE);
            FunIcon.centerText(g, f, s, x + w / 2.0, y + h / 2.0);
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ дрібні шматки

    /** Плитка факту: іконка, велике значення, підпис знизу (кабінет: вперше в грі, останній вхід, награно). */
    static JPanel factTile(FunIcon.Kind icon, String value, String caption) {
        JPanel t = LookUi.card("insets 12 14 12 14, gap 12 0, fillx", "[][grow,fill]", "[]0[]");
        t.add(FunIcon.label(icon, 34), "spany 2, aligny center");
        t.add(LookUi.title(value, 17f), "wrap, wmin 0");
        JLabel c = new JLabel(caption);
        c.setForeground(LookTheme.palette().text3);
        c.setFont(c.getFont().deriveFont(12f));
        t.add(c, "wmin 0");
        return t;
    }

    /** Порожній розділ: велика іконка і текст по центру. */
    static JPanel empty(FunIcon.Kind icon, String text) {
        JPanel p = new JPanel(new MigLayout("insets 26 20 20 20, wrap 1, align center top, gap 0 10", "[center]", ""));
        p.setOpaque(false);
        p.add(FunIcon.label(icon, 72));
        JTextArea a = KidUi.text(text, 14f, true);
        // 30.11.2026 (власник: «робиться лінія скролу в "запрошення в гру"»): текст з переносом без ширини міряє висоту
        // по слову на рядок, і перша розкладка в прокрутці бачила панель вищою за вікно; ширина наперед дає правдиву висоту
        a.setSize(com.formdev.flatlaf.util.UIScale.scale(420), Short.MAX_VALUE);
        p.add(a, "w 420!, wmin 0");
        return p;
    }

    /** Підзаголовок розділу з лічильником праворуч. */
    static JPanel section(String text, int count) {
        JPanel p = new JPanel(new MigLayout("insets 0, gap 8 0, fillx", "[][grow]", ""));
        p.setOpaque(false);
        JLabel l = LookUi.title(text, 14.5f);
        l.setForeground(LookTheme.palette().text2);
        p.add(l);
        if (count > 0) {
            JLabel n = new JLabel(String.valueOf(count));
            n.setFont(Fonts.derive(n.getFont(), Font.BOLD, 12f));
            n.setForeground(LookTheme.palette().text3);
            p.add(n);
        }
        return p;
    }

    /** Порада з іконкою на всю ширину (як {@link KidUi#tipRow}, але без фіксованої ширини: для вужчих колонок). */
    static JPanel tip(FunIcon.Kind icon, String text) {
        JPanel r = new JPanel(new MigLayout("insets 0, gap 10 0, fillx", "[][0:0:,grow,fill]", "[top]"));
        r.setOpaque(false);
        r.add(FunIcon.label(icon, 22));
        r.add(KidUi.text(text, 12.5f, true), "growx, wmin 0, gaptop 2");
        return r;
    }

    /** Рядок-статус під ніком: кольоровий (зелений, коли друг у лаунчері чи світ відкритий). */
    static JLabel status(String text, boolean green) {
        JLabel l = new JLabel(text) {
            @Override
            public FontMetrics getFontMetrics(Font f) { // остання крапка довгої назви збірки зрізалась на 125%
                return com.gummer.launcher.look.ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration());
            }
        };
        l.setFont(l.getFont().deriveFont(12.5f));
        l.setForeground(green ? ONLINE : LookTheme.palette().text3);
        return l;
    }

    /** Поле з підказкою всередині і висотою «для дітей». */
    static <T extends JTextField> T field(T f, String placeholder) {
        if (placeholder != null) f.putClientProperty("JTextField.placeholderText", placeholder);
        f.putClientProperty("FlatLaf.style", "margin: 6,10,6,10");
        f.setFont(f.getFont().deriveFont(14f));
        return f;
    }

    /** Підпис над полем. */
    static JLabel label(String text) {
        JLabel l = LookUi.title(text, 13f);
        l.setForeground(LookTheme.palette().text2);
        return l;
    }

    /** Кнопка-посилання (забув пароль). */
    static JButton link(String text) {
        JButton b = new JButton(text);
        b.setBorderPainted(false);
        b.setContentAreaFilled(false);
        b.setFocusPainted(false);
        b.setForeground(LookTheme.palette().accentText);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    /** Маленька кнопка лише з іконкою і підказкою (видалити з друзів). */
    static JButton iconOnly(FunIcon.Kind icon, String tip) {
        JButton b = LookUi.secondary(new JButton(new FunIcon(icon, 18)));
        b.setToolTipText(tip);
        b.getAccessibleContext().setAccessibleName(tip);
        return b;
    }
}
