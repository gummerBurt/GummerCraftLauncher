/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.prefs;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.util.Json;

import java.awt.Dimension;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 16.12.2026 (гаммер: «редактор інтерфейсу ... довільно попересовувати кнопки, лого збірки, бекграунд збірки,
 * збільшити або зменшити бокове меню»): розкладка, яку гравець зібрав у редакторі інтерфейсу. Окремо для кожного
 * вигляду ({@code glass}, {@code classic}; у Бібліотеці редактора немає), у {@code launcher-ui.json} під ключем
 * {@value #PREF}, тож переживає оновлення лаунчера.
 *
 * <p><b>Блок</b> (група кнопок) пам'ятає не пікселі, а прив'язку ({@link Spot}): до якого краю сцени він ближчий по
 * кожній осі (третини сцени) і відстань від того краю в логічних пікселях (ділиться на множник масштабу вікна). Тому
 * блок у правому нижньому куті на весь екран лишається в правому нижньому куті і у вікні, а за межі сцени ніколи не
 * виходить ({@link #place}). Блоку без запису немає в {@code blocks}: він стоїть там, де його ставить сам вигляд.</p>
 *
 * <p><b>Логотип і фон</b> свої для кожної збірки ({@code scenes}, ключ: назва теки збірки): зсув як частка ширини і
 * висоти вікна та множник розміру, шість чисел {@code [лого x, y, розмір, фон x, y, розмір]}.</p>
 *
 * <p><b>Бокове меню:</b> множник ширини {@code side}, {@link #SIDE_MIN}..{@link #SIDE_MAX}.</p>
 *
 * <p>Невідомі блоки, ключі і зіпсований текст просто ігноруються: таке місце стає стандартним.</p>
 */
public final class UiLayout {

    public static final String PREF = "uiLayout";
    public static final double SIDE_MIN = 0.8, SIDE_MAX = 1.6;
    /** Множники розміру логотипа і фону з редактора. */
    public static final double LOGO_MIN = 0.3, LOGO_MAX = 3.0, BG_MAX = 3.0;

    private static final ObjectMapper MAPPER = Json.newMapper();

    private UiLayout() {
    }

    /**
     * Прив'язка блоку: ax, ay = 0 (лівий/верхній край), 0.5 (центр), 1 (правий/нижній край); x, y відстань від нього.
     * <p>
     * 18.12.2026 (гаммер: «я поставив картинку в лівій половині повноекранного, а у віконній вона опинилась чітко
     * посередині екрану»): у прив'язки до центру ще fx, fy, місце в частках сцени (центр групи мінус центр сцени,
     * поділене на ширину чи висоту сцени). Тоді «лівіше центру на чверть» лишається так само і у вузькому вікні, а x, y
     * у пікселях дають лише зсув кнопки від центру її групи (кнопки, винесені разом, не розсипаються). Старі збереження
     * без fx, fy (0) стоять, як стояли.
     */
    public static final class Spot {
        public final double ax, ay, x, y, fx, fy;

        public Spot(double ax, double ay, double x, double y) {
            this(ax, ay, x, y, 0, 0);
        }

        public Spot(double ax, double ay, double x, double y, double fx, double fy) {
            this.ax = anchor(ax);
            this.ay = anchor(ay);
            this.x = x;
            this.y = y;
            this.fx = this.ax == 0.5 ? frac(fx) : 0;
            this.fy = this.ay == 0.5 ? frac(fy) : 0;
        }

        private static double anchor(double a) {
            return a < 0.25 ? 0 : a > 0.75 ? 1 : 0.5;
        }

        private static double frac(double f) {
            return Double.isNaN(f) || Double.isInfinite(f) ? 0 : Math.max(-0.5, Math.min(0.5, f));
        }

        @Override
        public boolean equals(Object o) {
            if (!(o instanceof Spot)) return false;
            Spot s = (Spot) o;
            return s.ax == ax && s.ay == ay && Math.abs(s.x - x) < 0.01 && Math.abs(s.y - y) < 0.01
                    && Math.abs(s.fx - fx) < 1e-4 && Math.abs(s.fy - fy) < 1e-4;
        }

        @Override
        public int hashCode() {
            return (int) (ax * 7 + ay * 13);
        }

        @Override
        public String toString() {
            return "Spot[" + ax + "," + ay + " " + x + "," + y + (fx != 0 || fy != 0 ? " f" + fx + "," + fy : "") + "]";
        }
    }

    /**
     * 16.12.2026 (гаммер: «збільшувати/зменшувати/крутити всі елементи ... і міняти кнопкам колір»): вигляд кнопки,
     * винесеної на своє місце. scale множник розміру, angle градуси за годинниковою, color RGB або -1 (свій колір кнопки).
     */
    public static final class Style {
        public final double scale, angle;
        public final int color;
        /**
         * 16.12.2026 ~19:00 (гаммер: «завантажувати власні іконки для "запуск", усіх кнопок ... міняти їх розмір, окремо
         * ширину та окремо висоту ... приховувати текст кнопок та видаляти/повертати рамку кнопки»): множники ширини і
         * висоти самої кнопки (не картинки, як scale), своя іконка гравця (ім'я файлу в {@link #imageDir()}, null: своя
         * кнопки), без підпису, без рамки.
         */
        public final double w, h;
        public final String img;
        public final boolean noText, noFrame;
        /**
         * 16.12.2026 ~19:30 (гаммер: «додай ще "показувати фон" (щоб можна було видаляти фон кнопки), а текст кнопки щоб
         * можна було по кнопці теж окремо сунути»): без фону (заливки) кнопки, окремо від рамки; зсув підпису всередині
         * кнопки в частках її ширини і висоти (до {@link #TEXT_MAX} в кожен бік), тож ширша кнопка зсуває його пропорційно.
         */
        public final boolean noBack;
        public final double tx, ty;
        /** 16.12.2026 ~19:35 (гаммер: «текст в кнопках теж щоб можна було обрати розмір»): розмір підпису, 1 звичайний. */
        public final double ts;
        /**
         * 16.12.2026 ~20:00 (гаммер: «Колір і шрифт підпису кнопки» +): колір підпису (-1 свій кнопки) і шрифт з
         * невеликого вшитого набору ({@link #FONTS}, null звичайний).
         */
        public final int tc;
        public final String tf;
        /**
         * 20.12.2026 (гаммер: «дай можливість кнопкам не лише ховати фон, а й робити фон кожної прозорим чи
         * напівпрозорим ... як з прозорістю бокової панелі»): непрозорість фону кнопки у відсотках (0-99), -1 звичайний
         * (100 %). Як «Непрозорість бокового меню», лише для однієї кнопки; рамка і підпис лишаються як були.
         */
        public final int ba;

        /** Непрозорість фону від 0 до 1. */
        public float backAlpha() {
            return ba < 0 ? 1f : ba / 100f;
        }

        public Style withBackAlpha(int a) {
            return new Style(scale, angle, color, w, h, img, noText, noFrame, noBack, tx, ty, ts, tc, tf, a);
        }

        public Style(double scale, double angle, int color) {
            this(scale, angle, color, 1, 1, null, false, false);
        }

        public Style(double scale, double angle, int color, double w, double h, String img, boolean noText, boolean noFrame) {
            this(scale, angle, color, w, h, img, noText, noFrame, false, 0, 0);
        }

        public Style(double scale, double angle, int color, double w, double h, String img, boolean noText, boolean noFrame,
                     boolean noBack, double tx, double ty) {
            this(scale, angle, color, w, h, img, noText, noFrame, noBack, tx, ty, 1);
        }

        public Style(double scale, double angle, int color, double w, double h, String img, boolean noText, boolean noFrame,
                     boolean noBack, double tx, double ty, double ts) {
            this(scale, angle, color, w, h, img, noText, noFrame, noBack, tx, ty, ts, -1, null);
        }

        public Style(double scale, double angle, int color, double w, double h, String img, boolean noText, boolean noFrame,
                     boolean noBack, double tx, double ty, double ts, int tc, String tf) {
            this(scale, angle, color, w, h, img, noText, noFrame, noBack, tx, ty, ts, tc, tf, -1);
        }

        public Style(double scale, double angle, int color, double w, double h, String img, boolean noText, boolean noFrame,
                     boolean noBack, double tx, double ty, double ts, int tc, String tf, int ba) {
            this.ba = ba < 0 || ba >= 100 ? -1 : ba;
            this.tc = tc < 0 ? -1 : tc & 0xFFFFFF;
            this.tf = tf != null && FONTS.contains(tf) ? tf : null;
            this.scale = clamp(Double.isNaN(scale) ? 1 : scale, STYLE_MIN, STYLE_MAX);
            this.angle = normAngle(angle);
            this.color = color < 0 ? -1 : color & 0xFFFFFF;
            this.w = clamp(Double.isNaN(w) ? 1 : w, BOX_MIN, BOX_MAX);
            this.h = clamp(Double.isNaN(h) ? 1 : h, BOX_MIN, BOX_MAX);
            this.img = imageName(img) ? img : null;
            this.noText = noText;
            this.noFrame = noFrame;
            this.noBack = noBack;
            double x = clamp(Double.isNaN(tx) ? 0 : tx, -TEXT_MAX, TEXT_MAX), y = clamp(Double.isNaN(ty) ? 0 : ty, -TEXT_MAX, TEXT_MAX);
            this.tx = Math.abs(x) < 1e-3 ? 0 : x;
            this.ty = Math.abs(y) < 1e-3 ? 0 : y;
            double z = clamp(Double.isNaN(ts) ? 1 : ts, TEXT_SIZE_MIN, TEXT_SIZE_MAX);
            this.ts = Math.abs(z - 1) < 1e-3 ? 1 : z;
        }

        /** Підпис на своєму звичайному місці і звичайного розміру. */
        public boolean plainText() {
            return tx == 0 && ty == 0 && ts == 1 && tc < 0 && tf == null;
        }

        public boolean isPlain() {
            return Math.abs(scale - 1) < 1e-3 && Math.abs(angle) < 0.05 && color < 0 && plainBox() && !hasFace();
        }

        /** Звичайні ширина і висота. */
        public boolean plainBox() {
            return Math.abs(w - 1) < 1e-3 && Math.abs(h - 1) < 1e-3;
        }

        /** Своя іконка, без підпису, рамки чи фону, або зсунутий підпис. */
        public boolean hasFace() {
            return img != null || noText || noFrame || noBack || ba >= 0 || !plainText();
        }

        public Style withScale(double s) {
            return new Style(s, angle, color, w, h, img, noText, noFrame, noBack, tx, ty, ts, tc, tf, ba);
        }

        public Style withAngle(double a) {
            return new Style(scale, a, color, w, h, img, noText, noFrame, noBack, tx, ty, ts, tc, tf, ba);
        }

        public Style withColor(int c) {
            return new Style(scale, angle, c, w, h, img, noText, noFrame, noBack, tx, ty, ts, tc, tf, ba);
        }

        public Style withBox(double nw, double nh) {
            return new Style(scale, angle, color, nw, nh, img, noText, noFrame, noBack, tx, ty, ts, tc, tf, ba);
        }

        public Style withImage(String file) {
            return new Style(scale, angle, color, w, h, file, noText, noFrame, noBack, tx, ty, ts, tc, tf, ba);
        }

        public Style withNoText(boolean on) {
            return new Style(scale, angle, color, w, h, img, on, noFrame, noBack, tx, ty, ts, tc, tf, ba);
        }

        public Style withNoFrame(boolean on) {
            return new Style(scale, angle, color, w, h, img, noText, on, noBack, tx, ty, ts, tc, tf, ba);
        }

        public Style withNoBack(boolean on) {
            return new Style(scale, angle, color, w, h, img, noText, noFrame, on, tx, ty, ts, tc, tf, ba);
        }

        public Style withTextColor(int c) {
            return new Style(scale, angle, color, w, h, img, noText, noFrame, noBack, tx, ty, ts, c, tf, ba);
        }

        public Style withFont(String f) {
            return new Style(scale, angle, color, w, h, img, noText, noFrame, noBack, tx, ty, ts, tc, f, ba);
        }

        /** Те саме, але без своєї картинки (код «Поділитися»: картинок у ньому немає). */
        public Style withoutImage() {
            return img == null ? this : withImage(null);
        }

        public Style withTextSize(double z) {
            return new Style(scale, angle, color, w, h, img, noText, noFrame, noBack, tx, ty, z, tc, tf, ba);
        }

        public Style withText(double x, double y) {
            return new Style(scale, angle, color, w, h, img, noText, noFrame, noBack, x, y, ts, tc, tf, ba);
        }
    }

    /** Найбільший зсув підпису в частках кнопки (центр підпису лишається в кнопці). */
    public static final double TEXT_MAX = 0.5;
    /** Межі розміру підпису кнопки. */
    public static final double TEXT_SIZE_MIN = 0.5, TEXT_SIZE_MAX = 3;
    /** Вшиті шрифти підпису кнопки (16.12.2026 ~20:00). */
    public static final List<String> FONTS = java.util.Collections.unmodifiableList(java.util.Arrays.asList(
            "minecraft", "geist", "mono", "light", "bold"));

    /** Ім'я своєї картинки в теці картинок: лише літери, цифри, «_.-», без крапки спереду (без шляхів і ../). */
    public static boolean imageName(String file) {
        // 25.12.2026: без регулярного виразу, бо питають на кожне малювання зміненої кнопки
        if (file == null || file.isEmpty() || file.length() > 80 || file.charAt(0) == '.') return false;
        for (int i = 0; i < file.length(); i++) {
            char c = file.charAt(i);
            if (!(c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '_' || c == '.' || c == '-')) return false;
        }
        return true;
    }

    /**
     * 16.12.2026 (гаммер: «завантажувати свої картинки над бекграундом і біля кнопок»): своя картинка гравця. Лежить у
     * {@link #imageDir()} під ім'ям file; build: лише на цій збірці (назва теки) або null на всіх. Місце як у блоку
     * ({@link Spot}), w ширина в логічних px (висота з пропорцій картинки), a поворот у градусах. Малюється фоном
     * вікна, тож завжди під кнопками.
     */
    public static final class Decor {
        public String id, file, build;
        public Spot at;
        public double w, a;

        public Decor copy() {
            Decor d = new Decor();
            d.id = id;
            d.file = file;
            d.build = build;
            d.at = at;
            d.w = w;
            d.a = a;
            return d;
        }
    }

    public static final double STYLE_MIN = 0.4, STYLE_MAX = 3.0, DECOR_MIN = 16, DECOR_MAX = 4000;
    /** Множники ширини і висоти кнопки. */
    public static final double BOX_MIN = 0.3, BOX_MAX = 4.0;
    /** 16.12.2026 ~19:00: блоки, які гравець може видалити (і повернути через «Додати видалене»). */
    public static final String STICKER = "sticker";
    /** Найдовший свій пульсуючий текст. */
    public static final int SPLASH_MAX = 60;

    public static double normAngle(double a) {
        if (Double.isNaN(a) || Double.isInfinite(a)) return 0;
        a = a % 360;
        if (a > 180) a -= 360;
        if (a <= -180) a += 360;
        return a;
    }

    /** Тека своїх картинок редактора (поруч з launcher-ui.json). */
    public static java.io.File imageDir() {
        return new java.io.File(LauncherPrefs.baseDir(), "ui-images");
    }

    /** Розкладка одного вигляду. */
    /**
     * 22.12.2026 (гаммер: «Зроби всі пресети універсальними між виглядами інтерфейсів»): розмір кнопки у вигляді лаунчера,
     * де її малювали. Ширина і висота зі стилю це множники до нього, а в Liquid Glass і Класиці та сама кнопка різна.
     */
    public static final class Base {
        public final String look;
        public final double w, h;

        public Base(String look, double w, double h) {
            this.look = look;
            this.w = clamp(w, 8, 1000);
            this.h = clamp(h, 8, 1000);
        }
    }

    /** Вигляди лаунчера з редактором; у цьому порядку шукається інтерфейс збірки, якого в самому вигляді ще немає. */
    static final String[] LOOKS = {"glass", "classic", "library"};

    public static final class Look {
        public double side = 1.0;
        /** Розміри кнопок зі своєю картинкою, шириною чи висотою там, де їх зробили (див. {@link Base}). */
        public final Map<String, Base> bases = new LinkedHashMap<String, Base>();
        /** Вигляд лаунчера, у якому це зробили (null: у цьому самому або ще не записано). */
        public String from;
        public final Map<String, Spot> blocks = new LinkedHashMap<String, Spot>();
        public final Map<String, double[]> scenes = new LinkedHashMap<String, double[]>();
        /** 16.12.2026: розмір, поворот і колір кнопок (лише тих, що стоять на своєму місці). */
        public final Map<String, Style> styles = new LinkedHashMap<String, Style>();
        /** 16.12.2026: свої картинки гравця, від нижньої до верхньої. */
        public final List<Decor> decor = new ArrayList<Decor>();
        /** 16.12.2026 ~19:00: видалені блоки (лише {@link #STICKER}), на всіх збірках. */
        public final java.util.Set<String> removed = new java.util.LinkedHashSet<String>();
        /** 16.12.2026 ~19:00: свій пульсуючий текст біля логотипа, для кожної збірки (ключ: назва теки збірки). */
        public final Map<String, String> texts = new LinkedHashMap<String, String>();
        /**
         * 16.12.2026 ~20:00 (гаммер: «Колір і прозорість бокового меню та верхньої смуги» +): колір (-1 свій вигляду)
         * і непрозорість у відсотках (-1 своя вигляду) бокового меню і смуги з кнопками внизу.
         */
        public int sideColor = -1, sideAlpha = -1, barColor = -1, barAlpha = -1;

        public Look copy() {
            Look c = new Look();
            c.side = side;
            c.sideColor = sideColor;
            c.sideAlpha = sideAlpha;
            c.barColor = barColor;
            c.barAlpha = barAlpha;
            c.blocks.putAll(blocks);
            c.bases.putAll(bases);
            c.from = from;
            for (Map.Entry<String, double[]> e : scenes.entrySet()) c.scenes.put(e.getKey(), e.getValue().clone());
            c.styles.putAll(styles);
            for (Decor d : decor) c.decor.add(d.copy());
            c.removed.addAll(removed);
            c.texts.putAll(texts);
            return c;
        }

        /** 18.12.2026: копія без ширини бокового меню (вона своя в режимі, вигляд збірки нею не вважається зміненим). */
        public Look copyWithoutSide() {
            Look c = copy();
            c.side = 1.0;
            return c;
        }

        /** Свій пульсуючий текст збірки або null (звичайні написи). */
        public String text(String build) {
            return build == null ? null : texts.get(build);
        }

        public void setText(String build, String text) {
            if (build == null) return;
            String t = cleanText(text);
            if (t == null) texts.remove(build);
            else texts.put(build, t);
        }

        public boolean isDefault() {
            if (Math.abs(side - 1.0) > 1e-6 || !blocks.isEmpty() || !styles.isEmpty() || !decor.isEmpty()
                    || !removed.isEmpty() || !texts.isEmpty() || !plainChrome()) return false;
            for (double[] s : scenes.values()) if (!isPlain(s)) return false;
            return true;
        }

        public Style style(String id) {
            Style s = styles.get(id);
            return s != null ? s : PLAIN_STYLE;
        }

        public void setStyle(String id, Style s) {
            if (s == null || s.isPlain()) styles.remove(id);
            else styles.put(id, s);
        }

        /**
         * В іншому вигляді лаунчера кнопка береться з розміром звідти, де її зробили: у неї своя картинка, ширина чи
         * висота, або її винесено на сцену (інакше ряд кнопок 100 x 88 у Класиці, де вони 155 x 36, розсувався сходинками).
         */
        public boolean boxed(String id) {
            Style st = styles.get(id);
            return st != null && (st.img != null || !st.plainBox()) || TILES.contains(id) && blocks.containsKey(id);
        }

        /** Розмір кнопки id з іншого вигляду лаунчера, ніж look, або null (звичайний розмір у цьому вигляді). */
        public Base baseFor(String id, String look) {
            Base b = bases.get(id);
            return b == null || b.look.equals(look) || !boxed(id) ? null : b;
        }

        /** Логотип і фон збірки, або звичайні (нулі й одиниці). Завжди нова копія. */
        public double[] scene(String build) {
            double[] s = build == null ? null : scenes.get(build);
            return s != null ? fullScene(s) : plainScene();
        }

        public void setScene(String build, double[] s) {
            if (build == null) return;
            if (s == null || isPlain(s)) scenes.remove(build);
            else scenes.put(build, fullScene(s));
        }

        public double side() {
            return clampSide(side);
        }

        public boolean plainChrome() {
            return sideColor < 0 && sideAlpha < 0 && barColor < 0 && barAlpha < 0;
        }
    }

    public static final Style PLAIN_STYLE = new Style(1, 0, -1);

    /**
     * 18.12.2026: вигляд кнопки у вікні, що займає частку share екрана (1 на весь екран). Лише збільшення (розмір,
     * ширина, висота понад 1) меншає разом з вікном, але не нижче звичайного; зменшене і все інше як є.
     */
    public static Style fitStyle(Style st, double share) {
        if (st == null || !(share > 0) || share >= 1) return st;
        double s = shrink(st.scale, share), w = shrink(st.w, share), h = shrink(st.h, share);
        if (s == st.scale && w == st.w && h == st.h) return st;
        return st.withScale(s).withBox(w, h);
    }

    private static double shrink(double v, double share) {
        return v > 1 ? Math.max(1, v * share) : v;
    }

    /**
     * Довжина запису сцени: лого x, y, розмір, фон x, y, розмір, 16.12.2026 ще поворот логотипа, «логотип прибрано» і
     * (~19:00) «пульсуючий текст прибрано», ~22:15 (гаммер: «збільшувати/зменшувати/повертати пульсуючий текст»)
     * множник розміру пульсуючого тексту і його поворот понад звичайний нахил.
     */
    public static final int SCENE_LEN = 11;
    public static final int LOGO_ANGLE = 6, LOGO_HIDDEN = 7, SPLASH_HIDDEN = 8, SPLASH_SCALE = 9, SPLASH_ANGLE = 10;
    public static final double SPLASH_MIN = 0.3, SPLASH_SCALE_MAX = 4.0;

    public static double[] plainScene() {
        return new double[]{0, 0, 1, 0, 0, 1, 0, 0, 0, 1, 0};
    }

    /** Свій пульсуючий текст: один рядок без керівних символів, до {@link #SPLASH_MAX}; порожній: null. */
    public static String cleanText(String text) {
        if (text == null) return null;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < text.length(); i++) {
            char c = text.charAt(i);
            sb.append(Character.isISOControl(c) ? ' ' : c);
        }
        String t = sb.toString().trim().replaceAll(" {2,}", " ");
        if (t.isEmpty()) return null;
        return t.length() > SPLASH_MAX ? t.substring(0, SPLASH_MAX).trim() : t;
    }

    /** Запис сцени повної довжини (старі записи з шести чисел доповнюються звичайними). */
    public static double[] fullScene(double[] s) {
        double[] out = plainScene();
        if (s != null) System.arraycopy(s, 0, out, 0, Math.min(s.length, SCENE_LEN));
        return out;
    }

    public static boolean isPlain(double[] s) {
        if (s == null || s.length < 6) return true;
        boolean base = Math.abs(s[0]) < 1e-4 && Math.abs(s[1]) < 1e-4 && Math.abs(s[2] - 1) < 1e-4
                && Math.abs(s[3]) < 1e-4 && Math.abs(s[4]) < 1e-4 && Math.abs(s[5] - 1) < 1e-4;
        return base && (s.length <= LOGO_ANGLE || Math.abs(s[LOGO_ANGLE]) < 0.05) && (s.length <= LOGO_HIDDEN || s[LOGO_HIDDEN] < 0.5)
                && (s.length <= SPLASH_HIDDEN || s[SPLASH_HIDDEN] < 0.5)
                && (s.length <= SPLASH_SCALE || Math.abs(s[SPLASH_SCALE] - 1) < 1e-3)
                && (s.length <= SPLASH_ANGLE || Math.abs(s[SPLASH_ANGLE]) < 0.05);
    }

    public static double clampSide(double v) {
        if (Double.isNaN(v)) return 1.0;
        return Math.max(SIDE_MIN, Math.min(SIDE_MAX, v));
    }

    // ------------------------------------------------------------------ збереження

    /** Розкладка вигляду ({@code glass}, {@code classic}). Нічого не збережено чи текст зіпсований: стандартна. */
    public static Look load(String look) {
        return parse(LauncherPrefs.getString(PREF, ""), look);
    }

    public static synchronized void save(String look, Look l) {
        ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
        if (l == null || l.isDefault()) {
            all.remove(look);
        } else {
            all.set(look, toJson(l));
        }
        write(all);
    }

    private static void write(ObjectNode all) {
        all.put("v", 2);
        LauncherPrefs.set(PREF, all.size() <= 1 ? "" : all.toString());
    }

    // ---- 16.12.2026 ~22:15 (гаммер: «кожен модпак має мати свою кастомізацію, бо наразі все що я накастомізував в
    // одній збірці переходить на інші»): вигляд кожної збірки окремо, під ключем «вигляд/збірка»; під ключем вигляду
    // лишилась лише ширина бокового меню (воно одне на все вікно)

    /** Ключ вигляду збірки build. */
    static String buildKey(String look, String build) {
        return look + "/" + build;
    }

    /**
     * Вигляд збірки build (null: лише ширина бокового меню). Перший раз після оновлення старий спільний вигляд
     * розходиться по збірках ({@link #migrate}).
     */
    public static synchronized Look load(String look, String build) {
        ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
        if (build != null && migrate(all, look, build)) write(all);
        Look l = build == null ? new Look() : parseNode(all.get(buildKey(look, build)));
        l.side = clampSide(all.path(look).path("side").asDouble(1.0));
        return l;
    }

    // ---- 18.12.2026 (гаммер: «для повноекранки та віконки нехай буде два різні редактори ... ці два налаштування
    // вигляду незалежні одне від одного і передаються автоматично тільки один раз, коли гравець вперше змінив режим»):
    // вигляд у вікні лежить під своїм ключем «вигляд#win» (і «вигляд#win/збірка»), на весь екран під старим. Пресети
    // спільні для обох режимів.

    private static final String WIN = "#win";

    /** Ключ вигляду для режиму: на весь екран старий, у вікні свій. */
    public static String modeLook(String look, boolean win) {
        return win ? look + WIN : look;
    }

    /** Той самий вигляд іншого режиму. */
    static String otherMode(String look) {
        return look.endsWith(WIN) ? look.substring(0, look.length() - WIN.length()) : look + WIN;
    }

    /**
     * Вигляд збірки build у режимі win. Свого в цьому режимі ще немає, а в іншому є: один раз береться звідти (у вікно
     * збільшене меншає до частки екрана share, {@link #fitStyle}) і одразу пишеться як свій; далі режими незалежні.
     */
    public static synchronized Look loadMode(String look, String build, boolean win, double share) {
        String own = modeLook(look, win);
        if (build != null) {
            ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
            boolean changed = migrate(all, look, build);
            String other = otherMode(own);
            if (!all.has(buildKey(own, build)) && all.has(buildKey(other, build))) {
                Look c = transfer(parseNode(all.get(buildKey(other, build))), win, share);
                ObjectNode json = toJson(c);
                json.remove("side");
                all.set(buildKey(own, build), json); // навіть порожній: «свій уже є», вдруге не переноситься
                double side = clampSide(all.path(other).path("side").asDouble(1.0));
                if (!all.has(own) && Math.abs(side - 1.0) > 1e-6) all.putObject(own).put("side", round(side));
                changed = true;
            }
            if (changed) write(all);
            if (!all.has(buildKey(own, build))) {
                Look c = borrowed(all, look, build, win, share);
                if (c != null) {
                    c.side = clampSide(all.path(own).path("side").asDouble(1.0));
                    return c;
                }
            }
        }
        return load(own, build);
    }

    /**
     * Інтерфейс збірки, зроблений в іншому вигляді лаунчера, або null. Нічого не пишеться: поки гравець не змінив його тут
     * сам, він той самий в усіх виглядах.
     */
    private static Look borrowed(ObjectNode all, String look, String build, boolean win, double share) {
        for (String o : LOOKS) {
            if (o.equals(look)) continue;
            JsonNode same = all.get(buildKey(modeLook(o, win), build));
            if (same != null) return sourced(parseNode(same), o);
            JsonNode other = all.get(buildKey(modeLook(o, !win), build));
            if (other != null) return sourced(transfer(parseNode(other), win, share), o);
        }
        return null;
    }

    /** Вигляд зроблено у вигляді лаунчера look: кнопкам без записаного розміру дописати тодішній (до 1.47 не писався). */
    public static Look sourced(Look l, String look) {
        if (l == null) return null;
        if (l.from == null) l.from = look;
        java.util.Set<String> ids = new java.util.LinkedHashSet<String>(l.styles.keySet());
        ids.addAll(l.blocks.keySet());
        for (String id : ids) {
            if (!l.boxed(id) || l.bases.containsKey(id)) continue;
            double[] d = plainSize(look, id);
            if (d != null) l.bases.put(id, new Base(look, d[0], d[1]));
        }
        return l;
    }

    /** Кнопки, які в різних виглядах лаунчера мають різну форму (акаунт, скіни й мова скрізь майже однакові). */
    private static final java.util.Set<String> TILES = new java.util.HashSet<String>(java.util.Arrays.asList("options", "wiki", "support", "helper", "mods", "manage", "launch"));

    public static boolean isTile(String id) {
        return TILES.contains(id);
    }

    /** Звичайний розмір кнопки у вигляді лаунчера (заміряно українською, масштаб 1), або null. */
    private static double[] plainSize(String look, String id) {
        boolean glass = "glass".equals(look);
        if (!glass && !"classic".equals(look)) return null;
        switch (id) {
            case "account":
                return glass ? new double[]{112, 36} : new double[]{109, 36};
            case "skins":
                return glass ? new double[]{112, 36} : new double[]{93, 36};
            case "lang":
                return glass ? new double[]{112, 32} : new double[]{78, 36};
            case "users":
                return glass ? new double[]{112, 36} : null;
            case "options":
                return glass ? new double[]{100, 88} : new double[]{155, 36};
            case "wiki":
                return glass ? new double[]{100, 88} : new double[]{76, 36};
            case "support":
                return glass ? new double[]{100, 88} : new double[]{139, 36};
            case "version":
                return glass ? new double[]{212, 96} : null;
            case "helper":
                return glass ? new double[]{72, 88} : new double[]{130, 44};
            case "mods":
                return glass ? new double[]{72, 88} : new double[]{90, 44};
            case "manage":
                return glass ? new double[]{74, 88} : new double[]{126, 44};
            case "launch":
                return glass ? new double[]{320, 123} : new double[]{232, 68};
            default:
                return null;
        }
    }

    /** У збірки build є свій вигляд у режимі win (хоч і звичайний). */
    public static synchronized boolean hasMode(String look, String build, boolean win) {
        return build != null && root(LauncherPrefs.getString(PREF, "")).has(buildKey(modeLook(look, win), build));
    }

    /** Вигляд, перенесений в інший режим: у вікно збільшені кнопки меншають до частки екрана share. */
    public static Look transfer(Look from, boolean toWin, double share) {
        Look c = from.copy();
        if (toWin) for (Map.Entry<String, Style> e : c.styles.entrySet()) e.setValue(fitStyle(e.getValue(), share));
        return c;
    }

    /** Записати вигляд збірки build; ширина бокового меню пишеться для всього вікна. */
    public static synchronized void save(String look, String build, Look l) {
        ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
        if (build != null) migrate(all, look, build);
        double side = l != null ? l.side() : 1.0;
        JsonNode g = all.get(look);
        ObjectNode go = g instanceof ObjectNode ? (ObjectNode) g : MAPPER.createObjectNode();
        if (Math.abs(side - 1.0) > 1e-6) go.put("side", round(side));
        else go.remove("side");
        if (go.size() == 0) all.remove(look);
        else all.set(look, go);
        if (build != null) {
            Look c = l != null ? l.copy() : new Look();
            c.side = 1.0;
            // 18.12.2026: звичайний вигляд при своєму в іншому режимі лишається порожнім записом, інакше наступний
            // перехід у цей режим знову переніс би вигляд з іншого
            // 22.12.2026: і при своєму в іншому вигляді лаунчера, інакше звичайний тут знову замінився б тим
            if (c.isDefault() && !elsewhere(all, look, build)) all.remove(buildKey(look, build));
            else if (c.isDefault()) all.set(buildKey(look, build), MAPPER.createObjectNode());
            else all.set(buildKey(look, build), toJson(c));
        }
        write(all);
    }

    /** Прибрати запис збірки build у цьому вигляді (на відміну від звичайного вигляду, запис може прийти з іншого). */
    public static synchronized void forget(String look, String build) {
        ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
        if (all.remove(buildKey(look, build)) != null) write(all);
    }

    /**
     * Забрати записи збірки build в усіх виглядах лаунчера, окрім look: далі вони показують її вигляд з look. Повертає забране
     * (ключ вигляду з режимом -> запис), щоб його можна було повернути через {@link #save}.
     */
    public static synchronized java.util.Map<String, Look> takeOther(String look, String build) {
        java.util.Map<String, Look> taken = new java.util.LinkedHashMap<String, Look>();
        for (String o : LOOKS) {
            if (o.equals(look)) continue;
            for (boolean win : new boolean[]{false, true}) {
                String k = modeLook(o, win);
                if (!hasMode(o, build, win)) continue;
                taken.put(k, load(k, build));
                forget(k, build);
            }
        }
        return taken;
    }

    /** Вигляд лаунчера з ключа {@link #modeLook}. */
    public static String plainLook(String key) {
        return key.endsWith(WIN) ? key.substring(0, key.length() - WIN.length()) : key;
    }

    /** Ключ {@link #modeLook} належить режиму win. */
    public static boolean isMode(String key, boolean win) {
        return key.endsWith(WIN) == win;
    }

    /** У збірки є запис в іншому режимі чи в іншому вигляді лаунчера. */
    private static boolean elsewhere(ObjectNode all, String look, String build) {
        for (String o : LOOKS)
            for (boolean win : new boolean[]{false, true}) {
                String k = modeLook(o, win);
                if (!k.equals(look) && all.has(buildKey(k, build))) return true;
            }
        return false;
    }

    /**
     * Старий спільний вигляд (до ~22:15 він був один на всі збірки): логотип, фон, текст і картинки кожної збірки йдуть
     * до неї, а спільне (місця, розмір і вигляд кнопок, кольори, спільні картинки) до збірки build, яку відкрили першою
     * (найчастіше та, яку гравець і налаштовував), і в пресет, щоб його можна було поставити й іншим. true: щось
     * змінено.
     */
    static boolean migrate(ObjectNode all, String look, String build) {
        JsonNode g = all.get(look);
        if (!(g instanceof ObjectNode)) return false;
        boolean old = false;
        java.util.Iterator<String> names = g.fieldNames();
        while (names.hasNext()) if (!"side".equals(names.next())) old = true;
        if (!old) return false;
        Look legacy = parseNode(g);
        Look shared = legacy.copy();
        shared.side = 1.0;
        shared.scenes.clear();
        shared.texts.clear();
        shared.decor.clear();
        for (Decor d : legacy.decor) if (d.build == null) shared.decor.add(d.copy());
        java.util.Set<String> builds = new java.util.LinkedHashSet<String>(legacy.scenes.keySet());
        builds.addAll(legacy.texts.keySet());
        for (Decor d : legacy.decor) if (d.build != null) builds.add(d.build);
        builds.add(build);
        for (String b : builds) {
            if (all.has(buildKey(look, b))) continue;
            Look l = b.equals(build) ? shared.copy() : new Look();
            if (legacy.scenes.containsKey(b)) l.scenes.put(b, legacy.scenes.get(b).clone());
            if (legacy.texts.containsKey(b)) l.texts.put(b, legacy.texts.get(b));
            for (Decor d : legacy.decor) if (b.equals(d.build)) l.decor.add(d.copy());
            if (!l.isDefault()) all.set(buildKey(look, b), toJson(l));
        }
        if (!shared.isDefault() && !all.has(presetKey(look, legacyPreset()))) all.set(presetKey(look, legacyPreset()), toJson(shared));
        ObjectNode side = MAPPER.createObjectNode();
        if (g.has("side")) side.set("side", g.get("side"));
        if (side.size() == 0) all.remove(look);
        else all.set(look, side);
        return true;
    }

    /** Назва пресета, у який іде старий спільний вигляд. */
    static String legacyPreset() {
        String n = presetName(com.skcraft.launcher.util.SharedLocale.trOr("uiedit.preset.legacy", "My look"));
        return n != null ? n : "My look";
    }

    // ---- 16.12.2026 ~22:15 (гаммер: «дай гравцям створювати власні пресети для збірок»): пресети, вигляд з назвою,
    // який можна поставити будь-якій збірці. Як файл вигляду: сцена і текст під «*», свої картинки лишаються в теці

    /** Найбільше пресетів одного вигляду. */
    public static final int PRESETS_MAX = 40;
    /** Найдовша назва пресета. */
    public static final int PRESET_NAME_MAX = 40;
    private static final String PRESET = "preset/";

    static String presetKey(String look, String name) {
        return PRESET + look + "/" + name;
    }

    /** Назва пресета: один рядок до {@link #PRESET_NAME_MAX} знаків, або null. */
    public static String presetName(String name) {
        String t = cleanText(name);
        if (t == null) return null;
        return t.length() > PRESET_NAME_MAX ? t.substring(0, PRESET_NAME_MAX).trim() : t;
    }

    /**
     * Назви пресетів, спершу збережені в цьому вигляді лаунчера, потім в інших (22.12.2026, гаммер: «Зроби всі пресети
     * універсальними між виглядами інтерфейсів»). Однакова назва одна.
     */
    public static synchronized List<String> presets(String look) {
        java.util.Set<String> out = new java.util.LinkedHashSet<String>(presetsOf(look));
        for (String o : LOOKS) out.addAll(presetsOf(o));
        return new ArrayList<String>(out);
    }

    private static List<String> presetsOf(String look) {
        List<String> out = new ArrayList<String>();
        String p = PRESET + look + "/";
        java.util.Iterator<String> it = root(LauncherPrefs.getString(PREF, "")).fieldNames();
        while (it.hasNext()) {
            String k = it.next();
            if (k.startsWith(p) && k.length() > p.length()) out.add(k.substring(p.length()));
        }
        return out;
    }

    /** Зберегти вигляд l збірки build як пресет name (така назва вже є: замінити). false: забагато пресетів. */
    public static synchronized boolean savePreset(String look, String name, Look l, String build) {
        String n = presetName(name);
        if (n == null || l == null) return false;
        ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
        if (!all.has(presetKey(look, n)) && presetsOf(look).size() >= PRESETS_MAX) return false;
        ObjectNode json = shareJson(l, build, true);
        json.remove("side");
        for (String o : LOOKS) all.remove(presetKey(o, n)); // список один, тож і назва одна
        all.set(presetKey(look, n), json);
        write(all);
        return true;
    }

    /** Пресет name для збірки build, або null (немає). Ширина бокового меню з нього не береться. */
    public static synchronized Look loadPreset(String look, String name, String build) {
        ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
        String from = look;
        JsonNode n = all.get(presetKey(look, name));
        for (int i = 0; i < LOOKS.length && n == null; i++) n = all.get(presetKey(from = LOOKS[i], name));
        if (n == null || !n.isObject()) return null;
        return sourced(fromShareJson(n.toString(), build), from);
    }

    public static synchronized void deletePreset(String look, String name) {
        ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
        boolean any = all.remove(presetKey(look, name)) != null;
        for (String o : LOOKS) any |= all.remove(presetKey(o, name)) != null;
        if (any) write(all);
    }

    /** Тека збірки дістала іншу назву (BuildFolders.renamed): її логотип і фон ідуть за нею в усіх виглядах. */
    public static synchronized void renamed(String from, String to) {
        if (from == null || to == null || from.equals(to)) return;
        String text = LauncherPrefs.getString(PREF, "");
        if (text.isEmpty()) return;
        ObjectNode all = root(text);
        boolean any = false;
        // 16.12.2026 ~22:15: вигляд збірки під ключем «вигляд/збірка» переїжджає під нову назву
        List<String> keys = new ArrayList<String>();
        for (java.util.Iterator<String> ki = all.fieldNames(); ki.hasNext(); ) keys.add(ki.next());
        for (String k : keys) {
            if (k.startsWith(PRESET) || !k.endsWith("/" + from)) continue;
            String look = k.substring(0, k.length() - from.length() - 1);
            if (look.isEmpty() || look.contains("/")) continue;
            JsonNode v = all.remove(k);
            if (!all.has(buildKey(look, to))) all.set(buildKey(look, to), v);
            any = true;
        }
        java.util.Iterator<Map.Entry<String, JsonNode>> it = all.fields();
        while (it.hasNext()) {
            JsonNode look = it.next().getValue();
            JsonNode scenes = look.get("scenes");
            if (scenes instanceof ObjectNode && scenes.has(from)) {
                JsonNode v = ((ObjectNode) scenes).remove(from);
                ((ObjectNode) scenes).set(to, v);
                any = true;
            }
            JsonNode texts = look.get("texts"); // 16.12.2026 ~19:00: і свій пульсуючий текст
            if (texts instanceof ObjectNode && texts.has(from)) {
                JsonNode v = ((ObjectNode) texts).remove(from);
                ((ObjectNode) texts).set(to, v);
                any = true;
            }
            JsonNode decor = look.get("decor"); // 16.12.2026: і свої картинки, поставлені лише на цю збірку
            if (decor != null && decor.isArray()) {
                for (JsonNode d : decor) {
                    if (d instanceof ObjectNode && from.equals(d.path("build").asText(null))) {
                        ((ObjectNode) d).put("build", to);
                        any = true;
                    }
                }
            }
        }
        if (any) LauncherPrefs.set(PREF, all.toString());
    }

    // ---- 22.12.2026 (гаммер: «потрібна кнопка "застосувати цей інтерфейс до всіх збірок"»)

    /** Записи, які були в збірок перед останнім {@link #spread}: ключ -> запис або null (запису не було). */
    static final String BEFORE = "uiLayoutBefore";

    /** У збірки є свій (не звичайний) інтерфейс хоч в одному вигляді лаунчера. */
    public static synchronized boolean touched(String build) {
        ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
        for (String k : keysOf(build)) if (all.path(k).size() > 0) return true;
        return false;
    }

    private static List<String> keysOf(String build) {
        List<String> out = new ArrayList<String>();
        for (String o : LOOKS) for (boolean win : new boolean[]{false, true}) out.add(buildKey(modeLook(o, win), build));
        return out;
    }

    /** Збережений інтерфейс збірки from (в усіх виглядах лаунчера і режимах) збіркам to, одним записом. */
    public static synchronized void spread(String from, java.util.Collection<String> to) {
        ObjectNode all = root(LauncherPrefs.getString(PREF, "")), before = MAPPER.createObjectNode();
        List<String> src = keysOf(from);
        for (String build : to) {
            if (build.equals(from)) continue;
            List<String> dst = keysOf(build);
            for (int i = 0; i < src.size(); i++) {
                JsonNode was = all.get(dst.get(i)), n = all.get(src.get(i));
                before.set(dst.get(i), was); // null пишеться як NullNode
                if (n == null) {
                    all.remove(dst.get(i));
                    continue;
                }
                Look l = n.size() == 0 ? null : fromShareJson(shareJson(parseNode(n), from, true).toString(), build);
                all.set(dst.get(i), l == null ? MAPPER.createObjectNode() : toJson(l));
            }
        }
        LauncherPrefs.set(BEFORE, before.toString()); // спершу копія, потім зміна
        write(all);
    }

    /** Чи є що повернути після {@link #spread}. */
    public static boolean canUnspread() {
        return !LauncherPrefs.getString(BEFORE, "").isEmpty();
    }

    /** Повернути інтерфейси, які були перед останнім {@link #spread}; false: нічого повертати. */
    public static synchronized boolean unspread() {
        ObjectNode before = root(LauncherPrefs.getString(BEFORE, ""));
        if (before.size() == 0) return false;
        ObjectNode all = root(LauncherPrefs.getString(PREF, ""));
        for (java.util.Iterator<Map.Entry<String, JsonNode>> it = before.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> e = it.next();
            if (e.getValue().isObject()) all.set(e.getKey(), e.getValue());
            else all.remove(e.getKey());
        }
        write(all);
        LauncherPrefs.set(BEFORE, "");
        return true;
    }

    /** Однакові розкладки (як їх було б записано). */
    public static boolean same(Look a, Look b) {
        if (a == null || b == null) return a == b;
        return toJson(a).equals(toJson(b));
    }

    static ObjectNode root(String text) {
        if (text != null && !text.trim().isEmpty()) {
            try {
                JsonNode n = MAPPER.readTree(text);
                if (n instanceof ObjectNode) return (ObjectNode) n;
            } catch (Exception ignored) {
                // зіпсований текст: почати з нуля
            }
        }
        return MAPPER.createObjectNode();
    }

    static Look parse(String text, String look) {
        return parseNode(root(text).get(look));
    }

    static Look parseNode(JsonNode n) {
        Look l = new Look();
        if (n == null || !n.isObject()) return l;
        l.side = clampSide(n.path("side").asDouble(1.0));
        JsonNode ch = n.get("chrome");
        if (ch != null && ch.isObject()) {
            l.sideColor = color(ch.path("sc").asText(""));
            l.barColor = color(ch.path("bc").asText(""));
            l.sideAlpha = percent(ch.path("sa").asInt(-1));
            l.barAlpha = percent(ch.path("ba").asInt(-1));
        }
        JsonNode blocks = n.get("blocks");
        if (blocks != null && blocks.isObject()) {
            java.util.Iterator<Map.Entry<String, JsonNode>> it = blocks.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode b = e.getValue();
                if (!b.isObject() || !b.has("x") || !b.has("y")) continue;
                double x = b.path("x").asDouble(), y = b.path("y").asDouble();
                if (Double.isNaN(x) || Double.isNaN(y) || Math.abs(x) > 1e5 || Math.abs(y) > 1e5) continue;
                l.blocks.put(e.getKey(), new Spot(b.path("ax").asDouble(0), b.path("ay").asDouble(0), x, y,
                        b.path("fx").asDouble(0), b.path("fy").asDouble(0)));
            }
        }
        JsonNode scenes = n.get("scenes");
        if (scenes != null && scenes.isObject()) {
            java.util.Iterator<Map.Entry<String, JsonNode>> it = scenes.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode a = e.getValue();
                if (!a.isArray() || a.size() < 6) continue;
                double[] s = plainScene();
                boolean ok = true;
                for (int i = 0; i < Math.min(SCENE_LEN, a.size()); i++) {
                    s[i] = a.get(i).asDouble(Double.NaN);
                    if (Double.isNaN(s[i]) || Double.isInfinite(s[i])) ok = false;
                }
                if (!ok) continue;
                s[0] = clamp(s[0], -1, 1);
                s[1] = clamp(s[1], -1, 1);
                s[2] = clamp(s[2], LOGO_MIN, LOGO_MAX);
                s[3] = clamp(s[3], -1, 1);
                s[4] = clamp(s[4], -1, 1);
                s[5] = clamp(s[5], 1, BG_MAX);
                s[LOGO_ANGLE] = normAngle(s[LOGO_ANGLE]);
                s[LOGO_HIDDEN] = s[LOGO_HIDDEN] >= 0.5 ? 1 : 0;
                s[SPLASH_HIDDEN] = s[SPLASH_HIDDEN] >= 0.5 ? 1 : 0;
                s[SPLASH_SCALE] = clamp(s[SPLASH_SCALE], SPLASH_MIN, SPLASH_SCALE_MAX);
                s[SPLASH_ANGLE] = normAngle(s[SPLASH_ANGLE]);
                if (!isPlain(s)) l.scenes.put(e.getKey(), s);
            }
        }
        JsonNode styles = n.get("styles");
        if (styles != null && styles.isObject()) {
            java.util.Iterator<Map.Entry<String, JsonNode>> it = styles.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode s = e.getValue();
                if (!s.isObject()) continue;
                Style st = new Style(s.path("k").asDouble(1), s.path("a").asDouble(0), color(s.path("c").asText("")),
                        s.path("w").asDouble(1), s.path("h").asDouble(1), s.hasNonNull("img") ? s.get("img").asText() : null,
                        s.path("nt").asBoolean(false), s.path("nf").asBoolean(false), s.path("nb").asBoolean(false),
                        s.path("tx").asDouble(0), s.path("ty").asDouble(0),
                        s.path("ts").asDouble(1), color(s.path("tc").asText("")), s.hasNonNull("tf") ? s.get("tf").asText() : null,
                        s.path("ba").asInt(-1));
                if (!st.isPlain()) l.styles.put(e.getKey(), st);
            }
        }
        String from = n.path("from").asText("");
        if (java.util.Arrays.asList(LOOKS).contains(from)) l.from = from;
        JsonNode base = n.get("base");
        if (base != null && base.isObject()) {
            java.util.Iterator<Map.Entry<String, JsonNode>> it = base.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode a = e.getValue();
                String look = a.path(0).asText("");
                double w = a.path(1).asDouble(0), h = a.path(2).asDouble(0);
                if (java.util.Arrays.asList(LOOKS).contains(look) && w > 0 && h > 0 && l.boxed(e.getKey())) l.bases.put(e.getKey(), new Base(look, w, h));
            }
        }
        JsonNode removed = n.get("removed");
        if (removed != null && removed.isArray()) {
            for (JsonNode r : removed) if (STICKER.equals(r.asText())) l.removed.add(STICKER);
        }
        JsonNode texts = n.get("texts");
        if (texts != null && texts.isObject()) {
            java.util.Iterator<Map.Entry<String, JsonNode>> it = texts.fields();
            while (it.hasNext()) {
                Map.Entry<String, JsonNode> e = it.next();
                l.setText(e.getKey(), e.getValue().asText(""));
            }
        }
        JsonNode decor = n.get("decor");
        if (decor != null && decor.isArray()) {
            for (JsonNode d : decor) {
                String file = d.path("file").asText("");
                // лише ім'я файлу в теці картинок, без шляхів
                if (!imageName(file)) continue;
                double x = d.path("x").asDouble(Double.NaN), y = d.path("y").asDouble(Double.NaN), w = d.path("w").asDouble(Double.NaN);
                if (Double.isNaN(x) || Double.isNaN(y) || Double.isNaN(w) || Math.abs(x) > 1e5 || Math.abs(y) > 1e5) continue;
                Decor c = new Decor();
                c.id = d.path("id").asText(file);
                c.file = file;
                c.build = d.hasNonNull("build") ? d.get("build").asText() : null;
                c.at = new Spot(d.path("ax").asDouble(0.5), d.path("ay").asDouble(0.5), x, y,
                        d.path("fx").asDouble(0), d.path("fy").asDouble(0));
                c.w = clamp(w, DECOR_MIN, DECOR_MAX);
                c.a = normAngle(d.path("a").asDouble(0));
                l.decor.add(c);
            }
        }
        return l;
    }

    /** Відсоток 0-100, або -1 (свій вигляду). */
    public static int percent(int v) {
        return v < 0 ? -1 : Math.min(100, v);
    }

    // ------------------------------------------------------------------ 16.12.2026 ~20:00: «Поділитися виглядом»

    /** Початок коду вигляду: так його видно серед іншого тексту і так його впізнає «Вставити код». */
    public static final String SHARE_PREFIX = "GCLOOK1:";
    /** Ключ сцени і пульсуючого тексту збірки в коді: у друга інші збірки, тож це завжди його вибрана. */
    static final String SHARE_BUILD = "*";
    /** Найдовший код, який приймаємо (без картинок він на кілька кілобайтів). */
    public static final int SHARE_MAX = 64 * 1024;

    /**
     * Код вигляду l для друга: без своїх картинок (вони лише на цьому ПК, їх несе файл вигляду), сцена і текст лише
     * вибраної збірки build. Стиснутий JSON у base64 (URL-safe), з {@link #SHARE_PREFIX}.
     */
    public static String shareCode(Look l, String build) {
        return SHARE_PREFIX + java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(gzip(shareJson(l, build, false).toString()));
    }

    /** JSON вигляду для друга; withImages: свої картинки лишаються (файл вигляду кладе їх поруч). */
    public static ObjectNode shareJson(Look l, String build, boolean withImages) {
        Look c = l.copy();
        c.scenes.clear();
        c.texts.clear();
        if (build != null) {
            double[] sc = l.scenes.get(build);
            if (sc != null) c.scenes.put(SHARE_BUILD, sc.clone());
            String t = l.texts.get(build);
            if (t != null) c.texts.put(SHARE_BUILD, t);
        }
        c.decor.clear();
        for (Decor d : l.decor) {
            if (!withImages) break;
            if (d.build != null && !d.build.equals(build)) continue; // картинки інших збірок не діляться
            Decor x = d.copy();
            if (x.build != null) x.build = SHARE_BUILD;
            c.decor.add(x);
        }
        if (!withImages) for (Map.Entry<String, Style> e : new ArrayList<Map.Entry<String, Style>>(c.styles.entrySet())) c.setStyle(e.getKey(), e.getValue().withoutImage());
        return toJson(c);
    }

    /** Вигляд з коду друга для збірки build; null: це не код вигляду або він зіпсований. */
    public static Look fromShareCode(String code, String build) {
        if (code == null) return null;
        String t = code.trim();
        int at = t.indexOf(SHARE_PREFIX);
        if (at < 0 || t.length() > SHARE_MAX * 2) return null;
        t = t.substring(at + SHARE_PREFIX.length());
        int end = 0; // код до першого символу не з base64 (пробіл, кирилиця, крапка після коду в повідомленні)
        while (end < t.length() && b64(t.charAt(end))) end++;
        try {
            String json = gunzip(java.util.Base64.getUrlDecoder().decode(t.substring(0, end)));
            return json == null ? null : fromShareJson(json, build);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Вигляд з JSON друга (код чи файл): сцена і текст «*» стають сценою і текстом збірки build. */
    public static Look fromShareJson(String json, String build) {
        ObjectNode wrap = MAPPER.createObjectNode();
        try {
            JsonNode n = MAPPER.readTree(json);
            if (!(n instanceof ObjectNode)) return null;
            wrap.set("x", n);
        } catch (Exception e) {
            return null;
        }
        Look l = parse(wrap.toString(), "x");
        double[] sc = l.scenes.remove(SHARE_BUILD);
        l.scenes.clear();
        if (sc != null && build != null) l.scenes.put(build, sc);
        String tx = l.texts.remove(SHARE_BUILD);
        l.texts.clear();
        if (tx != null && build != null) l.texts.put(build, tx);
        for (java.util.Iterator<Decor> it = l.decor.iterator(); it.hasNext(); ) {
            Decor d = it.next();
            if (d.build == null) continue;
            if (SHARE_BUILD.equals(d.build) && build != null) d.build = build;
            else it.remove();
        }
        return l;
    }

    private static boolean b64(char c) {
        return c >= 'A' && c <= 'Z' || c >= 'a' && c <= 'z' || c >= '0' && c <= '9' || c == '-' || c == '_';
    }

    private static byte[] gzip(String text) {
        try {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            try (java.util.zip.GZIPOutputStream z = new java.util.zip.GZIPOutputStream(bo)) {
                z.write(text.getBytes(java.nio.charset.StandardCharsets.UTF_8));
            }
            return bo.toByteArray();
        } catch (java.io.IOException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Розпакований текст, не більше {@link #SHARE_MAX} байтів, або null. */
    private static String gunzip(byte[] data) {
        try (java.util.zip.GZIPInputStream z = new java.util.zip.GZIPInputStream(new java.io.ByteArrayInputStream(data))) {
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = z.read(buf)) > 0) {
                bo.write(buf, 0, n);
                if (bo.size() > SHARE_MAX) return null;
            }
            return new String(bo.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            return null;
        }
    }

    /** Розкладка в JSON для кроку «назад» редактора (без запису в налаштування). */
    public static String snapshot(Look l) {
        return toJson(l).toString();
    }

    public static Look fromSnapshot(String json) {
        return parse("{\"x\":" + json + "}", "x");
    }

    /** «#RRGGBB» у число, або -1. */
    public static int color(String text) {
        if (text == null || !text.matches("#[0-9A-Fa-f]{6}")) return -1;
        return Integer.parseInt(text.substring(1), 16);
    }

    public static String colorText(int rgb) {
        return String.format(java.util.Locale.ROOT, "#%06X", rgb & 0xFFFFFF);
    }

    /** Імена всіх картинок, на які посилаються збережені розкладки всіх виглядів (решту з теки можна прибрати). */
    public static synchronized java.util.Set<String> usedImages() {
        java.util.Set<String> out = new java.util.HashSet<String>();
        used(root(LauncherPrefs.getString(PREF, "")), out);
        used(root(LauncherPrefs.getString(BEFORE, "")), out); // 22.12.2026: і ті, які можна повернути
        return out;
    }

    /**
     * 23.12.2026: імена картинок інтерфейсу збірки в усіх виглядах і режимах (прочитати їх наперед). Лише читає, на відміну
     * від {@link #loadMode}, що на першому показі ще й переносить інтерфейс у свій режим.
     */
    public static synchronized java.util.Set<String> imagesOf(String build) {
        ObjectNode all = root(LauncherPrefs.getString(PREF, "")), own = MAPPER.createObjectNode();
        for (String k : keysOf(build)) if (all.has(k)) own.set(k, all.get(k));
        java.util.Set<String> out = new java.util.LinkedHashSet<String>();
        used(own, out);
        return out;
    }

    private static void used(ObjectNode all, java.util.Set<String> out) {
        java.util.Iterator<Map.Entry<String, JsonNode>> it = all.fields();
        while (it.hasNext()) {
            JsonNode look = it.next().getValue();
            JsonNode d = look.get("decor");
            if (d != null && d.isArray()) for (JsonNode x : d) out.add(x.path("file").asText(""));
            JsonNode st = look.get("styles"); // 16.12.2026 ~19:00: і свої іконки кнопок
            if (st != null && st.isObject()) for (JsonNode x : st) if (x.hasNonNull("img")) out.add(x.get("img").asText(""));
        }
    }

    static ObjectNode toJson(Look l) {
        ObjectNode o = MAPPER.createObjectNode();
        if (Math.abs(l.side - 1.0) > 1e-6) o.put("side", round(l.side));
        if (!l.plainChrome()) {
            ObjectNode ch = o.putObject("chrome");
            if (l.sideColor >= 0) ch.put("sc", colorText(l.sideColor));
            if (l.sideAlpha >= 0) ch.put("sa", l.sideAlpha);
            if (l.barColor >= 0) ch.put("bc", colorText(l.barColor));
            if (l.barAlpha >= 0) ch.put("ba", l.barAlpha);
        }
        if (!l.blocks.isEmpty()) {
            ObjectNode b = o.putObject("blocks");
            for (Map.Entry<String, Spot> e : l.blocks.entrySet()) {
                ObjectNode s = b.putObject(e.getKey());
                Spot sp = e.getValue();
                s.put("ax", sp.ax);
                s.put("ay", sp.ay);
                s.put("x", round(sp.x));
                s.put("y", round(sp.y));
                if (sp.fx != 0) s.put("fx", round(sp.fx));
                if (sp.fy != 0) s.put("fy", round(sp.fy));
            }
        }
        if (!l.scenes.isEmpty()) {
            ObjectNode sc = o.putObject("scenes");
            for (Map.Entry<String, double[]> e : l.scenes.entrySet()) {
                ArrayNode a = sc.putArray(e.getKey());
                for (double v : e.getValue()) a.add(round(v));
            }
        }
        if (!l.styles.isEmpty()) {
            ObjectNode st = o.putObject("styles");
            for (Map.Entry<String, Style> e : l.styles.entrySet()) {
                ObjectNode s = st.putObject(e.getKey());
                Style v = e.getValue();
                if (Math.abs(v.scale - 1) >= 1e-3) s.put("k", round(v.scale));
                if (Math.abs(v.angle) >= 0.05) s.put("a", round(v.angle));
                if (v.color >= 0) s.put("c", colorText(v.color));
                if (Math.abs(v.w - 1) >= 1e-3) s.put("w", round(v.w));
                if (Math.abs(v.h - 1) >= 1e-3) s.put("h", round(v.h));
                if (v.img != null) s.put("img", v.img);
                if (v.noText) s.put("nt", true);
                if (v.noFrame) s.put("nf", true);
                if (v.noBack) s.put("nb", true);
                if (v.ba >= 0) s.put("ba", v.ba);
                if (v.tx != 0) s.put("tx", round(v.tx));
                if (v.ty != 0) s.put("ty", round(v.ty));
                if (v.ts != 1) s.put("ts", round(v.ts));
                if (v.tc >= 0) s.put("tc", colorText(v.tc));
                if (v.tf != null) s.put("tf", v.tf);
            }
        }
        if (l.from != null && !l.isDefault()) o.put("from", l.from);
        ObjectNode bs = null;
        for (Map.Entry<String, Base> e : l.bases.entrySet()) {
            if (!l.boxed(e.getKey())) continue;
            if (bs == null) bs = o.putObject("base");
            bs.putArray(e.getKey()).add(e.getValue().look).add(round(e.getValue().w)).add(round(e.getValue().h));
        }
        if (!l.removed.isEmpty()) {
            ArrayNode r = o.putArray("removed");
            for (String id : l.removed) r.add(id);
        }
        if (!l.texts.isEmpty()) {
            ObjectNode t = o.putObject("texts");
            for (Map.Entry<String, String> e : l.texts.entrySet()) t.put(e.getKey(), e.getValue());
        }
        if (!l.decor.isEmpty()) {
            ArrayNode da = o.putArray("decor");
            for (Decor d : l.decor) {
                ObjectNode s = da.addObject();
                s.put("id", d.id);
                s.put("file", d.file);
                if (d.build != null) s.put("build", d.build);
                s.put("ax", d.at.ax);
                s.put("ay", d.at.ay);
                s.put("x", round(d.at.x));
                s.put("y", round(d.at.y));
                if (d.at.fx != 0) s.put("fx", round(d.at.fx));
                if (d.at.fy != 0) s.put("fy", round(d.at.fy));
                s.put("w", round(d.w));
                if (Math.abs(d.a) >= 0.05) s.put("a", round(d.a));
            }
        }
        return o;
    }

    private static double round(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private static double clamp(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    // ------------------------------------------------------------------ геометрія

    /** Де стоїть блок розміру size у сцені area (координати вікна), масштаб zoom. Завжди всередині сцени. */
    public static Rectangle place(Spot s, Dimension size, Rectangle area, double zoom) {
        return clamp(placeFree(s, size, area, zoom), area);
    }

    /** 22.12.2026: те саме, але блок може вийти за сцену: прозорі поля кнопки зі своєю картинкою в кутку лишаються за краєм. */
    public static Rectangle placeFree(Spot s, Dimension size, Rectangle area, double zoom) {
        double z = zoom > 0 ? zoom : 1;
        int w = Math.min(size.width, area.width), h = Math.min(size.height, area.height);
        // 18.12.2026: прив'язка до центру спершу ставить центр групи в ту саму частку сцени (fx, fy), потім зсув кнопки
        double x = s.ax == 0 ? area.x + s.x * z : s.ax == 1 ? area.x + area.width - s.x * z - w
                : area.getCenterX() + s.fx * area.width + s.x * z - w / 2.0;
        double y = s.ay == 0 ? area.y + s.y * z : s.ay == 1 ? area.y + area.height - s.y * z - h
                : area.getCenterY() + s.fy * area.height + s.y * z - h / 2.0;
        return new Rectangle((int) Math.round(x), (int) Math.round(y), w, h);
    }

    /**
     * 18.12.2026: до краю прив'язується лише те, що стоїть біля нього, ближче десятої частини сцени (до 18.12 третини:
     * картинка в лівій половині на весь екран бралась за лівий край тими самими пікселями і у вузькому вікні стояла
     * посередині). Решта тримає своє місце в частках сцени (див. {@link Spot}).
     */
    static final double EDGE_PART = 10;

    /** Прив'язка для блоку, що стоїть у r: до краю, біля якого він стоїть, інакше до центру частками сцени. */
    public static Spot spotOf(Rectangle r, Rectangle area, double zoom) {
        double[] a = anchorOf(r, area);
        return spotOf(r, area, zoom, a[0], a[1]);
    }

    /**
     * 16.12.2026: прив'язка групи блоків (кнопки, винесені з однієї панелі разом): до краю сцени, біля якого стоїть уся
     * група (з 18.12.2026 ближче десятої частини сцени, до того шостої), інакше до центру. Кожен блок групи бере ту саму
     * прив'язку, тож на іншому розмірі вікна група їде цілою, а не розсипається.
     */
    public static double[] anchorOf(Rectangle u, Rectangle area) {
        double l = u.x - area.x, r = area.x + area.width - (u.x + u.width);
        double t = u.y - area.y, b = area.y + area.height - (u.y + u.height);
        double ax = Math.min(l, r) <= area.width / EDGE_PART ? (l <= r ? 0 : 1) : 0.5;
        double ay = Math.min(t, b) <= area.height / EDGE_PART ? (t <= b ? 0 : 1) : 0.5;
        return new double[]{ax, ay};
    }

    /** Прив'язка блоку в r до заданих країв (0 лівий чи верхній, 1 правий чи нижній, 0.5 центр). */
    public static Spot spotOf(Rectangle r, Rectangle area, double zoom, double ax, double ay) {
        return spotOf(r, r, area, zoom, ax, ay);
    }

    /**
     * 18.12.2026: те саме для блоку r з групи group (усі блоки, винесені разом): по осі з прив'язкою до центру центр
     * групи йде в частки сцени (fx, fy), а блок пам'ятає лише свій зсув від центру групи в пікселях. Тоді в іншому
     * вікні група стоїть у тій самій частині сцени і не розсипається.
     */
    public static Spot spotOf(Rectangle r, Rectangle group, Rectangle area, double zoom, double ax, double ay) {
        double z = zoom > 0 ? zoom : 1;
        if (group == null) group = r;
        double x = ax == 0 ? r.x - area.x : ax == 1 ? area.x + area.width - (r.x + r.width) : r.getCenterX() - group.getCenterX();
        double y = ay == 0 ? r.y - area.y : ay == 1 ? area.y + area.height - (r.y + r.height) : r.getCenterY() - group.getCenterY();
        double fx = area.width > 0 ? (group.getCenterX() - area.getCenterX()) / area.width : 0;
        double fy = area.height > 0 ? (group.getCenterY() - area.getCenterY()) / area.height : 0;
        return new Spot(ax, ay, x / z, y / z, fx, fy);
    }

    /**
     * 18.12.2026 (гаммер: «Налаштування», «Вікі» і «Підтримка» в ряд на весь екран, а у вікні «Підтримка» налізла на
     * сусідів і ряд розсипався вгору): блок, поставлений поруч з іншим, бере прив'язку сусіда (ті самі краї і частки
     * сцени), а від нього тримає відстань у пікселях. Тоді ряд, де один блок біля краю, а решта далі, їде цілим.
     */
    public static Spot spotLike(Rectangle r, Spot like, Rectangle area, double zoom) {
        double z = zoom > 0 ? zoom : 1;
        double cx = area.getCenterX() + like.fx * area.width, cy = area.getCenterY() + like.fy * area.height;
        double x = like.ax == 0 ? r.x - area.x : like.ax == 1 ? area.x + area.width - (r.x + r.width) : r.getCenterX() - cx;
        double y = like.ay == 0 ? r.y - area.y : like.ay == 1 ? area.y + area.height - (r.y + r.height) : r.getCenterY() - cy;
        return new Spot(like.ax, like.ay, x / z, y / z, like.fx, like.fy);
    }

    /**
     * Сусід у тому самому ряду чи стовпчику: зазор до нього не більший за near, а по іншій осі вони перекриваються хоча
     * б на третину меншого. -1: таких немає; інакше індекс найближчого в others.
     */
    public static int neighbor(Rectangle r, List<Rectangle> others, int near) {
        int best = -1;
        int bestGap = Integer.MAX_VALUE;
        for (int i = 0; i < others.size(); i++) {
            Rectangle o = others.get(i);
            if (o == null) continue;
            int gx = Math.max(o.x - (r.x + r.width), r.x - (o.x + o.width));
            int gy = Math.max(o.y - (r.y + r.height), r.y - (o.y + o.height));
            int ovY = Math.min(r.y + r.height, o.y + o.height) - Math.max(r.y, o.y);
            int ovX = Math.min(r.x + r.width, o.x + o.width) - Math.max(r.x, o.x);
            int gap;
            if (gx <= near && gy < 0 && ovY * 3 >= Math.min(r.height, o.height)) gap = Math.max(0, gx);
            else if (gy <= near && gx < 0 && ovX * 3 >= Math.min(r.width, o.width)) gap = Math.max(0, gy);
            else continue;
            if (gap < bestGap) {
                bestGap = gap;
                best = i;
            }
        }
        return best;
    }

    /** Прямокутник, зсунутий усередину area (якщо більший за неї, лівим верхнім кутом у її кут). */
    public static Rectangle clamp(Rectangle r, Rectangle area) {
        int x = Math.max(area.x, Math.min(r.x, area.x + area.width - r.width));
        int y = Math.max(area.y, Math.min(r.y, area.y + area.height - r.height));
        return new Rectangle(x, y, r.width, r.height);
    }

    /**
     * Блок налазить на вже зайняте (taken): посунути його по вертикалі геть від свого краю (прив'язаний знизу йде
     * вгору, решта вниз), потім по горизонталі, до першого вільного місця в сцені. Вільного немає: як був.
     */
    public static Rectangle avoid(Rectangle r, Rectangle area, List<Rectangle> taken, Spot s, int gap) {
        if (!hits(r, taken, gap)) return r;
        int[] dirsY = s != null && s.ay == 1 ? new int[]{-1, 1} : new int[]{1, -1};
        int[] dirsX = s != null && s.ax == 1 ? new int[]{-1, 1} : new int[]{1, -1};
        for (int dy : dirsY) {
            Rectangle t = slide(r, area, taken, gap, 0, dy);
            if (t != null) return t;
        }
        for (int dx : dirsX) {
            Rectangle t = slide(r, area, taken, gap, dx, 0);
            if (t != null) return t;
        }
        return r;
    }

    private static Rectangle slide(Rectangle r, Rectangle area, List<Rectangle> taken, int gap, int dx, int dy) {
        Rectangle t = new Rectangle(r);
        for (int step = 0; step < 32; step++) {
            Rectangle hit = firstHit(t, taken, gap);
            if (hit == null) return t;
            if (dy > 0) t.y = hit.y + hit.height + gap;
            else if (dy < 0) t.y = hit.y - gap - t.height;
            else if (dx > 0) t.x = hit.x + hit.width + gap;
            else t.x = hit.x - gap - t.width;
            if (t.x < area.x || t.y < area.y || t.x + t.width > area.x + area.width || t.y + t.height > area.y + area.height) return null;
        }
        return null;
    }

    public static boolean hits(Rectangle r, List<Rectangle> taken, int gap) {
        return firstHit(r, taken, gap) != null;
    }

    private static Rectangle firstHit(Rectangle r, List<Rectangle> taken, int gap) {
        Rectangle grown = new Rectangle(r.x - gap + 1, r.y - gap + 1, r.width + 2 * gap - 2, r.height + 2 * gap - 2);
        for (Rectangle t : taken) {
            if (t != null && !t.isEmpty() && grown.intersects(t)) return t;
        }
        return null;
    }

    /** Для тестів і редактора: список з одного прямокутника. */
    static List<Rectangle> list(Rectangle... rs) {
        List<Rectangle> l = new ArrayList<Rectangle>();
        for (Rectangle r : rs) l.add(r);
        return l;
    }
}
