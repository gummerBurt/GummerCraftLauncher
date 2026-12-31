/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.prefs.UiLayout;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.awt.event.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.NoninvertibleTransformException;
import java.awt.geom.Point2D;
import java.awt.image.BufferedImage;
import com.gummer.launcher.swing.MovingImage;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 16.12.2026 (гаммер: «редактор інтерфейсу ... два режими - редактор інтерфейсу вкл та викл ... "зберегти
 * інтерфейс" ... "повернути за замовчуванням" ... адаптуватись і до віконного режиму»): блоки головного вікна, які
 * гравець може пересунути, і сам редактор. Лише Liquid Glass і Класика.
 *
 * <p><b>Як стоять блоки.</b> Вигляд розкладає вікно як завжди. Обгортка {@link #wrap} кладе над ним два прозорі шари:
 * шар блоків і шар редактора. Блок з власним місцем ({@link UiLayout.Spot}) переїжджає зі своєї панелі в шар блоків і
 * стоїть там, де рахує {@link UiLayout#place} (у межах сцени, не на інших блоках). Блок без запису лишається у своїй
 * панелі, тож хто нічого не міняв, бачить вікно точно як раніше (шари тоді сховані і нічого не коштують).</p>
 *
 * <p>Своє місце діє лише на сцені збірки ({@link #setActive}): на «Робочому столі», у каталогах Modrinth і CurseForge
 * блоки на своїх звичайних місцях.</p>
 *
 * <p><b>Редактор</b> ({@link #startEdit}): пунктирні рамки навколо блоків і логотипа, блоки тягнуться мишею, подвійний
 * клік повертає блок на місце, коліщатко над логотипом чи фоном міняє розмір, край бокового меню міняє ширину. Бокове
 * меню під час редагування працює (можна вибрати іншу збірку: логотип і фон у кожної свої). Нічого не пишеться, доки
 * гравець не натисне «Зберегти інтерфейс»; «Скасувати» чи Esc повертають як було.</p>
 */
public final class UiPlace {

    /** Логотип і фон збірки, яку зараз видно (їх малює фон вигляду). */
    public interface Scenery {
        /** Видима частина логотипа в координатах in, або null. */
        Rectangle logoBounds(Component in);

        void moveLogo(int dx, int dy);

        void scaleLogo(double factor);

        void moveBackground(int dx, int dy);

        void scaleBackground(double factor);

        /** Шість чисел, як у {@link UiLayout.Look#scene}. */
        double[] values();

        void setValues(double[] v);

        /** 16.12.2026 ~19:00: вигляд має пульсуючий текст біля логотипа (Liquid Glass). */
        default boolean hasSplash() {
            return false;
        }

        /** Де зараз пульсуючий текст у координатах in, або null (не видно). */
        default Rectangle splashBounds(Component in) {
            return null;
        }
    }

    /** Що редактор питає у вікна. */
    public interface Host {
        /** Сцена (куди можна ставити блоки) у координатах in. */
        Rectangle area(Component in);

        /** 22.12.2026: скільки згори сцени зайнято панеллю вікна: палітра стає під нею (у Бібліотеці вона накривала Telegram). */
        default int cornerTop() {
            return 0;
        }

        /** Множник масштабу вікна (відстані блоків від країв ростуть разом з ним). */
        double zoom();

        /**
         * 18.12.2026 (гаммер: ряд «Налаштування, Вікі, Підтримка» у вікні налазив один на одного і вилазив сходинкою
         * вгору): масштаб саме цього блоку. Відстань від краю мусить рости так само, як сам блок: кнопки, що з вікном не
         * ростуть, з zoom() стискали проміжки у вікні, і сусіди налазили. За замовчуванням як zoom().
         */
        default double zoomOf(String id) {
            return zoom();
        }

        /** Бокове меню в координатах in, або null. */
        Rectangle side(Component in);

        /** Ширина бокового меню з множником 1, у пікселях вікна зараз. */
        int sideBase();

        /** Новий множник ширини бокового меню (вікно саме не дасть йому з'їсти сцену). */
        void setSide(double factor);

        /** Назва вибраної збірки, коли видно її сцену, інакше null. */
        String build();

        /** Блоки переставлено (вигляд може перерахувати щось своє). */
        void moved();

        /**
         * 16.12.2026: розмір кнопки окремо, як у її панелі (панель розтягує плашки ширше за їхній природний розмір).
         * null: природний розмір.
         */
        default Dimension size(JComponent block) {
            return null;
        }

        /**
         * 16.12.2026 (гаммер про Класику: «якщо зменшити надто сильно бокове меню, стається отаке»): найменший множник
         * ширини бокового меню, за якого його вміст ще влазить.
         */
        default double sideMin() {
            return UiLayout.SIDE_MIN;
        }

        /**
         * 16.12.2026 (гаммер: «прямо в режимі редагування міняти бекграунд, іконку збірки, заміняти картинку ...»):
         * збірка, якій можна поставити свій фон, логотип та іконку (InstanceArt), або null; чому ні, каже {@link #artLock}.
         */
        default com.skcraft.launcher.Instance artInstance() {
            return null;
        }

        /**
         * 17.12.2026 (гаммер: «просто заборонити редактор дизайну для збірок ГК та сталдейз, колись там будуть
         * "новини серверів"»): вибрана збірка GummerCraft чи StalDayZ, її сторінку не редагують.
         */
        default boolean locked() {
            return false;
        }

        /**
         * 18.12.2026 (гаммер: «нашо редактор сторінкам збірок у "Додати+"... гравці мають кастомізувати лише збірки, а
         * не сторінки для завантаження збірок»): відкрито список «Додати +». Там {@link #build()} дає null: ні палітри,
         * ні F8, ні свого вигляду, F8 і налаштування пояснюють, що редактор у «Встановлених».
         */
        default boolean addPage() {
            return false;
        }

        /** Чому свої фон, логотип та іконку зараз поставити не можна (текст для гравця), або null. */
        default String artLock() {
            return null;
        }

        /** Фон, логотип чи іконку збірки змінено на диску: показати нові. */
        /**
         * 16.12.2026 ~23:20: знову вибрати збірку з цією назвою (кнопка «Повернутись до збірки», коли гравець пішов з
         * редактора, не зберігши). false: такої збірки вже немає чи вікно цього не вміє.
         */
        default boolean selectBuild(String name) {
            return false;
        }

        default void artChanged() {
        }
    }

    /** Найменший прямокутник, що вміщає r, повернутий на deg градусів навколо (cx, cy). */
    public static Rectangle turned(Rectangle r, double deg, double cx, double cy) {
        if (r == null || Math.abs(deg) < 0.05) return r;
        return AffineTransform.getRotateInstance(Math.toRadians(deg), cx, cy).createTransformedShape(r).getBounds();
    }

    private static final int GAP = 6, EDGE = 6;
    /** 16.12.2026: на скільки px блок «тягнеться» до лінії іншого блоку чи сцени. */
    private static final int SNAP = 10;

    private final String lookId;
    private final Host host;
    private Scenery scenery;
    private final List<Slot> slots = new ArrayList<Slot>();
    private UiLayout.Look saved;
    private UiLayout.Look draft;
    private boolean editing;
    private boolean active = true;
    private JComponent content;

    private static final class Slot {
        final String id, label;
        final JComponent block;
        Container home;
        Object cons;
        int index;
        /** Невидима заглушка на місці кнопки в її панелі (тримає порядок, місця не займає). */
        JComponent stub;
        /** Кнопка хотбара: під нею, коли вона окремо, темна підкладка, як у самого хотбара. */
        boolean pill;
        /** Під час перетягування: де він зараз (координати шару). */
        Rectangle drag;
        /** 16.12.2026 ~19:00: сховано, бо гравець видалив блок (повертається через «Додати видалене»). */
        boolean hiddenByUs;

        Slot(String id, String label, JComponent block) {
            this.id = id;
            this.label = label;
            this.block = block;
        }
    }

    private final JPanel overlay = new JPanel(null) {
        @Override
        public boolean contains(int x, int y) {
            return blockAt(this, x, y);
        }

        @Override
        protected void paintComponent(Graphics g) {
            // 16.12.2026: кнопки хотбара поодинці на темній підкладці, як у хотбарі; кнопки впритул (винесені разом з
            // сусідом і не рухані) на одній спільній підкладці, як були в хотбарі
            List<Rectangle> pills = new ArrayList<Rectangle>();
            List<Slot> plates = new ArrayList<Slot>();
            for (Slot s : slots) {
                if (s.block.getParent() != this || !s.block.isVisible()) continue;
                UiLayout.Style st = styleOf(s);
                if (st != null) {
                    // 16.12.2026: збільшена, повернута чи кольорова кнопка: підкладка разом з нею (нижче)
                    if (s.pill || st.color >= 0) plates.add(s);
                    continue;
                }
                if (!s.pill) continue;
                Rectangle b = s.block.getBounds();
                pills.add(new Rectangle(b.x - 4, b.y - 4, b.width + 8, b.height + 8));
            }
            if (!plates.isEmpty()) paintPlates((Graphics2D) g, plates);
            if (pills.isEmpty()) return;
            for (boolean merged = true; merged; ) {
                merged = false;
                outer:
                for (int i = 0; i < pills.size(); i++) {
                    for (int j = i + 1; j < pills.size(); j++) {
                        Rectangle a = pills.get(i), b = pills.get(j);
                        // поруч в один ряд чи стовпчик і накладаються підкладками
                        boolean row = a.y == b.y && a.height == b.height, col = a.x == b.x && a.width == b.width;
                        if ((row || col) && a.intersects(b)) {
                            pills.set(i, a.union(b));
                            pills.remove(j);
                            merged = true;
                            break outer;
                        }
                    }
                }
            }
            Graphics2D g2 = (Graphics2D) g.create();
            g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            for (Rectangle p : pills) Edge.pill(g2, p.x, p.y, p.width, p.height, 10, new Color(0, 0, 0, 150), new Color(255, 255, 255, 30));
            g2.dispose();
        }

        /**
         * 16.12.2026: кнопки з розміром, поворотом чи кольором малюються тут самі (у картинку в їхньому звичайному
         * розмірі, потім з перетворенням), решта як завжди. Мишу для них передає шар {@link Hits}.
         */
        @Override
        protected void paintChildren(Graphics g) {
            if (!anyStyled()) {
                super.paintChildren(g);
                return;
            }
            Rectangle clip = g.getClipBounds();
            Component[] cs = getComponents();
            for (int i = cs.length - 1; i >= 0; i--) {
                Component c = cs[i];
                if (!c.isVisible() || c.getWidth() <= 0 || c.getHeight() <= 0) continue;
                Slot s = slotOf(c);
                UiLayout.Style st = styleOf(s);
                Rectangle b = c.getBounds();
                Rectangle foot = st == null ? b : turn(s, b, st).createTransformedShape(b).getBounds();
                if (clip != null && !clip.intersects(foot)) continue;
                Graphics2D g2 = (Graphics2D) g.create();
                try {
                    if (st == null) {
                        g2.translate(b.x, b.y);
                        g2.clipRect(0, 0, b.width, b.height);
                        paintPlain(c, g2);
                    } else {
                        paintStyled(g2, s, b, st);
                    }
                } finally {
                    g2.dispose();
                }
            }
        }

        @Override
        public void doLayout() {
            // розкладає stack (спершу вікно, потім блоки)
        }
    };

    // ------------------------------------------------------------------ 16.12.2026: розмір, поворот і колір кнопок

    /** Вигляд кнопки зараз, або null (звичайна). Лише в кнопок на своєму місці на сцені збірки. */
    private UiLayout.Style styleOf(Slot s) {
        if (s == null || !active || s.block.getParent() != overlay) return null;
        UiLayout.Style st = now().styles.get(s.id);
        if (st == null || st.isPlain()) return null;
        if (squeeze >= 1 || editing) return st;
        return new UiLayout.Style(st.scale * squeeze, st.angle, st.color, st.w, st.h, st.img, st.noText, st.noFrame, st.noBack,
                st.tx, st.ty, st.ts, st.tc, st.tf, st.ba);
    }

    /**
     * 24.12.2026: у скільки разів меншають кнопки гравця, щоб усі влізли в це вікно. Їхні місця задано частками сцени, а
     * розмір ні, тож у найменшому вікні автомати «Неонової аркади» налазили: один вискакував над рядом, «Запуск» лягав на
     * логотип. У редакторі завжди справжній розмір.
     */
    private double squeeze = 1.0;
    private static final double SQUEEZE_MIN = 0.6;

    private void squeeze(Rectangle area, List<Rectangle> home) {
        double was = squeeze;
        squeeze = 1.0;
        if (!editing && anyStyled()) {
            boolean free = false;
            for (double k = 1.0; !free && k > SQUEEZE_MIN - 0.01; k -= 0.05) {
                squeeze = k;
                free = !crowded(area, home);
            }
            if (!free) squeeze = 1.0; // не допомогло: розсуває avoid, як раніше
        }
        if (squeeze != was) overlay.repaint();
    }

    /** Чи налазять кнопки одна на одну, коли кожна стоїть рівно на своєму місці. */
    private boolean crowded(Rectangle area, List<Rectangle> home) {
        List<Rectangle> taken = new ArrayList<Rectangle>(home);
        for (Slot s : slots) {
            UiLayout.Spot sp = s.block.getParent() == overlay ? now().blocks.get(s.id) : null;
            if (sp == null) continue;
            boolean styled = styleOf(s) != null;
            Rectangle at = styled ? UiLayout.placeFree(sp, natural(s), area, host.zoomOf(s.id)) : UiLayout.place(sp, natural(s), area, host.zoomOf(s.id));
            if (!s.block.getSize().equals(at.getSize())) {
                s.block.setSize(at.getSize());
                s.block.validate();
            }
            Rectangle f = used(s, styled ? keepIn(s, at, area) : UiLayout.clamp(at, area));
            if (f == null) continue;
            if (UiLayout.hits(f, taken, 0)) return true;
            taken.add(f);
        }
        return false;
    }

    /**
     * 18.12.2026: яку частку екрана займає вікно (1 на весь екран). Коли вигляд уперше переноситься з режиму на весь
     * екран у вікно ({@link UiLayout#loadMode}), збільшені кнопки меншають у стільки ж разів.
     */
    private double fullShare() {
        Window w = SwingUtilities.getWindowAncestor(stack);
        if (w == null || w.getGraphicsConfiguration() == null) return 1.0;
        if (w instanceof Frame && (((Frame) w).getExtendedState() & Frame.MAXIMIZED_BOTH) == Frame.MAXIMIZED_BOTH) return 1.0;
        GraphicsConfiguration gc = w.getGraphicsConfiguration();
        Rectangle scr = gc.getBounds();
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        int sw = scr.width - in.left - in.right, sh = scr.height - in.top - in.bottom;
        if (sw <= 0 || sh <= 0 || w.getWidth() <= 0 || w.getHeight() <= 0) return 1.0;
        return Math.min(1.0, Math.min(w.getWidth() / (double) sw, w.getHeight() / (double) sh));
    }

    private boolean anyStyled() {
        for (Slot s : slots) if (styleOf(s) != null) return true;
        return false;
    }

    /** Перетворення кнопки з bounds b: поворот і розмір навколо центру того, що в ній видно. */
    private AffineTransform turn(Slot s, Rectangle b, UiLayout.Style st) {
        Rectangle base = baseUsed(s, b);
        if (base == null) base = b;
        double cx = base.getCenterX(), cy = base.getCenterY();
        AffineTransform t = new AffineTransform();
        t.translate(cx, cy);
        t.rotate(Math.toRadians(st.angle));
        t.scale(st.scale, st.scale);
        t.translate(-cx, -cy);
        return t;
    }

    private static void paintPlain(Component c, Graphics2D g) {
        // як CellRendererPane: без свого буфера (інакше Swing малює її окремо, повз наше перетворення).
        // 16.12.2026 ~18:20: вимикається вся гілка, не лише сама кнопка: написи всередині (плашки акаунта і
        // «Користувачів») інакше малювались через спільний буфер Swing і тягнули з нього шматки інших плашок
        List<JComponent> off = new ArrayList<JComponent>();
        bufferOff(c, off);
        try {
            c.paint(g);
        } finally {
            for (JComponent jc : off) jc.setDoubleBuffered(true);
        }
    }

    private static void bufferOff(Component c, List<JComponent> off) {
        if (c instanceof JComponent && ((JComponent) c).isDoubleBuffered()) {
            ((JComponent) c).setDoubleBuffered(false);
            off.add((JComponent) c);
        }
        if (c instanceof Container) for (Component k : ((Container) c).getComponents()) bufferOff(k, off);
    }

    private void paintStyled(Graphics2D g2, Slot s, Rectangle b, UiLayout.Style st) {
        double ds = DevicePixels.scale(g2);
        double k = st.scale * ds;
        int iw = Math.max(1, (int) Math.ceil(b.width * k)), ih = Math.max(1, (int) Math.ceil(b.height * k));
        if ((long) iw * ih > 16_000_000L) return;
        BufferedImage img = new BufferedImage(iw, ih, BufferedImage.TYPE_INT_ARGB);
        Graphics2D ig = img.createGraphics();
        try {
            ig.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            ig.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            ig.scale(k, k);
            // 25.12.2026: лише те, що потрапить у ділянку: заради сніжинки чи напису кнопка малювалась уся
            Rectangle clip = g2.getClipBounds();
            if (clip != null) {
                try {
                    Rectangle need = turn(s, b, st).createInverse().createTransformedShape(clip).getBounds();
                    need.grow(3, 3);
                    ig.clipRect(need.x - b.x, need.y - b.y, need.width, need.height);
                } catch (java.awt.geom.NoninvertibleTransformException e) {
                    // розмір 0 не буває (STYLE_MIN): тоді вся
                }
            }
            paintPlain(s.block, ig);
        } finally {
            ig.dispose();
        }
        if (st.color >= 0) tint(img, st.color);
        g2.transform(turn(s, b, st));
        g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g2.drawImage(img, b.x, b.y, b.width, b.height, null);
    }

    /**
     * Колір кнопки: усе, крім білого тексту і значків, тоншується в color зі збереженням світла й тіні (піксельні
     * кнопки-картинки теж). Під кнопкою ще кольорова підкладка ({@link #paintPlates}), тож видно і прозорі.
     */
    private static void tint(BufferedImage img, int rgb) {
        int w = img.getWidth(), h = img.getHeight();
        int[] px = img.getRGB(0, 0, w, h, null, 0, w);
        int cr = (rgb >> 16) & 255, cg = (rgb >> 8) & 255, cb = rgb & 255;
        for (int i = 0; i < px.length; i++) {
            int p = px[i], a = p >>> 24;
            if (a == 0) continue;
            int r = (p >> 16) & 255, gg = (p >> 8) & 255, bb = p & 255;
            double lum = (0.299 * r + 0.587 * gg + 0.114 * bb) / 255.0;
            if (lum > 0.8 && a > 128) continue;
            double sh = 0.55 + 0.8 * lum;
            int nr = r + (int) ((Math.min(255, cr * sh) - r) * 0.75);
            int ng = gg + (int) ((Math.min(255, cg * sh) - gg) * 0.75);
            int nb = bb + (int) ((Math.min(255, cb * sh) - bb) * 0.75);
            px[i] = (a << 24) | (Math.max(0, Math.min(255, nr)) << 16) | (Math.max(0, Math.min(255, ng)) << 8) | Math.max(0, Math.min(255, nb));
        }
        img.setRGB(0, 0, w, h, px, 0, w);
    }

    /** Підкладки кнопок з поворотом, розміром чи кольором: темна (хотбар) чи кольорова, повернута разом з кнопкою. */
    private void paintPlates(Graphics2D g, List<Slot> plates) {
        for (Slot s : plates) {
            UiLayout.Style st = styleOf(s);
            Rectangle b = s.block.getBounds();
            Rectangle base = baseUsed(s, b);
            if (st == null || base == null) continue;
            // 16.12.2026 ~19:40 (гаммер, скрін: «От я видалив фон, а обрамлення досі лишилось»): підкладка смуги хотбара
            // теж частина вигляду кнопки: «Показувати фон» прибирає її заливку, «Показувати рамку» її світлий край
            if (st.noBack && st.noFrame) continue;
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.transform(turn(s, b, st));
                int pad = s.pill ? 4 : 2;
                Color fill = st.color >= 0 ? new Color((st.color & 0xFFFFFF) | (215 << 24), true) : new Color(0, 0, 0, 150);
                fill = new Color(fill.getRed(), fill.getGreen(), fill.getBlue(), Math.round(fill.getAlpha() * st.backAlpha())); // 20.12.2026
                Edge.pill(g2, base.x - pad, base.y - pad, base.width + 2 * pad, base.height + 2 * pad, 10,
                        st.noBack ? null : fill, st.noFrame ? null : new Color(255, 255, 255, 30));
            } finally {
                g2.dispose();
            }
        }
    }

    /**
     * Шар над кнопками, лише коли є повернуті чи збільшені: мишу над ними переводить у звичайні координати кнопки і
     * віддає тій частині кнопки, що там намальована (наведення, клік, підказка, коліщатко).
     */
    private final class Hits extends JComponent {
        private Component over, pressed;
        private Slot overSlot, pressedSlot;

        Hits() {
            setOpaque(false);
            setVisible(false);
            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    route(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    route(e);
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    route(e);
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    route(e);
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    route(e);
                }

                @Override
                public void mouseEntered(MouseEvent e) {
                    route(e);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    route(e);
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    route(e);
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            addMouseWheelListener(m);
        }

        @Override
        public boolean contains(int x, int y) {
            return isVisible() && !editing && styledAt(new Point(x, y)) != null;
        }

        private void route(MouseEvent e) {
            int id = e.getID();
            Slot s;
            Component t;
            if (pressed != null && (id == MouseEvent.MOUSE_DRAGGED || id == MouseEvent.MOUSE_RELEASED || id == MouseEvent.MOUSE_CLICKED)) {
                s = pressedSlot;
                t = pressed;
            } else if (id == MouseEvent.MOUSE_EXITED) {
                s = null;
                t = null;
            } else {
                s = styledAt(e.getPoint());
                t = s != null ? targetAt(s, e.getPoint()) : null;
            }
            if (t != over && pressed == null) {
                if (over != null) send(over, overSlot, e, MouseEvent.MOUSE_EXITED);
                over = t;
                overSlot = s;
                if (over != null) send(over, overSlot, e, MouseEvent.MOUSE_ENTERED);
                setCursor(over != null ? over.getCursor() : Cursor.getDefaultCursor());
            }
            if (id == MouseEvent.MOUSE_ENTERED || id == MouseEvent.MOUSE_EXITED || t == null) return;
            send(t, s, e, id);
            if (id == MouseEvent.MOUSE_PRESSED) {
                pressed = t;
                pressedSlot = s;
            } else if (id == MouseEvent.MOUSE_RELEASED) {
                pressed = null;
                pressedSlot = null;
            }
        }

        private void send(Component t, Slot s, MouseEvent e, int id) {
            Point q = SwingUtilities.convertPoint(overlay, toBlock(s, e.getPoint()), t);
            boolean edge = id == MouseEvent.MOUSE_ENTERED || id == MouseEvent.MOUSE_EXITED;
            MouseEvent out;
            if (e instanceof MouseWheelEvent && id == MouseEvent.MOUSE_WHEEL) {
                MouseWheelEvent w = (MouseWheelEvent) e;
                out = new MouseWheelEvent(t, id, e.getWhen(), e.getModifiersEx(), q.x, q.y, e.getXOnScreen(), e.getYOnScreen(),
                        e.getClickCount(), e.isPopupTrigger(), w.getScrollType(), w.getScrollAmount(), w.getWheelRotation(), w.getPreciseWheelRotation());
            } else {
                out = new MouseEvent(t, id, e.getWhen(), e.getModifiersEx(), q.x, q.y, e.getXOnScreen(), e.getYOnScreen(),
                        edge ? 0 : e.getClickCount(), !edge && e.isPopupTrigger(), edge || id == MouseEvent.MOUSE_MOVED ? MouseEvent.NOBUTTON : e.getButton());
            }
            t.dispatchEvent(out);
        }
    }

    private final Hits hits = new Hits();

    /** Точка p (координати шару) в координатах кнопки до перетворення. */
    private Point toBlock(Slot s, Point p) {
        UiLayout.Style st = styleOf(s);
        if (st == null) return p;
        try {
            Point2D q = turn(s, s.block.getBounds(), st).inverseTransform(p, null);
            return new Point((int) Math.floor(q.getX()), (int) Math.floor(q.getY()));
        } catch (NoninvertibleTransformException e) {
            return p;
        }
    }

    /** Повернута чи збільшена кнопка під точкою (null: там звичайна кнопка або нічого). */
    private Slot styledAt(Point p) {
        for (Component c : overlay.getComponents()) {
            if (!c.isVisible()) continue;
            Slot s = slotOf(c);
            UiLayout.Style st = styleOf(s);
            Rectangle b = c.getBounds();
            if (st == null) {
                if (b.contains(p) && blockAt(overlay, p.x, p.y)) return null; // звичайна кнопка зверху
                continue;
            }
            Rectangle base = baseUsed(s, b);
            if (base != null && turn(s, b, st).createTransformedShape(base).contains(p)) return s;
            if (b.contains(p)) return s; // під звичайним місцем кнопки, але не на ній: проковтнути, а не дати кнопці кліку не туди
        }
        return null;
    }

    /** Частина кнопки під точкою, що слухає мишу (як шукає сам Swing). */
    private Component targetAt(Slot s, Point p) {
        Point q = toBlock(s, p);
        Rectangle b = s.block.getBounds();
        if (!b.contains(q)) return null;
        Component d = SwingUtilities.getDeepestComponentAt(s.block, q.x - b.x, q.y - b.y);
        while (d != null && d != overlay) {
            if (d.getMouseListeners().length > 0 || d.getMouseMotionListeners().length > 0 || d.getMouseWheelListeners().length > 0) return d;
            d = d.getParent();
        }
        return null;
    }

    /**
     * Повернута кнопка перемальовує себе (наведення, текст): Swing знає лише її звичайний прямокутник, тож область
     * розширюється до всього, де її видно. Ставиться один раз, лише замість звичайного RepaintManager.
     */
    private static final class Redirect extends RepaintManager {
        @Override
        public void addDirtyRegion(JComponent c, int x, int y, int w, int h) {
            UiPlace p = last != null ? last.get() : null;
            if (p != null && c != null && c != p.overlay && p.hits.isVisible()) {
                Rectangle r = p.dirtyOf(c);
                if (r != null) {
                    super.addDirtyRegion(p.overlay, r.x, r.y, r.width, r.height);
                    return;
                }
            }
            super.addDirtyRegion(c, x, y, w, h);
        }
    }

    private Rectangle dirtyOf(Component c) {
        Component k = c;
        while (k != null && k.getParent() != overlay) {
            if (k instanceof Window) return null;
            k = k.getParent();
        }
        if (k == null) return null;
        Slot s = slotOf(k);
        UiLayout.Style st = styleOf(s);
        if (st == null) return null;
        Rectangle f = turn(s, k.getBounds(), st).createTransformedShape(k.getBounds()).getBounds();
        f.grow(3, 3);
        return f;
    }

    private static void installRepaint() {
        RepaintManager cur = RepaintManager.currentManager((Component) null);
        if (cur != null && cur.getClass() == RepaintManager.class) RepaintManager.setCurrentManager(new Redirect());
    }

    private void syncHits() {
        boolean on = anyStyled();
        if (hits.isVisible() != on) hits.setVisible(on);
    }

    /** Кнопка з поворотом чи розміром не виходить за сцену: зсунути так, щоб уся була в ній. */
    private Rectangle keepIn(Slot s, Rectangle r, Rectangle area) {
        Rectangle f = seen(s, r);
        if (f == null || area == null) return r;
        int nx = Math.max(area.x, Math.min(f.x, area.x + area.width - f.width));
        int ny = Math.max(area.y, Math.min(f.y, area.y + area.height - f.height));
        Rectangle out = new Rectangle(r);
        out.translate(nx - f.x, ny - f.y);
        return out;
    }

    /** Як UiLayout.clamp, але для кнопки з поворотом чи розміром за тим, що видно. */
    private Rectangle inArea(Slot s, Rectangle r, Rectangle area) {
        return styleOf(s) != null ? keepIn(s, r, area) : UiLayout.clamp(r, area);
    }

    // ------------------------------------------------------------------ 16.12.2026 ~19:00: вигляд кнопок, видалене

    /**
     * Блоки, яким не можна міняти іконку, підпис, рамку, ширину і висоту (гаммер: «Аккаунт ГК, скіни, мови та
     * "користувачів" нехай міняти не може - це зайве»). Наліпка і версія збірки не кнопки.
     */
    private static final java.util.Set<String> NO_FACE = new java.util.HashSet<String>(java.util.Arrays.asList(
            "account", "skins", "lang", "users", UiLayout.STICKER, "version"));

    /** Кнопка, якій можна поставити свою іконку, сховати підпис і рамку (вона сама чи всередині обгортки), або null. */
    private com.gummer.launcher.swing.UiFace faceOf(Slot s) {
        if (s == null || NO_FACE.contains(s.id)) return null;
        return findFace(s.block, 0);
    }

    private static com.gummer.launcher.swing.UiFace findFace(Component c, int depth) {
        if (c instanceof com.gummer.launcher.swing.UiFace) return (com.gummer.launcher.swing.UiFace) c;
        if (depth < 3 && c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                com.gummer.launcher.swing.UiFace f = findFace(k, depth + 1);
                if (f != null) return f;
            }
        }
        return null;
    }

    private static BufferedImage faceImage(String file) {
        return file == null ? null : com.gummer.launcher.manage.InstanceArt.image(new File(UiLayout.imageDir(), file));
    }

    /** Кнопкам на своєму місці їхній вигляд з розкладки, решті звичайний. */
    private void syncFaces() {
        for (Slot s : slots) {
            com.gummer.launcher.swing.UiFace f = faceOf(s);
            if (f == null) continue;
            UiLayout.Style st = styleOf(s);
            if (st != null && st.img != null && faceImage(st.img) instanceof MovingImage) play();
            UiLayout.Base b = now().baseFor(s.id, lookId);
            boolean glass = b != null && com.gummer.launcher.FancyLauncher.LOOK_GLASS.equals(b.look);
            // «ЗАПУСК» у Liquid Glass сам картинка: своя картинка гравця там замість усієї кнопки, без нашого підпису
            boolean whole = glass && "launch".equals(s.id) && st != null && st.img != null;
            f.setFace(st == null ? com.gummer.launcher.swing.UiFace.Face.PLAIN : new com.gummer.launcher.swing.UiFace.Face(
                    faceImage(st.img), !whole && !st.noText, !whole && !st.noFrame, !whole && !st.noBack, st.tx, st.ty, st.ts, st.tc, st.tf, st.backAlpha()));
            if (f instanceof JComponent) {
                ((JComponent) f).putClientProperty(com.gummer.launcher.swing.UiFace.BARE, st != null && (st.img != null || st.noBack || st.backAlpha() < .6f) ? Boolean.TRUE : null);
                ((JComponent) f).putClientProperty(com.gummer.launcher.swing.UiFace.KIND, b == null || "launch".equals(s.id) ? null
                        : glass ? com.gummer.launcher.swing.UiFace.SLOT : com.gummer.launcher.swing.UiFace.FLAT);
                double z = b == null ? 1.0 : host.zoomOf(s.id);
                ((JComponent) f).putClientProperty(com.gummer.launcher.swing.UiFace.ZOOM, z == 1.0 ? null : Double.valueOf(z));
                ((JComponent) f).putClientProperty(com.gummer.launcher.swing.UiFace.SIZED, b != null || st != null && !st.plainBox() ? Boolean.TRUE : null);
            }
        }
    }

    /** Видалені гравцем блоки сховано, повернуті показано знову. */
    private void syncRemoved() {
        for (Slot s : slots) {
            boolean gone = now().removed.contains(s.id);
            if (gone && s.block.isVisible()) {
                s.block.setVisible(false);
                s.hiddenByUs = true;
            } else if (!gone && s.hiddenByUs) {
                s.block.setVisible(true);
                s.hiddenByUs = false;
            }
        }
    }

    /** Розмір кнопки на своєму місці: як у її панелі, з шириною і висотою з редактора. */
    private Dimension natural(Slot s) {
        Dimension d = plainSize(now(), s);
        UiLayout.Style st = styleOf(s);
        if (d == null || st == null || st.plainBox() || faceOf(s) == null) return d;
        return new Dimension(Math.max(8, (int) Math.round(d.width * st.w)), Math.max(8, (int) Math.round(d.height * st.h)));
    }

    /**
     * Розмір кнопки без ширини і висоти зі стилю. 22.12.2026: кнопка зі своєю картинкою чи розміром, зроблена в іншому
     * вигляді лаунчера, лишається такою, як там: «Вікі» в Liquid Glass 100 x 88, а в Класиці 76 x 36.
     */
    private Dimension plainSize(UiLayout.Look l, Slot s) {
        UiLayout.Base b = faceOf(s) == null ? null : l.baseFor(s.id, lookId);
        if (b != null) {
            double z = host.zoomOf(s.id);
            return new Dimension((int) Math.round(b.w * z), (int) Math.round(b.h * z));
        }
        Dimension d = host.size(s.block);
        return d != null ? d : s.block.getPreferredSize();
    }

    /** Записати у вигляд l розміри кнопок цього вікна (чужі, вже записані, лишаються). */
    private UiLayout.Look stamp(UiLayout.Look l) {
        if (l.from == null) l.from = lookId;
        for (Slot s : slots) {
            if (faceOf(s) == null || !l.boxed(s.id) || l.baseFor(s.id, lookId) != null) continue;
            Dimension d = plainSize(l, s);
            double z = host.zoomOf(s.id);
            if (d != null && d.width > 0 && d.height > 0 && z > 0) l.bases.put(s.id, new UiLayout.Base(lookId, d.width / z, d.height / z));
        }
        return l;
    }

    /** Свій пульсуючий текст збірки, яку видно (null: звичайні написи). Його малює фон вікна. */
    public String splashText() {
        return active ? now().text(host.build()) : null;
    }

    // ------------------------------------------------------------------ 16.12.2026: свої картинки гравця

    /** 23.12.2026: логотип і фон збірки, яку ще не вибрали (для {@link PackAhead}): нічого не пишеться і не переноситься. */
    public double[] sceneAhead(String build) {
        return UiLayout.load(UiLayout.modeLook(lookId, lookWin), build).scene(build);
    }

    /** Картинки, які видно на цій сцені (свої цієї збірки і ті, що на всіх збірках). */
    private List<UiLayout.Decor> decorShown() {
        List<UiLayout.Decor> out = new ArrayList<UiLayout.Decor>();
        if (!active) return out;
        String build = host.build();
        if (build == null) return out;
        for (UiLayout.Decor d : now().decor) if (d.build == null || d.build.equals(build)) out.add(d);
        return out;
    }

    private static BufferedImage decorImage(UiLayout.Decor d) {
        return com.gummer.launcher.manage.InstanceArt.image(new File(UiLayout.imageDir(), d.file));
    }

    /** Де картинка стоїть (без повороту) у сцені area, або null (файлу немає). */
    private Rectangle decorRect(UiLayout.Decor d, Rectangle area) {
        BufferedImage img = decorImage(d);
        if (img == null || area == null || img.getWidth() <= 0) return null;
        double z = host.zoom();
        int w = Math.max(1, (int) Math.round(d.w * z)), h = Math.max(1, (int) Math.round(d.w * img.getHeight() / (double) img.getWidth() * z));
        return UiLayout.place(d.at, new Dimension(w, h), area, z);
    }

    /**
     * 22.12.2026 (автоперевірка: порожній рядок «[4]» у «Терміналі»): табличка під кнопкою, якої в цієї збірки немає («Моди» у
     * ванільній). Своєю вважається картинка, що стоїть у тій самій частці сцени, що і кнопка. У редакторі видно всі.
     */
    private boolean orphan(UiLayout.Decor d) {
        if (edit.isVisible() || d.at == null || d.at.ax != 0.5 && d.at.ay != 0.5 || d.at.fx == 0 && d.at.fy == 0) return false;
        for (Slot s : slots) {
            if (s.block.isVisible() || s.hiddenByUs || now().removed.contains(s.id)) continue;
            UiLayout.Spot b = now().blocks.get(s.id);
            if (b != null && b.ax == d.at.ax && b.ay == d.at.ay && Math.abs(b.fx - d.at.fx) < 1e-4 && Math.abs(b.fy - d.at.fy) < 1e-4
                    && Math.abs(b.x - d.at.x) <= 140 && Math.abs(b.y - d.at.y) <= 140) return true;
        }
        return false;
    }

    /** Фон вікна малює свої картинки гравця тут: над фоном і логотипом, під усіма кнопками. */
    public void paintDecor(Graphics2D g, Component in) {
        if (!active || now().decor.isEmpty()) return;
        Rectangle area = host.area(in);
        if (area == null) return;
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            double ds = DevicePixels.scale(g2);
            for (UiLayout.Decor d : decorShown()) {
                BufferedImage img = decorImage(d);
                Rectangle r = decorRect(d, area);
                if (img == null || r == null || orphan(d)) continue;
                boolean moves = img instanceof MovingImage;
                if (moves) play();
                int pw = DevicePixels.px(r.width, ds), ph = DevicePixels.px(r.height, ds);
                BufferedImage sc = moves ? MovingImage.frameFor(img, pw, ph) : DevicePixels.cached(img, pw, ph, true);
                Graphics2D d2 = (Graphics2D) g2.create();
                try {
                    if (Math.abs(d.a) >= 0.05) d2.rotate(Math.toRadians(d.a), r.getCenterX(), r.getCenterY());
                    if (moves) d2.drawImage(sc, r.x, r.y, r.width, r.height, null);
                    else DevicePixels.draw(d2, sc, r.x, r.y, r.width, r.height);
                } finally {
                    d2.dispose();
                }
            }
        } finally {
            g2.dispose();
        }
    }

    // ------------------------------------------------------------------ 22.12.2026: анімовані картинки і кнопки

    /** Який кадр картинки чи кнопки вже на екрані. */
    private final Map<Object, Integer> playing = new java.util.HashMap<Object, Integer>();
    private final Timer player = new Timer(60, e -> playNext());

    private void play() {
        if (player.isRunning()) return;
        player.setRepeats(false);
        player.setInitialDelay(30);
        player.start();
    }

    /**
     * Наступні кадри: перемальовується лише місце картинки чи кнопки, і лише коли її кадр змінився. У згорнутому і схованому
     * (йде гра) вікні та на інших сторінках стоїть. Немає що програвати: таймер зупиняється до наступного малювання.
     */
    private void playNext() {
        if (!stack.isDisplayable()) return;
        int wait = 400;
        Stills s0 = content == null ? null : Stills.of(content);
        if (Scrolling.elsewhere(stack) || s0 != null && (s0.coming() || s0.on() && !s0.holding())) { // 23.12.2026: новий кадр посеред переходу змушував знімати вікно ще раз
            player.setInitialDelay(50);
            player.restart();
            return;
        }
        if (active && stack.isShowing() && !DevicePixels.iconified(stack)) {
            boolean any = false;
            Rectangle area = host.area(stack);
            for (UiLayout.Decor d : decorShown()) {
                BufferedImage img = decorImage(d);
                if (!(img instanceof MovingImage) || orphan(d)) continue;
                any = true;
                wait = Math.min(wait, ((MovingImage) img).left());
                Rectangle r = newFrame(d, ((MovingImage) img).frame()) ? decorRect(d, area) : null;
                if (r == null) continue;
                repaintPart(turned(r, d.a, r.getCenterX(), r.getCenterY()));
            }
            for (Slot s : slots) {
                UiLayout.Style st = s.block.isShowing() ? styleOf(s) : null;
                BufferedImage img = st == null || st.img == null || faceOf(s) == null ? null : faceImage(st.img);
                if (!(img instanceof MovingImage)) continue;
                any = true;
                wait = Math.min(wait, ((MovingImage) img).left());
                if (newFrame(s, ((MovingImage) img).frame())) repaintPart(used(s));
            }
            if (!any) {
                playing.clear();
                return;
            }
        }
        player.setInitialDelay(Math.max(15, wait));
        player.restart();
    }

    private boolean newFrame(Object what, int frame) {
        Integer was = playing.put(what, frame);
        return was == null || was != frame;
    }

    /** Ділянка сцени разом з фоном; те, що накрила панель праворуч, не перемальовується. */
    private void repaintPart(Rectangle r) {
        JRootPane root = SwingUtilities.getRootPane(stack);
        if (r == null || root == null) return;
        r = new Rectangle(r.x - 4, r.y - 4, r.width + 8, r.height + 8);
        JLayeredPane lp = root.getLayeredPane();
        Rectangle q = Within.rect(stack, r, lp);
        for (Component c : lp.getComponents()) {
            if (c == root.getContentPane() || !c.isVisible() || c.getWidth() >= lp.getWidth() || c.getY() > q.y || c.getY() + c.getHeight() < q.y + q.height) continue;
            if (c.getX() <= q.x + q.width && c.getX() + c.getWidth() >= q.x + q.width) q.width = c.getX() - q.x;
            if (q.width <= 0) return;
        }
        lp.repaint(q);
    }

    /** Перемалювати сцену з фоном (свої картинки малює фон вікна). */
    private void repaintScene() {
        Container root = stack.getTopLevelAncestor();
        if (root != null) root.repaint();
        else stack.repaint();
    }

    private final EditLayer edit = new EditLayer();

    private final JPanel stack = new JPanel(null) {
        @Override
        public boolean isOptimizedDrawingEnabled() {
            return !overlay.isVisible() && !edit.isVisible() && (corner == null || !corner.isVisible());
        }

        // 19.12.2026: сторінка перетікає картинками (Stills), і все, що лежить над нею, вже там: інакше палітра і
        // пересунуті гравцем кнопки з'являлись посеред переходу одразу, а не разом зі сторінкою
        @Override
        protected void paintChildren(Graphics g) {
            Stills s = Stills.of(content);
            if (s != null && s.component() == content && s.covers()) {
                Graphics k = g.create(content.getX(), content.getY(), content.getWidth(), content.getHeight());
                try {
                    content.paint(k);
                } finally {
                    k.dispose();
                }
                return;
            }
            super.paintChildren(g);
        }

        @Override
        public void doLayout() {
            Dimension d = getSize();
            for (Component c : getComponents()) if (c != corner) c.setBounds(0, 0, d.width, d.height);
            if (corner != null) {
                Rectangle a = host.area(this);
                int z = (int) Math.round(CORNER * Math.max(1.0, host.zoom()));
                corner.setBounds(a.x + EDGE, a.y + host.cornerTop() + EDGE, z, z);
            }
            if (content != null) content.validate();
            layoutBlocks();
            edit.doLayout();
        }

        @Override
        public Dimension getPreferredSize() {
            return content != null ? content.getPreferredSize() : super.getPreferredSize();
        }

        @Override
        public Dimension getMinimumSize() {
            return content != null ? content.getMinimumSize() : super.getMinimumSize();
        }
    };

    /** 18.12.2026: client property блоку, який малює свою підкладку на всі свої межі (не лише під дітьми). */
    public static final String WHOLE = "gc.uiWholeBlock";

    public UiPlace(String lookId, Host host) {
        this.lookId = lookId;
        this.host = host;
        this.saved = UiLayout.load(UiLayout.modeLook(lookId, false), null);
        overlay.setOpaque(false);
        // 18.12.2026: розгорнули чи повернули вікно: свій вигляд режиму
        stack.addComponentListener(new ComponentAdapter() {
            @Override
            public void componentResized(ComponentEvent e) {
                if (isWin() != lookWin) modeChanged();
            }
        });
        overlay.setVisible(false);
        edit.setVisible(false);
        stack.setOpaque(false);
    }

    /** Обгортка навколо вмісту вікна: її кладуть у вікно замість content. */
    public JComponent wrap(JComponent content) {
        this.content = content;
        stack.removeAll();
        stack.add(edit);
        stack.add(hits); // 16.12.2026: миша для повернутих і збільшених кнопок
        stack.add(overlay);
        stack.add(content);
        Stills s = Stills.of(content);
        if (s != null && s.component() == content) s.setAbove(this::paintAbove);
        return stack;
    }

    /** Усе, що лежить над вмістом вікна, знизу вгору (для картинки переходу). */
    private void paintAbove(Graphics g) {
        Component[] all = stack.getComponents();
        for (int i = all.length - 1; i >= 0; i--) {
            Component c = all[i];
            if (c == content || !c.isVisible() || c.getWidth() <= 0 || c.getHeight() <= 0) continue;
            Graphics k = g.create(c.getX() - content.getX(), c.getY() - content.getY(), c.getWidth(), c.getHeight());
            try {
                c.paint(k);
            } finally {
                k.dispose();
            }
        }
    }

    public void setScenery(Scenery s) {
        this.scenery = s;
    }

    /** Блок, який гравець може пересунути (уже доданий у свою панель). label: назва в редакторі. */
    public void add(String id, String label, JComponent block) {
        add(id, label, block, false);
    }

    /** pill: кнопка хотбара (окремо стоїть на темній підкладці). */
    public void add(String id, String label, JComponent block, boolean pill) {
        if (block == null) return;
        Slot s = new Slot(id, label, block);
        s.pill = pill;
        slots.add(s);
    }

    private Slot slotOf(Component c) {
        for (Slot s : slots) if (s.block == c) return s;
        return null;
    }

    /**
     * 16.12.2026: правило MigLayout для кнопки, яку редактор міг винести зі своєї панелі. Вона на місці: одразу в панель;
     * винесена: запам'ятати і застосувати, коли повернеться (MigLayout не приймає правило для чужої кнопки).
     */
    public void constraints(MigLayout lay, JComponent c, String cons) {
        Slot s = slotOf(c);
        if (s != null && c.getParent() == overlay) s.cons = cons;
        else lay.setComponentConstraints(c, cons);
    }

    /** Кнопка зараз у своїй панелі (а не пересунута редактором). */
    public boolean atHome(Component c) {
        Slot s = slotOf(c);
        return s == null || c.getParent() != overlay;
    }

    /** Після додавання всіх блоків: збережені місця. */
    public void start() {
        last = new java.lang.ref.WeakReference<UiPlace>(this);
        installRepaint();
        apply();
        installEntry();
    }

    /** Клавіша редактора (гаммер: «забінди якусь клавішу, котру не юзає віндовс»): F8 Windows сам не використовує. */
    public static final KeyStroke KEY = KeyStroke.getKeyStroke(KeyEvent.VK_F8, 0);
    /** Розмір палітри в куті сцени. */
    private static final int CORNER = 64; // 16.12.2026 ~22:15 (гаммер: «збільши іконку палітри ... разів в 2-2.5»): було 30
    /** Палітра в лівому верхньому куті сцени (null до {@link #start}). */
    private JButton corner;

    /**
     * 16.12.2026 (гаммер: «кнопку зміни інтерфейсу запили в кутику ... просто палітрою, на яку гравець наведеться і йому
     * напише "кастомізувати інтерфейс"»): палітра в лівому верхньому куті сцени, біля бокового меню, і F8 в усьому
     * вікні. Видно на сцені збірки і в редакторі (на столі й у каталогах там заголовок сторінки). Друге натискання
     * закриває редактор, як Esc (незбережене спершу питає).
     */
    private void installEntry() {
        JRootPane root = SwingUtilities.getRootPane(stack);
        if (root == null || corner != null) return;
        root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KEY, "gummer.uiEditToggle");
        root.getActionMap().put("gummer.uiEditToggle", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleEdit();
            }
        });
        corner = new JButton(new com.gummer.launcher.dialog.FunIcon(com.gummer.launcher.dialog.FunIcon.Kind.PALETTE, 42));
        // 18.12.2026 (гаммер: «підказки або дуже довго не з'являються, або взагалі не з'являються ... якщо я не взяв
        // фокус, підказок немає взагалі»): своя виноска замість звичайної підказки Swing, яка в лаунчері без фокусу
        // не показується і чекає 700 мс; ця з'являється за 250 мс і без фокусу
        corner.putClientProperty("JButton.buttonType", "toolBarButton");
        corner.setFocusable(false);
        corner.setMargin(new Insets(0, 0, 0, 0));
        corner.addActionListener(e -> {
            hideCornerTip();
            toggleEdit();
        });
        final Timer tipLater = new Timer(250, e -> showCornerTip());
        tipLater.setRepeats(false);
        corner.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseEntered(MouseEvent e) {
                tipLater.restart();
            }

            @Override
            public void mouseExited(MouseEvent e) {
                tipLater.stop();
                hideCornerTip();
            }

            @Override
            public void mousePressed(MouseEvent e) {
                tipLater.stop();
                hideCornerTip();
            }
        });
        stack.add(corner, 0);
        syncCorner();
    }

    /** Виноска під палітрою (своя, у шарі вікна). */
    private JComponent cornerTip;

    private void showCornerTip() {
        if (corner == null || !corner.isShowing() || editing) return;
        JRootPane root = SwingUtilities.getRootPane(corner);
        if (root == null) return;
        if (cornerTip == null) {
            final String text = tr("uiedit.entryTip");
            cornerTip = new JComponent() {
                @Override
                protected void paintComponent(Graphics g0) {
                    Graphics2D g = (Graphics2D) g0.create();
                    g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                    g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                    int arc = com.formdev.flatlaf.util.UIScale.scale(12);
                    Edge.pill(g, 0, 0, getWidth(), getHeight(), arc, EditorKit.FILL, EditorKit.GREEN, 2.0);
                    g.setFont(getFont());
                    FontMetrics fm = g.getFontMetrics();
                    g.setColor(Color.WHITE);
                    g.drawString(text, (getWidth() - fm.stringWidth(text)) / 2, (getHeight() - fm.getHeight()) / 2 + fm.getAscent());
                    g.dispose();
                }
            };
            cornerTip.setFont(Fonts.derive(UIManager.getFont("Label.font"), Font.BOLD, 14f));
            FontMetrics fm = cornerTip.getFontMetrics(cornerTip.getFont());
            int pad = com.formdev.flatlaf.util.UIScale.scale(14);
            cornerTip.setSize(fm.stringWidth(text) + 2 * pad, fm.getHeight() + pad);
        }
        Point p = SwingUtilities.convertPoint(corner, 0, corner.getHeight() + com.formdev.flatlaf.util.UIScale.scale(4), root.getLayeredPane());
        cornerTip.setLocation(p);
        if (cornerTip.getParent() != root.getLayeredPane()) root.getLayeredPane().add(cornerTip, JLayeredPane.POPUP_LAYER);
        cornerTip.setVisible(true);
        cornerTip.repaint();
    }

    private void hideCornerTip() {
        if (cornerTip != null && cornerTip.isVisible()) {
            cornerTip.setVisible(false);
            Container p = cornerTip.getParent();
            if (p != null) {
                Rectangle b = cornerTip.getBounds();
                p.repaint(b.x, b.y, b.width, b.height);
            }
        }
    }

    /** 18.12.2026: палітра, якщо вона зараз на екрані (для виноски CoachMark.editorTip), інакше null. */
    public JButton entryButton() {
        return corner != null && corner.isVisible() && !editing ? corner : null;
    }

    private void syncCorner() {
        if (corner != null) corner.setVisible(canEdit() || editing);
    }

    /** Кнопка «Інтерфейс» чи F8: увімкнути редактор або закрити його (як Esc). */
    public void toggleEdit() {
        if (!editing && buildLocked()) {
            JOptionPane.showMessageDialog(stack, tr("uiedit.locked"), tr("uiedit.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (!editing && onAddPage()) {
            JOptionPane.showMessageDialog(stack, tr("uiedit.addPage"), tr("uiedit.title"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        if (editing) askClose();
        else {
            com.gummer.launcher.dialog.CoachMark.used(com.gummer.launcher.dialog.CoachMark.EDITOR_SEEN);
            startEdit();
        }
    }

    /** Закрити редактор без збереження; є незбережене: спершу спитати. */
    private void askClose() {
        if (dirty() && JOptionPane.showConfirmDialog(stack, tr("uiedit.discard"), tr("uiedit.title"),
                JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
        finish(false);
    }

    private static java.lang.ref.WeakReference<UiPlace> last;

    /** Редактор головного вікна, яке зараз відкрите (null: вікна ще немає). */
    public static UiPlace current() {
        UiPlace p = last != null ? last.get() : null;
        return p != null && p.stack.isDisplayable() ? p : null;
    }

    /** 20.12.2026, «Інтерфейси спільноти»: вигляд лаунчера цього вікна (Liquid Glass чи Класика). */
    public String lookId() {
        return lookId;
    }

    /** 22.12.2026: вигляд лаунчера, у якому зроблено цей інтерфейс (не конче той, що відкрито). */
    public String madeIn() {
        return now().from != null ? now().from : lookId;
    }

    /** 20.12.2026: назва збірки, відкритої у вікні, або null. */
    public String buildName() {
        return host.build();
    }

    /** 22.12.2026: у вікні сцена збірки, і її не редагують: її можна зняти для мініатюр. */
    public boolean settled() {
        return active && !editing && !onAddPage() && host.build() != null;
    }

    /** 20.12.2026: відкрити у вікні збірку з цією назвою (скрін її інтерфейсу для «Інтерфейсів спільноти»). */
    public boolean showBuild(String name) {
        return name != null && (name.equals(host.build()) || host.selectBuild(name));
    }

    /** Вибрана збірка, якщо її інтерфейс можна змінювати (не збірка GummerCraft чи StalDayZ), або null. */
    public com.skcraft.launcher.Instance ownBuild() {
        return host.build() == null || host.locked() ? null : host.artInstance();
    }

    /** Вікно не на весь екран і яку частку екрана воно займає ({@link UiLayout#transfer}). */
    public boolean windowed() {
        return isWin();
    }

    public double screenShare() {
        return fullShare();
    }

    /** Кнопки, яких не було у вікні автора, стають поруч зі своїми сусідами, а не поверх інших (як у пресетах). */
    public void fit(UiLayout.Look l) {
        if (host.build() != null) edit.fillGaps(l);
    }

    /** Вигляд і картинки збірки змінено на диску (встановлено інтерфейс зі спільноти): показати. */
    public void reload() {
        if (editing) return;
        syncBuild();
        String build = host.build();
        saved = lookBuild == null || host.locked() ? UiLayout.load(UiLayout.modeLook(lookId, lookWin), null)
                : UiLayout.loadMode(lookId, lookBuild, lookWin, fullShare());
        if (scenery != null && build != null && active) scenery.setValues(saved.scene(build));
        host.artChanged();
        apply();
        repaintScene();
    }

    /**
     * 22.12.2026: інтерфейс збірки зроблено в іншому вигляді лаунчера і кнопка запуску стоїть на сцені: вся сцена його,
     * тож вікно прибирає свої смуги під кнопками (у Класиці панель запуску ховала панель задач «Windows XP»).
     */
    public boolean wholeScene() {
        UiLayout.Look l = now();
        return active && l.from != null && !l.from.equals(lookId) && l.blocks.containsKey("launch");
    }

    private UiLayout.Look now() {
        return editing ? draft : saved;
    }

    /**
     * 16.12.2026 ~20:00 (гаммер: «Колір і прозорість бокового меню та верхньої смуги» +): свій колір бокового меню
     * (side) чи смуги з кнопками внизу, з непрозорістю, або null: як задумано у вигляді. base: колір вигляду, коли
     * гравець змінив лише непрозорість.
     */
    public Color chrome(boolean side, Color base) {
        UiLayout.Look l = now();
        int rgb = side ? l.sideColor : l.barColor, a = side ? l.sideAlpha : l.barAlpha;
        if (rgb < 0 && a < 0) return null;
        Color c = rgb >= 0 ? new Color(rgb) : base;
        int alpha = a >= 0 ? (int) Math.round(a * 2.55) : base.getAlpha();
        return new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.max(0, Math.min(255, alpha)));
    }

    /** Те саме для відкритого вікна, або null (див. {@link #current()}). */
    public static Color chromeNow(boolean side, Color base) {
        UiPlace p = current();
        return p != null ? p.chrome(side, base) : null;
    }

    /** Множник ширини бокового меню (збережений або з редактора). */
    public double side() {
        return now().side();
    }

    /** Логотип і фон збірки (збережені або з редактора). */
    public double[] scene(String build) {
        if (build == null) return UiLayout.plainScene();
        if (build.equals(lookBuild)) return now().scene(build);
        UiLayout.Look[] o = others.get(okey(build, lookWin));
        if (o != null) return o[1].scene(build);
        return UiLayout.loadMode(lookId, build, lookWin, fullShare()).scene(build);
    }

    public boolean isEditing() {
        return editing;
    }

    /**
     * 16.12.2026 ~22:15 (гаммер: «кожен модпак має мати свою кастомізацію»): збірка, чий вигляд зараз у saved і draft.
     * Вигляд кожної збірки свій ({@link UiLayout#load(String, String)}), спільна лише ширина бокового меню.
     */
    private String lookBuild;
    /** Редактор: вигляди інших збірок, відкритих під час редагування ({збережений, чернетка}); «Зберегти» пише всі. */
    private final Map<String, UiLayout.Look[]> others = new LinkedHashMap<String, UiLayout.Look[]>();

    /**
     * 18.12.2026 (гаммер: «для повноекранки та віконки нехай буде два різні редактори»): вигляд у saved і draft для
     * вікна (true) чи для режиму на весь екран (розгорнуте вікно).
     */
    private boolean lookWin;

    /** Ключ others: режим і збірка. */
    private static String okey(String build, boolean win) {
        return (win ? "1" : "0") + (build == null ? "" : build);
    }

    /** Вікно зараз не розгорнуте на весь екран. */
    private boolean isWin() {
        Window w = SwingUtilities.getWindowAncestor(stack);
        return w instanceof Frame && (((Frame) w).getExtendedState() & Frame.MAXIMIZED_BOTH) != Frame.MAXIMIZED_BOTH;
    }

    /** Вікно розгорнули чи повернули: вигляд свого режиму (у редакторі чернетка попереднього лишається до «Зберегти»). */
    private void modeChanged() {
        if (!syncBuild()) return;
        host.setSide(now().side());
        String build = host.build();
        if (scenery != null && build != null && active) scenery.setValues(now().scene(build));
        apply();
        repaintScene();
        if (editing) {
            edit.refresh();
            edit.modeSwitched(); // після refresh, бо той ставить звичайну підказку
        }
    }

    /** Вигляд цієї збірки в іншому режимі (з чернетки, якщо його вже міняли), перенесений сюди; null: там свого немає. */
    private UiLayout.Look otherLook(String build) {
        UiLayout.Look[] o = others.get(okey(build, !lookWin));
        if (o == null && !UiLayout.hasMode(lookId, build, !lookWin)) return null;
        UiLayout.Look l = o != null ? o[1] : UiLayout.load(UiLayout.modeLook(lookId, !lookWin), build);
        return UiLayout.transfer(l, lookWin, fullShare());
    }

    /** Гравець вибрав іншу збірку: її вигляд. true: збірка змінилась. */
    private boolean syncBuild() {
        String b = host.build();
        boolean w = isWin();
        if ((b == null || b.equals(lookBuild)) && w == lookWin) return false;
        if (b == null) b = lookBuild; // лише інший режим, збірки ще немає
        boolean modeOnly = w != lookWin && b != null && b.equals(lookBuild);
        double side = now().side;
        if (editing && lookBuild != null) others.put(okey(lookBuild, lookWin), new UiLayout.Look[]{saved, draft});
        lookBuild = b;
        lookWin = w;
        if (b == null) {
            saved = UiLayout.load(UiLayout.modeLook(lookId, w), null);
            if (editing) draft = saved.copy();
            return true;
        }
        UiLayout.Look[] o = editing ? others.remove(okey(b, w)) : null;
        if (o != null) {
            saved = o[0];
            draft = o[1];
        } else {
            // 17.12.2026: збірки GC і StalDayZ завжди в звичайному вигляді (лише спільна ширина бокового меню), навіть
            // якщо тестова збірка лаунчера встигла зберегти для них свій
            saved = host.locked() ? UiLayout.load(UiLayout.modeLook(lookId, w), null) : UiLayout.loadMode(lookId, b, w, fullShare());
            if (editing) draft = saved.copy();
        }
        if (editing) {
            if (!modeOnly) draft.side = side; // бокове меню одне на все вікно (у кожного режиму своє)
            for (Slot s : slots) s.drag = null;
            edit.buildSwitched();
        }
        return true;
    }

    /** Питаємо, чи зберегти вигляд збірки, з якої гравець пішов (інший вибір, що прийде тим часом, чекає). */
    private boolean leaveAsking;
    /** Гравець натиснув «Повернутись до збірки»: перехід на неї не питає знову. */
    private String leaveBackTo;

    /**
     * 16.12.2026 ~23:20 (гаммер: «коли я переходжу в іншу збірку, на робочий стіл або додати+, я лишаюсь в редакторі
     * дизайну»): гравець пішов зі збірки, яку редагує. Нічого не змінено: редактор просто закривається. Є незбережене:
     * «Зберегти», «Не зберігати» чи «Повернутись до збірки» (тоді вибір повертається, а чернетка лишається в others).
     * true: редактор лишився відкритим заради повернення. Редактор, відкритий на столі (ще без збірки), не закривається,
     * коли гравець обирає збірку: так і задумано («Обери збірку в списку зліва»).
     */
    private boolean leaveBuild(boolean on) {
        String b = host.build();
        if (leaveBackTo != null && leaveBackTo.equals(b)) {
            leaveBackTo = null;
            return false;
        }
        if (!editing || leaveAsking || !active || lookBuild == null || (on && lookBuild.equals(b))) return false;
        String from = lookBuild;
        int choice = 1;
        if (dirty()) {
            Object[] opts = {tr("uiedit.leave.save"), tr("uiedit.leave.drop"), tr("uiedit.leave.back")};
            leaveAsking = true;
            try {
                choice = JOptionPane.showOptionDialog(stack, tr("uiedit.leave.ask", from), tr("uiedit.title"),
                        JOptionPane.YES_NO_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[0]);
            } finally {
                leaveAsking = false;
            }
        }
        if (choice == 2 || choice == JOptionPane.CLOSED_OPTION) {
            leaveBackTo = from; // до selectBuild: вибір приходить сюди ж одразу, ще всередині цього виклику
            if (host.selectBuild(from)) return true;
            leaveBackTo = null;
            choice = 0; // повернутись нікуди (збірку видалили): краще зберегти, ніж загубити
        }
        finish(choice == 0, true);
        return false;
    }

    /** Видно сцену збірки (true) чи стіл, каталог, порожній список (false: блоки на своїх звичайних місцях). */
    public void setActive(boolean on) {
        if (leaveBuild(on)) return; // повернулись до збірки: її вибір уже все поставив
        // 18.12.2026: сторінка в «Додати +» (build() == null) як стіл: кнопки на звичайних місцях, без чужого вигляду
        on = on && host.build() != null;
        boolean switched = syncBuild();
        if (active == on && !switched) return;
        active = on;
        apply();
        if (switched) repaintScene();
        edit.refresh();
    }

    // ------------------------------------------------------------------ блоки

    private void apply() {
        boolean any = false;
        for (Slot s : slots) {
            boolean own = active && now().blocks.containsKey(s.id);
            if (own && s.block.getParent() != overlay) toOverlay(s);
            else if (!own && s.block.getParent() == overlay) toHome(s);
            any |= own;
        }
        overlay.setVisible(any);
        syncRemoved();
        syncFaces();
        syncHits();
        syncCorner();
        stack.revalidate();
        stack.repaint();
        host.moved();
    }

    private void toOverlay(Slot s) {
        Container p = s.block.getParent();
        if (p != null && p != overlay) {
            s.home = p;
            LayoutManager l = p.getLayout();
            s.cons = l instanceof MigLayout ? ((MigLayout) l).getComponentConstraints(s.block)
                    : l instanceof BorderLayout ? ((BorderLayout) l).getConstraints(s.block) : null;
            s.index = p.getComponentZOrder(s.block);
            p.remove(s.block);
            if (!(l instanceof BorderLayout)) {
                // заглушка тримає місце в порядку панелі; невидима, тож місця не займає (MigLayout: hidemode 3)
                if (s.stub == null) {
                    s.stub = new JComponent() {
                    };
                    s.stub.setVisible(false);
                }
                p.add(s.stub, l instanceof MigLayout ? "hidemode 3" : null, s.index);
            }
            p.revalidate();
            p.repaint();
        }
        overlay.add(s.block);
        overlay.setVisible(true);
    }

    private void toHome(Slot s) {
        overlay.remove(s.block);
        if (s.home != null) {
            int at = s.home.getLayout() instanceof BorderLayout ? -1 : Math.min(Math.max(0, s.index), s.home.getComponentCount());
            if (s.stub != null && s.stub.getParent() == s.home) {
                at = s.home.getComponentZOrder(s.stub);
                s.home.remove(s.stub);
            }
            s.home.add(s.block, s.cons, at);
            s.home.revalidate();
            s.home.repaint();
        }
    }

    /** Розставити блоки з власним місцем (після того, як розкладено саме вікно). */
    private double facesZoom = 1.0;

    private void layoutBlocks() {
        if (!overlay.isVisible()) return;
        Rectangle area = host.area(stack);
        if (area == null || area.width <= 0 || area.height <= 0) return;
        double z = host.zoom();
        if (z != facesZoom) { // вікно змінило розмір: чужі кнопки ростуть і меншають разом зі сценою
            facesZoom = z;
            syncFaces();
        }
        List<Rectangle> taken = new ArrayList<Rectangle>();
        for (Slot s : slots) {
            if (s.block.getParent() != overlay) {
                Rectangle r = used(s);
                if (r != null) taken.add(r);
            }
        }
        squeeze(area, taken);
        for (Slot s : slots) {
            if (s.block.getParent() != overlay) continue;
            UiLayout.Spot sp = now().blocks.get(s.id);
            Rectangle r;
            if (s.drag != null) {
                r = s.drag;
            } else if (sp != null) {
                Rectangle at = styleOf(s) != null ? UiLayout.placeFree(sp, natural(s), area, host.zoomOf(s.id)) : UiLayout.place(sp, natural(s), area, host.zoomOf(s.id));
                if (!s.block.getSize().equals(at.getSize())) {
                    // 16.12.2026 ~19:00: новий розмір (ширина чи висота з редактора) спершу самій обгортці, щоб видиму
                    // частину (baseUsed) міряти за вже перекладеним вмістом: інакше «Запуск» після «Нижче» міряли
                    // старою кнопкою, він «налазив» на сусідів і стрибав угору
                    s.block.setSize(at.getSize());
                    s.block.validate();
                }
                if (styleOf(s) != null) {
                    // 16.12.2026: збільшена чи повернута: у сцені і не на інших тим, що видно
                    r = keepIn(s, at, area);
                    Rectangle f = used(s, r);
                    if (f != null) {
                        Rectangle f2 = UiLayout.avoid(f, area, taken, sp, 0);
                        r.translate(f2.x - f.x, f2.y - f.y);
                    }
                } else {
                    // 16.12.2026: зсувається лише справжнє накладання: кнопки, винесені з хотбара разом, стоять за 4 px
                    // одна від одної, як у ньому, і з відступом GAP котрась із них від'їжджала
                    // 16.12.2026 ~18:20: за тим, що видно (як магніт у редакторі): наліпка «Грати з другом» з прозорими
                    // полями, поставлена в ряд впритул, «налазила» полями на сусіда і з'їжджала вниз
                    r = UiLayout.clamp(at, area);
                    Rectangle f = baseUsed(s, r);
                    if (f != null) {
                        Rectangle f2 = UiLayout.avoid(f, area, taken, sp, 0);
                        r.translate(f2.x - f.x, f2.y - f.y);
                    } else {
                        r = UiLayout.avoid(at, area, taken, sp, 0);
                    }
                }
            } else {
                continue;
            }
            s.block.setBounds(r);
            Rectangle u = used(s, r);
            if (u != null) taken.add(u);
        }
        partSmall(area);
    }

    /**
     * 24.12.2026: велика кнопка не знайшла вільного місця (найменше вікно, «Зіллєварня»: котел «Запуск») і лишилась на
     * сусідній. Тоді відходить менша: для неї місце ще є. Поки щось тягнуть у редакторі, сусіди стоять на місці.
     */
    private void partSmall(Rectangle area) {
        List<Slot> own = new ArrayList<Slot>();
        for (Slot s : slots) {
            if (s.drag != null) return;
            if (s.block.getParent() == overlay && used(s) != null) own.add(s);
        }
        own.sort(java.util.Comparator.comparingInt(s -> {
            Rectangle u = used(s);
            return u.width * u.height;
        }));
        for (Slot s : own) {
            Rectangle u = used(s);
            List<Rectangle> rest = new ArrayList<Rectangle>();
            for (Slot o : slots) {
                Rectangle v = o == s ? null : used(o);
                if (v != null) rest.add(v);
            }
            if (!UiLayout.hits(u, rest, 0)) continue;
            Rectangle to = UiLayout.avoid(u, area, rest, now().blocks.get(s.id), 0);
            if (to.equals(u)) continue;
            Rectangle b = s.block.getBounds();
            b.translate(to.x - u.x, to.y - u.y);
            s.block.setBounds(b);
        }
    }

    /** Де видно блок (без прозорих полів) у координатах stack; null, якщо його не видно. */
    private Rectangle used(Slot s) {
        if (!s.block.isVisible() || s.block.getParent() == null || !s.block.getParent().isVisible()) return null;
        Rectangle b = Within.rect(s.block.getParent(), s.block.getBounds(), stack);
        return used(s, b);
    }

    /** 16.12.2026 ~19:30: де підпис кнопки у координатах stack (з поворотом і розміром), або null. */
    /** Що з координат кнопки f (блоку s) видно в координатах stack: з поворотом і розміром (16.12.2026 ~19:35). */
    private Shape faceToStack(Slot s, JComponent f, Shape sh) {
        Point o = Within.point(f, 0, 0, stack);
        Shape r = AffineTransform.getTranslateInstance(o.x, o.y).createTransformedShape(sh);
        UiLayout.Style st = styleOf(s);
        if (st == null) return r;
        Rectangle b = Within.rect(s.block.getParent(), s.block.getBounds(), stack);
        return turn(s, b, st).createTransformedShape(r);
    }

    private Rectangle labelRect(Slot s) {
        com.gummer.launcher.swing.UiFace f = faceOf(s);
        if (!(f instanceof JComponent) || !f.faceText() || !s.block.isVisible() || s.block.getParent() == null) return null;
        Rectangle l = f.faceLabel();
        if (l == null || l.isEmpty()) return null;
        Rectangle r = SwingUtilities.convertRectangle((JComponent) f, l, stack);
        r.grow(2, 2);
        UiLayout.Style st = styleOf(s);
        if (st == null) return r;
        Rectangle b = Within.rect(s.block.getParent(), s.block.getBounds(), stack);
        return turn(s, b, st).createTransformedShape(r).getBounds();
    }

    /** Що видно від блоку в bounds b, з поворотом і розміром (16.12.2026). */
    private Rectangle used(Slot s, Rectangle b) {
        Rectangle u = baseUsed(s, b);
        UiLayout.Style st = u != null ? styleOf(s) : null;
        if (st == null) return u;
        return turn(s, b, st).createTransformedShape(u).getBounds();
    }

    /**
     * 22.12.2026 (гаммер, «Windows XP»: «кнопку неможливо запхати чітко в кут»): чим кнопка справді торкається краю сцени.
     * Кнопка з самої картинки (без рамки, фону і підпису) міряється за видимими пікселями картинки: прозорі поля картинки,
     * самої кнопки і сяйва довкола «ЗАПУСК» можуть лишитись за краєм. Решта як {@link #used(Slot, Rectangle)}.
     */
    private Rectangle seen(Slot s, Rectangle b) {
        UiLayout.Style st = styleOf(s);
        Rectangle p = st == null ? null : picture(s, st);
        if (p == null) return used(s, b);
        p.translate(b.x, b.y);
        return turn(s, b, st).createTransformedShape(p).getBounds();
    }

    /** Видимі пікселі картинки відносно блоку, або null, коли кнопка не з самої картинки. */
    private Rectangle picture(Slot s, UiLayout.Style st) {
        com.gummer.launcher.swing.UiFace f = faceOf(s);
        BufferedImage img = f instanceof JComponent ? faceImage(st.img) : null;
        if (img == null || img.getWidth() <= 0 || !(st.noText || wholeLaunch(s, st)) || !(st.noFrame && st.noBack || wholeLaunch(s, st))) return null;
        JComponent c = (JComponent) f;
        if (c.getWidth() <= 0 || c.getHeight() <= 0) return null;
        Rectangle in = c == s.block ? new Rectangle(c.getSize()) : SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), s.block);
        double k = Math.min(in.width / (double) img.getWidth(), in.height / (double) img.getHeight());
        double x = in.x + (in.width - img.getWidth() * k) / 2, y = in.y + (in.height - img.getHeight() * k) / 2;
        Rectangle v = InkBounds.of(img);
        int x0 = (int) Math.round(x + v.x * k), y0 = (int) Math.round(y + v.y * k);
        return new Rectangle(x0, y0, Math.max(1, (int) Math.round(x + (v.x + v.width) * k) - x0), Math.max(1, (int) Math.round(y + (v.y + v.height) * k) - y0));
    }

    /** «ЗАПУСК» зі своєю картинкою у вигляді з Liquid Glass: картинка замість усієї кнопки ({@link #syncFaces}). */
    private boolean wholeLaunch(Slot s, UiLayout.Style st) {
        if (!"launch".equals(s.id) || st.img == null) return false;
        UiLayout.Base b = now().baseFor(s.id, lookId);
        return b != null && com.gummer.launcher.FancyLauncher.LOOK_GLASS.equals(b.look) || faceOf(s) instanceof com.gummer.launcher.swing.CustomImageButton;
    }

    /** Що видно від блоку в bounds b без повороту і розміру (прозорі поля не рахуються). */
    private Rectangle baseUsed(Slot s, Rectangle b) {
        if (!s.block.isVisible() || b.isEmpty()) return null;
        // 18.12.2026 (гаммер, знімок: обводка «Скіни» вужча за саму плашку): плашки, що малюють свою підкладку на
        // всю ширину (акаунт, скіни, «Користувачів», версія), позначені WHOLE і рахуються цілими
        if (s.block.isOpaque() || s.block.getComponentCount() == 0 || Boolean.TRUE.equals(s.block.getClientProperty(WHOLE)))
            return new Rectangle(b); // звичайна кнопка: уся
        Rectangle u = null;
        for (Component c : s.block.getComponents()) {
            if (!c.isVisible() || c.getWidth() <= 0 || c.getHeight() <= 0) continue;
            Rectangle cb = new Rectangle(b.x + c.getX(), b.y + c.getY(), c.getWidth(), c.getHeight());
            u = u == null ? cb : u.union(cb);
        }
        return u;
    }

    /** Чи під точкою справжній вміст блоку (прозорі поля пропускають мишу далі). */
    private static boolean blockAt(Container layer, int x, int y) {
        for (Component c : layer.getComponents()) {
            if (!c.isVisible() || !c.getBounds().contains(x, y)) continue;
            Component deep = SwingUtilities.getDeepestComponentAt(c, x - c.getX(), y - c.getY());
            if (deep != null && (deep != c || c.isOpaque() || ((Container) c).getComponentCount() == 0)) return true;
        }
        return false;
    }

    // ------------------------------------------------------------------ редактор

    /** Увімкнути редактор (нічого не пишеться до «Зберегти інтерфейс»). */
    /**
     * 17.12.2026 (гаммер: «редактор інтерфейсу не має відкриватись на робочому столі, там нічого редагувати»):
     * редактор лише на сцені збірки. Стіл, каталог Modrinth чи CurseForge і порожній список: ні F8, ні палітри.
     */
    public boolean canEdit() {
        return active && host.build() != null && !host.locked();
    }

    /** Відкрита сторінка збірки GummerCraft чи StalDayZ: редактора там немає (17.12.2026). */
    public boolean buildLocked() {
        return active && host.build() != null && host.locked();
    }

    /** 19.12.2026: блок прибрав гравець у вигляді цієї збірки (вікно не показує його, навіть якщо кнопка доречна). */
    public boolean removedByPlayer(String id) {
        return active && now().removed.contains(id);
    }

    /** 18.12.2026: відкрито «Додати +» (сторінки для встановлення): редактора там немає. */
    public boolean onAddPage() {
        return host.addPage();
    }

    /** «Редактор інтерфейсу» з «Налаштувань збірки»: її могли відкрити зі столу, тож спершу показати саму збірку. */
    public void startEdit(String build) {
        if (build != null && (!canEdit() || !build.equals(host.build()))) {
            if (!host.selectBuild(build)) return;
            SwingUtilities.invokeLater(this::startEdit);
            return;
        }
        startEdit();
    }

    /** Праву панель «Спільнота» згорнув редактор: після нього вона відкриється знову. */
    private boolean dockAside;

    public void startEdit() {
        if (editing || !canEdit()) return;
        syncBuild();
        others.clear();
        saved = lookBuild == null ? UiLayout.load(UiLayout.modeLook(lookId, lookWin), null) : UiLayout.loadMode(lookId, lookBuild, lookWin, fullShare());
        draft = saved.copy();
        editing = true;
        dockAside = com.gummer.launcher.dialog.CommunityDock.aside(true); // 22.12.2026: «Спільнота» закривала пів сцени
        edit.start();
        apply();
    }

    private void finish(boolean keep) {
        finish(keep, false);
    }

    /** left: гравець уже на іншій збірці чи столі, тож сцену (фон і логотип) не чіпати, вона вже не цієї збірки. */
    private void finish(boolean keep, boolean left) {
        if (!editing) return;
        if (keep) {
            stamp(draft);
            for (UiLayout.Look[] o : others.values()) if (!UiLayout.same(o[0], o[1])) stamp(o[1]);
            // 16.12.2026 ~22:15: і вигляди інших збірок, які гравець змінив, перемикаючись під час редагування
            // 18.12.2026: і вигляд іншого режиму, якщо гравець розгортав чи повертав вікно під час редагування
            for (Map.Entry<String, UiLayout.Look[]> e : others.entrySet()) {
                boolean w = e.getKey().charAt(0) == '1';
                String b = e.getKey().substring(1);
                if (!UiLayout.same(e.getValue()[0], e.getValue()[1])) UiLayout.save(UiLayout.modeLook(lookId, w), b.isEmpty() ? null : b, e.getValue()[1]);
            }
            UiLayout.save(UiLayout.modeLook(lookId, lookWin), lookBuild, draft);
            // 18.12.2026 (гаммер: «додай галочку "завжди переносити дизайн між режимами"»): і в інший режим
            if (syncModes() && lookBuild != null) {
                for (Map.Entry<String, UiLayout.Look[]> e : others.entrySet()) {
                    boolean w = e.getKey().charAt(0) == '1';
                    String b = e.getKey().substring(1);
                    if (!b.isEmpty() && !b.equals(lookBuild) && !UiLayout.same(e.getValue()[0], e.getValue()[1])) copyToMode(b, e.getValue()[1], !w);
                }
                copyToMode(lookBuild, draft, !lookWin);
            }
            saved = UiLayout.load(UiLayout.modeLook(lookId, lookWin), lookBuild);
        }
        others.clear();
        String build = host.build();
        editing = false;
        if (dockAside) com.gummer.launcher.dialog.CommunityDock.aside(false);
        dockAside = false;
        edit.stop();
        for (Slot s : slots) s.drag = null;
        if (!keep) {
            host.setSide(saved.side());
            if (!left && scenery != null && build != null) scenery.setValues(saved.scene(build));
            restoreArt();
        } else {
            dropArtBackups();
        }
        apply();
        repaintScene();
        cleanImages();
    }

    private void reset() {
        if (!editing) return;
        draft = new UiLayout.Look();
        host.setSide(1.0);
        String build = host.build();
        if (scenery != null && build != null) scenery.setValues(UiLayout.plainScene());
        // 16.12.2026 ~18:20 (гаммер: «Повернути за замовчуванням не повернуло назад логотип збірки»): і стандартні фон,
        // логотип та іконка цієї збірки; копії лишаються, тож «Скасувати» поверне свої
        com.skcraft.launcher.Instance art = host.artInstance();
        // 18.12.2026 (гаммер: «"повернути за замовчуванням" окремою для віконного і повноекранного»): картинки збірки
        // (файли) спільні для обох режимів, тож стираються, лише коли в іншому режимі вигляд теж звичайний
        if (art != null && build != null && otherCustom(build)) art = null;
        if (art != null) {
            boolean changed = false;
            for (int kind : new int[]{ART_BG, ART_LOGO, ART_ICON}) {
                File f = artFile(art, kind);
                if (!f.isFile() || !backupArt(f)) continue;
                try {
                    com.gummer.launcher.manage.InstanceArt.clear(f);
                    changed = true;
                } catch (IOException ignored) {
                    // не вийшло: лишається своя картинка, гравець прибере її в налаштуваннях збірки
                }
            }
            if (changed) host.artChanged();
        }
        edit.sel = null;
        apply();
        repaintScene();
        edit.refresh();
    }

    /** 18.12.2026: галочка «Завжди переносити дизайн між режимами» (одна на весь лаунчер). */
    private static final String SYNC_PREF = "uiEditSyncModes";

    private static boolean syncModes() {
        return com.gummer.launcher.prefs.LauncherPrefs.getBoolean(SYNC_PREF, false);
    }

    /** Вигляд l збірки build записати в режим toWin (ширина бокового меню того режиму своя). */
    private void copyToMode(String build, UiLayout.Look l, boolean toWin) {
        UiLayout.Look c = UiLayout.transfer(l, toWin, fullShare());
        c.side = UiLayout.load(UiLayout.modeLook(lookId, toWin), build).side;
        UiLayout.save(UiLayout.modeLook(lookId, toWin), build, c);
    }

    /** В іншому режимі в збірки build свій (не звичайний) вигляд. */
    private boolean otherCustom(String build) {
        UiLayout.Look[] o = others.get(okey(build, !lookWin));
        if (o != null) return !o[1].copyWithoutSide().isDefault();
        if (!UiLayout.hasMode(lookId, build, !lookWin)) return false;
        return !UiLayout.load(UiLayout.modeLook(lookId, !lookWin), build).copyWithoutSide().isDefault();
    }

    private boolean dirty() {
        if (!editing) return false;
        for (UiLayout.Look[] o : others.values()) if (!UiLayout.same(o[0], o[1])) return true;
        return !UiLayout.same(saved, draft) || !artBackup.isEmpty();
    }

    private void keepScene() {
        String b = host.build();
        if (editing && scenery != null && b != null) draft.setScene(b, scenery.values());
        edit.refresh();
    }

    // ------------------------------------------------------------------ 16.12.2026: файли конструктора

    /** Вибране в редакторі: логотип. */
    private static final Object LOGO = new Object();
    /** 16.12.2026 ~19:00: вибране в редакторі: пульсуючий текст біля логотипа. */
    private static final Object SPLASH = new Object();
    private static final int ART_BG = 0, ART_LOGO = 1, ART_ICON = 2;
    /** Свої картинки не більші за це по довшому боці. */
    private static final int PICTURE_MAX = 1600;
    /** Свої іконки кнопок не більші за це (кнопка на весь екран 4K ширша не буває). */
    private static final int ICON_MAX = 1024;
    private static final int[] SWATCHES = {0xE53935, 0xFB8C00, 0xFDD835, 0x43A047, 0x00ACC1, 0x1E88E5, 0x3949AB, 0x8E24AA, 0xD81B60, 0x6D4C41, 0x546E7A, 0x212121};

    private static File artFile(com.skcraft.launcher.Instance i, int kind) {
        return kind == ART_BG ? com.gummer.launcher.manage.InstanceArt.backgroundFile(i)
                : kind == ART_LOGO ? com.gummer.launcher.manage.InstanceArt.logoFile(i) : com.gummer.launcher.manage.InstanceArt.iconFile(i);
    }

    /** Що було у файлах збірки до першої зміни в цьому редакторі (null: файлу не було), щоб «Скасувати» повернуло. */
    private final Map<File, File> artBackup = new LinkedHashMap<File, File>();

    /** false: копію старої картинки зробити не вдалося, тоді її не чіпаємо (інакше «Скасувати» не мало б що повернути). */
    private boolean backupArt(File target) {
        if (artBackup.containsKey(target)) return true;
        File copy = null;
        if (target.isFile()) {
            copy = new File(target.getPath() + ".uiedit-bak");
            try {
                java.nio.file.Files.copy(target.toPath(), copy.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException e) {
                return false;
            }
        }
        artBackup.put(target, copy);
        return true;
    }

    /** «Скасувати»: фон, логотип та іконка збірок як були до редактора. */
    private void restoreArt() {
        if (artBackup.isEmpty()) return;
        for (Map.Entry<File, File> e : artBackup.entrySet()) {
            try {
                if (e.getValue() == null) java.nio.file.Files.deleteIfExists(e.getKey().toPath());
                else java.nio.file.Files.move(e.getValue().toPath(), e.getKey().toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            } catch (IOException ignored) {
                // не вийшло: лишається нова картинка, гравець прибере її в налаштуваннях збірки
            }
            com.gummer.launcher.manage.InstanceArt.forget(e.getKey());
        }
        artBackup.clear();
        host.artChanged();
    }

    /** «Зберегти»: копії старих картинок більше не потрібні. */
    private void dropArtBackups() {
        for (File b : artBackup.values()) {
            if (b == null) continue;
            try {
                java.nio.file.Files.deleteIfExists(b.toPath());
            } catch (IOException ignored) {
                // лишиться файл .uiedit-bak у теці збірки, нічому не заважає
            }
        }
        artBackup.clear();
    }

    public static File newImageFile() {
        return newImageFile(".png");
    }

    /** {@code ext}: «.png» або «.gif» для анімації. */
    public static File newImageFile(String ext) {
        File dir = UiLayout.imageDir();
        long t = System.currentTimeMillis();
        File f;
        do {
            f = new File(dir, "d-" + (t++) + ext);
        } while (f.exists());
        return f;
    }

    /** Куди піде вибрана гравцем картинка: анімований GIF лишається собою, решта стає PNG. */
    private static File targetFor(File source) {
        return newImageFile(MovingImage.animated(source) ? ".gif" : ".png");
    }

    private static void takePicture(File source, File target, int max) throws IOException {
        if (!target.getName().endsWith(".gif")) {
            com.gummer.launcher.manage.InstanceArt.writePicture(source, target, max);
            return;
        }
        if (source.length() > MovingImage.FILE_MAX) throw new IOException(tr("uiedit.gif.tooBig", MovingImage.FILE_MAX >> 20));
        com.gummer.launcher.manage.InstanceArt.writeMoving(java.nio.file.Files.readAllBytes(source.toPath()), target);
    }

    /** Свої картинки, на які вже не посилається жодна збережена розкладка (скасовані, видалені, замінені). */
    private static void cleanImages() {
        File dir = UiLayout.imageDir();
        File[] files = dir.listFiles((d, n) -> n.matches("d-[0-9]+[.](png|gif)"));
        if (files == null) return;
        java.util.Set<String> used = UiLayout.usedImages();
        for (File f : files) {
            if (used.contains(f.getName())) continue;
            try {
                java.nio.file.Files.deleteIfExists(f.toPath());
            } catch (IOException ignored) {
                // зайнятий файл: приберемо наступного разу
            }
        }
    }

    /** Кружечок кольору для меню. */
    private static Icon swatch(final int rgb) {
        return new Icon() {
            @Override
            public void paintIcon(Component c, Graphics g, int x, int y) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                Edge.pill(g2, x, y, 14, 14, 5, new Color(rgb), new Color(255, 255, 255, 90));
                g2.dispose();
            }

            @Override
            public int getIconWidth() {
                return 14;
            }

            @Override
            public int getIconHeight() {
                return 14;
            }
        };
    }

    /** Шар редактора: рамки, перетягування, панель з кнопками. */
    private final class EditLayer extends JComponent {
        private final JPanel bar = new JPanel(Mig.of("insets 14 18 14 18, gap 8, wrap 1, fillx", "[grow,fill]", "")) {
            @Override
            protected void paintComponent(Graphics g) {
                EditorKit.paintPanel(g, getWidth(), getHeight(), 22); // 18.12.2026: дитячий вигляд, зелена рамка
            }
        };
        private final JLabel title = new JLabel();
        private final JTextArea hint = new JTextArea();
        private final JButton save = new JButton();
        private final JButton cancel = new JButton();
        private final JButton reset = new JButton();

        /** Що тягнемо: блок, край меню, логотип, фон. */
        private Slot dragSlot;
        private String dragKind;
        private Point last;
        private Point pressAt;
        private String hoverKind;
        private Slot hoverSlot;

        EditLayer() {
            setLayout(null);
            setOpaque(false);
            bar.setOpaque(false);
            title.setFont(Fonts.derive(title.getFont(), Font.BOLD, 16f));
            title.setForeground(Color.WHITE);
            hint.setEditable(false);
            hint.setFocusable(false);
            hint.setLineWrap(true);
            hint.setWrapStyleWord(true);
            hint.setOpaque(false);
            hint.setForeground(new Color(0xC8CDD6));
            hint.setFont(Fonts.derive(title.getFont(), Font.PLAIN, 13f));
            JPanel buttons = new JPanel(Mig.of("insets 0, gap 8", "[]8:push[]8[]", "[]")); // 16.12.2026: «Повернути» і «Скасувати» злипались
            buttons.setOpaque(false);
            LookUi.primary(save);
            buttons.add(reset);
            buttons.add(cancel);
            buttons.add(save);
            for (JButton b : new JButton[]{save, cancel, reset}) b.setFocusable(false);
            save.addActionListener(e -> finish(true));
            cancel.addActionListener(e -> finish(false));
            reset.addActionListener(e -> UiPlace.this.reset());
            // 16.12.2026 (гаммер: «щоб з цього вийшов цілий конструктор»): свої картинки, фон, логотип та іконка збірки
            JPanel tools = new JPanel(Mig.of("insets 0, gap 6, wrap 2, fillx", "[grow,fill,sg t][grow,fill,sg t]", "[]"));
            tools.setOpaque(false);
            for (JButton b : new JButton[]{addPic, bgBtn, logoBtn, iconBtn}) {
                LookUi.secondary(b);
                b.setFocusable(false);
                tools.add(b);
            }
            addPic.addActionListener(e -> addPicture());
            // 20.12.2026 (як палітра столу, гаммер: «якшо ще раз клацнути, вона не закриває меню, а закриває і відкриває
            // його заново»): повторний клік по кнопці меню закриває (dialog.Emoji.toggleable)
            for (JButton b : new JButton[]{bgBtn, logoBtn, iconBtn}) com.gummer.launcher.dialog.Emoji.toggleable(b);
            bgBtn.addActionListener(e -> artMenu(bgBtn, ART_BG));
            logoBtn.addActionListener(e -> artMenu(logoBtn, ART_LOGO));
            iconBtn.addActionListener(e -> artMenu(iconBtn, ART_ICON));
            bar.add(title);
            bar.add(hint, "wmin 0, w 460!");
            bar.add(tools, "gaptop 4");
            bar.add(buttons, "gaptop 6");
            add(bar);
            buildBar(); // 16.12.2026 ~20:00: смуга редактора замість вікна посередині

            MouseAdapter m = new MouseAdapter() {
                @Override
                public void mouseMoved(MouseEvent e) {
                    hover(e.getPoint());
                    moveTip(e.getPoint());
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    if (SwingUtilities.isRightMouseButton(e)) {
                        // 16.12.2026 ~22:15 (гаммер: «ПКМ по кнопці автоматично відкриває і ЛКМ»): права кнопка лише
                        // меню, панель вибраного (як від лівої) не з'являється, доки не клікнуть лівою
                        quietSel = true;
                        menu(e.getPoint()); // 16.12.2026: розмір, поворот, колір, картинки
                        return;
                    }
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    quietSel = false;
                    press(e.getPoint(), e.getClickCount());
                    placeSel();
                    refreshHint();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    shiftDown = e.isShiftDown();
                    altDown = e.isAltDown();
                    drag(e.getPoint(), e.isAltDown());
                    placeSel();
                    updateKeys(); // 18.12.2026: Alt і Shift світяться, поки їх тримають
                    moveTip(e.getPoint());
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    altDown = false;
                    shiftDown = false;
                    release();
                    placeSel();
                    refreshHint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    if (dragKind == null) {
                        hoverKind = null;
                        hoverSlot = null;
                        repaint();
                    }
                }

                @Override
                public void mouseWheelMoved(MouseWheelEvent e) {
                    wheel(e.getPoint(), e.getPreciseWheelRotation(), e.isShiftDown() || e.isControlDown());
                }
            };
            addMouseListener(m);
            addMouseMotionListener(m);
            addMouseWheelListener(m);
        }

        void start() {
            title.setText(tr("uiedit.title"));
            save.setText(tr("uiedit.save"));
            cancel.setText(tr("uiedit.cancel"));
            reset.setText(tr("uiedit.reset"));
            addPic.setText(tr("uiedit.add.picture"));
            bgBtn.setText(tr("uiedit.art.background"));
            logoBtn.setText(tr("uiedit.art.logo"));
            iconBtn.setText(tr("uiedit.art.icon"));
            sel = null;
            JRootPane root = SwingUtilities.getRootPane(stack);
            if (root != null) {
                root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), "gummer.uiEditEsc");
                root.getActionMap().put("gummer.uiEditEsc", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        // 16.12.2026 ~19:30: відкрите меню (правої кнопки, «Логотип») Esc спершу лише закриває
                        MenuSelectionManager msm = MenuSelectionManager.defaultManager();
                        if (msm.getSelectedPath().length > 0) {
                            msm.clearSelectedPath();
                            return;
                        }
                        askClose();
                    }
                });
                root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "gummer.uiEditDel");
                root.getActionMap().put("gummer.uiEditDel", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        deleteSelected();
                    }
                });
                // 16.12.2026 ~20:00: крок назад Ctrl+Z, уперед Ctrl+Y чи Ctrl+Shift+Z
                InputMap im = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
                im.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK), "gummer.uiEditUndo");
                im.put(KeyStroke.getKeyStroke(KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK), "gummer.uiEditRedo");
                im.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK), "gummer.uiEditRedo");
                root.getActionMap().put("gummer.uiEditUndo", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        undo();
                    }
                });
                root.getActionMap().put("gummer.uiEditRedo", new AbstractAction() {
                    @Override
                    public void actionPerformed(ActionEvent e) {
                        redo();
                    }
                });
            }
            barTexts();
            fitFor = -1; // 18.12.2026: стиснена чи повна смуга вирішується заново під цю ширину (doLayout)
            selBarFor = null;
            startHistory();
            setVisible(true);
            tourStep(com.gummer.launcher.prefs.LauncherPrefs.getBoolean(TOUR_PREF, false) ? 3 : 0);
            refresh();
        }

        void stop() {
            JRootPane root = SwingUtilities.getRootPane(stack);
            if (root != null) {
                root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).remove(KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0));
                root.getActionMap().remove("gummer.uiEditEsc");
                root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).remove(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0));
                root.getActionMap().remove("gummer.uiEditDel");
                InputMap im = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
                im.remove(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK));
                im.remove(KeyStroke.getKeyStroke(KeyEvent.VK_Y, InputEvent.CTRL_DOWN_MASK));
                im.remove(KeyStroke.getKeyStroke(KeyEvent.VK_Z, InputEvent.CTRL_DOWN_MASK | InputEvent.SHIFT_DOWN_MASK));
                root.getActionMap().remove("gummer.uiEditUndo");
                root.getActionMap().remove("gummer.uiEditRedo");
            }
            ticker.stop();
            selBar.setVisible(false);
            selBarFor = null;
            tour = -1;
            tourBox.setVisible(false);
            dragSlot = null;
            dragKind = null;
            sel = null;
            dragDecor = null;
            setCursor(Cursor.getDefaultCursor());
            setVisible(false);
            stack.repaint();
        }

        void refresh() {
            if (!editing) return;
            hint.setText(canScene() ? tr("uiedit.hint") : tr("uiedit.pickBuild"));
            refreshHint();
            historyButtons();
            selChanged();
            save.setEnabled(dirty());
            boolean scene = canScene();
            String lock = scene ? host.artLock() : null;
            addPic.setEnabled(scene);
            logoBtn.setEnabled(scene && scenery != null);
            for (JButton b : new JButton[]{bgBtn, iconBtn}) {
                b.setEnabled(scene && host.artInstance() != null);
                b.setToolTipText(lock);
            }
            logoBtn.setToolTipText(lock);
            if (sel instanceof UiLayout.Decor && !decorShown().contains(sel)) sel = null;
            revalidate();
            doLayout();
            repaint();
        }

        private void refreshHint() {
            String h = hintNow();
            if (!h.equals(hintLine.raw())) {
                hintLine.setText(h);
                bar.revalidate();
            }
            updateKeys();
        }

        private boolean canScene() {
            return active && host.build() != null;
        }

        @Override
        public boolean contains(int x, int y) {
            if (!isVisible()) return false;
            if (bar.getParent() == this && bar.getBounds().contains(x, y)) return true; // зазвичай смуга у своєму вікні
            if (selBar.isVisible() && selBar.getBounds().contains(x, y)) return true;
            if (tourBox.isVisible() && tourBox.getBounds().contains(x, y)) return true;
            Rectangle side = host.side(this);
            // бокове меню працює: можна вибрати іншу збірку (крім краю, за який міняється ширина)
            if (side == null) { // Бібліотека: збірку вибирають на полиці під сценою
                Rectangle area = host.area(this);
                return area == null || y < area.y + area.height;
            }
            return x >= side.x + side.width - EDGE;
        }

        @Override
        public void doLayout() {
            Rectangle area = host.area(this);
            if (area == null) area = new Rectangle(0, 0, getWidth(), getHeight());
            // 22.12.2026: смуга у своєму вікні, тож може бути ширша за сцену (у вікні 1280 px сцена ~900): інакше кнопки
            // лишались без підписів, хоч місця у вікні досить
            int avail = Math.max(200, getWidth() - 40);
            // 18.12.2026: підказка не розпирає смугу: спершу вузька, потім на всю ширину, яку дали кнопки
            boolean changed = hintLine.setWrap(Math.min(520, avail - HINT_PAD));
            changed |= fitBar(avail);
            if (changed) EditorKit.invalidateTree(bar);
            Dimension d = bar.getPreferredSize();
            int w = Math.min(d.width, avail);
            boolean wrapped = hintLine.setWrap(w - HINT_PAD);
            wrapped |= keysLine.setWrap(w - com.formdev.flatlaf.util.UIScale.scale(40)); // повний перелік клавіш у кілька рядків
            if (wrapped) EditorKit.invalidateTree(bar);
            int h = bar.getPreferredSize().height;
            int x = Math.max(8, Math.min(getWidth() - w - 8, area.x + (area.width - w) / 2));
            Window owner = isShowing() ? SwingUtilities.getWindowAncestor(this) : null;
            if (owner == null) return; // смуга у своєму вікні, а його нема куди ставити
            if (barAt != null) { // 16.12.2026 ~20:00: гравець пересунув смугу; 18.12.2026: хоч і за межі лаунчера
                Point o = owner.getLocationOnScreen();
                placeBarWin(o.x + barAt.x, o.y + barAt.y, w, h);
                placeTour(area);
                return;
            }
            if ((dragSlot != null || dragKind != null) && bar.getWidth() == w) return; // не стрибати під мишею
            // 16.12.2026 (проба: «Запуск», перетягнутий у центр, ховався під панеллю): панель стає туди, де немає блоків
            // і логотипа; усе зайнято: по центру, як раніше
            List<Rectangle> busy = new ArrayList<Rectangle>();
            for (Slot s : slots) {
                Rectangle u = active ? used(s) : null;
                if (u != null) busy.add(u);
            }
            if (canScene() && scenery != null) {
                Rectangle lb = scenery.logoBounds(this);
                if (lb != null) busy.add(lb);
            }
            int y = -1;
            // 16.12.2026 ~20:00: смуга спершу вгорі сцени, потім там, де було вікно
            if (!UiLayout.hits(new Rectangle(x, area.y + 8, w, h), busy, 10)) y = area.y + 8;
            if (y < 0) for (double f : new double[]{0.46, 0.32, 0.60, 0.18, 0.74}) {
                int cy = area.y + Math.max(8, Math.min(area.height - h - 8, (int) (area.height * f) - h / 2));
                if (!UiLayout.hits(new Rectangle(x, cy, w, h), busy, 10)) {
                    y = cy;
                    break;
                }
            }
            if (y < 0) y = area.y + Math.max(8, (int) (area.height * 0.46) - h / 2);
            Point s = new Point(x, y);
            SwingUtilities.convertPointToScreen(s, this);
            placeBarWin(s.x, s.y, w, h);
            placeTour(area);
        }

        // ---------------------------------------------------------- 16.12.2026 ~20:00: редактор для дитини (гаммер: «шоб
        // дитина зрозуміла куди клацати»): смуга зверху, панель вибраного, крок назад, теми, поділитися, перший показ

        private final JButton undoB = new JButton(), redoB = new JButton(), addB = new JButton(), themeB = new JButton(),
                chromeB = new JButton(), shareB = new JButton(), helpB = new JButton(), presetB = new JButton();
        /** 18.12.2026: для якого режиму зараз вигляд (на весь екран чи у вікні) і перенесення між режимами. */
        private final JButton modeB = new JButton();
        private final EditorKit.HintLabel hintLine = new EditorKit.HintLabel();
        /** Панель біля вибраного: великі кнопки «Іконка», «Колір», «Текст», «Фон і рамка», «Розмір». */
        private final JPanel selBar = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0)) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                // 16.12.2026 ~23:10: рамка заливкою кільця, а не лінією по краю: на екрані 125% лінія на getHeight() - 1
                // падала між фізичними пікселями і нижній край панелі виходив недомальованим
                java.awt.geom.RoundRectangle2D outer = new java.awt.geom.RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 14, 14);
                java.awt.geom.RoundRectangle2D inner = new java.awt.geom.RoundRectangle2D.Double(1.5, 1.5, getWidth() - 3, getHeight() - 3, 11, 11);
                java.awt.geom.Area ring = new java.awt.geom.Area(outer);
                ring.subtract(new java.awt.geom.Area(inner));
                g2.setColor(new Color(16, 18, 22, 235));
                g2.fill(inner);
                g2.setColor(new Color(0x8CE04A));
                g2.fill(ring);
                g2.dispose();
            }
        };
        private Object selBarFor;
        /** Вибрано правою кнопкою: лише її меню, без панелі вибраного. */
        private boolean quietSel;
        /**
         * Де стоїть смуга, якщо гравець її пересунув (зсув від лівого верхнього кута вікна лаунчера на екрані); null: сама
         * шукає вільне місце на сцені. 18.12.2026 (гаммер: «дозволь "редактор інтерфейсу" (вікно) виводити поза лаунчер,
         * бо в віконному режимі вона займає 1/3 інтерфейсу»): смуга живе у своєму вікні ({@link #barWin}), тож її можна
         * винести за межі лаунчера; рухається разом з лаунчером.
         */
        private Point barAt;
        private Point barGrab;
        /** Власне вікно смуги: без фокуса (клавіші лишаються в лаунчері), прозоре навколо заокругленої панелі. */
        private JWindow barWin;
        private final java.awt.event.ComponentAdapter followOwner = new java.awt.event.ComponentAdapter() {
            @Override
            public void componentMoved(java.awt.event.ComponentEvent e) {
                if (isShowing()) doLayout();
            }
        };

        private JWindow barWin() {
            Window owner = SwingUtilities.getWindowAncestor(this);
            if (owner == null) return null;
            if (barWin == null || barWin.getOwner() != owner) {
                if (barWin != null) {
                    barWin.getOwner().removeComponentListener(followOwner);
                    barWin.dispose();
                }
                barWin = new JWindow(owner);
                barWin.setFocusableWindowState(false);
                barWin.setType(Window.Type.UTILITY);
                barWin.getRootPane().putClientProperty("Window.shadow", Boolean.FALSE); // Mac рахує тінь прозорого вікна заново на кожен кадр
                boolean clear = owner.getGraphicsConfiguration().getDevice()
                        .isWindowTranslucencySupported(GraphicsDevice.WindowTranslucency.PERPIXEL_TRANSLUCENT);
                JPanel root = new JPanel(null);
                root.setOpaque(!clear);
                root.setBackground(new Color(20, 23, 30));
                if (clear) {
                    barWin.setBackground(new Color(0, 0, 0, 0));
                    barWin.getRootPane().setOpaque(false);
                    barWin.getRootPane().setBackground(new Color(0, 0, 0, 0)); // 25.12.2026: див. Toasts, куточки на Linux
                    root.setBackground(new Color(0, 0, 0, 0));
                }
                barWin.setContentPane(root);
                root.add(bar);
                owner.addComponentListener(followOwner);
            }
            return barWin;
        }

        /** Смугу на екран: x, y у координатах екрана, не далі його меж. */
        private void placeBarWin(int sx, int sy, int w, int h) {
            JWindow bw = barWin();
            if (bw == null) return;
            Rectangle scr = screenOf(bw.getOwner());
            sx = Math.max(scr.x, Math.min(scr.x + scr.width - w, sx));
            sy = Math.max(scr.y, Math.min(scr.y + scr.height - h, sy));
            // 22.12.2026 (гаммер: на Mac смуга «мерехтить доки ним водиш по екрану»): прозоре вікно перемальовувалось на кожен
            // рух миші (розкладка, repaint), і між очищенням і малюванням його було видно порожнім. Пересунути вікно
            // малювання не треба, тож лише нове місце; вміст малюється, коли змінився сам
            if (bw.getWidth() == w && bw.getHeight() == h && bar.getWidth() == w && bar.getHeight() == h && bar.isValid() && bw.isVisible()) {
                if (bw.getX() != sx || bw.getY() != sy) bw.setLocation(sx, sy);
                return;
            }
            Rectangle want = new Rectangle(sx, sy, w, h);
            if (!want.equals(bw.getBounds())) bw.setBounds(want);
            bar.setBounds(0, 0, w, h);
            bar.validate();
            if (!bw.isVisible() && isVisible() && isShowing()) bw.setVisible(true);
            bar.repaint();
        }

        /** Видима частина екрана (без панелі задач), на якому стоїть вікно. */
        private Rectangle screenOf(Window w) {
            GraphicsConfiguration gc = w.getGraphicsConfiguration();
            Rectangle b = gc.getBounds();
            Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
            return new Rectangle(b.x + in.left, b.y + in.top, b.width - in.left - in.right, b.height - in.top - in.bottom);
        }

        /** Смуга в координатах шару (для підказки біля миші, щоб не налазила); null: не видно. */
        private Rectangle barRect() {
            if (!bar.isShowing() || !isShowing()) return null;
            return SwingUtilities.convertRectangle(bar.getParent(), bar.getBounds(), this);
        }

        @Override
        public void setVisible(boolean v) {
            super.setVisible(v);
            if (!v && barWin != null) barWin.setVisible(false);
        }

        @Override
        public void removeNotify() {
            if (barWin != null) barWin.setVisible(false);
            super.removeNotify();
        }

        // крок назад і вперед: знімки розкладки (UiLayout.snapshot), перевіряються кожні 250 мс, поки нічого не тягнуть
        private final java.util.ArrayDeque<String> undo = new java.util.ArrayDeque<String>(), redo = new java.util.ArrayDeque<String>();
        private String shot;
        private final javax.swing.Timer ticker = new javax.swing.Timer(250, e -> tick());

        // перший показ: 0 «клікни кнопку», 1 «тягни і змінюй», 2 «збережи»; -1 нема
        private int tour = -1;
        private final JPanel tourBox = new JPanel(Mig.of("insets 10 12 10 12, gap 6, wrap 1", "[grow,fill]", "")) {
            @Override
            protected void paintComponent(Graphics g) {
                Graphics2D g2 = (Graphics2D) g.create();
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setColor(new Color(0xFFF07A));
                g2.fillRoundRect(0, 0, getWidth(), getHeight(), 14, 14);
                g2.dispose();
            }
        };
        private final JLabel tourText = new JLabel();
        private final JButton tourNext = new JButton(), tourSkip = new JButton();
        private static final String TOUR_PREF = "uiEditTourSeen";
        /** Де зараз миша (для підказки біля неї) і де намальовано попередню підказку. */
        private Point mouseAt;
        private Rectangle tipAt;

        /**
         * 18.12.2026 (гаммер: «інтерфейс редактора інтерфейсу треба теж в "дитячий стиль" переробити»): смуга у два
         * ряди, як вікна «Гри з другом»: угорі палітра, назва і «Зберегти», нижче інструменти з кольоровими іконками,
         * потім що робити зараз (з рукою) і клавіші, що діють саме зараз ({@link EditorKit.KeysLine}).
         */
        private void buildBar() {
            bar.removeAll();
            bar.setLayout(Mig.of("insets 10 14 10 14, gap 6, wrap 1, fillx", "[grow,fill]", ""));
            JPanel head = new JPanel(Mig.of("insets 0, gap 8", "[][pref!]12[]16:push[]8[]8[]", "[]"));
            head.setOpaque(false);
            JPanel row = new JPanel(Mig.of("insets 0, gap 4", "[][]14[][][][][]14:push[]", "[]"));
            row.setOpaque(false);
            for (JButton b : new JButton[]{undoB, redoB, addB, themeB, presetB, chromeB, shareB, helpB, modeB}) {
                LookUi.secondary(b);
                b.setFocusable(false);
            }
            EditorKit.withIcon(undoB, EditorKit.arrow(true, 18));
            EditorKit.withIcon(redoB, EditorKit.arrow(false, 18));
            EditorKit.withIcon(addB, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.STAR, 18));
            EditorKit.withIcon(themeB, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.PALETTE, 18));
            EditorKit.withIcon(presetB, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.HEART, 18));
            EditorKit.withIcon(chromeB, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.COMPUTER, 18));
            EditorKit.withIcon(shareB, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.SEND, 18));
            EditorKit.withIcon(helpB, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.CONFUSED, 18));
            EditorKit.withIcon(reset, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.BACK, 18));
            EditorKit.withIcon(cancel, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.ESC, 18));
            EditorKit.withIcon(save, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.CHECK, 18));
            undoB.addActionListener(e -> undo());
            redoB.addActionListener(e -> redo());
            addB.addActionListener(e -> drop(addB, this::addItems));
            themeB.addActionListener(e -> drop(themeB, this::themeItems));
            presetB.addActionListener(e -> drop(presetB, this::presetItems));
            modeB.addActionListener(e -> drop(modeB, this::modeItems));
            EditorKit.withIcon(modeB, EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.COMPUTER, 18));
            chromeB.addActionListener(e -> drop(chromeB, this::chromeItems));
            shareB.addActionListener(e -> drop(shareB, this::shareItems));
            helpB.addActionListener(e -> startTour());
            head.add(new JLabel(EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.PALETTE, 30)));
            title.setFont(Fonts.derive(title.getFont(), Font.BOLD, 17f));
            title.setBorder(BorderFactory.createEmptyBorder(0, 0, 0, 4)); // 18.12.2026: остання літера не обрізається
            head.add(title);
            head.add(modeB);
            for (JButton b : new JButton[]{reset, cancel, save}) head.add(b);
            for (JButton b : new JButton[]{undoB, redoB, addB, themeB, presetB, chromeB, shareB, helpB}) row.add(b);
            hintLine.setForeground(Color.WHITE);
            hintLine.setFont(Fonts.derive(hintLine.getFont(), Font.BOLD, 13.5f));
            hintLine.setIcon(EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.HAND, 22));
            hintLine.setIconTextGap(8);
            bar.add(head);
            bar.add(row);
            bar.add(hintLine, "wmin 0, gaptop 2");
            bar.add(keysLine, "wmin 0, growx");
            // смугу можна пересунути, взявши за порожнє місце
            MouseAdapter grab = new MouseAdapter() {
                @Override
                public void mousePressed(MouseEvent e) {
                    barGrab = e.getPoint();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (barGrab == null || !isShowing()) return;
                    Window owner = SwingUtilities.getWindowAncestor(EditLayer.this);
                    if (owner == null) return;
                    // 18.12.2026: на екрані, а не в межах сцени: смугу можна винести за лаунчер
                    Point p = e.getLocationOnScreen(), o = owner.getLocationOnScreen();
                    barAt = new Point(p.x - barGrab.x - o.x, p.y - barGrab.y - o.y);
                    placeBarWin(p.x - barGrab.x, p.y - barGrab.y, bar.getWidth(), bar.getHeight()); // розкладка всього шару не потрібна
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (barGrab != null && barAt != null) doLayout();
                    barGrab = null;
                }
            };
            bar.addMouseListener(grab);
            bar.addMouseMotionListener(grab);
            bar.setCursor(Cursor.getDefaultCursor()); // 18.12.2026: лише стрілка (гаммер)

            selBar.setOpaque(false);
            selBar.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));
            selBar.setVisible(false);
            add(selBar);

            tourBox.setOpaque(false);
            tourText.setForeground(new Color(0x1B1B1B));
            tourText.setFont(Fonts.derive(tourText.getFont(), Font.BOLD, 14f));
            JPanel tb = new JPanel(Mig.of("insets 0, gap 6", "push[][]", "[]"));
            tb.setOpaque(false);
            for (JButton b : new JButton[]{tourSkip, tourNext}) {
                b.setFocusable(false);
                tb.add(b);
            }
            LookUi.primary(tourNext);
            tourNext.addActionListener(e -> tourStep(tour + 1));
            tourSkip.addActionListener(e -> tourStep(3));
            tourBox.add(tourText, "wmin 0, w 300!");
            tourBox.add(tb);
            tourBox.setVisible(false);
            add(tourBox);
        }

        /** Смуга без підписів інструментів (лише іконки з підказкою), для якої ширини це вирішено. */
        private boolean compact;
        private int fitFor = -1;

        /**
         * 18.12.2026: з кольоровими іконками ряд інструментів ширший; у вузькому вікні він лишається з самими іконками
         * (підпис у підказці під мишею), щоб смуга не вилазила за сцену. Перераховується, лише коли змінилась ширина.
         */
        private boolean fitBar(int avail) {
            if (avail == fitFor) return false;
            fitFor = avail;
            setCompact(false);
            EditorKit.invalidateTree(bar);
            if (bar.getPreferredSize().width > avail) setCompact(true);
            return true;
        }

        /** Поля смуги ліворуч і праворуч плюс рука перед підказкою. */
        private static final int HINT_PAD = 14 + 14 + 22 + 8 + 42; // + поля, які HTML додає сам (проба: на 20-36 px ширше)

        private void setCompact(boolean on) {
            compact = on;
            barTexts();
            if (!on) return;
            for (JButton b : new JButton[]{undoB, redoB, addB, themeB, presetB, chromeB, shareB, reset, cancel}) {
                if (b.getToolTipText() == null || b == addB || b == themeB || b == chromeB || b == shareB || b == reset || b == cancel)
                    b.setToolTipText(b.getText());
                b.setText("");
            }
        }

        private void barTexts() {
            save.setText(tr("uiedit.save"));
            cancel.setText(tr("uiedit.cancel"));
            reset.setText(tr("uiedit.reset"));
            undoB.setText(tr("uiedit.bar.undo"));
            redoB.setText(tr("uiedit.bar.redo"));
            undoB.setToolTipText(tr("uiedit.undo"));
            redoB.setToolTipText(tr("uiedit.redo"));
            addB.setText(tr("uiedit.bar.add"));
            themeB.setText(tr("uiedit.bar.themes"));
            presetB.setText(tr("uiedit.bar.presets"));
            modeB.setText(tr(lookWin ? "uiedit.mode.win" : "uiedit.mode.full"));
            modeB.setToolTipText(tr("uiedit.mode.tip"));
            presetB.setToolTipText(tr("uiedit.preset.tip"));
            chromeB.setText(tr("uiedit.bar.chrome"));
            shareB.setText(tr("uiedit.bar.share"));
            helpB.setText("?");
            helpB.setToolTipText(tr("uiedit.bar.help"));
            tourNext.setText(tr("uiedit.tour.next"));
            tourSkip.setText(tr("uiedit.tour.skip"));
        }

        /** Підказка в смузі: що робити зараз. */
        private String hintNow() {
            if (!canScene()) return tr("uiedit.pickBuild");
            if (sel == null) return tr("uiedit.hint.none");
            if (sel == SPLASH) return tr("uiedit.hint.splash");
            if (sel instanceof Slot) return tr("uiedit.hint.button");
            return tr("uiedit.hint.picture");
        }

        // ---- 18.12.2026: клавіші, що діють саме зараз (гаммер: «треба десь рілтайм підказки писати про альт, коліщатко
        // миші і які в нас там ще гарячі клавіші є»; «підказки гарячих клавіш показувати коли вони актуальні»)

        private final EditorKit.KeysLine keysLine = new EditorKit.KeysLine();
        /** Alt тримають під час перетягування (світиться зеленим). */
        private boolean altDown;

        private boolean menuOpen() {
            return MenuSelectionManager.defaultManager().getSelectedPath().length > 0;
        }

        private EditorKit.Key key(String key, String what, boolean hot) {
            return new EditorKit.Key(key, tr(what), hot);
        }

        /** Що можна видалити клавішею Delete (як deleteSelected). */
        private boolean deletable(Object o) {
            return o instanceof UiLayout.Decor || o == LOGO || o == SPLASH || (o instanceof Slot && UiLayout.STICKER.equals(((Slot) o).id));
        }

        /** Під час перетягування: клавіші, що змінюють саме цей рух. */
        private List<EditorKit.Key> dragKeys() {
            List<EditorKit.Key> k = new ArrayList<EditorKit.Key>();
            if (("block".equals(dragKind) && dragSlot != null && dragSlot.drag != null) || ("label".equals(dragKind) && labelMoved))
                k.add(key("Alt", "uiedit.key.free", altDown));
            if ("hrot".equals(dragKind)) k.add(key("Shift", "uiedit.key.step", shiftDown));
            return k;
        }

        /** Що діє над тим, що під мишею (kind з kindAt). */
        private List<EditorKit.Key> hoverKeys(String kind, boolean selected) {
            List<EditorKit.Key> k = new ArrayList<EditorKit.Key>();
            if (kind == null) return k;
            String wheel = tr("uiedit.key.wheel"), turn = tr("uiedit.key.shiftWheel");
            switch (kind) {
                case "hrot":
                    k.add(key(tr("uiedit.key.shiftDrag"), "uiedit.key.step", false));
                    break;
                case "label":
                    k.add(key(wheel, "uiedit.key.textSize", false));
                    k.add(key(tr("uiedit.key.altDrag"), "uiedit.key.free", false));
                    break;
                case "block":
                    k.add(key(wheel, "uiedit.key.size", false));
                    k.add(key(turn, "uiedit.key.turn", false));
                    k.add(key(tr("uiedit.key.altDrag"), "uiedit.key.free", false));
                    k.add(key(tr("uiedit.key.dbl"), "uiedit.key.home", false));
                    k.add(key(tr("uiedit.key.right"), "uiedit.key.menu", false));
                    break;
                case "decor":
                    k.add(key(wheel, "uiedit.key.size", false));
                    k.add(key(turn, "uiedit.key.turn", false));
                    k.add(key(tr("uiedit.key.right"), "uiedit.key.menu", false));
                    break;
                case "splash":
                    k.add(key(wheel, "uiedit.key.size", false));
                    k.add(key(turn, "uiedit.key.turn", false));
                    k.add(key(tr("uiedit.key.dbl"), "uiedit.key.splashText", false));
                    break;
                case "logo":
                    k.add(key(wheel, "uiedit.key.size", false));
                    k.add(key(turn, "uiedit.key.turn", false));
                    k.add(key(tr("uiedit.key.right"), "uiedit.key.menu", false));
                    break;
                case "bg":
                    // 19.12.2026 (гаммер: «КОЛІЩАТКО розмір фону ПРАВА КНОПКА меню весь час бігає за стрілочкою. Це не
                    // заважає в окремих кнопках ... але на бекграунді мішає сильно»): над фоном біля миші нічого; ці
                    // клавіші й так є в постійному переліку під смугою редактора
                    break;
                default:
                    break;
            }
            return k;
        }

        /** Вид вибраного, як його бачить kindAt (для рядка клавіш, коли миша не над ним). */
        private String selKind() {
            if (sel instanceof Slot) return "block";
            if (sel instanceof UiLayout.Decor) return "decor";
            if (sel == LOGO) return "logo";
            if (sel == SPLASH) return "splash";
            return null;
        }

        /** Рядок у смузі: усі гарячі клавіші редактора, завжди однаково. */
        private List<EditorKit.Key> barKeys() {
            // 18.12.2026 (гаммер: «Вони динамічно з'являються коли я навожусь на інші елементи, де гарячі клавіші інші...
            // Актуальну підказку показувати як і зараз, під курсором, а під вікном "редактор інтерфейсу" просто писати,
            // які взагалі гарячі клавіші існують»): у смузі завжди той самий повний перелік, він не стежить ні за мишею,
            // ні за вибраним, ні за меню. Лише клавіша, яку зараз тримають під час руху (Alt, Shift), світиться зеленим.
            List<EditorKit.Key> k = new ArrayList<EditorKit.Key>();
            if (!canScene()) return k;
            boolean block = dragKind != null && !"hrot".equals(dragKind);
            k.add(key(tr("uiedit.key.wheel"), "uiedit.key.size", false));
            k.add(key(tr("uiedit.key.shiftWheel"), "uiedit.key.turn", false));
            k.add(key(tr("uiedit.key.altDrag"), "uiedit.key.free", block && altDown));
            k.add(key(tr("uiedit.key.shiftDragRot"), "uiedit.key.stepRot", "hrot".equals(dragKind) && shiftDown));
            k.add(key(tr("uiedit.key.dbl"), "uiedit.key.home", false));
            k.add(key(tr("uiedit.key.right"), "uiedit.key.menu", false));
            // 18.12.2026 (гаммер: «Delete і Esc з підказок прибери - бо там перегружено і так»)
            k.add(key("Ctrl + Z / Ctrl + Y", "uiedit.key.undoRedo", false));
            return k;
        }

        /** Біля миші: під час руху клавіші цього руху, інакше дві перші підказки над тим, що під мишею. */
        private List<EditorKit.Key> mouseKeys() {
            if (tour >= 0 || menuOpen()) return java.util.Collections.emptyList();
            if (dragKind != null) return dragKeys();
            List<EditorKit.Key> k = hoverKeys(hoverKind, sel != null);
            return k.size() > 2 ? k.subList(0, 2) : k;
        }

        /** Рядок завжди займає своє місце (смуга не стрибає по висоті), міняється лише вміст. */
        private void updateKeys() {
            keysLine.set(barKeys());
        }

        /** Меню редактора: поки воно відкрите, рядок клавіш каже «Esc: закрити меню». */
        private void showMenu(JPopupMenu m, Component at, int x, int y) {
            EditorKit.styleMenu(m, this::menuIcon);
            m.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
                    SwingUtilities.invokeLater(EditLayer.this::updateKeys);
                }

                @Override
                public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                    SwingUtilities.invokeLater(EditLayer.this::updateKeys);
                }

                @Override
                public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
                }
            });
            m.show(at, x, y);
        }

        private void drop(final JComponent anchor, java.util.function.Consumer<JPopupMenu> fill) {
            // 16.12.2026 (гаммер: «Другий клік на будь-яку з цих кнопок має відміняти клік, а він "клікає" знову»):
            // натиск миші спершу закриває відкрите меню, а потім кнопка відкривала його ще раз
            // 20.12.2026 (повторний тест гаммера: «Логотип збірки», «Колір», «Розмір» закривали і відразу знову відкривали
            // меню, «Прапори раз через раз»): 350 мс рахувались до дії кнопки, а вона приходить на відпусканні, тож
            // неквапливий клік (миша натиснута ~0,4 с) відкривав меню наново. Тепер важить, чи меню закрилось саме цим
            // натисканням (час натискання кнопки поруч з часом закриття), скільки б кнопку не тримали.
            // 20.12.2026 (гаммер після 1.46.1: «лкм досі робить цю помилку»): без часу, як у JComboBox (dialog.Emoji):
            // натискання на кнопку не закриває її відкрите меню, а дія кнопки закриває його сама
            final AbstractButton ab = anchor instanceof AbstractButton ? (AbstractButton) anchor : null;
            if (ab != null) {
                com.gummer.launcher.dialog.Emoji.toggleable(ab);
                if (com.gummer.launcher.dialog.Emoji.skipToggle(ab)) return;
            }
            JPopupMenu m = new JPopupMenu();
            fill.accept(m);
            if (m.getComponentCount() == 0) return;
            if (ab != null) com.gummer.launcher.dialog.Emoji.watch(ab, m);
            showMenu(m, anchor, 0, anchor.getHeight());
        }

        // ---- «Додати»

        private void addItems(JPopupMenu m) {
            JMenuItem pic = new JMenuItem(tr("uiedit.add.picture"));
            pic.setEnabled(canScene());
            pic.addActionListener(e -> addPicture());
            m.add(pic);
            String lock = canScene() ? host.artLock() : null;
            for (int kind : new int[]{ART_BG, ART_LOGO, ART_ICON}) {
                JMenu sub = new JMenu(tr(kind == ART_BG ? "uiedit.art.background" : kind == ART_LOGO ? "uiedit.art.logo" : "uiedit.art.icon"));
                sub.setEnabled(canScene() && (kind == ART_LOGO ? scenery != null : host.artInstance() != null));
                sub.setToolTipText(lock);
                artItems(sub, kind);
                m.add(sub);
            }
            m.addSeparator();
            m.add(restoreMenu());
        }

        // ---- «Теми»: готовий вигляд одним кліком (кнопки, підписи, меню і смуга; місця, свої іконки і розмір лишаються)

        // ---- 16.12.2026 ~22:15 «Пресети» (гаммер: «дай гравцям створювати власні пресети для збірок»): увесь вигляд
        // збірки з назвою (місця, кнопки, картинки, текст, логотип і фон на сцені), ставиться будь-якій збірці

        private void presetItems(JPopupMenu m) {
            String build = host.build();
            JMenuItem save = new JMenuItem(tr("uiedit.preset.save"));
            save.setEnabled(build != null);
            save.addActionListener(e -> savePreset());
            m.add(save);
            // 22.12.2026 (гаммер: «потрібна кнопка "застосувати цей інтерфейс до всіх збірок"»)
            final com.skcraft.launcher.Instance mine = ownBuild();
            JMenuItem every = new JMenuItem(tr("uiedit.all.menu"));
            every.setEnabled(com.gummer.launcher.dialog.LookSpread.possible(mine));
            every.addActionListener(e -> {
                Boolean back = com.gummer.launcher.dialog.LookSpread.ask(stack, mine);
                if (back == null) return;
                finish(true); // застосовується те, що видно зараз
                com.gummer.launcher.dialog.LookSpread.run(mine, back, null);
            });
            m.add(every);
            if (UiLayout.canUnspread()) {
                JMenuItem was = new JMenuItem(tr("uiedit.all.undo"));
                was.addActionListener(e -> {
                    if (JOptionPane.showConfirmDialog(stack, tr("uiedit.all.undoAsk"), tr("uiedit.all.title"),
                            JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
                    finish(false);
                    com.gummer.launcher.dialog.LookSpread.undo();
                });
                m.add(was);
            }
            // 22.12.2026 (гаммер: «Редактор інтерфейсу - Пресети - постав лінк на каталог пресетів в Спільноті»)
            if (com.gummer.launcher.dialog.CommunityDock.present()) {
                JMenuItem hub = new JMenuItem(tr("uiedit.preset.hub"));
                hub.setIcon(EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.GLOBE, 18));
                hub.addActionListener(e -> {
                    askClose(); // чужий інтерфейс встановлюється лише з закритим редактором
                    if (!editing) com.gummer.launcher.dialog.CommunityDock.openLooks();
                });
                m.add(hub);
            }
            List<String> names = UiLayout.presets(lookId);
            m.addSeparator();
            if (names.isEmpty()) {
                JMenuItem none = new JMenuItem(tr("uiedit.preset.none"));
                none.setEnabled(false);
                m.add(none);
                return;
            }
            for (final String n : names) {
                JMenuItem it = new JMenuItem(tr("uiedit.preset.use", n));
                it.setEnabled(build != null);
                it.addActionListener(e -> usePreset(n));
                m.add(it);
            }
            m.addSeparator();
            JMenu del = new JMenu(tr("uiedit.preset.delete"));
            for (final String n : names) item(del, n, () -> deletePreset(n));
            m.add(del);
        }

        private void savePreset() {
            String build = host.build();
            if (build == null) return;
            keepScene();
            Object in = JOptionPane.showInputDialog(stack, tr("uiedit.preset.ask", UiLayout.PRESET_NAME_MAX), tr("uiedit.bar.presets"),
                    JOptionPane.PLAIN_MESSAGE, null, null, build);
            if (in == null) return;
            String name = UiLayout.presetName(in.toString());
            if (name == null) return;
            if (UiLayout.presets(lookId).contains(name) && JOptionPane.showConfirmDialog(stack, tr("uiedit.preset.replace", name),
                    tr("uiedit.bar.presets"), JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
            if (!UiLayout.savePreset(lookId, name, stamp(draft.copy()), build)) {
                JOptionPane.showMessageDialog(stack, tr("uiedit.preset.tooMany", UiLayout.PRESETS_MAX), tr("uiedit.bar.presets"), JOptionPane.WARNING_MESSAGE);
                return;
            }
            hintLine.setText(tr("uiedit.preset.saved", name));
        }

        /** Пресет на цю збірку (як чужий вигляд: «Назад» повертає, до «Зберегти» нічого не пишеться). */
        private void usePreset(String name) {
            UiLayout.Look l = UiLayout.loadPreset(lookId, name, host.build());
            if (l == null) return;
            takeLook(l);
            hintLine.setText(tr("uiedit.preset.used", name));
        }

        private void deletePreset(String name) {
            if (JOptionPane.showConfirmDialog(stack, tr("uiedit.preset.deleteAsk", name), tr("uiedit.bar.presets"),
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
            UiLayout.deletePreset(lookId, name);
        }

        private void themeItems(JPopupMenu m) {
            for (String id : new String[]{"neon", "minimal", "pixel", "dark", "plain"}) item(m, tr("uiedit.theme." + id), () -> applyTheme(id));
            // 18.12.2026: меню в дитячому вигляді, у кожної теми свій кольоровий значок
            int[] colors = {0xFF2BD6, 0xECEFF4, 0x5B8C32, 0x111111, 0x5A6272};
            for (int i = 0; i < m.getComponentCount() && i < colors.length; i++)
                if (m.getComponent(i) instanceof JMenuItem) ((JMenuItem) m.getComponent(i)).setIcon(swatch(colors[i]));
        }

        private void applyTheme(String id) {
            int[] neon = {0x00E5FF, 0xFF2BD6, 0x76FF03, 0xFFEA00, 0x7C4DFF};
            int[] pixel = {0x5D8C3E, 0x8B5A2B, 0x6B6B6B};
            int i = 0;
            for (Slot s : slots) {
                if (!s.block.isVisible() || draft.removed.contains(s.id)) continue;
                com.gummer.launcher.swing.UiFace f = faceOf(s);
                if (f == null) continue; // акаунт, скіни, мови, «Користувачів» без вигляду кнопок
                own(s);
                UiLayout.Style st = draft.style(s.id);
                switch (id) {
                    case "neon":
                        st = st.withColor(neon[i % neon.length]).withNoBack(false).withNoFrame(false).withTextColor(0xFFFFFF).withFont("bold");
                        break;
                    case "minimal":
                        st = st.withColor(-1).withNoBack(true).withNoFrame(true).withTextColor(0xFFFFFF).withFont("light");
                        break;
                    case "pixel":
                        st = st.withColor(pixel[i % pixel.length]).withNoBack(false).withNoFrame(false).withTextColor(0xFFFFFF).withFont("minecraft");
                        break;
                    case "dark":
                        st = st.withColor(0x1F2329).withNoBack(false).withNoFrame(false).withTextColor(0xE6E6E6).withFont(null);
                        break;
                    default:
                        st = st.withColor(-1).withNoBack(false).withNoFrame(false).withTextColor(-1).withFont(null);
                }
                draft.setStyle(s.id, st);
                i++;
            }
            switch (id) {
                case "neon":
                    setChrome(0x14001F, 70, 0x14001F, 85);
                    break;
                case "minimal":
                    setChrome(-1, 25, -1, 40);
                    break;
                case "pixel":
                    setChrome(0x2B1D0E, 75, 0x2B1D0E, 85);
                    break;
                case "dark":
                    setChrome(0x101214, 90, 0x101214, 90);
                    break;
                default:
                    setChrome(-1, -1, -1, -1);
            }
            styled();
        }

        // ---- «Меню і смуга»: колір і непрозорість бокового меню та смуги з кнопками внизу

        private void setChrome(int sc, int sa, int bc, int ba) {
            draft.sideColor = sc;
            draft.sideAlpha = UiLayout.percent(sa);
            draft.barColor = bc;
            draft.barAlpha = UiLayout.percent(ba);
            chromeChanged();
        }

        private void chromeChanged() {
            Window w = SwingUtilities.getWindowAncestor(stack);
            if (w != null) w.repaint();
            refresh();
        }

        private void chromeItems(JPopupMenu m) {
            for (final boolean side : new boolean[]{true, false}) {
                JMenu c = new JMenu(tr(side ? "uiedit.chrome.sideColor" : "uiedit.chrome.barColor"));
                colorItems(c, side ? draft.sideColor : draft.barColor, rgb -> {
                    if (side) draft.sideColor = rgb;
                    else draft.barColor = rgb;
                    // 19.12.2026 (тест 1.46, 54, гаммер: «коли я вперше оберу ... колір, меню та смуга стануть повністю
                    // прозорими, і я не побачу колір доти, доки не налаштую прозорість»): без своєї непрозорості
                    // бралась прозорість вигляду, а в Liquid Glass меню прозоре; перший колір одразу з 75 %
                    if (side && draft.sideAlpha < 0) draft.sideAlpha = 75;
                    if (!side && draft.barAlpha < 0) draft.barAlpha = 75;
                    chromeChanged();
                });
                m.add(c);
                JMenu a = new JMenu(tr(side ? "uiedit.chrome.sideAlpha" : "uiedit.chrome.barAlpha"));
                int now = side ? draft.sideAlpha : draft.barAlpha;
                for (int v : new int[]{0, 25, 50, 75, 100}) {
                    JCheckBoxMenuItem it = stayCheck(v + " %", now == v);
                    it.addActionListener(e -> {
                        if (side) draft.sideAlpha = v;
                        else draft.barAlpha = v;
                        // меню лишається відкритим: галочка лише на вибраному
                        for (Component k : a.getMenuComponents())
                            if (k instanceof JCheckBoxMenuItem) ((JCheckBoxMenuItem) k).setSelected(k == it);
                        chromeChanged();
                    });
                    a.add(it);
                }
                if (now >= 0) {
                    a.addSeparator();
                    item(a, tr("uiedit.chrome.alphaNone"), () -> {
                        if (side) draft.sideAlpha = -1;
                        else draft.barAlpha = -1;
                        chromeChanged();
                    });
                }
                m.add(a);
                if (side) m.addSeparator();
            }
            if (!draft.plainChrome()) {
                m.addSeparator();
                item(m, tr("uiedit.chrome.reset"), () -> setChrome(-1, -1, -1, -1));
            }
        }

        /** Кольори: зразки, свій, без свого (current: зараз, -1 немає). */
        private void colorItems(JComponent m, int current, java.util.function.IntConsumer set) {
            for (int rgb : SWATCHES) {
                JMenuItem it = stayItem(UiLayout.colorText(rgb), swatch(rgb));
                it.addActionListener(e -> set.accept(rgb));
                m.add(it);
            }
            JMenuItem white = stayItem("#FFFFFF", swatch(0xFFFFFF));
            white.addActionListener(e -> set.accept(0xFFFFFF));
            m.add(white);
            if (m instanceof JMenu) ((JMenu) m).addSeparator();
            else ((JPopupMenu) m).addSeparator();
            JMenuItem own = new JMenuItem(tr("uiedit.menu.colorOwn"));
            own.addActionListener(e -> {
                Color c = JColorChooser.showDialog(stack, tr("uiedit.colorTitle"), new Color(current >= 0 ? current : 0x1E88E5));
                if (c != null) set.accept(c.getRGB() & 0xFFFFFF);
            });
            m.add(own);
            if (current >= 0) item(m, tr("uiedit.menu.colorNone"), () -> set.accept(-1));
        }

        // ---- «Поділитися»: код для друга (без своїх картинок) або файл вигляду (з ними)

        private void shareItems(JPopupMenu m) {
            item(m, tr("uiedit.share.copy"), this::copyCode);
            item(m, tr("uiedit.share.paste"), this::pasteCode);
            m.addSeparator();
            item(m, tr("uiedit.share.save"), this::saveLookFile);
            item(m, tr("uiedit.share.open"), this::openLookFile);
            m.addSeparator();
            item(m, tr("community.pub.toCommunity"), this::toCommunity);
        }

        /** 22.12.2026: публікується збережений вигляд, тож редактор спершу зберігає і закривається. */
        private void toCommunity() {
            if (dirty() && JOptionPane.showConfirmDialog(stack, tr("uiedit.share.saveFirst"), tr("community.pub.toCommunity"),
                    JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.OK_OPTION) return;
            finish(true);
            SwingUtilities.invokeLater(com.gummer.launcher.dialog.CommunityDock::shareLook);
        }

        private void copyCode() {
            keepScene();
            String code = UiLayout.shareCode(stamp(draft.copy()), host.build());
            Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(code), null);
            boolean pics = !draft.decor.isEmpty();
            for (UiLayout.Style st : draft.styles.values()) pics |= st.img != null;
            JOptionPane.showMessageDialog(stack, tr(pics ? "uiedit.share.copiedNoPics" : "uiedit.share.copied"), tr("uiedit.bar.share"), JOptionPane.INFORMATION_MESSAGE);
        }

        private void pasteCode() {
            String clip = null;
            try {
                Object o = Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);
                if (o instanceof String && ((String) o).contains(UiLayout.SHARE_PREFIX)) clip = (String) o;
            } catch (Exception ignored) {
                // у буфері не текст
            }
            Object in = JOptionPane.showInputDialog(stack, tr("uiedit.share.pasteAsk"), tr("uiedit.bar.share"), JOptionPane.PLAIN_MESSAGE, null, null, clip);
            if (in == null) return;
            UiLayout.Look l = UiLayout.fromShareCode(in.toString(), host.build());
            if (l == null) {
                JOptionPane.showMessageDialog(stack, tr("uiedit.share.bad"), tr("uiedit.bar.share"), JOptionPane.WARNING_MESSAGE);
                return;
            }
            takeLook(l);
        }

        /** Чужий вигляд замість свого: сцени, тексти і картинки інших збірок лишаються свої; «Назад» повертає. */
        /**
         * 18.12.2026 (гаммер, тест (5), сценарій 55: «змінив в пресеті тільки кольори, переніс на іншу збірку, і він
         * поїбав кнопки. Моди стала вправо, а запуск над нею»): колір і тема виносять кнопку на сцену, тож пресет несе
         * місця всіх кнопок хотбара тієї збірки, де його зберегли. Кнопка, якої там не було (тут «Моди»), лишалась у
         * хотбарі сама і налазила на «Запуск». Тепер вона стає поруч зі своїм сусідом по хотбару з пресету, а кнопки
         * правіше в тому ж ряду посуваються на її ширину.
         */
        private void fillGaps(UiLayout.Look l) {
            Rectangle area = host.area(stack);
            if (area == null || area.isEmpty() || l.blocks.isEmpty()) return;
            int gap0 = com.formdev.flatlaf.util.UIScale.scale(6);
            for (Slot s : slots) {
                Container home = homeOf(s);
                if (l.blocks.containsKey(s.id) || home == null || !s.block.isVisible()) continue;
                // 22.12.2026: у Класиці й Бібліотеці акаунт, скіни та мова в одному ряду з «Налаштуваннями», і чужий
                // інтерфейс зі «Спільноти» виносив їх на середину сцени; їхнє місце вгорі
                if (l.from != null && !l.from.equals(lookId) && !UiLayout.isTile(s.id)) continue;
                List<Slot> row = new ArrayList<Slot>();
                for (Slot o : slots) if (homeOf(o) == home && o.block.isVisible()) row.add(o);
                row.sort((a, b) -> Integer.compare(orderOf(a), orderOf(b)));
                int at = row.indexOf(s);
                Slot left = null, right = null;
                for (int i = at - 1; i >= 0 && left == null; i--) if (l.blocks.containsKey(row.get(i).id)) left = row.get(i);
                for (int i = at + 1; i < row.size() && right == null; i++) if (l.blocks.containsKey(row.get(i).id)) right = row.get(i);
                Slot n = left != null ? left : right;
                if (n == null) continue;
                Dimension ds = sizeIn(l, s), dn = sizeIn(l, n);
                if (ds == null || dn == null) continue;
                UiLayout.Spot sn = l.blocks.get(n.id);
                Rectangle rn = UiLayout.place(sn, dn, area, host.zoomOf(n.id));
                // зазор як між сусідами в пресеті (найближчий блок тієї ж панелі в тому ж ряду), інакше звичайний
                int gap = gap0;
                Rectangle best = null;
                for (Slot o : row) {
                    if (o == n || !l.blocks.containsKey(o.id)) continue;
                    Dimension d = sizeIn(l, o);
                    if (d == null) continue;
                    Rectangle r = UiLayout.place(l.blocks.get(o.id), d, area, host.zoomOf(o.id));
                    if (r.y >= rn.y + rn.height || rn.y >= r.y + r.height) continue;
                    int g = left != null ? r.x - (rn.x + rn.width) : rn.x - (r.x + r.width);
                    if (g >= 0 && (best == null || g < gap)) {
                        best = r;
                        gap = g;
                    }
                }
                gap = Math.min(Math.max(gap, 0), gap0 * 4);
                int y = rn.y + rn.height - ds.height;
                Rectangle rs = left != null ? new Rectangle(rn.x + rn.width + gap, y, ds.width, ds.height)
                        : new Rectangle(rn.x - gap - ds.width, y, ds.width, ds.height);
                // кнопки тієї ж панелі в тому ж ряду з того боку посуваються
                int shift = ds.width + gap;
                for (Slot o : row) {
                    if (o == n || o == s || !l.blocks.containsKey(o.id)) continue;
                    Dimension d = sizeIn(l, o);
                    if (d == null) continue;
                    UiLayout.Spot so = l.blocks.get(o.id);
                    Rectangle r = UiLayout.place(so, d, area, host.zoomOf(o.id));
                    if (r.y >= rn.y + rn.height || rn.y >= r.y + r.height) continue;
                    boolean beyond = left != null ? r.x >= rn.x + rn.width - 1 : r.x + r.width <= rn.x + 1;
                    if (!beyond) continue;
                    r.translate(left != null ? shift : -shift, 0);
                    l.blocks.put(o.id, UiLayout.spotOf(r, area, host.zoomOf(o.id), so.ax, so.ay));
                }
                l.blocks.put(s.id, UiLayout.spotLike(rs, sn, area, host.zoomOf(s.id)));
            }
        }

        /** Рідна панель кнопки (де вона зараз або звідки її винесли), або null. */
        private Container homeOf(Slot s) {
            Container p = s.block.getParent();
            return p != null && p != overlay ? p : s.home;
        }

        /** Порядок кнопки в рідній панелі (винесену там тримає заглушка). */
        private int orderOf(Slot s) {
            Container p = s.block.getParent();
            return p != null && p != overlay ? p.getComponentZOrder(s.block) : s.index;
        }

        /** Розмір кнопки зі стилем вигляду l (як natural, але для чужого вигляду). */
        private Dimension sizeIn(UiLayout.Look l, Slot s) {
            Dimension d = plainSize(l, s);
            if (d == null) return null;
            UiLayout.Style st = l.style(s.id);
            if (st.plainBox() || faceOf(s) == null) return d;
            return new Dimension(Math.max(8, (int) Math.round(d.width * st.w)), Math.max(8, (int) Math.round(d.height * st.h)));
        }

        private void takeLook(UiLayout.Look l) {
            keepScene();
            l.side = draft.side; // бокове меню одне на все вікно, чужий вигляд і пресет його не міняють
            String build = host.build();
            for (Map.Entry<String, double[]> e : draft.scenes.entrySet()) if (!e.getKey().equals(build)) l.scenes.put(e.getKey(), e.getValue().clone());
            for (Map.Entry<String, String> e : draft.texts.entrySet()) if (!e.getKey().equals(build)) l.texts.put(e.getKey(), e.getValue());
            for (UiLayout.Decor d : draft.decor) if (d.build != null && !d.build.equals(build)) l.decor.add(d.copy());
            fillGaps(l);
            // 16.12.2026 ~22:15: те, що було, стає кроком назад (showLook лише запам'ятовує нове)
            checkpoint();
            if (shot != null) {
                undo.push(shot);
                redo.clear();
            }
            showLook(UiLayout.snapshot(l));
        }

        private static final String LOOK_EXT = "gclook";
        /** Межі файлу вигляду: картинка до 15 МБ, усе до 60 МБ, не більше 64 записів. */
        private static final long LOOK_PIC_MAX = 15L << 20, LOOK_ALL_MAX = 60L << 20;

        private void saveLookFile() {
            keepScene();
            // 19.12.2026 (тест 1.46, 56, гаммер: «дуже довге відкриття провідника ... встав туди звичайний провідник»):
            // системне вікно Провідника, як в інших місцях лаунчера, замість JFileChooser у вигляді Windows 95
            File out = new com.gummer.launcher.swing.NativeFileDialog(stack).title(tr("uiedit.share.save").replace("...", ""))
                    .fileName(tr("uiedit.share.fileName") + "." + LOOK_EXT).filter(tr("uiedit.share.fileType"), LOOK_EXT).saveFile();
            if (out == null) return;
            if (!out.getName().toLowerCase(java.util.Locale.ROOT).endsWith("." + LOOK_EXT)) out = new File(out.getParentFile(), out.getName() + "." + LOOK_EXT);
            com.fasterxml.jackson.databind.node.ObjectNode json = UiLayout.shareJson(stamp(draft.copy()), host.build(), true);
            java.util.Set<String> pics = new java.util.LinkedHashSet<String>();
            for (UiLayout.Style st : draft.styles.values()) if (st.img != null) pics.add(st.img);
            for (UiLayout.Decor d : draft.decor) if (d.build == null || d.build.equals(host.build())) pics.add(d.file);
            try (java.util.zip.ZipOutputStream z = new java.util.zip.ZipOutputStream(new java.io.FileOutputStream(out))) {
                z.putNextEntry(new java.util.zip.ZipEntry("look.json"));
                z.write(json.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                z.closeEntry();
                for (String name : pics) {
                    File f = new File(UiLayout.imageDir(), name);
                    if (!f.isFile()) continue;
                    z.putNextEntry(new java.util.zip.ZipEntry("img/" + name));
                    java.nio.file.Files.copy(f.toPath(), z);
                    z.closeEntry();
                }
                JOptionPane.showMessageDialog(stack, tr("uiedit.share.saved"), tr("uiedit.bar.share"), JOptionPane.INFORMATION_MESSAGE);
            } catch (IOException e) {
                JOptionPane.showMessageDialog(stack, tr("uiedit.share.fileFailed") + "\n" + e.getMessage(), tr("uiedit.bar.share"), JOptionPane.WARNING_MESSAGE);
            }
        }

        private void openLookFile() {
            File picked = new com.gummer.launcher.swing.NativeFileDialog(stack).title(tr("uiedit.share.open").replace("...", ""))
                    .filter(tr("uiedit.share.fileType"), LOOK_EXT).openFile(); // системне вікно Провідника (56)
            if (picked == null) return;
            String json = null;
            Map<String, String> names = new java.util.HashMap<String, String>();
            long all = 0;
            int count = 0;
            try (java.util.zip.ZipInputStream z = new java.util.zip.ZipInputStream(new java.io.FileInputStream(picked))) {
                java.util.zip.ZipEntry e;
                while ((e = z.getNextEntry()) != null && ++count <= 64) {
                    String n = e.getName();
                    long max = "look.json".equals(n) ? UiLayout.SHARE_MAX : LOOK_PIC_MAX;
                    byte[] data = readMax(z, max);
                    if (data == null) continue; // завеликий запис: пропустити
                    all += data.length;
                    if (all > LOOK_ALL_MAX) break;
                    if ("look.json".equals(n)) {
                        json = new String(data, java.nio.charset.StandardCharsets.UTF_8);
                    } else if (n.startsWith("img/") && UiLayout.imageName(n.substring(4))) {
                        // лише справжня картинка, переписана заново в PNG під новою назвою в теці картинок; анімація як є
                        if (data.length <= MovingImage.FILE_MAX && MovingImage.animated(data)) {
                            File f = newImageFile(".gif");
                            com.gummer.launcher.manage.InstanceArt.writeMoving(data, f);
                            names.put(n.substring(4), f.getName());
                            continue;
                        }
                        BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(data));
                        if (img == null) continue;
                        File f = newImageFile();
                        javax.imageio.ImageIO.write(img, "png", f);
                        names.put(n.substring(4), f.getName());
                    }
                }
            } catch (IOException ex) {
                json = null;
            }
            UiLayout.Look l = json == null ? null : UiLayout.fromShareJson(json, host.build());
            if (l == null) {
                JOptionPane.showMessageDialog(stack, tr("uiedit.share.badFile"), tr("uiedit.bar.share"), JOptionPane.WARNING_MESSAGE);
                return;
            }
            for (Map.Entry<String, UiLayout.Style> e : new ArrayList<Map.Entry<String, UiLayout.Style>>(l.styles.entrySet())) {
                String img = e.getValue().img;
                if (img != null) l.setStyle(e.getKey(), e.getValue().withImage(names.get(img)));
            }
            for (java.util.Iterator<UiLayout.Decor> it = l.decor.iterator(); it.hasNext(); ) {
                UiLayout.Decor d = it.next();
                String n = names.get(d.file);
                if (n == null) it.remove();
                else d.file = n;
            }
            takeLook(l);
        }

        private byte[] readMax(java.io.InputStream in, long max) throws IOException {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > max) return null;
            }
            return bo.toByteArray();
        }

        // ---- крок назад і вперед

        /** 16.12.2026 ~22:15: інша збірка під час редагування (свій вигляд): кроки назад були про попередню. */
        void buildSwitched() {
            sel = null;
            selBarFor = null;
            startHistory();
        }

        /** 18.12.2026: вікно розгорнули чи повернули під час редагування: тепер вигляд іншого режиму. */
        void modeSwitched() {
            // 18.12.2026 (гаммер, знімок: у вікні смуга обрізана справа): barTexts повертав підписи стиснутій смузі,
            // а fitBar не перераховував, бо ширина та сама. Тепер стиснена чи повна вирішується заново
            fitFor = -1;
            barTexts();
            doLayout();
            hintLine.setText(tr(lookWin ? "uiedit.mode.nowWin" : "uiedit.mode.nowFull"));
        }

        /** Меню режиму: що це, взяти вигляд з іншого режиму, перенести цей в інший. */
        private void modeItems(JPopupMenu m) {
            String build = host.build();
            JMenuItem info = new JMenuItem(tr(lookWin ? "uiedit.mode.nowWin" : "uiedit.mode.nowFull"));
            info.setEnabled(false);
            m.add(info);
            m.addSeparator();
            JMenuItem take = new JMenuItem(tr(lookWin ? "uiedit.mode.fromFull" : "uiedit.mode.fromWin"));
            take.setEnabled(build != null && canScene());
            take.addActionListener(e -> {
                UiLayout.Look l = otherLook(build);
                if (l == null) {
                    hintLine.setText(tr("uiedit.mode.none"));
                    return;
                }
                l.side = draft.side;
                takeLook(l);
                hintLine.setText(tr("uiedit.mode.took"));
            });
            m.add(take);
            JMenuItem send = new JMenuItem(tr(lookWin ? "uiedit.mode.toFull" : "uiedit.mode.toWin"));
            send.setEnabled(build != null && canScene());
            send.addActionListener(e -> sendToOther(build));
            m.add(send);
            // 18.12.2026 (гаммер: «галочка в самому низу»)
            m.addSeparator();
            JCheckBoxMenuItem sync = new JCheckBoxMenuItem(tr("uiedit.mode.sync"), syncModes());
            sync.setToolTipText(tr("uiedit.mode.syncTip"));
            sync.addActionListener(e -> {
                com.gummer.launcher.prefs.LauncherPrefs.set(SYNC_PREF, sync.isSelected());
                hintLine.setText(tr(sync.isSelected() ? "uiedit.mode.syncOn" : "uiedit.mode.syncOff"));
            });
            m.add(sync);
        }

        /** Цей вигляд (разом з незбереженим) іде в інший режим одразу; сам цей режим пишеться лише по «Зберегти». */
        private void sendToOther(String build) {
            if (build == null) return;
            if (JOptionPane.showConfirmDialog(stack, tr(lookWin ? "uiedit.mode.sendAskFull" : "uiedit.mode.sendAskWin"), tr("uiedit.title"),
                    JOptionPane.YES_NO_OPTION, JOptionPane.QUESTION_MESSAGE) != JOptionPane.YES_OPTION) return;
            keepScene();
            UiLayout.Look l = stamp(UiLayout.transfer(draft, !lookWin, fullShare()));
            UiLayout.Look[] o = others.get(okey(build, !lookWin));
            l.side = o != null ? o[1].side : UiLayout.load(UiLayout.modeLook(lookId, !lookWin), build).side;
            others.remove(okey(build, !lookWin));
            UiLayout.save(UiLayout.modeLook(lookId, !lookWin), build, l);
            hintLine.setText(tr(lookWin ? "uiedit.mode.sentFull" : "uiedit.mode.sentWin"));
        }

        private void startHistory() {
            undo.clear();
            redo.clear();
            shot = UiLayout.snapshot(draft);
            ticker.start();
            historyButtons();
        }

        private void tick() {
            if (!editing) {
                ticker.stop();
                return;
            }
            if (dragKind == null && barGrab == null) checkpoint();
            placeSel();
        }

        private void checkpoint() {
            String now = UiLayout.snapshot(draft);
            if (now.equals(shot)) return;
            if (shot != null) undo.push(shot);
            while (undo.size() > 100) undo.removeLast();
            redo.clear();
            shot = now;
            historyButtons();
            if (tour == 1) tourStep(2); // перший показ: щось змінили, далі «Зберегти»
        }

        private void undo() {
            checkpoint();
            if (undo.isEmpty()) return;
            redo.push(shot);
            showLook(undo.pop());
        }

        private void redo() {
            if (redo.isEmpty()) return;
            undo.push(shot);
            showLook(redo.pop());
        }

        /** Показати розкладку зі знімка (крок назад, тема, чужий вигляд). Свої фон, логотип та іконка збірки (файли) не змінюються. */
        private void showLook(String json) {
            UiLayout.Look l = UiLayout.fromSnapshot(json);
            draft = l;
            host.setSide(l.side());
            String build = host.build();
            if (scenery != null && build != null) scenery.setValues(l.scene(build));
            for (Slot s : slots) s.drag = null;
            sel = null;
            apply();
            syncFaces();
            repaintScene();
            Window w = SwingUtilities.getWindowAncestor(stack);
            if (w != null) w.repaint();
            shot = UiLayout.snapshot(draft);
            historyButtons();
            refresh();
        }

        private void historyButtons() {
            undoB.setEnabled(!undo.isEmpty() || !UiLayout.snapshot(draft).equals(shot));
            redoB.setEnabled(!redo.isEmpty());
            updateKeys(); // Ctrl+Z і Ctrl+Y лише тоді, коли є що повертати
        }

        // ---- панель вибраного

        private void placeSel() {
            boolean show = editing && sel != null && !quietSel && dragKind == null && barGrab == null;
            if (show && sel != selBarFor) {
                fillSel();
                selBarFor = sel;
            }
            Rectangle r = !show ? null : sel == SPLASH ? (scenery != null ? scenery.splashBounds(this) : null) : selRect();
            if (r == null || selBar.getComponentCount() == 0) {
                if (selBar.isVisible()) {
                    selBar.setVisible(false);
                    repaint();
                }
                if (!show) selBarFor = null;
                return;
            }
            Rectangle area = host.area(this);
            if (area == null) area = new Rectangle(0, 0, getWidth(), getHeight());
            Dimension d = selBar.getPreferredSize();
            int x = (int) Math.round(r.getCenterX() - d.width / 2.0);
            x = Math.max(area.x + 4, Math.min(area.x + area.width - d.width - 4, x));
            int y = r.y + r.height + 18;
            // 16.12.2026 ~23:10 (гаммер: «недомальована зелена полоска»): над кнопкою панель стоїть вище кружечка
            // повороту (його верх на r.y - 33, див. rotHandle), а не на r.y - 30, де кружечок залазив на її край
            if (y + d.height > area.y + area.height - 4) y = r.y - d.height - 42;
            y = Math.max(area.y + 4, y);
            Rectangle nb = new Rectangle(x, y, d.width, d.height);
            if (!nb.equals(selBar.getBounds()) || !selBar.isVisible()) {
                selBar.setBounds(nb);
                selBar.setVisible(true);
                selBar.validate();
                repaint();
            }
            if (tour == 0 && sel instanceof Slot) tourStep(1);
        }

        /** Після зміни вигляду вибраного: панель будується заново (галочки, «Як було»). */
        private void selChanged() {
            selBarFor = null;
            placeSel();
        }

        private JButton chip(String text, Runnable r) {
            return chip(chipIcon(text), text, r);
        }

        private JButton chip(Icon icon, String text, Runnable r) {
            JButton b = new JButton(text);
            LookUi.secondary(b);
            b.setFocusable(false);
            b.setFont(Fonts.derive(b.getFont(), Font.BOLD, 13f));
            if (icon != null) EditorKit.withIcon(b, icon); // 18.12.2026: дитячий вигляд, як у смузі
            b.addActionListener(e -> r.run());
            selBar.add(b);
            return b;
        }

        private void chipMenu(String text, java.util.function.Consumer<JPopupMenu> fill) {
            final JButton[] b = new JButton[1];
            b[0] = chip(chipIcon(text), text + " ⌄", () -> drop(b[0], fill));
        }

        /** 18.12.2026: кольорова іконка кнопки панелі вибраного за її текстом (null: без іконки). */
        private Icon chipIcon(String text) {
            com.gummer.launcher.dialog.FunIcon.Kind k = null;
            if (text.equals(tr("uiedit.sel.icon"))) k = com.gummer.launcher.dialog.FunIcon.Kind.STAR;
            else if (text.equals(tr("uiedit.sel.color"))) k = com.gummer.launcher.dialog.FunIcon.Kind.PALETTE;
            else if (text.equals(tr("uiedit.sel.text")) || text.equals(tr("uiedit.splash.edit"))) k = com.gummer.launcher.dialog.FunIcon.Kind.PENCIL;
            else if (text.equals(tr("uiedit.sel.back"))) k = com.gummer.launcher.dialog.FunIcon.Kind.BOX;
            else if (text.equals(tr("uiedit.sel.size"))) return EditorKit.resize(16);
            else if (text.equals(tr("uiedit.sel.reset")) || text.equals(tr("uiedit.splash.standard"))) k = com.gummer.launcher.dialog.FunIcon.Kind.BACK;
            else if (text.equals(tr("uiedit.menu.delete"))) k = com.gummer.launcher.dialog.FunIcon.Kind.TRASH;
            else if (text.equals(tr("uiedit.menu.replace"))) k = com.gummer.launcher.dialog.FunIcon.Kind.FOLDER;
            else if (text.equals(tr("uiedit.art.logo"))) k = com.gummer.launcher.dialog.FunIcon.Kind.STAR;
            return k != null ? EditorKit.fun(k, 16) : null;
        }

        /** Ключі пунктів меню і їхні іконки (18.12.2026: меню в дитячому вигляді смуги). */
        private final String[][] MENU_ICONS = {
                {"PALETTE", "uiedit.menu.color", "uiedit.menu.colorOwn", "uiedit.text.color", "uiedit.sel.color", "uiedit.bar.themes"},
                {"TRASH", "uiedit.menu.delete", "uiedit.preset.delete"},
                {"BACK", "uiedit.menu.home", "uiedit.sel.reset", "uiedit.menu.resetStyle", "uiedit.menu.normalSize", "uiedit.menu.noRotate",
                        "uiedit.face.sizeReset", "uiedit.face.textHome", "uiedit.chrome.reset", "uiedit.splash.standard", "uiedit.restore",
                        "uiedit.menu.colorNone", "uiedit.face.iconNone"},
                {"RESIZE", "uiedit.menu.bigger", "uiedit.menu.smaller", "uiedit.face.size", "uiedit.face.textSize", "uiedit.face.wider",
                        "uiedit.face.narrower", "uiedit.face.taller", "uiedit.face.lower", "uiedit.face.textBigger", "uiedit.face.textSmaller"},
                {"LEFT", "uiedit.menu.rotateLeft"},
                {"RIGHT", "uiedit.menu.rotateRight"},
                {"PENCIL", "uiedit.text.font", "uiedit.face.text", "uiedit.face.label", "uiedit.sel.text", "uiedit.splash.edit"},
                {"STAR", "uiedit.face.icon", "uiedit.sel.icon", "uiedit.add.picture", "uiedit.art.logo"},
                {"BOX", "uiedit.face.back", "uiedit.face.frame", "uiedit.sel.back", "uiedit.art.icon"},
                {"MAP", "uiedit.art.background"},
                {"FOLDER", "uiedit.menu.replace", "uiedit.art.pick", "uiedit.share.save", "uiedit.share.open"},
                {"HEART", "uiedit.preset.save", "uiedit.preset.use"},
                {"COPY", "uiedit.share.copy", "uiedit.share.paste"},
                {"EYE", "uiedit.restore.logo", "uiedit.restore.splash", "uiedit.restore.sticker"},
                {"COMPUTER", "uiedit.chrome.sideColor", "uiedit.chrome.barColor", "uiedit.chrome.sideAlpha", "uiedit.chrome.barAlpha"},
        };

        /** Іконка пункту меню за його текстом; тексти з підстановкою («Застосувати «...»») порівнюються за початком. */
        private Icon menuIcon(String text) {
            if (text == null || text.isEmpty()) return null;
            for (String[] row : MENU_ICONS) {
                for (int i = 1; i < row.length; i++) {
                    String t = tr(row[i]);
                    int cut = t.indexOf("{0}");
                    if (cut >= 0 ? cut > 0 && text.startsWith(t.substring(0, cut)) : text.equals(t)) return kindIcon(row[0]);
                }
            }
            return null;
        }

        private Icon kindIcon(String kind) {
            switch (kind) {
                case "RESIZE":
                    return EditorKit.resize(18);
                case "LEFT":
                    return EditorKit.arrow(true, 18);
                case "RIGHT":
                    return EditorKit.arrow(false, 18);
                default:
                    return EditorKit.fun(com.gummer.launcher.dialog.FunIcon.Kind.valueOf(kind), 18);
            }
        }

        private void fillSel() {
            selBar.removeAll();
            if (sel instanceof Slot) {
                final Slot s = (Slot) sel;
                final com.gummer.launcher.swing.UiFace f = faceOf(s);
                if (f != null) chipMenu(tr("uiedit.sel.icon"), m -> {
                    item(m, tr("uiedit.face.icon"), () -> pickFaceIcon(s));
                    if (draft.style(s.id).img != null) item(m, tr("uiedit.face.iconNone"), () -> setStyleOf(s, draft.style(s.id).withImage(null)));
                });
                chipMenu(tr("uiedit.sel.color"), m -> colorItems(m, draft.style(s.id).color, rgb -> setColor(s, rgb)));
                if (f != null && f.faceText()) chipMenu(tr("uiedit.sel.text"), m -> textItems(m, s));
                if (f != null && (f.faceFrame() || f.faceBack())) chipMenu(tr("uiedit.sel.back"), m -> {
                    UiLayout.Style st = draft.style(s.id);
                    if (f.faceBack()) check(m, tr("uiedit.face.back"), !st.noBack, on -> setStyleOf(s, draft.style(s.id).withNoBack(!on)));
                    if (f.faceBack() && !st.noBack) m.add(backAlphaMenu(s));
                    if (f.faceFrame()) check(m, tr("uiedit.face.frame"), !st.noFrame, on -> setStyleOf(s, draft.style(s.id).withNoFrame(!on)));
                });
                chipMenu(tr("uiedit.sel.size"), m -> sizeItems(m, s, f != null));
                if (!draft.style(s.id).isPlain()) chip(tr("uiedit.sel.reset"), () -> {
                    draft.styles.remove(s.id);
                    styled();
                });
                if (UiLayout.STICKER.equals(s.id)) chip(tr("uiedit.menu.delete"), () -> setRemoved(s, true));
            } else if (sel instanceof UiLayout.Decor) {
                final UiLayout.Decor d = (UiLayout.Decor) sel;
                chipMenu(tr("uiedit.sel.size"), m -> sizeItems(m, d, false));
                chip(tr("uiedit.menu.replace"), () -> replacePicture(d));
                // ~22:15: «Де видно» прибрано, у кожної збірки свій вигляд (на інші збірки переносить «Пресети»)
                chip(tr("uiedit.menu.delete"), () -> {
                    sel = d;
                    deleteSelected();
                });
            } else if (sel == LOGO) {
                chipMenu(tr("uiedit.art.logo"), m -> artItems(m, ART_LOGO));
                chipMenu(tr("uiedit.sel.size"), m -> sizeItems(m, LOGO, false));
            } else if (sel == SPLASH) {
                chip(tr("uiedit.splash.edit"), this::editSplashText);
                chipMenu(tr("uiedit.sel.size"), m -> {
                    sizeItems(m, SPLASH, false);
                    if (Math.abs(scaleOf(SPLASH) - 1) > 1e-3) item(m, tr("uiedit.menu.normalSize"), () -> setScale(SPLASH, 1));
                });
                if (draft.text(host.build()) != null) chip(tr("uiedit.splash.standard"), () -> {
                    draft.setText(host.build(), null);
                    repaintScene();
                    refresh();
                });
                chip(tr("uiedit.menu.delete"), () -> setSplashHidden(true));
            }
            selBar.revalidate();
        }

        private void check(JComponent m, String text, boolean on, java.util.function.Consumer<Boolean> set) {
            JCheckBoxMenuItem it = new JCheckBoxMenuItem(text, on);
            it.addActionListener(e -> set.accept(it.isSelected()));
            m.add(it);
        }

        /** «Текст» (до 16.12.2026 ~23:10 «Підпис»): показувати, колір, шрифт, розмір, звичайний. */
        private void textItems(JComponent m, final Slot s) {
            UiLayout.Style st = draft.style(s.id);
            check(m, tr("uiedit.face.text"), !st.noText, on -> setStyleOf(s, draft.style(s.id).withNoText(!on)));
            if (st.noText) return;
            JMenu color = new JMenu(tr("uiedit.text.color"));
            colorItems(color, st.tc, rgb -> setStyleOf(s, draft.style(s.id).withTextColor(rgb)));
            m.add(color);
            JMenu font = new JMenu(tr("uiedit.text.font"));
            JCheckBoxMenuItem plain = new JCheckBoxMenuItem(tr("uiedit.text.fontPlain"), st.tf == null);
            plain.addActionListener(e -> setStyleOf(s, draft.style(s.id).withFont(null)));
            font.add(plain);
            for (String id : UiLayout.FONTS) {
                JCheckBoxMenuItem it = new JCheckBoxMenuItem(tr("uiedit.text.font." + id), id.equals(st.tf));
                Font sample = com.gummer.launcher.swing.UiFace.font(id);
                if (sample != null) it.setFont(sample.deriveFont(14f)); // назва шрифту написана ним самим
                it.addActionListener(e -> setStyleOf(s, draft.style(s.id).withFont(id)));
                font.add(it);
            }
            m.add(font);
            JMenu size = new JMenu(tr("uiedit.face.textSize"));
            item(size, tr("uiedit.face.textBigger"), () -> setStyleOf(s, draft.style(s.id).withTextSize(draft.style(s.id).ts * 1.15)));
            item(size, tr("uiedit.face.textSmaller"), () -> setStyleOf(s, draft.style(s.id).withTextSize(draft.style(s.id).ts / 1.15)));
            m.add(size);
            if (!st.plainText()) item(m, tr("uiedit.face.textHome"), () -> setStyleOf(s, draft.style(s.id)
                    .withText(0, 0).withTextSize(1).withTextColor(-1).withFont(null)));
        }

        /** «Розмір»: більше, менше, поворот; у кнопок з виглядом ще ширина і висота. */
        private void sizeItems(JComponent m, final Object w, boolean box) {
            item(m, tr("uiedit.menu.bigger"), () -> setScale(w, scaleOf(w) * 1.15));
            item(m, tr("uiedit.menu.smaller"), () -> setScale(w, scaleOf(w) / 1.15));
            item(m, tr("uiedit.menu.rotateLeft"), () -> setAngle(w, angleOf(w) - 15));
            item(m, tr("uiedit.menu.rotateRight"), () -> setAngle(w, angleOf(w) + 15));
            if (Math.abs(angleOf(w)) >= 0.05) item(m, tr("uiedit.menu.noRotate"), () -> setAngle(w, 0));
            if (!box || !(w instanceof Slot)) return;
            final Slot s = (Slot) w;
            if (m instanceof JPopupMenu) ((JPopupMenu) m).addSeparator();
            item(m, tr("uiedit.face.wider"), () -> setBox(s, 1.1, 1));
            item(m, tr("uiedit.face.narrower"), () -> setBox(s, 1 / 1.1, 1));
            item(m, tr("uiedit.face.taller"), () -> setBox(s, 1, 1.1));
            item(m, tr("uiedit.face.lower"), () -> setBox(s, 1, 1 / 1.1));
            if (!draft.style(s.id).plainBox()) item(m, tr("uiedit.face.sizeReset"), () -> plainBox(s));
        }

        // ---- перший показ

        private void startTour() {
            tourStep(tour >= 0 ? 3 : 0); // 16.12.2026: другий клік по «?» ховає підказки
        }

        private void tourStep(int step) {
            tour = step > 2 ? -1 : step;
            if (tour < 0) com.gummer.launcher.prefs.LauncherPrefs.set(TOUR_PREF, true);
            tourText.setText(tour < 0 ? "" : "<html>" + tr("uiedit.tour." + tour) + "</html>");
            // 18.12.2026: зелена цифра кроку, як у «Грі з другом»
            tourText.setIcon(tour < 0 ? null : com.gummer.launcher.dialog.FunIcon.number(tour + 1, 28));
            tourText.setIconTextGap(10);
            tourNext.setText(tr(tour == 2 ? "uiedit.tour.done" : "uiedit.tour.next"));
            tourNext.setVisible(tour != 0); // перший крок: треба саме клікнути кнопку
            tourBox.setVisible(tour >= 0);
            revalidate();
            doLayout();
            repaint();
        }

        /** Що зараз показує перший показ (координати цього шару) або null. */
        private Rectangle tourTarget() {
            if (tour == 0) {
                Slot s = slotById("launch");
                Rectangle u = s != null && s.block.isVisible() && active ? used(s) : null;
                if (u != null) return u;
                for (Slot o : slots) if (o.block.isVisible() && active && (u = used(o)) != null) return u;
                return null;
            }
            if (tour == 1) return selBar.isVisible() ? selBar.getBounds() : selRect();
            if (tour == 2) return SwingUtilities.convertRectangle(save.getParent(), save.getBounds(), this);
            return null;
        }

        private void placeTour(Rectangle area) {
            if (tour < 0) return;
            Rectangle t = tourTarget();
            Dimension d = tourBox.getPreferredSize();
            int x, y;
            if (t == null) {
                x = area.x + (area.width - d.width) / 2;
                y = area.y + (area.height - d.height) / 2;
            } else {
                x = (int) Math.round(t.getCenterX() - d.width / 2.0);
                y = t.y - d.height - 22;
                if (y < area.y + 4) y = t.y + t.height + 22;
            }
            x = Math.max(area.x + 4, Math.min(area.x + area.width - d.width - 4, x));
            y = Math.max(area.y + 4, Math.min(area.y + area.height - d.height - 4, y));
            tourBox.setBounds(x, y, d.width, d.height);
            tourBox.validate();
        }

        /** Підказка біля миші: що станеться, якщо тягнути саме тут. */
        private String tipNow() {
            if (dragKind != null || hoverKind == null || tour >= 0) return null;
            switch (hoverKind) {
                case "hscale":
                case "hrot":
                case "hw":
                case "hh":
                case "label":
                case "side":
                case "splash":
                case "logo":
                case "decor":
                    return tr("uiedit.tip." + hoverKind);
                case "block":
                    return hoverSlot != null && hoverSlot == sel ? tr("uiedit.tip.blockSel") : tr("uiedit.tip.block");
                default:
                    return null;
            }
        }

        private void paintHelp(Graphics2D g2) {
            if (tour >= 0) {
                Rectangle t = tourTarget();
                if (t != null) {
                    Edge.pill(g2, t.x - 10, t.y - 10, t.width + 20, t.height + 20, 18, null, new Color(0xFFF07A), 3.0);
                }
            }
            String tip = tipNow();
            tipAt = null;
            // 18.12.2026: під текстом підказки клавіші, що діють саме тут; під час руху лише вони (Alt, Shift)
            List<EditorKit.Key> keys = mouseKeys();
            if ((tip == null && keys.isEmpty()) || mouseAt == null) return;
            // над уже вибраною кнопкою поруч її панель, а клавіші в смузі: підказка біля миші лише закривала б ручки
            if (dragKind == null && hoverSlot != null && hoverSlot == sel && selBar.isVisible()) return;
            Graphics2D t = (Graphics2D) g2.create();
            try {
                t.setFont(getFont() != null ? Fonts.derive(getFont(), Font.BOLD, 13f) : Fonts.derive(t.getFont(), Font.BOLD, 13f));
                FontMetrics fm = t.getFontMetrics();
                Dimension kd = EditorKit.measure(this, keys);
                int tw = tip != null ? fm.stringWidth(tip) : 0, th = tip != null ? fm.getHeight() : 0;
                int gap = tip != null && !keys.isEmpty() ? 6 : 0;
                int w = Math.max(tw, kd.width) + 20, h = th + gap + kd.height + 12;
                int x = Math.min(mouseAt.x + 18, getWidth() - w - 4), y = Math.min(mouseAt.y + 24, getHeight() - h - 4);
                // 18.12.2026 (проба): не під панеллю вибраного і не під смугою: тоді над мишею, а ні, то збоку від панелі
                Rectangle[] busy = {selBar.isVisible() ? selBar.getBounds() : null, barRect()};
                for (Rectangle b : busy) {
                    if (b == null || !b.intersects(new Rectangle(x, y, w, h))) continue;
                    int up = mouseAt.y - h - 14;
                    if (up >= 4 && !(selBar.isVisible() && selBar.getBounds().intersects(new Rectangle(x, up, w, h)))) y = up;
                    else if (b.x + b.width + 8 + w < getWidth()) x = b.x + b.width + 8;
                    else x = Math.max(4, b.x - w - 8);
                }
                Edge.pill(t, x, y, w, h, 14, EditorKit.FILL, EditorKit.GREEN, 1.5);
                if (tip != null) {
                    t.setColor(Color.WHITE);
                    t.drawString(tip, x + 10, y + 6 + fm.getAscent());
                }
                if (!keys.isEmpty()) EditorKit.paintKeys(t, this, keys, x + 10, y + 6 + th + gap, w - 20);
                tipAt = new Rectangle(x - 3, y - 3, w + 7, h + 7);
            } finally {
                t.dispose();
            }
        }

        /** Миша рушила: перемалювати лише старе і нове місце підказки. */
        private void moveTip(Point p) {
            Rectangle was = tipAt;
            mouseAt = p;
            if (was != null) repaint(was);
            if (tipNow() != null || !mouseKeys().isEmpty()) repaint(new Rectangle(p.x, p.y, 640, 110));
        }

        // ---------------------------------------------------------- 16.12.2026: конструктор (вибране, розмір, поворот, колір)

        private final JButton addPic = new JButton(), bgBtn = new JButton(), logoBtn = new JButton(), iconBtn = new JButton();
        /** Вибране: кнопка (Slot), своя картинка (UiLayout.Decor) чи логотип ({@link #LOGO}); null: нічого. */
        private Object sel;
        private boolean shiftDown;
        private UiLayout.Decor dragDecor;
        private Rectangle decorFree;
        private Point2D.Double handleCenter;
        private double startDist, startScale, startAngle, startMouse;
        /** 16.12.2026 ~19:00: ширина і висота кнопки та її видимий прямокутник, коли взяли ручку. */
        private double startW = 1, startH = 1;
        private Rectangle startRect;
        /** 16.12.2026 ~19:30: зсув підпису, коли його взяли, і чи вже рушили (простий клік нічого не міняє). */
        private double startTx, startTy;
        /** Центр підпису на звичайному місці (координати кнопки), для магніту підпису до середини (16.12.2026 ~19:35). */
        private double labelHomeX, labelHomeY;
        private boolean labelMoved;

        /** Своя картинка під точкою (верхня), лише на сцені збірки; кнопки над нею перевіряються раніше. */
        private UiLayout.Decor decorAt(Point p) {
            if (!canScene()) return null;
            Rectangle area = host.area(this);
            List<UiLayout.Decor> shown = decorShown();
            for (int i = shown.size() - 1; i >= 0; i--) {
                Rectangle r = decorBounds(shown.get(i), area);
                if (r != null && r.contains(p)) return shown.get(i);
            }
            return null;
        }

        private Rectangle decorBounds(UiLayout.Decor d, Rectangle area) {
            Rectangle r = decorRect(d, area);
            return r == null ? null : turned(r, d.a, r.getCenterX(), r.getCenterY());
        }

        /** Де вибране зараз (з поворотом), або null. */
        private Rectangle selRect() {
            if (sel instanceof Slot) return active ? used((Slot) sel) : null;
            if (sel instanceof UiLayout.Decor) return decorBounds((UiLayout.Decor) sel, host.area(this));
            if (sel == LOGO && scenery != null && canScene()) return scenery.logoBounds(this);
            if (sel == SPLASH && scenery != null && canScene()) return scenery.splashBounds(this); // ~22:15: і ручки тексту
            return null;
        }

        private Rectangle scaleHandle(Rectangle r) {
            return new Rectangle(r.x + r.width - 2, r.y + r.height - 2, 12, 12);
        }

        /** 16.12.2026 ~19:00: ручки ширини (праворуч посередині) і висоти (знизу посередині) кнопки. */
        private Rectangle widthHandle(Rectangle r) {
            return new Rectangle(r.x + r.width + 1, (int) r.getCenterY() - 7, 8, 14);
        }

        private Rectangle heightHandle(Rectangle r) {
            return new Rectangle((int) r.getCenterX() - 7, r.y + r.height + 1, 14, 8);
        }

        /** Вибрана кнопка, якій можна міняти ширину і висоту окремо. */
        private boolean boxable() {
            return sel instanceof Slot && faceOf((Slot) sel) != null;
        }

        private Point2D rotHandle(Rectangle r) {
            return new Point2D.Double(r.getCenterX(), Math.max(9, r.y - 26));
        }

        private double scaleOf(Object what) {
            if (what instanceof Slot) return draft.style(((Slot) what).id).scale;
            if (what instanceof UiLayout.Decor) return ((UiLayout.Decor) what).w;
            if (what == LOGO && scenery != null) return scenery.values()[2];
            if (what == SPLASH && scenery != null) return scenery.values()[UiLayout.SPLASH_SCALE];
            return 1;
        }

        private double angleOf(Object what) {
            if (what instanceof Slot) return draft.style(((Slot) what).id).angle;
            if (what instanceof UiLayout.Decor) return ((UiLayout.Decor) what).a;
            if (what == LOGO && scenery != null) return scenery.values()[UiLayout.LOGO_ANGLE];
            if (what == SPLASH && scenery != null) return scenery.values()[UiLayout.SPLASH_ANGLE];
            return 0;
        }

        private void setScale(Object what, double v) {
            if (what instanceof Slot) {
                Slot s = (Slot) what;
                own(s);
                draft.setStyle(s.id, draft.style(s.id).withScale(v));
                styled();
            } else if (what instanceof UiLayout.Decor) {
                ((UiLayout.Decor) what).w = Math.max(UiLayout.DECOR_MIN, Math.min(UiLayout.DECOR_MAX, v));
                repaintScene();
                refresh();
            } else if (what == LOGO && scenery != null) {
                double[] vals = scenery.values();
                vals[2] = Math.max(UiLayout.LOGO_MIN, Math.min(UiLayout.LOGO_MAX, v));
                scenery.setValues(vals);
                keepScene();
            } else if (what == SPLASH && scenery != null) {
                // 16.12.2026 ~22:15 (гаммер: «збільшувати/зменшувати/повертати пульсуючий текст»)
                double[] vals = scenery.values();
                vals[UiLayout.SPLASH_SCALE] = Math.max(UiLayout.SPLASH_MIN, Math.min(UiLayout.SPLASH_SCALE_MAX, v));
                scenery.setValues(vals);
                keepScene();
                repaintScene();
            }
        }

        private void setAngle(Object what, double a) {
            a = UiLayout.normAngle(a);
            if (what instanceof Slot) {
                Slot s = (Slot) what;
                own(s);
                draft.setStyle(s.id, draft.style(s.id).withAngle(a));
                styled();
            } else if (what instanceof UiLayout.Decor) {
                ((UiLayout.Decor) what).a = a;
                repaintScene();
                refresh();
            } else if (what == LOGO && scenery != null) {
                double[] vals = scenery.values();
                vals[UiLayout.LOGO_ANGLE] = a;
                scenery.setValues(vals);
                keepScene();
            } else if (what == SPLASH && scenery != null) {
                double[] vals = scenery.values();
                vals[UiLayout.SPLASH_ANGLE] = a;
                scenery.setValues(vals);
                keepScene();
                repaintScene();
            }
        }

        private void setColor(Slot s, int rgb) {
            own(s);
            draft.setStyle(s.id, draft.style(s.id).withColor(rgb));
            styled();
        }

        /** Кнопка в панелі: винести на своє місце (з сусідами, як при перетягуванні), бо вигляд лише в таких. */
        private void own(Slot s) {
            if (s.block.getParent() != overlay) detach(s);
        }

        private void styled() {
            syncFaces();
            syncHits();
            stack.revalidate();
            JRootPane rp = SwingUtilities.getRootPane(stack);
            if (rp != null) rp.validate();
            host.moved();
            repaintScene();
            refresh();
            selLater();
        }

        /**
         * 18.12.2026 (гаммер: «коли зміниш колір тексту, вся плашка фокусу на кнопці зникає ... але не завжди»): кнопка,
         * що ще стояла в своїй панелі, від першої зміни вигляду виноситься на своє місце, і панель вибраного будувалась,
         * коли кнопка ще не мала нового місця (used() давав null, і панель ховалась до наступного кліку). Тепер панель
         * ставиться ще раз, коли вікно вже розклало кнопку.
         */
        private void selLater() {
            SwingUtilities.invokeLater(() -> {
                if (!editing || sel == null) return;
                selBarFor = null;
                placeSel();
                repaint();
            });
        }

        private void deleteSelected() {
            if (sel instanceof UiLayout.Decor) {
                draft.decor.remove(sel);
                sel = null;
                repaintScene();
                refresh();
            } else if (sel == LOGO) {
                setLogoHidden(true);
            } else if (sel == SPLASH) {
                setSplashHidden(true);
            } else if (sel instanceof Slot && UiLayout.STICKER.equals(((Slot) sel).id)) {
                setRemoved((Slot) sel, true);
            }
        }

        /** 16.12.2026 ~19:00 (гаммер: «видалити "гра з другом" нехай зможе»): прибрати блок чи повернути його. */
        private void setRemoved(Slot s, boolean gone) {
            if (gone) draft.removed.add(s.id);
            else draft.removed.remove(s.id);
            if (gone && sel == s) sel = null;
            apply();
            refresh();
        }

        private Slot slotById(String id) {
            for (Slot s : slots) if (s.id.equals(id)) return s;
            return null;
        }

        private void setSplashHidden(boolean hide) {
            if (scenery == null) return;
            double[] vals = scenery.values();
            vals[UiLayout.SPLASH_HIDDEN] = hide ? 1 : 0;
            scenery.setValues(vals);
            if (hide && sel == SPLASH) sel = null;
            keepScene();
            repaintScene();
        }

        private boolean splashHidden() {
            return scenery != null && scenery.values()[UiLayout.SPLASH_HIDDEN] >= 0.5;
        }

        /** «Змінити текст...»: свій пульсуючий текст цієї збірки; порожній повертає звичайні написи. */
        private void editSplashText() {
            String build = host.build();
            if (build == null) return;
            Object answer = JOptionPane.showInputDialog(stack, tr("uiedit.splash.ask", UiLayout.SPLASH_MAX), tr("uiedit.splash"),
                    JOptionPane.PLAIN_MESSAGE, null, null, draft.text(build) != null ? draft.text(build) : "");
            if (answer == null) return; // «Скасувати»
            draft.setText(build, answer.toString());
            if (splashHidden()) setSplashHidden(false);
            sel = SPLASH;
            repaintScene();
            refresh();
        }

        /** Свій вигляд кнопки (кнопка в панелі спершу виноситься на своє місце). */
        private void setStyleOf(Slot s, UiLayout.Style st) {
            own(s);
            draft.setStyle(s.id, st);
            styled();
            Rectangle area = host.area(overlay);
            if (area != null) {
                // 16.12.2026 ~19:10: спершу кнопку новим розміром на її місце і відсунути сусідів, лише потім розкладка;
                // інакше розкладка сама зсувала ширшу кнопку (своя іконка поруч з підписом) з ряду вгору від сусіда
                UiLayout.Spot sp = draft.blocks.get(s.id);
                Dimension d = natural(s);
                if (sp != null && d != null) s.block.setBounds(keepIn(s, UiLayout.placeFree(sp, d, area, host.zoomOf(s.id)), area));
                makeRoom(s, null, area); // ширша чи вища кнопка відсуває сусідів
                validateNow();
                stack.revalidate();
            }
            selLater(); // 18.12.2026: панель вибраного вже під новим місцем кнопки
        }

        private void validateNow() {
            JRootPane rp = SwingUtilities.getRootPane(stack);
            if (rp != null) rp.validate();
        }

        /** «Своя іконка...»: картинка гравця замість значка кнопки. */
        private void pickFaceIcon(final Slot s) {
            final File source = pickPicture();
            if (source == null) return;
            final File target = targetFor(source);
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    takePicture(source, target, ICON_MAX);
                    return null;
                }

                @Override
                protected void done() {
                    failed(this);
                    if (!target.isFile() || !editing) return;
                    sel = s;
                    setStyleOf(s, draft.style(s.id).withImage(target.getName()));
                }
            }.execute();
        }

        private void setLogoHidden(boolean hide) {
            if (scenery == null) return;
            double[] vals = scenery.values();
            vals[UiLayout.LOGO_HIDDEN] = hide ? 1 : 0;
            scenery.setValues(vals);
            if (hide && sel == LOGO) sel = null;
            keepScene();
        }

        private boolean logoHidden() {
            return scenery != null && scenery.values()[UiLayout.LOGO_HIDDEN] >= 0.5;
        }

        // ---------------------------------------------------------- меню правої кнопки

        /** Для чого меню сцени закрилось останнім і коли (повторна права кнопка по тому самому закриває). */
        private Object sceneMenuFor;
        private long sceneMenuAt;

        private void menu(Point p) {
            String k = kindAt(p);
            Object what = "block".equals(k) ? slotAt(p) : "decor".equals(k) ? decorAt(p) : "logo".equals(k) ? LOGO : null;
            // 20.12.2026 (тест гаммера, 177: «на деяких повторний клік не закриває нічого, а закриває і знову відкриває
            // (логотип збірки)», «Запуск» закривався лише з кількох кліків): натиск, що закрив меню, доходив і сюди та
            // відкривав його знову. Те саме, що в кнопок смуги ({@link #drop}).
            final Object key = what != null ? what : k;
            if (key != null && key.equals(sceneMenuFor) && System.currentTimeMillis() - sceneMenuAt < 350) {
                sceneMenuFor = null;
                return;
            }
            JPopupMenu m = new JPopupMenu();
            m.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
                @Override
                public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
                }

                @Override
                public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                    sceneMenuFor = key;
                    sceneMenuAt = System.currentTimeMillis();
                }

                @Override
                public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
                }
            });
            if ("splash".equals(k)) {
                // 16.12.2026 ~19:00 (гаммер: «міняти пульсуючий текст або видаляти його взагалі»)
                sel = SPLASH;
                item(m, tr("uiedit.splash.edit"), this::editSplashText);
                if (draft.text(host.build()) != null) item(m, tr("uiedit.splash.standard"), () -> {
                    draft.setText(host.build(), null);
                    repaintScene();
                    refresh();
                });
                m.addSeparator();
                sizeItems(m, SPLASH, false); // ~22:15: більший, менший, поворот
                if (Math.abs(scaleOf(SPLASH) - 1) > 1e-3) item(m, tr("uiedit.menu.normalSize"), () -> setScale(SPLASH, 1));
                m.addSeparator();
                item(m, tr("uiedit.menu.delete"), () -> setSplashHidden(true));
                repaint();
                showMenu(m, this, p.x, p.y);
                return;
            }
            if (what != null) {
                sel = what;
                final Object w = what;
                item(m, tr("uiedit.menu.bigger"), () -> setScale(w, scaleOf(w) * 1.15));
                item(m, tr("uiedit.menu.smaller"), () -> setScale(w, scaleOf(w) / 1.15));
                item(m, tr("uiedit.menu.rotateLeft"), () -> setAngle(w, angleOf(w) - 15));
                item(m, tr("uiedit.menu.rotateRight"), () -> setAngle(w, angleOf(w) + 15));
                if (Math.abs(angleOf(w)) >= 0.05) item(m, tr("uiedit.menu.noRotate"), () -> setAngle(w, 0));
            }
            if (what instanceof Slot) {
                final Slot s = (Slot) what;
                JMenu colors = new JMenu(tr("uiedit.menu.color"));
                for (int rgb : SWATCHES) {
                    JMenuItem it = new JMenuItem(UiLayout.colorText(rgb), swatch(rgb));
                    it.addActionListener(e -> setColor(s, rgb));
                    colors.add(it);
                }
                colors.addSeparator();
                JMenuItem own = new JMenuItem(tr("uiedit.menu.colorOwn"));
                own.addActionListener(e -> {
                    int was = draft.style(s.id).color;
                    Color c = JColorChooser.showDialog(stack, tr("uiedit.colorTitle"), new Color(was >= 0 ? was : 0x1E88E5));
                    if (c != null) setColor(s, c.getRGB() & 0xFFFFFF);
                });
                colors.add(own);
                if (draft.style(s.id).color >= 0) {
                    JMenuItem none = new JMenuItem(tr("uiedit.menu.colorNone"));
                    none.addActionListener(e -> setColor(s, -1));
                    colors.add(none);
                }
                m.add(colors);
                faceItems(m, s);
                m.addSeparator();
                if (UiLayout.STICKER.equals(s.id)) item(m, tr("uiedit.menu.delete"), () -> setRemoved(s, true));
                if (!draft.style(s.id).isPlain()) item(m, tr("uiedit.menu.resetStyle"), () -> {
                    draft.styles.remove(s.id);
                    styled();
                });
                item(m, tr("uiedit.menu.home"), () -> {
                    draft.blocks.remove(s.id);
                    draft.styles.remove(s.id);
                    s.drag = null;
                    sel = null;
                    apply();
                    refresh();
                });
            } else if (what instanceof UiLayout.Decor) {
                final UiLayout.Decor d = (UiLayout.Decor) what;
                m.addSeparator();
                item(m, tr("uiedit.menu.replace"), () -> replacePicture(d));
                item(m, tr("uiedit.menu.delete"), () -> {
                    sel = d;
                    deleteSelected();
                });
            } else if (what == LOGO) {
                m.addSeparator();
                artItems(m, ART_LOGO);
            } else if ("bg".equals(k)) {
                sel = null;
                artItems(m, ART_BG);
                m.addSeparator();
                item(m, tr("uiedit.add.picture"), this::addPicture);
                m.add(restoreMenu());
            } else {
                return;
            }
            repaint();
            showMenu(m, this, p.x, p.y);
        }

        /**
         * 16.12.2026 ~19:00 (гаммер: «Все видалене потім можна повернути ПКМ по бекграунду "Додати видалене" - і
         * пульсуючий текст, і лого лоадера, і "грати з другом"»). Нічого не видалено: пункт сірий.
         */
        private JMenu restoreMenu() {
            JMenu back = new JMenu(tr("uiedit.restore"));
            if (scenery != null && scenery.hasSplash() && splashHidden()) item(back, tr("uiedit.restore.splash"), () -> setSplashHidden(false));
            if (logoHidden()) item(back, tr("uiedit.restore.logo"), () -> setLogoHidden(false));
            final Slot sticker = slotById(UiLayout.STICKER);
            if (sticker != null && draft.removed.contains(UiLayout.STICKER)) item(back, tr("uiedit.restore.sticker"), () -> setRemoved(sticker, false));
            back.setEnabled(back.getMenuComponentCount() > 0);
            if (!back.isEnabled()) back.setToolTipText(tr("uiedit.restore.none"));
            return back;
        }

        /**
         * 16.12.2026 ~19:00 (гаммер: «завантажувати власні іконки для "запуск", усіх кнопок (і відповідно
         * збільшувати/зменшувати кнопки та міняти їх розмір, окремо ширину та окремо висоту ...), приховувати текст
         * кнопок та видаляти/повертати рамку кнопки»). Акаунт, скіни, мова, «Користувачів» цього не мають (NO_FACE).
         */
        private void faceItems(JPopupMenu m, final Slot s) {
            final com.gummer.launcher.swing.UiFace face = faceOf(s);
            if (face == null) return;
            final UiLayout.Style st = draft.style(s.id);
            m.addSeparator();
            item(m, tr("uiedit.face.icon"), () -> pickFaceIcon(s));
            if (st.img != null) item(m, tr("uiedit.face.iconNone"), () -> setStyleOf(s, draft.style(s.id).withImage(null)));
            if (face.faceText()) { // 16.12.2026 ~20:00: усе про підпис в одному підменю (колір, шрифт, розмір)
                JMenu tm = new JMenu(tr("uiedit.sel.text"));
                textItems(tm, s);
                m.add(tm);
            }
            if (face.faceFrame()) {
                JCheckBoxMenuItem frame = new JCheckBoxMenuItem(tr("uiedit.face.frame"), !st.noFrame);
                frame.addActionListener(e -> setStyleOf(s, draft.style(s.id).withNoFrame(!frame.isSelected())));
                m.add(frame);
            }
            if (face.faceBack()) { // 16.12.2026 ~19:30: фон кнопки окремо від рамки
                JCheckBoxMenuItem back = new JCheckBoxMenuItem(tr("uiedit.face.back"), !st.noBack);
                back.addActionListener(e -> setStyleOf(s, draft.style(s.id).withNoBack(!back.isSelected())));
                m.add(back);
                if (!st.noBack) m.add(backAlphaMenu(s));
            }
            JMenu size = new JMenu(tr("uiedit.face.size"));
            item(size, tr("uiedit.face.wider"), () -> setBox(s, 1.1, 1));
            item(size, tr("uiedit.face.narrower"), () -> setBox(s, 1 / 1.1, 1));
            item(size, tr("uiedit.face.taller"), () -> setBox(s, 1, 1.1));
            item(size, tr("uiedit.face.lower"), () -> setBox(s, 1, 1 / 1.1));
            if (!st.plainBox()) {
                size.addSeparator();
                item(size, tr("uiedit.face.sizeReset"), () -> plainBox(s));
            }
            m.add(size);
        }

        private void plainBox(Slot s) {
            draft.bases.remove(s.id);
            setStyleOf(s, draft.style(s.id).withBox(1, 1));
        }

        private void setBox(Slot s, double fw, double fh) {
            UiLayout.Style st = draft.style(s.id);
            setStyleOf(s, st.withBox(st.w * fw, st.h * fh));
        }

        /**
         * 18.12.2026 (гаммер: «"меню та смуга" не зникало, коли гравець щось там обере ... нехай закривається, коли
         * гравець клацне десь в іншому місці або по кнопці»): пункти кольору і непрозорості, після яких меню лишається
         * відкритим. Swing закриває меню в UI пункту на відпусканні миші; тут відпускання саме натискає пункт.
         */
        private JMenuItem stayItem(String text, Icon icon) {
            return new JMenuItem(text, icon) {
                @Override
                protected void processMouseEvent(MouseEvent e) {
                    if (e.getID() == MouseEvent.MOUSE_RELEASED && contains(e.getPoint()) && SwingUtilities.isLeftMouseButton(e)) {
                        doClick(0);
                        return;
                    }
                    super.processMouseEvent(e);
                }
            };
        }

        /**
         * 20.12.2026 (гаммер: «робити фон кожної прозорим чи напівпрозорим ... як з прозорістю бокової панелі»):
         * непрозорість фону однієї кнопки, ті самі 0-100 %, що й у «Непрозорість бокового меню». Меню лишається відкритим,
         * галочка лише на вибраному, кнопка міняється одразу.
         */
        private JMenu backAlphaMenu(final Slot s) {
            JMenu a = new JMenu(tr("uiedit.face.backAlpha"));
            int now = Math.round(draft.style(s.id).backAlpha() * 100);
            for (int v : new int[]{0, 25, 50, 75, 100}) {
                JCheckBoxMenuItem it = stayCheck(v + " %", now == v);
                it.addActionListener(e -> {
                    setStyleOf(s, draft.style(s.id).withBackAlpha(v));
                    for (Component k : a.getMenuComponents())
                        if (k instanceof JCheckBoxMenuItem) ((JCheckBoxMenuItem) k).setSelected(k == it);
                });
                a.add(it);
            }
            return a;
        }

        private JCheckBoxMenuItem stayCheck(String text, boolean on) {
            return new JCheckBoxMenuItem(text, on) {
                @Override
                protected void processMouseEvent(MouseEvent e) {
                    if (e.getID() == MouseEvent.MOUSE_RELEASED && contains(e.getPoint()) && SwingUtilities.isLeftMouseButton(e)) {
                        doClick(0);
                        return;
                    }
                    super.processMouseEvent(e);
                }
            };
        }

        private void item(JComponent m, String text, Runnable r) {
            JMenuItem it = new JMenuItem(text);
            it.addActionListener(e -> r.run());
            m.add(it);
        }

        /** Кнопки «Фон», «Логотип», «Іконка збірки» на панелі редактора. */
        private void artMenu(JButton anchor, int kind) {
            if (com.gummer.launcher.dialog.Emoji.skipToggle(anchor)) return;
            JPopupMenu m = new JPopupMenu();
            com.gummer.launcher.dialog.Emoji.watch(anchor, m);
            artItems(m, kind);
            showMenu(m, anchor, 0, anchor.getHeight());
        }

        private void artItems(JComponent m, int kind) {
            com.skcraft.launcher.Instance i = host.artInstance();
            String lock = host.artLock();
            JMenuItem pick = new JMenuItem(tr("uiedit.art.pick"));
            pick.setEnabled(i != null);
            pick.setToolTipText(lock);
            pick.addActionListener(e -> {
                File f = pickPicture();
                if (f != null) setArt(kind, f);
            });
            m.add(pick);
            File own = i == null ? null : artFile(i, kind);
            JMenuItem std = new JMenuItem(tr(kind == ART_BG ? "uiedit.art.standardBackground" : kind == ART_LOGO ? "uiedit.art.standardLogo" : "uiedit.art.standardIcon"));
            std.setEnabled(own != null && own.isFile());
            std.setToolTipText(lock);
            std.addActionListener(e -> setArt(kind, null));
            m.add(std);
            if (kind == ART_LOGO && scenery != null) {
                final boolean hidden = logoHidden();
                JMenuItem hide = new JMenuItem(tr(hidden ? "uiedit.art.showLogo" : "uiedit.art.hideLogo"));
                hide.addActionListener(e -> setLogoHidden(!hidden));
                m.add(hide);
            }
        }

        private File pickPicture() {
            return new com.gummer.launcher.swing.NativeFileDialog(stack)
                    .title(tr("uiedit.pickPicture"))
                    .filter("PNG, JPG, GIF, BMP", "png", "jpg", "jpeg", "gif", "bmp")
                    .openFile();
        }

        /** Свій фон, логотип чи іконка збірки з картинки source (null: стандартні). До «Зберегти» можна скасувати. */
        private void setArt(final int kind, final File source) {
            final com.skcraft.launcher.Instance i = host.artInstance();
            if (i == null) return;
            final File target = artFile(i, kind);
            if (!backupArt(target)) {
                JOptionPane.showMessageDialog(stack, tr("uiedit.art.failed", target.getName()), tr("uiedit.title"), JOptionPane.WARNING_MESSAGE);
                return;
            }
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    if (source == null) com.gummer.launcher.manage.InstanceArt.clear(target);
                    else if (kind == ART_BG) com.gummer.launcher.manage.InstanceArt.setBackground(i, source);
                    else if (kind == ART_LOGO) com.gummer.launcher.manage.InstanceArt.setLogo(i, source);
                    else com.gummer.launcher.manage.InstanceArt.setIcon(i, source);
                    return null;
                }

                @Override
                protected void done() {
                    failed(this);
                    host.artChanged();
                    refresh();
                }
            }.execute();
        }

        private void failed(SwingWorker<?, ?> w) {
            try {
                w.get();
            } catch (Exception ex) {
                Throwable t = ex.getCause() != null ? ex.getCause() : ex;
                JOptionPane.showMessageDialog(stack, tr("uiedit.art.failed", t.getMessage() != null ? t.getMessage() : t.toString()),
                        tr("uiedit.title"), JOptionPane.WARNING_MESSAGE);
            }
        }

        /** «Додати картинку»: своя картинка на цій збірці, по центру сцени, вибрана. */
        private void addPicture() {
            if (!canScene()) return;
            final File source = pickPicture();
            if (source == null) return;
            final String build = host.build();
            final File target = targetFor(source);
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    takePicture(source, target, PICTURE_MAX);
                    return null;
                }

                @Override
                protected void done() {
                    failed(this);
                    if (!target.isFile() || !editing) return;
                    UiLayout.Decor d = new UiLayout.Decor();
                    d.id = target.getName();
                    d.file = target.getName();
                    d.build = build;
                    d.at = new UiLayout.Spot(0.5, 0.5, 0, 0);
                    BufferedImage img = com.gummer.launcher.manage.InstanceArt.image(target);
                    d.w = img != null ? Math.max(UiLayout.DECOR_MIN, Math.min(260, img.getWidth())) : 200;
                    draft.decor.add(d);
                    sel = d;
                    repaintScene();
                    refresh();
                }
            }.execute();
        }

        private void replacePicture(final UiLayout.Decor d) {
            final File source = pickPicture();
            if (source == null) return;
            final File target = targetFor(source);
            new SwingWorker<Void, Void>() {
                @Override
                protected Void doInBackground() throws Exception {
                    takePicture(source, target, PICTURE_MAX);
                    return null;
                }

                @Override
                protected void done() {
                    failed(this);
                    if (!target.isFile() || !editing) return;
                    d.file = target.getName();
                    repaintScene();
                    refresh();
                }
            }.execute();
        }

        // ---------------------------------------------------------- що під мишею

        private Slot slotAt(Point p) {
            if (!active) return null;
            // спершу ті, що в шарі блоків (вони зверху)
            for (int pass = 0; pass < 2; pass++) {
                for (int i = slots.size() - 1; i >= 0; i--) {
                    Slot s = slots.get(i);
                    if ((s.block.getParent() == overlay) != (pass == 0)) continue;
                    Rectangle u = used(s);
                    if (u != null && u.contains(p)) return s;
                }
            }
            return null;
        }

        private boolean onEdge(Point p) {
            Rectangle side = host.side(this);
            return side != null && Math.abs(p.x - (side.x + side.width)) <= EDGE && p.y >= side.y && p.y < side.y + side.height;
        }

        private String kindAt(Point p) {
            if (onEdge(p)) return "side";
            Rectangle sr = selRect();
            if (sr != null) {
                if (scaleHandle(sr).contains(p)) return "hscale";
                if (rotHandle(sr).distance(p) <= 9) return "hrot";
                if (boxable()) {
                    if (widthHandle(sr).contains(p)) return "hw";
                    if (heightHandle(sr).contains(p)) return "hh";
                }
                Rectangle lr = sel instanceof Slot ? labelRect((Slot) sel) : null;
                if (lr != null && lr.contains(p)) return "label";
            }
            if (slotAt(p) != null) return "block";
            if (decorAt(p) != null) return "decor";
            if (!canScene() || scenery == null) return null;
            Rectangle spl = scenery.splashBounds(this);
            if (spl != null && spl.contains(p)) return "splash";
            Rectangle lb = scenery.logoBounds(this);
            if (lb != null && lb.contains(p)) return "logo";
            Rectangle area = host.area(this);
            return area != null && area.contains(p) ? "bg" : null;
        }

        private void hover(Point p) {
            String k = kindAt(p);
            Slot s = "block".equals(k) ? slotAt(p) : null;
            if (!java.util.Objects.equals(k, hoverKind) || s != hoverSlot) {
                hoverKind = k;
                hoverSlot = s;
                repaint();
                updateKeys(); // 18.12.2026: клавіші того, що під мишею
            }
            // 18.12.2026 (гаммер: «курсор зроби просто курсор (стрілочка)»): над усім звичайна стрілка, що робить елемент,
            // каже підказка біля миші
            setCursor(Cursor.getDefaultCursor());
        }

        // ---------------------------------------------------------- миша

        private void press(Point p, int clicks) {
            String k = kindAt(p);
            if (k == null) return;
            last = p;
            pressAt = p;
            if ("hscale".equals(k) || "hrot".equals(k) || "hw".equals(k) || "hh".equals(k)) {
                Rectangle sr = selRect();
                if (sr == null) return;
                handleCenter = new Point2D.Double(sr.getCenterX(), sr.getCenterY());
                startDist = Math.max(4, handleCenter.distance(p));
                startScale = scaleOf(sel);
                startAngle = angleOf(sel);
                startMouse = Math.atan2(p.y - handleCenter.y, p.x - handleCenter.x);
                startRect = new Rectangle(sr);
                if (sel instanceof Slot) {
                    UiLayout.Style st = draft.style(((Slot) sel).id);
                    startW = st.w;
                    startH = st.h;
                }
                dragKind = k;
                return;
            }
            if ("label".equals(k)) {
                UiLayout.Style st = draft.style(((Slot) sel).id);
                startTx = st.tx;
                startTy = st.ty;
                labelMoved = false;
                com.gummer.launcher.swing.UiFace lf = faceOf((Slot) sel);
                Rectangle la = lf != null ? lf.faceLabel() : null;
                if (lf instanceof JComponent && la != null) {
                    JComponent c = (JComponent) lf;
                    labelHomeX = la.getCenterX() - startTx * c.getWidth();
                    labelHomeY = la.getCenterY() - startTy * c.getHeight();
                } else {
                    labelHomeX = labelHomeY = Double.NaN;
                }
                dragKind = k;
                return;
            }
            if ("splash".equals(k)) {
                sel = SPLASH;
                if (clicks >= 2) editSplashText(); // подвійний клік: свій текст
                repaint();
                return;
            }
            if ("block".equals(k)) {
                Slot s = slotAt(p);
                sel = s;
                if (clicks >= 2) {
                    // подвійний клік: блок на своє звичайне місце (і звичайного розміру, без повороту й кольору)
                    draft.blocks.remove(s.id);
                    draft.styles.remove(s.id);
                    s.drag = null;
                    sel = null;
                    apply();
                    refresh();
                    return;
                }
                dragSlot = s; // винесемо при першому русі (просто клік нічого не міняє)
            } else if ("decor".equals(k)) {
                dragDecor = decorAt(p);
                sel = dragDecor;
                decorFree = decorRect(dragDecor, host.area(this));
            } else if ("logo".equals(k)) {
                sel = LOGO;
            } else {
                sel = null;
            }
            dragKind = k;
            repaint();
        }

        /** Поріг руху миші (px), після якого клік стає перетягуванням. */
        private static final int MOVE = 4;

        /** Перший рух миші з кнопкою: винести її (і сусідів з тієї ж панелі) у шар блоків. */
        private void begin(Slot s) {
            detach(s);
            Rectangle r = fit(s, s.block.getBounds());
            s.drag = r;
            s.block.setBounds(r);
            free = new Rectangle(r);
            origin = new Rectangle(r);
            originSpot = draft.blocks.get(s.id);
            stack.revalidate();
            JRootPane rp = SwingUtilities.getRootPane(stack);
            if (rp != null) rp.validate();
            host.moved();
        }

        /**
         * 16.12.2026 (гаммер: «коли я забираю якусь кнопку шоб її посунути, інші не зсувались»): кнопку виносять з її
         * панелі разом з усіма кнопками-сусідами з тієї ж панелі, кожна рівно там, де стояла. Інакше панель закривала
         * дірку і сусіди пливли.
         */
        private void detach(Slot s) {
            Container home = s.block.getParent();
            if (home == null || home == overlay) return;
            Rectangle area = host.area(overlay);
            List<Slot> group = new ArrayList<Slot>();
            List<Rectangle> at = new ArrayList<Rectangle>();
            for (Slot o : slots) {
                // 16.12.2026 ~19:10: і кнопки з вкладених панелей (смуга «Помічник / Моди / Налаштування збірки» лежить
                // в одній панелі з «Запуском»): інакше після виносу «Запуску» смуга з'їжджала на його місце, а сам
                // «Запуск» відсувало вгору
                Container op = o.block.getParent();
                if (op == null || op == overlay || !(op == home || SwingUtilities.isDescendingFrom(op, home)) || (o != s && !o.block.isVisible())) continue;
                group.add(o);
                at.add(fit(o, SwingUtilities.convertRectangle(op, o.block.getBounds(), overlay)));
            }
            Rectangle all = null;
            for (Rectangle r : at) all = all == null ? new Rectangle(r) : all.union(r);
            double[] anchor = area != null && all != null ? UiLayout.anchorOf(all, area) : null;
            for (int i = 0; i < group.size(); i++) {
                Slot o = group.get(i);
                toOverlay(o);
                o.block.setBounds(at.get(i));
                // 18.12.2026: спільний центр групи в частках сцени, тож у вужчому вікні група не розсипається
                if (anchor != null) draft.blocks.put(o.id, UiLayout.spotOf(at.get(i), all, area, host.zoomOf(o.id), anchor[0], anchor[1]));
            }
        }

        /**
         * Той розмір, з яким кнопка стоїть окремо (у панелі вона буває ширша чи вужча), по центру старого місця: інакше
         * після відпускання вона мінялась і налазила на сусіда.
         */
        private Rectangle fit(Slot s, Rectangle r) {
            Dimension d = natural(s);
            if (d == null || d.width <= 0 || d.height <= 0 || (d.width == r.width && d.height == r.height)) return new Rectangle(r);
            // по центру того, що видно: наліпка «Грати з другом» стоїть праворуч у рядку на всю ширину, і по центру
            // рядка вона стрибала на середину сцени
            Rectangle c = used(s, r);
            if (c == null) c = r;
            return new Rectangle(c.x + (c.width - d.width) / 2, c.y + (c.height - d.height) / 2, d.width, d.height);
        }

        /** Прямокутник розміру r по центру місця at. */
        private Rectangle centered(Rectangle r, Rectangle at) {
            return new Rectangle(at.x + (at.width - r.width) / 2, at.y + (at.height - r.height) / 2, r.width, r.height);
        }

        /**
         * Сусіди, на яких налазить кнопка s, відсуваються найкоротшим шляхом (убік у ряду, вгору чи вниз у стовпчику), а
         * ті, на кого налазять вони, ланцюжком далі в той самий бік. Між ними 4 px, як у хотбарі. Не вміщаються в сцену:
         * далі їх розставить звичайна розкладка.
         */
        private void makeRoom(Slot s, Slot skip, Rectangle area) {
            final int gap = 4;
            List<Slot> moved = new ArrayList<Slot>();
            List<Object[]> queue = new ArrayList<Object[]>(); // {хто штовхає, dx-напрямок, dy-напрямок}
            queue.add(new Object[]{s, 0, 0});
            for (int guard = 0; !queue.isEmpty() && guard < 64; guard++) {
                Object[] q = queue.remove(0);
                Slot pusher = (Slot) q[0];
                int dirX = (Integer) q[1], dirY = (Integer) q[2];
                Rectangle pu = used(pusher, pusher.block.getBounds());
                if (pu == null) continue;
                for (Slot o : slots) {
                    if (o == pusher || o == s || o == skip || o.block.getParent() != overlay || !o.block.isVisible()) continue;
                    Rectangle ou = used(o, o.block.getBounds());
                    if (ou == null || !ou.intersects(pu)) continue;
                    int ox = Math.min(pu.x + pu.width, ou.x + ou.width) - Math.max(pu.x, ou.x);
                    int oy = Math.min(pu.y + pu.height, ou.y + ou.height) - Math.max(pu.y, ou.y);
                    int dx = dirX, dy = dirY;
                    if (dx == 0 && dy == 0) {
                        if (ox <= oy) dx = ou.getCenterX() < pu.getCenterX() ? -1 : 1;
                        else dy = ou.getCenterY() < pu.getCenterY() ? -1 : 1;
                    }
                    int mx = dx < 0 ? pu.x - gap - (ou.x + ou.width) : dx > 0 ? pu.x + pu.width + gap - ou.x : 0;
                    int my = dy < 0 ? pu.y - gap - (ou.y + ou.height) : dy > 0 ? pu.y + pu.height + gap - ou.y : 0;
                    Rectangle nb = new Rectangle(o.block.getBounds());
                    nb.translate(mx, my);
                    o.block.setBounds(nb);
                    if (!moved.contains(o)) moved.add(o);
                    queue.add(new Object[]{o, dx, dy});
                }
            }
            for (Slot o : moved) {
                UiLayout.Spot sp = draft.blocks.get(o.id);
                Rectangle r = UiLayout.clamp(o.block.getBounds(), area);
                draft.blocks.put(o.id, sp != null ? UiLayout.spotOf(r, area, host.zoomOf(o.id), sp.ax, sp.ay) : UiLayout.spotOf(r, area, host.zoomOf(o.id)));
            }
        }

        /** Де кнопка стояла, коли її взяли (сюди стане та, з якою вона поміняється), і її прив'язка тоді. */
        private Rectangle origin;
        private UiLayout.Spot originSpot;
        /** Кнопка під мишею, з якою поміняється та, що її тягнуть (null: просто кладемо). */
        private Slot swapWith;

        /** Інша кнопка під мишею (не та, що її тягнуть). */
        private Slot otherAt(Point p) {
            for (int pass = 0; pass < 2; pass++) {
                for (int i = slots.size() - 1; i >= 0; i--) {
                    Slot o = slots.get(i);
                    if (o == dragSlot || (o.block.getParent() == overlay) != (pass == 0)) continue;
                    Rectangle u = used(o);
                    if (u != null && u.contains(p)) return o;
                }
            }
            return null;
        }

        // ---------------------------------------------------------- примагнічення

        /** Під час перетягування: де був би блок без примагнічення (рух миші як є). */
        private Rectangle free;
        /** Напрямні, до яких блок зараз примагнічено: {0 вертикальна | 1 горизонтальна, де, від, до}. */
        private final List<int[]> guides = new ArrayList<int[]>();

        /** Темна підкладка винесеної кнопки хотбара (по 4 px з боків): кнопки рівняються самі, а відступ рахує й її. */
        private int pad(Slot s, boolean out) {
            UiLayout.Style st = styleOf(s);
            if (st != null && st.noBack && st.noFrame) return 0; // без фону і рамки підкладки немає (paintPlates)
            return s.pill && out ? 4 : 0;
        }

        /**
         * 16.12.2026 (гаммер: «примагнічення по сітці, шоб кнопки можна було одна під другу гарно поставити або поряд»):
         * блок, що його тягнуть, ближче ніж SNAP px до лінії іншого блоку (лівий, правий край, центр, «впритул» з
         * відступом GAP з будь-якого боку) чи сцени (краї з відступом EDGE чи впритул, центр) стає рівно на неї, окремо по
         * горизонталі й вертикалі. Alt вимикає. Лінію, до якої прилип, видно пунктиром.
         */
        private Rectangle snap(Rectangle r) {
            guides.clear();
            Rectangle v = used(dragSlot, r);
            if (v == null) return r;
            int mine = pad(dragSlot, true);
            int t = (int) Math.round(SNAP * Math.max(1.0, host.zoom()));
            List<int[]> xs = new ArrayList<int[]>(), ys = new ArrayList<int[]>(); // {позиція v.x чи v.y, лінія, від, до}
            List<Rectangle> others = new ArrayList<Rectangle>();
            for (Slot o : slots) {
                if (o == dragSlot || !o.block.isVisible() || o.block.getParent() == null || !o.block.getParent().isVisible()) continue;
                Rectangle ob = used(o, SwingUtilities.convertRectangle(o.block.getParent(), o.block.getBounds(), stack));
                if (ob == null) continue;
                others.add(ob);
                int r0 = ob.x + ob.width, b0 = ob.y + ob.height;
                final int GAP = UiPlace.GAP + mine + pad(o, o.block.getParent() == overlay); // впритул: між підкладками GAP
                xs.add(new int[]{ob.x, ob.x, ob.y, b0});
                xs.add(new int[]{r0 - v.width, r0, ob.y, b0});
                xs.add(new int[]{ob.x + (ob.width - v.width) / 2, ob.x + ob.width / 2, ob.y, b0});
                xs.add(new int[]{r0 + GAP, r0 + GAP / 2, ob.y, b0});
                xs.add(new int[]{ob.x - GAP - v.width, ob.x - GAP / 2, ob.y, b0});
                ys.add(new int[]{ob.y, ob.y, ob.x, r0});
                ys.add(new int[]{b0 - v.height, b0, ob.x, r0});
                ys.add(new int[]{ob.y + (ob.height - v.height) / 2, ob.y + ob.height / 2, ob.x, r0});
                ys.add(new int[]{b0 + GAP, b0 + GAP / 2, ob.x, r0});
                ys.add(new int[]{ob.y - GAP - v.height, ob.y - GAP / 2, ob.x, r0});
            }
            Rectangle a = host.area(stack);
            if (a != null) {
                int ar = a.x + a.width, ab = a.y + a.height;
                // 22.12.2026: край сцени тримає дві лінії, з відступом EDGE і впритул (хто тягне в самий кут, той туди і хоче);
                // впритул стають видимі пікселі картинки, а не її прозорі поля
                Rectangle e = seen(dragSlot, r);
                int l0 = v.x - e.x, t0 = v.y - e.y, r0 = v.x + v.width - e.x - e.width, b0 = v.y + v.height - e.y - e.height;
                for (int EDGE : new int[]{mine, UiPlace.EDGE + mine}) {
                    xs.add(new int[]{a.x + EDGE + l0, a.x + EDGE, a.y, ab});
                    xs.add(new int[]{ar - EDGE - v.width + r0, ar - EDGE, a.y, ab});
                    ys.add(new int[]{a.y + EDGE + t0, a.y + EDGE, a.x, ar});
                    ys.add(new int[]{ab - EDGE - v.height + b0, ab - EDGE, a.x, ar});
                }
                xs.add(new int[]{a.x + (a.width - v.width) / 2, a.x + a.width / 2, a.y, ab});
                ys.add(new int[]{a.y + (a.height - v.height) / 2, a.y + a.height / 2, a.x, ar});
            }
            // найближчі лінії по x і по y, але лише ті, де кнопка не налазить на сусіда (інакше після відпускання її
            // однаково відсунуло б); не підходить найближча: наступна, далі без примагнічення по цій осі
            // налазить на сусіда: магніт ловить утричі далі й відводить на найближче вільне місце поруч
            if (UiLayout.hits(v, others, UiPlace.GAP)) t *= 3;
            List<int[]> cx = near(xs, v.x, t), cy = near(ys, v.y, t);
            int[] bx = null, by = null;
            int bestCost = Integer.MAX_VALUE;
            for (int[] x : cx) {
                for (int[] y : cy) {
                    int ddx = x != null ? x[0] - v.x : 0, ddy = y != null ? y[0] - v.y : 0;
                    // вісь без магніту коштує більше за будь-яку лінію поруч: спершу обидві, потім одна
                    int cost = (x != null ? Math.abs(ddx) : t + 1) + (y != null ? Math.abs(ddy) : t + 1);
                    if (cost >= bestCost) continue;
                    Rectangle tryV = new Rectangle(v);
                    tryV.translate(ddx, ddy);
                    if ((x != null || y != null) && UiLayout.hits(tryV, others, UiPlace.GAP)) continue;
                    bestCost = cost;
                    bx = x;
                    by = y;
                }
            }
            int dx = bx != null ? bx[0] - v.x : 0, dy = by != null ? by[0] - v.y : 0;
            Rectangle out = new Rectangle(r);
            out.translate(dx, dy);
            v.translate(dx, dy);
            if (bx != null) guides.add(new int[]{0, bx[1], Math.min(bx[2], v.y), Math.max(bx[3], v.y + v.height)});
            if (by != null) guides.add(new int[]{1, by[1], Math.min(by[2], v.x), Math.max(by[3], v.x + v.width)});
            return out;
        }

        /** Лінії ближче t від at, від найближчої; останній елемент null («без примагнічення»). */
        private List<int[]> near(List<int[]> cands, int at, int t) {
            List<int[]> out = new ArrayList<int[]>();
            for (int[] c : cands) if (Math.abs(c[0] - at) <= t) out.add(c);
            out.sort((a, b) -> Integer.compare(Math.abs(a[0] - at), Math.abs(b[0] - at)));
            out.add(null);
            return out;
        }

        /** Рожева лінія через середину кнопки c, до якої примагнічено підпис (повернута кнопка: без лінії). */
        private void labelGuide(Slot s, JComponent c, boolean vertical) {
            UiLayout.Style st = styleOf(s);
            if (st != null && Math.abs(st.angle) > 0.05) return;
            Rectangle r = faceToStack(s, c, new Rectangle(0, 0, c.getWidth(), c.getHeight())).getBounds();
            Point o = SwingUtilities.convertPoint(stack, 0, 0, this);
            r.translate(o.x, o.y);
            if (vertical) guides.add(new int[]{0, r.x + r.width / 2, r.y + 8, r.y + r.height - 8});
            else guides.add(new int[]{1, r.y + r.height / 2, r.x + 8, r.x + r.width - 8});
        }

        private void drag(Point p, boolean noSnap) {
            if (dragKind == null || last == null) return;
            int dx = p.x - last.x, dy = p.y - last.y;
            last = p;
            if ("block".equals(dragKind) && dragSlot != null && dragSlot.drag == null) {
                if (pressAt == null || p.distance(pressAt) < MOVE) {
                    last = pressAt;
                    return;
                }
                begin(dragSlot);
                dx = p.x - pressAt.x;
                dy = p.y - pressAt.y;
            }
            if ("block".equals(dragKind) && dragSlot != null && dragSlot.drag != null) {
                Rectangle area = host.area(overlay);
                // 16.12.2026 (гаммер: «коли гравець кнопку поставить на кнопку, вони помінялись місцями»): миша над
                // іншою кнопкою: без магніту, ту кнопку підсвічено, після відпускання вони міняються місцями
                swapWith = otherAt(p);
                if (swapWith != null) noSnap = true;
                if (free == null) free = new Rectangle(dragSlot.drag);
                free.translate(dx, dy);
                if (area != null) free = inArea(dragSlot, free, area);
                Rectangle r;
                if (noSnap) {
                    guides.clear();
                    r = new Rectangle(free);
                } else {
                    r = snap(free);
                }
                if (area != null) r = inArea(dragSlot, r, area);
                dragSlot.drag = r;
                dragSlot.block.setBounds(r);
                dragSlot.block.validate();
                stack.repaint();
            } else if (("hw".equals(dragKind) || "hh".equals(dragKind)) && sel instanceof Slot && startRect != null && pressAt != null) {
                // ширина від правого краю, висота від нижнього; кнопка, прив'язана до центру, росте в обидва боки, тож удвічі
                Slot s = (Slot) sel;
                own(s);
                UiLayout.Style st = draft.style(s.id);
                UiLayout.Spot sp = draft.blocks.get(s.id);
                if ("hw".equals(dragKind)) {
                    double k = sp != null && sp.ax == 0.5 ? 2.0 : 1.0;
                    double w = startW * Math.max(4, startRect.width + k * (p.x - pressAt.x)) / Math.max(4, startRect.width);
                    draft.setStyle(s.id, st.withBox(w, st.h));
                } else {
                    double k = sp != null && sp.ay == 0.5 ? 2.0 : 1.0;
                    double h = startH * Math.max(4, startRect.height + k * (p.y - pressAt.y)) / Math.max(4, startRect.height);
                    draft.setStyle(s.id, st.withBox(st.w, h));
                }
                styled();
            } else if ("label".equals(dragKind) && sel instanceof Slot && pressAt != null) {
                // 16.12.2026 ~19:30: підпис по кнопці. Рух миші переводиться в координати самої кнопки (без повороту
                // і розміру), а зсув пишеться в частках її ширини і висоти
                Slot s = (Slot) sel;
                com.gummer.launcher.swing.UiFace f = faceOf(s);
                if (f instanceof JComponent && (labelMoved || p.distance(pressAt) >= MOVE)) {
                    labelMoved = true;
                    own(s);
                    UiLayout.Style st = draft.style(s.id);
                    double mx = p.x - pressAt.x, my = p.y - pressAt.y;
                    UiLayout.Style cur = styleOf(s);
                    if (cur != null) {
                        AffineTransform t = turn(s, s.block.getBounds(), cur);
                        Point2D d = new Point2D.Double(mx, my);
                        try {
                            t.createInverse().deltaTransform(d, d);
                            mx = d.getX();
                            my = d.getY();
                        } catch (java.awt.geom.NoninvertibleTransformException ignored) {
                            // розмір не буває нульовим, але про всяк випадок рух як є
                        }
                    }
                    JComponent c = (JComponent) f;
                    int cw = Math.max(8, c.getWidth()), ch = Math.max(8, c.getHeight());
                    double nx = startTx + mx / cw, ny = startTy + my / ch;
                    guides.clear();
                    if (!noSnap && !Double.isNaN(labelHomeX)) {
                        // 16.12.2026 ~19:35 (гаммер: «примагнічення до середини»): центр підпису липне до середини кнопки
                        // (рожева лінія) і до свого звичайного місця; з Alt вільно
                        double snap = 6;
                        double cx = labelHomeX + nx * cw, cy = labelHomeY + ny * ch;
                        if (Math.abs(cx - cw / 2.0) < snap) {
                            nx = (cw / 2.0 - labelHomeX) / cw;
                            labelGuide(s, c, true);
                        } else if (Math.abs(nx * cw) < snap) {
                            nx = 0;
                        }
                        if (Math.abs(cy - ch / 2.0) < snap) {
                            ny = (ch / 2.0 - labelHomeY) / ch;
                            labelGuide(s, c, false);
                        } else if (Math.abs(ny * ch) < snap) {
                            ny = 0;
                        }
                    }
                    draft.setStyle(s.id, st.withText(nx, ny));
                    syncFaces();
                    syncHits();
                    repaintScene();
                    repaint();
                }
            } else if ("hscale".equals(dragKind) && handleCenter != null) {
                setScale(sel, startScale * handleCenter.distance(p) / startDist);
            } else if ("hrot".equals(dragKind) && handleCenter != null) {
                double a = startAngle + Math.toDegrees(Math.atan2(p.y - handleCenter.y, p.x - handleCenter.x) - startMouse);
                // до прямих кутів прилипає за 6 градусів, з Shift крок 15
                if (shiftDown) a = Math.round(a / 15.0) * 15.0;
                else if (Math.abs(a - Math.round(a / 90.0) * 90.0) < 6) a = Math.round(a / 90.0) * 90.0;
                setAngle(sel, a);
            } else if ("decor".equals(dragKind) && dragDecor != null && decorFree != null) {
                Rectangle area = host.area(this);
                if (area != null) {
                    decorFree.translate(dx, dy);
                    decorFree = UiLayout.clamp(decorFree, area);
                    dragDecor.at = UiLayout.spotOf(decorFree, area, host.zoom());
                    repaintScene();
                    refresh();
                }
            } else if ("side".equals(dragKind)) {
                Rectangle side = host.side(this);
                if (side != null && host.sideBase() > 0) {
                    double f = Math.max(host.sideMin(), UiLayout.clampSide((p.x - side.x) / (double) host.sideBase()));
                    draft.side = f;
                    host.setSide(f);
                    refresh();
                }
            } else if ("logo".equals(dragKind) && scenery != null) {
                scenery.moveLogo(dx, dy);
                keepScene();
            } else if ("bg".equals(dragKind) && scenery != null) {
                scenery.moveBackground(dx, dy);
                keepScene();
            }
        }

        /**
         * 18.12.2026 (гаммер: ряд «Налаштування, Вікі, Підтримка» на весь екран у вікні розсипався): кнопка, поставлена
         * поруч з іншою винесеною кнопкою (в одному ряду чи стовпчику, зазор до 24 px), бере її прив'язку і тримає
         * відстань до неї. Сусіда немає: як раніше, до краю чи частками сцени.
         */
        private UiLayout.Spot spotNear(Slot s, Rectangle r, Rectangle area) {
            Rectangle mine = used(s, r);
            if (mine == null) mine = r;
            List<Rectangle> near = new ArrayList<Rectangle>();
            List<UiLayout.Spot> spots = new ArrayList<UiLayout.Spot>();
            for (Slot o : slots) {
                if (o == s || o.block.getParent() != overlay || !o.block.isVisible()) continue;
                UiLayout.Spot sp = draft.blocks.get(o.id);
                Rectangle u = used(o);
                if (sp == null || u == null) continue;
                near.add(u);
                spots.add(sp);
            }
            int i = UiLayout.neighbor(mine, near, com.formdev.flatlaf.util.UIScale.scale(24));
            return i >= 0 ? UiLayout.spotLike(r, spots.get(i), area, host.zoomOf(s.id)) : UiLayout.spotOf(r, area, host.zoomOf(s.id));
        }

        private void release() {
            if ("block".equals(dragKind) && dragSlot != null && dragSlot.drag != null) {
                Rectangle area = host.area(overlay);
                List<Rectangle> others = new ArrayList<Rectangle>();
                for (Slot o : slots) {
                    if (o == dragSlot) continue;
                    Rectangle u = used(o);
                    if (u != null) others.add(u);
                }
                Rectangle r = dragSlot.drag;
                if (swapWith != null && area != null && origin != null) {
                    // кожна стає по центру місця іншої; більша розсуває сусідів у ряду (чи стовпчику) убік, на
                    // скільки треба, щоб не накладались (гаммер: «вони мають гарно заміститись, а не накладатись»)
                    Slot b = swapWith;
                    detach(b);
                    Rectangle br = new Rectangle(b.block.getBounds());
                    Rectangle ar = centered(fit(dragSlot, dragSlot.drag), br);
                    Rectangle bn = centered(fit(b, br), origin);
                    dragSlot.block.setBounds(ar);
                    b.block.setBounds(bn);
                    b.drag = null;
                    // кожна бере прив'язку місця, на яке стала (кнопка в ряду, прив'язаному до краю, лишається в ньому)
                    UiLayout.Spot was = draft.blocks.get(b.id), mine = originSpot;
                    draft.blocks.put(dragSlot.id, was != null ? UiLayout.spotOf(ar, area, host.zoomOf(dragSlot.id), was.ax, was.ay) : UiLayout.spotOf(ar, area, host.zoomOf(dragSlot.id)));
                    draft.blocks.put(b.id, mine != null ? UiLayout.spotOf(bn, area, host.zoomOf(b.id), mine.ax, mine.ay) : UiLayout.spotOf(bn, area, host.zoomOf(b.id)));
                    makeRoom(dragSlot, b, area);
                    makeRoom(b, dragSlot, area);
                } else if (area != null) {
                    // 16.12.2026 ~19:00 (гаммер: наліпка «Грати з другом» бігає по вертикалі, «тільки якщо її ліпити до
                    // чогось правим боком»): накладання за тим, що видно, як у магніту. Повний прямокутник наліпки має
                    // праворуч прозоре поле (10 px у Liquid Glass, 28 у Класиці), і впритул воно налазило на сусіда:
                    // avoid відсував наліпку спершу по вертикалі
                    Rectangle v = used(dragSlot, r);
                    if (v != null) {
                        Rectangle v2 = UiLayout.avoid(v, area, others, UiLayout.spotOf(v, area, host.zoom()), 0);
                        r = new Rectangle(r);
                        r.translate(v2.x - v.x, v2.y - v.y);
                    } else {
                        r = UiLayout.avoid(r, area, others, UiLayout.spotOf(r, area, host.zoom()), 0);
                    }
                    draft.blocks.put(dragSlot.id, spotNear(dragSlot, r, area));
                }
                dragSlot.drag = null;
                stack.revalidate();
                host.moved();
            }
            if (("hscale".equals(dragKind) || "hrot".equals(dragKind) || "hw".equals(dragKind) || "hh".equals(dragKind)) && sel instanceof Slot) {
                // більша чи повернута кнопка не налазить на сусідів: ті відходять убік (гаммер: кнопки на кнопки не ставити)
                Rectangle area = host.area(overlay);
                if (area != null) makeRoom((Slot) sel, null, area);
                stack.revalidate();
            }
            dragSlot = null;
            dragKind = null;
            dragDecor = null;
            decorFree = null;
            handleCenter = null;
            startRect = null;
            last = null;
            free = null;
            origin = null;
            swapWith = null;
            guides.clear();
            doLayout(); // панель відходить з-під того, що щойно поклали
            refresh();
        }

        private void wheel(Point p, double rotation, boolean turn) {
            String k = kindAt(p);
            if (rotation == 0) return;
            double f = Math.pow(1.06, -rotation);
            if ("label".equals(k) && sel instanceof Slot && !turn) {
                // 16.12.2026 ~19:35 (гаммер: «текст в кнопках теж щоб можна було обрати розмір»): над підписом
                // вибраної кнопки коліщатко змінює розмір підпису
                Slot s = (Slot) sel;
                own(s);
                draft.setStyle(s.id, draft.style(s.id).withTextSize(draft.style(s.id).ts * f));
                syncFaces();
                syncHits();
                repaintScene();
                repaint();
                return;
            }
            // 16.12.2026: коліщатко міняє розмір будь-чого, з Shift чи Ctrl повертає на 5 градусів
            Object what = "block".equals(k) ? slotAt(p) : "decor".equals(k) ? decorAt(p) : "logo".equals(k) ? LOGO
                    : "splash".equals(k) ? SPLASH : null;
            if (what != null && (turn || !"logo".equals(k))) {
                sel = what;
                if (turn) setAngle(what, angleOf(what) + (rotation > 0 ? 5 : -5));
                else setScale(what, scaleOf(what) * f);
                if (what instanceof Slot) {
                    Rectangle area = host.area(overlay);
                    if (area != null) makeRoom((Slot) what, null, area);
                    stack.revalidate();
                }
                return;
            }
            if (scenery == null) return;
            if ("logo".equals(k)) {
                scenery.scaleLogo(f);
                keepScene();
            } else if ("bg".equals(k)) {
                scenery.scaleBackground(f);
                keepScene();
            }
        }

        // ---------------------------------------------------------- малювання

        @Override
        protected void paintComponent(Graphics g) {
            Graphics2D g2 = (Graphics2D) g.create();
            try {
                g2.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g2.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
                g2.setColor(new Color(0, 0, 0, 60));
                Rectangle area = host.area(this);
                if (area != null) g2.fillRect(area.x, area.y, area.width, area.height);
                Font f = getFont() != null ? getFont() : new JLabel().getFont();
                g2.setFont(Fonts.derive(f, Font.BOLD, 12f));
                labels.clear();
                List<Rectangle> drawn = new ArrayList<Rectangle>();
                for (Slot s : slots) {
                    Rectangle u = used(s);
                    if (u == null || !active) continue;
                    boolean swapping = swapWith != null && (s == dragSlot || s == swapWith);
                    boolean clash = !swapping && UiLayout.hits(u, drawn, 0);
                    if (!swapping) drawn.add(u);
                    boolean hot = s == hoverSlot || s == dragSlot || s == sel;
                    if (s == swapWith) {
                        outline(g2, u, new Color(0x4FC3FF), tr("uiedit.swap"));
                        continue;
                    }
                    Color c = clash ? new Color(0xFF5A5A) : hot ? new Color(0x8CE04A) : new Color(255, 255, 255, 200);
                    // 16.12.2026: підпис лише в того, що під мишею (дрібні кнопки в колонці інакше накладались підписами)
                    outline(g2, u, c, hot || clash ? s.label : null);
                }
                if (canScene() && scenery != null) {
                    Rectangle lb = scenery.logoBounds(this);
                    if (lb != null) {
                        boolean hot = "logo".equals(hoverKind) || "logo".equals(dragKind) || sel == LOGO;
                        outline(g2, lb, hot ? new Color(0xFFD84A) : new Color(255, 216, 74, 150), hot ? tr("uiedit.logo") : null);
                    }
                }
                // 16.12.2026: свої картинки гравця (бірюзові рамки)
                Rectangle da = host.area(this);
                Point mouse = getMousePosition();
                for (UiLayout.Decor d : decorShown()) {
                    Rectangle dr = decorBounds(d, da);
                    if (dr == null) continue;
                    boolean hot = d == sel || d == dragDecor || (mouse != null && dr.contains(mouse) && "decor".equals(hoverKind));
                    outline(g2, dr, hot ? new Color(0x3DDBC4) : new Color(61, 219, 196, 140), hot ? tr("uiedit.picture") : null);
                }
                Rectangle sr = selRect();
                if (sr != null) {
                    // ручки вибраного: квадрат у куті змінює розмір, кружечок угорі повертає
                    Rectangle h = scaleHandle(sr);
                    Point2D rp = rotHandle(sr);
                    g2.setColor(new Color(0x8CE04A));
                    g2.drawLine((int) rp.getX(), (int) rp.getY() + 7, (int) rp.getX(), sr.y - 4);
                    g2.fillRoundRect(h.x, h.y, h.width, h.height, 4, 4);
                    g2.fillOval((int) rp.getX() - 7, (int) rp.getY() - 7, 14, 14);
                    g2.setColor(new Color(16, 18, 22));
                    Edge.pill(g2, h.x, h.y, h.width, h.height, 4, null, g2.getColor());
                    Edge.pill(g2, (int) rp.getX() - 7, (int) rp.getY() - 7, 14, 14, 14, null, g2.getColor());
                    if (boxable()) {
                        // 16.12.2026 ~19:00: ширина і висота кнопки окремо (білі ручки)
                        for (Rectangle e : new Rectangle[]{widthHandle(sr), heightHandle(sr)}) {
                            g2.setColor(Color.WHITE);
                            g2.fillRoundRect(e.x, e.y, e.width, e.height, 4, 4);
                            g2.setColor(new Color(16, 18, 22));
                            Edge.pill(g2, e.x, e.y, e.width, e.height, 4, null, g2.getColor());
                        }
                    }
                    // 16.12.2026 ~19:30: підпис вибраної кнопки тягнеться окремо (світло-жовта рамка, під мишею з назвою)
                    Rectangle lr = sel instanceof Slot ? labelRect((Slot) sel) : null;
                    if (lr != null) {
                        boolean hot = "label".equals(hoverKind) || "label".equals(dragKind);
                        outline(g2, lr, hot ? new Color(0xFFF07A) : new Color(255, 240, 122, 130), hot ? tr("uiedit.face.label") : null);
                    }
                }
                if (canScene() && scenery != null) {
                    // 16.12.2026 ~19:00: пульсуючий текст (помаранчева рамка лише під мишею чи вибраний)
                    Rectangle spl = scenery.splashBounds(this);
                    if (spl != null && ("splash".equals(hoverKind) || sel == SPLASH)) outline(g2, spl, new Color(0xFFA040), tr("uiedit.splash"));
                }
                if (!guides.isEmpty()) {
                    // 16.12.2026: лінії, до яких примагнічено блок
                    Stroke was = g2.getStroke();
                    g2.setColor(new Color(0xFF4FD8));
                    g2.setStroke(new BasicStroke(1.5f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER, 1f, new float[]{4f, 3f}, 0f));
                    for (int[] l : guides) {
                        if (l[0] == 0) g2.drawLine(l[1], l[2] - 8, l[1], l[3] + 8);
                        else g2.drawLine(l[2] - 8, l[1], l[3] + 8, l[1]);
                    }
                    g2.setStroke(was);
                }
                Rectangle side = host.side(this);
                if (side != null) {
                    boolean hot = "side".equals(hoverKind) || "side".equals(dragKind);
                    g2.setColor(hot ? new Color(0x8CE04A) : new Color(255, 255, 255, 120));
                    int x = side.x + side.width;
                    g2.fillRoundRect(x - 2, side.y + side.height / 2 - 40, 4, 80, 4, 4);
                }
                paintHelp(g2); // 16.12.2026 ~20:00
            } finally {
                g2.dispose();
            }
        }

        /** Підписи, вже намальовані в цьому кадрі (щоб не лягали один на одного). */
        private final List<Rectangle> labels = new ArrayList<Rectangle>();

        private void outline(Graphics2D g2, Rectangle r, Color c, String label) {
            Stroke was = g2.getStroke();
            g2.setColor(c);
            g2.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND, 1f, new float[]{7f, 5f}, 0f));
            g2.drawRoundRect(r.x - 4, r.y - 4, r.width + 8, r.height + 8, 12, 12); // edge-ok: пунктир редактора
            g2.setStroke(was);
            if (label == null || label.isEmpty()) return;
            FontMetrics fm = g2.getFontMetrics();
            int w = fm.stringWidth(label) + 14, h = fm.getHeight() + 4;
            int x = Math.max(2, Math.min(r.x - 4, getWidth() - w - 2));
            // над рамкою; немає місця (блок біля верху) чи там уже інший підпис: усередині рамки вгорі
            Rectangle at = new Rectangle(x, r.y - 6 - h, w, h);
            if (at.y < 2 || UiLayout.hits(at, labels, 2)) at.y = r.y + 2;
            labels.add(at);
            int y = at.y;
            g2.setColor(new Color(16, 18, 22, 220));
            g2.fillRoundRect(x, y, w, h, h, h);
            g2.setColor(c);
            g2.drawString(label, x + 7, y + 2 + fm.getAscent());
        }
    }
}
