package com.gummer.launcher.look;

import com.skcraft.launcher.Launcher;

import javax.imageio.ImageIO;
import java.awt.*;
import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.InputStream;
import java.util.HashMap;
import java.util.Map;
import java.util.Properties;

/**
 * 14.12.2026 (гаммер про фон «Vanilla (Rust)»: «З фонами хєрня виходить», «зроби текст ще гострішим»): напис з сайту
 * Horizon малює сам лаунчер поверх фону без тексту ({@code bg_horizon.jpg}), а не картинка.
 *
 * <p>Так текст завжди праворуч від бічної панелі на будь-якому розмірі вікна (фон «cover» обрізався і ховав початок
 * рядків), а різкість не залежить від масштабування фону. Заголовок «The game you know, rebuilt in Rust.» це бітова
 * карта піксельного шрифту в рідній сітці ({@code ui/frame/hero_horizon.png}, 166x62, знята з картинки сайту з кроком
 * 2,85 px), яка збільшується лише цілим числом фізичних пікселів найближчим сусідом. Рядок над ним і опис під ним
 * справжнім текстом шрифтами сайту Horizon (Geist і Geist Mono, OFL). Пропорції як на сайті.</p>
 *
 * <p>Вмикається в {@code frame_<вигляд>.properties} рядком {@code hero=horizon}; малюють усі три вигляди замість лого.</p>
 *
 * <p>14.12.2026 (гаммер: «для укр версії лаунчера писало "Гра, котру ти знаєш, переписана в Rust" і текст під ним»):
 * українською свій заголовок ({@code ui/frame/hero_horizon_uk.png}, 214x67, той самий піксельний шрифт: латиниця з
 * англійської картинки, кирилиця домальована в тій самій сітці) і опис з lang ({@code horizon.hero.sub1/sub2}). Рядок
 * над заголовком лишається англійською: це назва гри і версії. Ширина макета і місце опису рахуються від розміру
 * заголовка, тож довший український заголовок не налазить на опис.</p>
 */
public final class HorizonHero {

    /**
     * Розміри макета в клітинках заголовка (як на сайті, крок 2,85 px на картинці 1464 px): ширина щонайменше 216,
     * над заголовком 18,5, опис на 13,4 і 22,9 нижче базової лінії останнього рядка заголовка (не низу картинки:
     * в українському «р» має нижній виносний елемент, і опис з'їжджав нижче, ніж в англійському), низ на 32.
     * Англійський заголовок: базова лінія на 62, тож 75,4 і 84,9, як на сайті.
     */
    private static final double MIN_W_CELLS = 216, TOP_CELLS = 18.5, SUB_GAP = 13.4, SUB_LINE = 9.5, BELOW_TITLE = 32;
    /** Найбільша клітинка в логічних пікселях: на великому моніторі напис не роздувається. */
    private static final double MAX_CELL = 6.0;

    private static final Color TITLE = new Color(242, 239, 252);
    private static final Color LABEL = new Color(197, 199, 214);
    private static final Color SUB = new Color(214, 210, 228);
    private static final Color SHADOW = new Color(8, 5, 20, 150);

    /** Рядки, за якими рахується розмір шрифту (пропорції сайту); на екрані в них справжня версія ({@link #mc}). */
    private static final String EYEBROW = "MINECRAFT: JAVA EDITION 26.3";
    private static final String TAG = "RUST";
    private static final String SUB1 = "The Minecraft: Java Edition 26.3 client and its game logic, rewritten in Rust and";
    private static final String SUB2 = "checked against the vanilla game by 281 differential harnesses.";

    private static final Map<String, BufferedImage> TITLES = new HashMap<String, BufferedImage>();
    private static Font sans, mono;
    private static final Map<String, BufferedImage> CACHE = new HashMap<String, BufferedImage>();

    /**
     * Українська мова лаунчера: свій заголовок і опис: за самим перекладом ({@code horizon.hero.lang} у lang-файлі), а не за
     * мовою Windows.
     */
    private static boolean uk() {
        return "uk".equals(com.skcraft.launcher.util.SharedLocale.tr("horizon.hero.lang"));
    }

    /** Рядок опису: українською з lang, інакше як на сайті Horizon. */
    private static String sub(int line) {
        if (uk()) {
            String t = com.skcraft.launcher.util.SharedLocale.tr("horizon.hero.sub" + line, mc());
            if (t != null && !t.startsWith("${")) return t;
        }
        return line == 1 ? SUB1.replace("26.3", mc()) : SUB2;
    }

    /** 26.12.2026 (тікет #689): версія Minecraft, яку вимагає встановлений Horizon, а не вписана в текст «26.3». */
    private static String mc() {
        return com.gummer.launcher.horizon.Horizon.shownMinecraft();
    }

    private static double wCells(BufferedImage t) {
        return Math.max(MIN_W_CELLS, t.getWidth() + 2);
    }

    private static double hCells(BufferedImage t) {
        return TOP_CELLS + baseline(t) + BELOW_TITLE;
    }

    /** Базова лінія останнього рядка заголовка: верх рядка (після останнього порожнього ряду) плюс 15 (висота літер). */
    private static int baseline(BufferedImage t) {
        int top = 0;
        for (int y = t.getHeight() - 1; y >= 0; y--) {
            boolean empty = true;
            for (int x = 0; x < t.getWidth() && empty; x++) empty = (t.getRGB(x, y) >>> 24) <= 127;
            if (empty) {
                top = y + 1;
                break;
            }
        }
        return Math.min(t.getHeight(), top + 15);
    }

    private HorizonHero() {
    }

    /** Чи малює цей вигляд напис Horizon замість лого. */
    public static boolean wants(Properties layout) {
        return layout != null && "horizon".equals(layout.getProperty("hero"));
    }

    /**
     * Напис у фізичних пікселях, найбільший, що влазить у maxW x maxH (логічні пікселі) при масштабі екрана ds.
     * null, якщо місця замало чи немає ресурсів. Ширина й висота картинки діляться на ds при малюванні 1:1
     * ({@link DevicePixels#draw}).
     */
    public static synchronized BufferedImage render(double maxW, double maxH, double ds) {
        BufferedImage t = title();
        if (t == null || maxW <= 0 || maxH <= 0) return null;
        double fit = Math.min(maxW / wCells(t), maxH / hCells(t));
        int n = (int) Math.floor(Math.min(fit, MAX_CELL) * ds); // фізичних пікселів на клітинку, ціле
        // 23.12.2026: у тісному місці («Бібліотека») рядки над і під заголовком були нечитабельні (2-3 пікселі):
        // там лише заголовок, зате вдвічі більший
        boolean small = n < 2 * ds;
        if (small) n = (int) Math.floor(Math.min(Math.min(maxW / (t.getWidth() + 2), maxH / (t.getHeight() + 1)), MAX_CELL) * ds);
        if (n < 1) return null;
        String key = n + (small ? "s" : "") + (uk() ? "uk" : "en") + mc();
        BufferedImage img = CACHE.get(key);
        if (img == null) {
            if (CACHE.size() > 6) CACHE.clear();
            img = small ? drawTitle(t, n) : draw(t, n);
            CACHE.put(key, img);
        }
        return img;
    }

    /** Лише заголовок з тінню. */
    private static BufferedImage drawTitle(BufferedImage t, int n) {
        BufferedImage img = new BufferedImage((t.getWidth() + 2) * n, (t.getHeight() + 1) * n, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            int sh = Math.max(1, n / 2);
            g.drawImage(tint(t, SHADOW), sh, sh, t.getWidth() * n, t.getHeight() * n, null);
            g.drawImage(tint(t, TITLE), 0, 0, t.getWidth() * n, t.getHeight() * n, null);
        } finally {
            g.dispose();
        }
        return img;
    }

    private static BufferedImage draw(BufferedImage t, int n) {
        int w = (int) Math.ceil(wCells(t) * n), h = (int) Math.ceil(Math.max(hCells(t), TOP_CELLS + t.getHeight()) * n);
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
        Graphics2D g = img.createGraphics();
        try {
            int oy = (int) Math.round(TOP_CELLS * n); // верх заголовка
            int ox = n; // заголовок на клітинку правіше за текстові рядки, як на сайті
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            // тінь: та сама бітова карта темним, зсув на півклітинки (на сайті під текстом темний ореол)
            int sh = Math.max(1, n / 2);
            g.drawImage(tint(t, SHADOW), ox + sh, oy + sh, t.getWidth() * n, t.getHeight() * n, null);
            g.drawImage(tint(t, TITLE), ox, oy, t.getWidth() * n, t.getHeight() * n, null);

            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_FRACTIONALMETRICS, RenderingHints.VALUE_FRACTIONALMETRICS_ON);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
            FontRenderContext frc = g.getFontRenderContext();

            // рядок над заголовком: моно, ширина «MINECRAFT: JAVA EDITION 26.3» 68,8 клітинки, верх літер на 17,5 вище
            Font m = fitWidth(mono(), EYEBROW, 68.8 * n, frc);
            String eyebrow = EYEBROW.replace("26.3", mc());
            double more = m.getStringBounds(eyebrow, frc).getWidth() - m.getStringBounds(EYEBROW, frc).getWidth(); // «26.4.1» довша
            text(g, m, eyebrow, 0, oy - 17.5 * n, LABEL, frc);
            double dot = Math.max(2, 0.8 * n);
            Rectangle2D cap = m.createGlyphVector(frc, "M").getVisualBounds();
            g.setColor(new Color(LABEL.getRed(), LABEL.getGreen(), LABEL.getBlue(), 110));
            g.fill(new java.awt.geom.Ellipse2D.Double(75.8 * n + more - dot / 2, oy - 17.5 * n + cap.getHeight() / 2 - dot / 2, dot, dot));
            text(g, m, TAG, 83.2 * n + more, oy - 17.5 * n, LABEL, frc);

            // опис: розмір шрифту як в англійського (його перший рядок 214 клітинок), переклад лише стискається, якщо
            // довший за 216; верх рядків на 13,4 і 22,9 клітинки нижче базової лінії заголовка
            String s1 = sub(1), s2 = sub(2);
            Font s = fitWidth(sans(), SUB1, 214 * n, frc);
            double lw = Math.max(s.getStringBounds(s1, frc).getWidth(), s.getStringBounds(s2, frc).getWidth());
            if (lw > 216 * n) s = s.deriveFont((float) (s.getSize2D() * 216 * n / lw));
            double subTop = oy + (baseline(t) + SUB_GAP) * n;
            text(g, s, s1, 0, subTop, SUB, frc);
            text(g, s, s2, 0, subTop + SUB_LINE * n, SUB, frc);
        } finally {
            g.dispose();
        }
        return img;
    }

    /** Рядок з верхом літер (не базовою лінією) у y, з легкою тінню для читабельності на яскравому фоні. */
    private static void text(Graphics2D g, Font f, String s, double x, double inkTop, Color c, FontRenderContext frc) {
        Rectangle2D b = f.createGlyphVector(frc, s).getVisualBounds();
        float bx = (float) (x - b.getX()), by = (float) (inkTop - b.getY());
        g.setFont(f);
        g.setColor(new Color(8, 5, 20, 120));
        g.drawString(s, bx + 1, by + 1);
        g.setColor(c);
        g.drawString(s, bx, by);
    }

    private static Font fitWidth(Font base, String s, double width, FontRenderContext frc) {
        double w1 = base.deriveFont(100f).getStringBounds(s, frc).getWidth();
        return base.deriveFont((float) (100 * width / w1));
    }

    private static BufferedImage tint(BufferedImage src, Color c) {
        BufferedImage out = new BufferedImage(src.getWidth(), src.getHeight(), BufferedImage.TYPE_INT_ARGB);
        int rgb = c.getRGB() & 0xFFFFFF, a = c.getAlpha();
        for (int y = 0; y < src.getHeight(); y++) {
            for (int x = 0; x < src.getWidth(); x++) {
                int sa = src.getRGB(x, y) >>> 24;
                if (sa > 127) out.setRGB(x, y, (a << 24) | rgb);
            }
        }
        return out;
    }

    private static BufferedImage title() {
        String file = uk() ? "ui/frame/hero_horizon_uk.png" : "ui/frame/hero_horizon.png";
        if (!TITLES.containsKey(file)) {
            BufferedImage t = null;
            try (InputStream in = Launcher.class.getResourceAsStream(file)) {
                t = in == null ? null : ImageIO.read(in);
            } catch (Exception e) {
                t = null;
            }
            TITLES.put(file, t);
        }
        BufferedImage t = TITLES.get(file);
        if (t == null && !file.endsWith("hero_horizon.png")) {
            TITLES.remove("ui/frame/hero_horizon.png");
            try (InputStream in = Launcher.class.getResourceAsStream("ui/frame/hero_horizon.png")) {
                t = in == null ? null : ImageIO.read(in);
            } catch (Exception e) {
                t = null;
            }
        }
        return t;
    }

    private static Font sans() {
        if (sans == null) sans = font("Geist-Regular.ttf", Font.SANS_SERIF);
        return sans;
    }

    private static Font mono() {
        if (mono == null) mono = font("GeistMono-Regular.ttf", Font.MONOSPACED);
        return mono;
    }

    private static Font font(String file, String fallback) {
        try (InputStream in = HorizonHero.class.getResourceAsStream("/com/gummer/launcher/fonts/" + file)) {
            if (in != null) return Font.createFont(Font.TRUETYPE_FONT, in);
        } catch (Exception ignored) {
            // без файлу системний
        }
        return new Font(fallback, Font.PLAIN, 12);
    }
}
