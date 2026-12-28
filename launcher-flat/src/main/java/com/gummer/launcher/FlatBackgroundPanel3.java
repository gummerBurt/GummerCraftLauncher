/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher;

import com.skcraft.launcher.Launcher;

import javax.imageio.ImageIO;
import javax.swing.*;
import java.awt.*;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;

/**
 * Тло головного вікна: фон і логотип збірки (редизайн 3: фон на все вікно, без рамки borders.png, див. нижче). Для вибраної збірки можуть бути власні фон і логотип:
 * {@code ui/frame/bg_<назва збірки>.jpg} і {@code ui/frame/logo_<назва збірки>.png} (назва з маніфесту, малими літерами, наприклад bg_staldayz.jpg).
 * Усі ванільні версії (група vanilla) беруть bg_vanilla.jpg і logo_vanilla.png (FlatLauncherFrame3, з 1.32).
 * Немає файлу - малюється стандартний (bg.jpg / logo.png). Налаштування збірки - {@code ui/frame/frame_<назва збірки>.properties}:
 * зсуви background.x/y і logo.x/y у пікселях, background.from (фон іншого оформлення), wiki.url - куди веде кнопка "Вікі та FAQ" (дивись frame_staldayz.properties).
 * Зміна збірки - плавний перехід (старі фон і логотип розчиняються в нові за {@link #FADE_MS}).
 */
public class FlatBackgroundPanel3 extends JPanel {

    /** Тривалість переходу між збірками. */
    private static final int FADE_MS = 200; // 28.11.2026 (власник: «спробуй зараз» коротший перехід): 300 -> 200

    /** Що малюється для однієї збірки. */
    private static final class Scene {
        final Image background;
        final boolean packBackground;
        final int backgroundDx, backgroundDy;
        final Image logo;
        final int logoDx, logoDy;
        /** 14.12.2026: напис Horizon замість лого (look.HorizonHero, hero=horizon). */
        boolean hero;
        /** 22.12.2026: логотип і фон з редактора інтерфейсу гравця (UiLayout.Look.scene). */
        double[] user = com.gummer.launcher.prefs.UiLayout.plainScene();

        double logoAngle() { return user.length > com.gummer.launcher.prefs.UiLayout.LOGO_ANGLE ? user[com.gummer.launcher.prefs.UiLayout.LOGO_ANGLE] : 0; }
        boolean logoHidden() { return user.length > com.gummer.launcher.prefs.UiLayout.LOGO_HIDDEN && user[com.gummer.launcher.prefs.UiLayout.LOGO_HIDDEN] >= 0.5; }

        Scene(Image background, boolean packBackground, int backgroundDx, int backgroundDy, Image logo, int logoDx, int logoDy) {
            this.background = background;
            this.packBackground = packBackground;
            this.backgroundDx = backgroundDx;
            this.backgroundDy = backgroundDy;
            this.logo = logo;
            this.logoDx = logoDx;
            this.logoDy = logoDy;
        }

        boolean looksSame(Scene o) {
            return o != null && background == o.background && logo == o.logo && backgroundDx == o.backgroundDx && backgroundDy == o.backgroundDy
                    && logoDx == o.logoDx && logoDy == o.logoDy && java.util.Arrays.equals(user, o.user);
        }
    }

    private final Image defaultBackground;
    private final Image defaultLogo;

    private Scene current;
    private Scene previous;
    private float fade = 1.0F;
    private long fadeStart;
    private final Timer fadeTimer;

    private Properties currentLayout = new Properties();

    /** Вже перевірені файли: шлях -> зображення (null - файлу нема). */
    private final Map<String, Properties> layouts = new HashMap<>();

    public FlatBackgroundPanel3() {
        defaultBackground = cached("ui/frame/bg.jpg"); // 18.11.2026: спільний кеш трьох виглядів
        defaultLogo = cached(com.gummer.launcher.look.FrameImages.logoPath()); // 22.11.2026: англійською своє лого
        current = new Scene(defaultBackground, false, 0, 0, defaultLogo, 0, 0);
        // 18.11.2026: фони всіх збірок під розмір вікна наперед (PackPrewarm)
        com.gummer.launcher.look.PackPrewarm.hook(this, this::prewarmBackgrounds);

        fadeTimer = new Timer(16, e -> {
            if (!fadeStep()) ((Timer) e.getSource()).stop();
            repaint();
        });
    }

    /** 19.12.2026: сторінка вікна зараз зміниться: тримати на екрані знімок, зроблений до змін (look.Stills.freeze). */
    public void freezePage() {
        stills.freeze();
    }

    /** Сторінка змінилась. Якщо фон лишився той самий (перехід не почато), перетекти саму сторінку. */
    public void startPage() {
        if (!stills.frozen() || fadeNew) return;
        fadeNew = true;
        kicked = false;
        fade = 0.0F;
        fadeStart = System.currentTimeMillis();
        com.gummer.launcher.look.Pacer.start("library-bg", this, this::fadeStep);
    }

    // 19.12.2026 (гаммер: «плавність як на айфоні»): кадри переходу з окремого потоку (look.Pacer), а не з таймера
    // Swing, який на Windows тикає раз на ~15,6 мс з пропусками (~55 fps на переході)
    private boolean fadeStep() {
        if (fadeNew) {
            if (!kicked) {
                // якісний фон під розмір вікна, якщо його ще немає, рахується у фоні 20-40 мс: перехід починається з ним,
                // інакше посеред руху чіткий фон заміняв би тимчасовий і картинки знімались би двічі
                kicked = true;
                Graphics2D k = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB).createGraphics();
                if (getGraphicsConfiguration() != null) k.setTransform(getGraphicsConfiguration().getDefaultTransform());
                paintScene(k, current, 1.0F);
                k.dispose();
            }
            // 23.12.2026: і готового тла та меж логотипа, інакше обидва знімки переходу малювали б градієнти наживо
            if ((com.gummer.launcher.look.DevicePixels.waiting(this) | !com.gummer.launcher.look.Opaque.ready(current.logo) || !groundReady())
                    && System.currentTimeMillis() - fadeStart < 200) {
                com.gummer.launcher.look.Pacer.same();
                return true;
            }
            kicked = false;
            fadeNew = false; // 19.12.2026: картинки «як було» і «як буде», далі відлік часу (як у FlatBackgroundPanel)
            final Scene was = previous;
            final float[] now = {0.0F}; // знімок може повторитись посеред переходу: частку повернути, яка була
            stills.begin(() -> {
                now[0] = fade;
                previous = was;
                fade = 0.0F;
            }, () -> {
                previous = null;
                fade = 1.0F;
            }, () -> {
                previous = was;
                fade = now[0];
            }, true);
            fadeStart = System.currentTimeMillis();
        }
        fade = Math.min(1.0F, (System.currentTimeMillis() - fadeStart) / (float) FADE_MS);
        if (fade >= 1.0F) {
            previous = null;
            stills.end();
            return false;
        }
        stills.alpha(fade);
        return true;
    }

    /** Перехід щойно почато, картинок ще немає. */
    private boolean fadeNew, kicked;

    /** 19.12.2026: у кадрах переходу і під рухом панелі чатів фон з усім на ньому малюється з готових картинок (look.Stills). */
    private final com.gummer.launcher.look.Stills stills = new com.gummer.launcher.look.Stills(this, g -> super.paint(g));

    @Override
    public void paint(Graphics g) {
        if (stills == null || !stills.paint(g)) super.paint(g);
    }

    private static Image read(String path) {
        try {
            return ImageIO.read(Objects.requireNonNull(Launcher.class.getResourceAsStream(path)));
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    /** Показати фон і логотип вибраної збірки (або стандартні, якщо своїх нема чи збірку не вибрано) з плавним переходом. */
    public void showPack(String packName) {
        showPack(packName, true);
    }

    /** @param animate false - одразу, без переходу (старт лаунчера) */
    public void showPack(String packName, boolean animate) {
        showPack(packName, animate, null);
    }

    /** 17.11.2026: customBackground - свій фон копії збірки (InstanceArt), замість фону типу збірки; null - звичайний. */
    public void showPack(String packName, boolean animate, Image customBackground) {
        showPack(packName, animate, customBackground, null, null);
    }

    /** 22.12.2026: user: логотип і фон з редактора інтерфейсу для цієї збірки, customLogo: свій логотип збірки; null: звичайні. */
    public void showPack(String packName, boolean animate, Image customBackground, double[] user, Image customLogo) {
        Image background = null;
        Image logo = null;
        Properties layout = new Properties();
        if (packName != null) {
            String key = packName.toLowerCase(Locale.ROOT);
            if (key.matches("[a-z0-9_.-]+")) {
                background = cached("ui/frame/bg_" + key + ".jpg");
                logo = cached("ui/frame/logo_" + key + ".png");
                layout = layout(key);
                // 1.33: background.from=<інший пак> - фон іншого оформлення (NeoForge поки бере фон Vanilla)
                String from = layout.getProperty("background.from");
                if (background == null && from != null && from.matches("[a-z0-9_.-]+")) {
                    background = cached("ui/frame/bg_" + from + ".jpg");
                }
            }
        }
        if (customBackground != null) background = customBackground;
        currentLayout = layout;
        Scene next = new Scene(background != null ? background : defaultBackground, background != null,
                intOf(layout, "background.x"), intOf(layout, "background.y"),
                FlatBackgroundPanel.isBrowserLook(packName) ? FlatBackgroundPanel.NO_LOGO // 17.11.2026: сторінка Modrinth
                        : customLogo != null ? customLogo : logo != null ? logo : defaultLogo, intOf(layout, "logo.x"), intOf(layout, "logo.y"));
        next.hero = customLogo == null && com.gummer.launcher.look.HorizonHero.wants(layout);
        if (user != null && user.length >= 6 && !FlatBackgroundPanel.isBrowserLook(packName)) next.user = com.gummer.launcher.prefs.UiLayout.fullScene(user);
        if (next.looksSame(current)) {
            current = next;
            return;
        }

        if (!animate || com.gummer.launcher.look.LookTheme.LITE) {
            fadeTimer.stop();
            com.gummer.launcher.look.Pacer.stop(this);
            stills.end();
            previous = null;
            current = next;
            fade = 1.0F;
            repaint();
            return;
        }
        stills.next();
        previous = current;
        current = next;
        fadeNew = true;
        kicked = false;
        fade = 0.0F;
        fadeStart = System.currentTimeMillis();
        com.gummer.launcher.look.Pacer.start("library-bg", this, this::fadeStep);
        repaint();
    }

    /**
     * 23.12.2026: фон збірки, яку ось-ось виберуть (look.PackAhead), під розмір вікна наперед, у фоні: клік бере готовий.
     */
    public void ahead(Image background, double[] user) {
        if (background == null || background.getWidth(null) <= 0 || !isShowing() || getWidth() <= 0 || getGraphicsConfiguration() == null) return;
        Scene s = new Scene(background, true, 0, 0, null, 0, 0);
        if (user != null && user.length >= 6) s.user = com.gummer.launcher.prefs.UiLayout.fullScene(user);
        double sx = getGraphicsConfiguration().getDefaultTransform().getScaleX(), sy = getGraphicsConfiguration().getDefaultTransform().getScaleY();
        Rectangle b = bgRect(s, (int) Math.round(getWidth() * sx), (int) Math.round(sceneHeight() * sy), sx, sy);
        com.gummer.launcher.look.DevicePixels.prewarm(background, b.width, b.height, false);
    }

    /** Налаштування вибраної збірки з frame_&lt;назва&gt;.properties (наприклад "wiki.url"), або null. Для адрес приймаються лише http(s). */
    public String packSetting(String name) {
        String value = currentLayout.getProperty(name);
        if (value == null || value.trim().isEmpty()) return null;
        value = value.trim();
        if (name.endsWith(".url") && !(value.startsWith("https://") || value.startsWith("http://"))) return null;
        return value;
    }

    /** 16.11.2026: спільний кеш трьох виглядів, розпакований наперед у фоні (look.FrameImages). */
    private Image cached(String path) {
        com.gummer.launcher.look.FrameImages.warmUp();
        return com.gummer.launcher.look.FrameImages.get(path);
    }

    private Properties layout(String key) {
        return layouts.computeIfAbsent(key, k -> {
            Properties props = new Properties();
            try (InputStream in = com.gummer.launcher.look.FrameImages.layoutStream(k)) {
                if (in != null) props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
            } catch (IOException e) {
                props.clear();
            }
            return props;
        });
    }

    private static int intOf(Properties props, String name) {
        try {
            return Integer.parseInt(props.getProperty(name, "0").trim());
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    // ------------------------------------------------------------------ редизайн 3 (тест, 16.11.2026)
    //
    // Фон вибраної збірки заповнює все вікно (обрізка «cover», без порожнеч). Затемнення лише там, де поверх картинки
    // текст: згори під верхню панель, ліворуч під героя (логотип, опис, кнопки) і знизу плавний перехід у суцільну
    // смугу полиці збірок. Логотип обрізаний по непрозорих пікселях і стоїть у «слоті» героя (setLogoSlot), притиснутий
    // до лівого нижнього кута слота. background.x/y з frame_*.properties діють у масштабі вікна, logo.x/y не потрібні.

    /** Масштабовані фони під розмір панелі: картинка -> готове зображення. */
    private final Map<Image, java.awt.image.BufferedImage> scaled = new HashMap<>();
    private Dimension scaledFor;
    private Rectangle logoSlot;

    /** Де малювати логотип (координати цієї панелі): логотип вписується, притиснутий до лівого нижнього кута. */
    public void setLogoSlot(Rectangle slot) {
        if (slot != null && !slot.equals(logoSlot)) {
            logoSlot = new Rectangle(slot);
            repaint();
        }
    }

    /**
     * 22.12.2026: інтерфейс збірки з іншого вигляду лаунчера (UiPlace.wholeScene): сцена до полиці без затемнень героя,
     * логотип угорі по центру, як там. shelf: колір полиці з інтерфейсу (бокове меню автора) або null.
     */
    private boolean whole;
    private Color shelf;
    /** Де під верхньою панеллю починається сцена такого інтерфейсу. */
    private int sceneTop;

    public void setWhole(boolean on, int top, Color shelfColor) {
        if (whole == on && sceneTop == top && Objects.equals(shelf, shelfColor)) return;
        whole = on;
        sceneTop = top;
        shelf = shelfColor;
        repaint();
    }

    private java.util.function.BiConsumer<Graphics2D, Component> decorPainter;

    public void setDecorPainter(java.util.function.BiConsumer<Graphics2D, Component> p) {
        decorPainter = p;
        repaint();
    }

    /** Те, що закриває фон: усе вікно, а під чужим інтерфейсом лише до полиці (його панель задач стоїть на ній). */
    private int sceneHeight() {
        return whole ? Math.max(1, getHeight() - com.gummer.launcher.ui3.Ui.SHELF_H) : getHeight();
    }

    private void paintDecor(Graphics2D g2) {
        if (decorPainter == null) return;
        g2.setComposite(AlphaComposite.SrcOver);
        decorPainter.accept(g2, this);
    }

    /** Фон гравця: масштаб і зсув поверх звичайного. */
    private Rectangle bgRect(Scene s, int W, int H, double sx, double sy) {
        int iw = s.background.getWidth(null), ih = s.background.getHeight(null);
        double k = Math.max(W / (double) iw, H / (double) ih) * s.user[5];
        int w = (int) Math.ceil(iw * k), h = (int) Math.ceil(ih * k);
        double kl = k / sx; // зсув фону з frame_*.properties задано в пікселях картинки
        int x = (W - w) / 2 + (int) Math.round(s.backgroundDx * kl * sx) + (int) Math.round(s.user[3] * W);
        int y = (H - h) / 2 + (int) Math.round(s.backgroundDy * kl * sy) + (int) Math.round(s.user[4] * H);
        return new Rectangle(Math.max(W - w, Math.min(0, x)), Math.max(H - h, Math.min(0, y)), w, h);
    }

    /** Де видно логотип сцени (без повороту), або null. */
    private Rectangle logoRect(Scene s) {
        if (s.logo == null || s.logo == FlatBackgroundPanel.NO_LOGO || s.logoHidden() || s.hero || !whole && logoSlot == null) return null;
        Rectangle r = com.gummer.launcher.look.Opaque.of(s.logo);
        if (r.width <= 0 || r.height <= 0) return null;
        int W = getWidth(), H = Math.max(1, getHeight() - com.gummer.launcher.ui3.Ui.SHELF_H);
        if (whole) {
            int sh = Math.max(1, H - sceneTop);
            double k = Math.min(1.0, Math.min(Math.min(440, W - 64) / (double) r.width, Math.min(104, sh / 5.0) / r.height)) * s.user[2];
            int w = Math.max(1, (int) Math.round(r.width * k)), h = Math.max(1, (int) Math.round(r.height * k));
            int cx = W / 2 + (int) Math.round(s.user[0] * W), cy = sceneTop + 6 + (int) Math.round(h / s.user[2] / 2) + (int) Math.round(s.user[1] * sh);
            return new Rectangle(cx - w / 2, cy - h / 2, w, h);
        }
        double k = Math.min(1.0, Math.min(logoSlot.width / (double) r.width, logoSlot.height / (double) r.height)) * s.user[2];
        int w = Math.max(1, (int) Math.round(r.width * k)), h = Math.max(1, (int) Math.round(r.height * k));
        return new Rectangle(logoSlot.x + (int) Math.round(s.user[0] * W), logoSlot.y + logoSlot.height - h + (int) Math.round(s.user[1] * H), w, h);
    }

    /** Логотип і фон збірки, яку видно, для редактора інтерфейсу гравця (як у FlatBackgroundPanel2). */
    public com.gummer.launcher.look.UiPlace.Scenery scenery() {
        return new com.gummer.launcher.look.UiPlace.Scenery() {
            @Override
            public Rectangle logoBounds(Component in) {
                Rectangle l = logoRect(current);
                if (l == null) return null;
                l = com.gummer.launcher.look.UiPlace.turned(l, current.logoAngle(), l.getCenterX(), l.getCenterY());
                return com.gummer.launcher.look.Within.rect(FlatBackgroundPanel3.this, l, in);
            }

            @Override
            public void moveLogo(int dx, int dy) {
                double[] u = current.user;
                int h = Math.max(1, getHeight() - com.gummer.launcher.ui3.Ui.SHELF_H - (whole ? sceneTop : 0));
                u[0] = limit(u[0] + dx / (double) Math.max(1, getWidth()), -1, 1);
                u[1] = limit(u[1] + dy / (double) h, -1, 1);
                still();
            }

            @Override
            public void scaleLogo(double factor) {
                current.user[2] = limit(current.user[2] * factor, com.gummer.launcher.prefs.UiLayout.LOGO_MIN, com.gummer.launcher.prefs.UiLayout.LOGO_MAX);
                still();
            }

            @Override
            public void moveBackground(int dx, int dy) {
                int W = Math.max(1, getWidth()), H = sceneHeight();
                double[] u = current.user;
                Rectangle before = bgRect(current, W, H, 1, 1);
                u[3] = limit(u[3] + dx / (double) W, -1, 1);
                u[4] = limit(u[4] + dy / (double) H, -1, 1);
                // фон упирається в край: не копити зсув, який нічого не міняє
                Rectangle after = bgRect(current, W, H, 1, 1);
                u[3] -= (dx - (after.x - before.x)) / (double) W;
                u[4] -= (dy - (after.y - before.y)) / (double) H;
                still();
            }

            @Override
            public void scaleBackground(double factor) {
                current.user[5] = limit(current.user[5] * factor, 1.0, com.gummer.launcher.prefs.UiLayout.BG_MAX);
                still();
            }

            @Override
            public double[] values() {
                return current.user.clone();
            }

            @Override
            public void setValues(double[] v) {
                current.user = v != null && v.length >= 6 ? com.gummer.launcher.prefs.UiLayout.fullScene(v) : com.gummer.launcher.prefs.UiLayout.plainScene();
                still();
            }
        };
    }

    private static double limit(double v, double min, double max) {
        return Math.max(min, Math.min(max, v));
    }

    /** Перехід, що ще йде, закінчити одразу і показати нові значення. */
    private void still() {
        if (previous != null) {
            fadeTimer.stop();
            com.gummer.launcher.look.Pacer.stop(this);
            stills.end();
            previous = null;
            fadeNew = false;
            fade = 1.0F;
        }
        repaint();
    }

    @Override
    protected void paintComponent(Graphics g) {
        Graphics2D g2 = (Graphics2D) g.create();
        try {
            int W = getWidth(), H = getHeight();
            g2.setColor(com.gummer.launcher.ui3.Ui.BG);
            g2.fillRect(0, 0, W, H);
            if (scaledFor == null || scaledFor.width != W || scaledFor.height != H) {
                scaled.clear();
                scaledFor = getSize();
            }
            g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g2.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
            if (!paintGround(g2, W, H)) {
                if (previous != null) paintScene(g2, previous, 1.0F);
                paintScene(g2, current, previous != null ? fade : 1.0F);

                g2.setComposite(AlphaComposite.SrcOver);
                paintShades(g2, W, H, whole, shelf);
            }
            if (previous != null) paintLogo3(g2, previous, 1.0F - fade);
            paintLogo3(g2, current, previous != null ? fade : 1.0F);
            paintDecor(g2);
        } finally {
            g2.dispose();
        }
    }

    /** 23.12.2026: фон, затемнення і полиця без переходу однією готовою картинкою (look.Ground). */
    private final com.gummer.launcher.look.Ground ground = new com.gummer.launcher.look.Ground();

    private boolean paintGround(Graphics2D g2, final int W, final int H) {
        Scene s = previous == null ? current : fade <= 0.0F ? previous : null; // fade 0: знімок «як було»
        if (s == null || noImage(s.background)) return false;
        return ground.draw(g2, this, new Rectangle(0, 0, W, H), groundKey(s, W), groundLayers(s, W, H, g2.getTransform().getScaleX()));
    }

    private boolean groundReady() {
        if (noImage(current.background) || getGraphicsConfiguration() == null) return true;
        double ds = getGraphicsConfiguration().getDefaultTransform().getScaleX();
        return ground.ready(ds, new Rectangle(0, 0, getWidth(), getHeight()), groundKey(current, getWidth()), groundLayers(current, getWidth(), getHeight(), ds));
    }

    private static boolean noImage(Image i) {
        return i == null || i.getWidth(null) <= 0 || i.getHeight(null) <= 0;
    }

    private java.util.List<Object> groundKey(Scene s, int W) {
        return java.util.Arrays.<Object>asList(s.background, bgRect(s, W, sceneHeight(), 1, 1), whole, shelf);
    }

    private java.util.function.Supplier<java.util.function.Consumer<Graphics2D>> groundLayers(Scene s, final int W, final int H, final double ds) {
        final Image image = s.background;
        final boolean desk = whole;
        final Color strip = shelf;
        final Rectangle at = bgRect(s, (int) Math.round(W * ds), (int) Math.round(sceneHeight() * ds), ds, ds);
        return () -> {
            final java.awt.image.BufferedImage img = com.gummer.launcher.look.DevicePixels.cachedQuick(image, at.width, at.height, false, com.gummer.launcher.look.DevicePixels.target(this, ds));
            if (img.getWidth() != at.width || img.getHeight() != at.height) return null; // якісна ще рахується
            return g -> {
                g.setColor(com.gummer.launcher.ui3.Ui.BG);
                g.fillRect(0, 0, W, H);
                java.awt.geom.AffineTransform t = g.getTransform();
                // цілий піксель так само, як наживо (paintScene): look.Ground складає тло з часткою пікселя вікна
                g.setTransform(java.awt.geom.AffineTransform.getTranslateInstance(Math.round(t.getTranslateX()), Math.round(t.getTranslateY())));
                g.drawImage(img, at.x, at.y, null);
                g.setTransform(t);
                paintShades(g, W, H, desk, strip);
            };
        };
    }

    /** Затемнення над фоном і смуга полиці. */
    private static void paintShades(Graphics2D g2, int W, int H, boolean whole, Color shelf) {
        int shelfTop = H - com.gummer.launcher.ui3.Ui.SHELF_H;
        Color bg = com.gummer.launcher.ui3.Ui.BG;
        // згори: під верхню панель
        g2.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 170), 0, 150, new Color(0, 0, 0, 0)));
        g2.fillRect(0, 0, W, 150);
        if (whole) {
            g2.setColor(bg);
            g2.fillRect(0, shelfTop, W, H - shelfTop);
            if (shelf != null) {
                g2.setColor(shelf);
                g2.fillRect(0, shelfTop, W, H - shelfTop);
            }
            return;
        }
        // ліворуч: під текст героя
        int heroW = (int) (W * 0.68);
        g2.setPaint(new GradientPaint(0, 0, new Color(0, 0, 0, 190), heroW, 0, new Color(0, 0, 0, 0)));
        g2.fillRect(0, 0, heroW, shelfTop);
        // знизу: плавно в суцільну смугу полиці
        g2.setPaint(new GradientPaint(0, shelfTop - 190, new Color(bg.getRed(), bg.getGreen(), bg.getBlue(), 0), 0, shelfTop,
                new Color(bg.getRed(), bg.getGreen(), bg.getBlue(), 250)));
        g2.fillRect(0, shelfTop - 190, W, 190);
        g2.setColor(bg);
        g2.fillRect(0, shelfTop, W, H - shelfTop);
    }

    private void paintScene(Graphics2D g2, Scene s, float alpha) {
        Image image = s.background;
        if (image == null || alpha <= 0.0F) return;
        int iw = image.getWidth(null), ih = image.getHeight(null);
        if (iw <= 0 || ih <= 0) return;
        // Фон рахується одразу у фізичних пікселях екрана: при масштабі Windows 125-150% картинка розміром з логічне
        // вікно розтягувалась би ще раз і розмивалась (16.11.2026). Малюється з одиничним масштабом по цілому пікселю.
        java.awt.geom.AffineTransform at = g2.getTransform();
        boolean plain = at.getShearX() == 0 && at.getShearY() == 0 && at.getScaleX() > 0 && at.getScaleY() > 0;
        double sx = plain ? at.getScaleX() : 1, sy = plain ? at.getScaleY() : 1;
        int W = (int) Math.round(getWidth() * sx), H = (int) Math.round(sceneHeight() * sy);
        Rectangle place = bgRect(s, W, H, sx, sy);
        int w = place.width, h = place.height;
        // 16.11.2026: кроки навпіл + бікубічний замість getScaledInstance (той стояв у потоці інтерфейсу), спільний кеш
        java.awt.image.BufferedImage img = com.gummer.launcher.look.DevicePixels.cachedQuick(image, w, h, false, com.gummer.launcher.look.DevicePixels.target(this, sx));
        int x = place.x, y = place.y;
        Graphics2D d = (Graphics2D) g2.create();
        try {
            d.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, alpha)));
            if (plain) {
                d.setTransform(new java.awt.geom.AffineTransform(1, 0, 0, 1, Math.round(at.getTranslateX()), Math.round(at.getTranslateY())));
                if (img.getWidth() != w || img.getHeight() != h) {
                    // тимчасова картинка іншого розміру, поки якісна рахується у фоні
                    d.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
                    d.drawImage(img, x, y, w, h, null);
                } else {
                    d.drawImage(img, x, y, null);
                }
            } else {
                d.drawImage(img, x, y, getWidth() * w / Math.max(1, W), sceneHeight() * h / Math.max(1, H), null);
            }
        } finally {
            d.dispose();
        }
    }

    /**
     * Дочірні компоненти з картинками (іконки, голова скіна) при масштабі Windows 125%, 150% малюються без розмиття:
     * найближчий піксель замість білінійного розтягування (як у варіанті 1, 16.11.2026). Хінт успадковується всіма
     * нащадками; фон і логотип ставлять своє згладжування на власній копії Graphics, плитки полиці теж.
     */
    @Override
    protected void paintChildren(Graphics g) {
        if (g instanceof Graphics2D) {
            ((Graphics2D) g).setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
        }
        super.paintChildren(g);
    }

    private void paintLogo3(Graphics2D g2, Scene s, float alpha) {
        Image image = s.logo;
        if (image == null || alpha <= 0.0F || logoSlot == null && !whole) return;
        Rectangle at = logoRect(s);
        if (!s.hero && at == null) return;
        if (stills.taking() && !whole) { // логотипи двох збірок перетікають не так, як фон: їхнє місце наживо
            Rectangle zone = new Rectangle(logoSlot);
            zone.grow(3, 3);
            stills.live(zone);
        }
        if (s.hero) {
            // 14.12.2026: напис Horizon у слоті героя, притиснутий до лівого нижнього кута, цілим кроком пікселя
            double hds = com.gummer.launcher.look.DevicePixels.scale(g2);
            // 22.12.2026: сцена з чужого вигляду: слота героя немає, напис по центру вгорі, як інші логотипи
            int sh = Math.max(1, getHeight() - com.gummer.launcher.ui3.Ui.SHELF_H - sceneTop);
            Rectangle slot = whole ? new Rectangle(0, 0, Math.max(1, Math.min(440, getWidth() - 64)), Math.max(1, Math.min(116, sh / 4))) : logoSlot;
            java.awt.image.BufferedImage hero = com.gummer.launcher.look.HorizonHero.render(slot.width, slot.height, hds);
            if (hero == null) return;
            int hw = (int) Math.round(hero.getWidth() / hds), hh = (int) Math.round(hero.getHeight() / hds);
            g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, alpha)));
            com.gummer.launcher.look.DevicePixels.draw(g2, hero, whole ? (getWidth() - hw) / 2 : slot.x, whole ? sceneTop + 16 : slot.y + slot.height - hh, hw, hh);
            return;
        }
        Rectangle r = com.gummer.launcher.look.Opaque.of(image);
        if (r.width <= 0 || r.height <= 0) return;
        int x = at.x, y = at.y, w = at.width, h = at.height;
        if (s.logoAngle() != 0) {
            g2 = (Graphics2D) g2.create();
            g2.rotate(Math.toRadians(s.logoAngle()), at.getCenterX(), at.getCenterY());
        }
        g2.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.min(1.0F, alpha)));
        // 16.11.2026: логотип масштабується один раз під розмір і масштаб екрана, а не на кожному кадрі
        double ds = com.gummer.launcher.look.DevicePixels.scale(g2);
        int pw = com.gummer.launcher.look.DevicePixels.px(w, ds), ph = com.gummer.launcher.look.DevicePixels.px(h, ds);
        java.awt.image.BufferedImage li = com.gummer.launcher.look.DevicePixels.cached(image, r.x, r.y, r.width, r.height, pw, ph, true);
        com.gummer.launcher.look.DevicePixels.draw(g2, li, x, y, w, h);
    }

    // ------------------------------------------------------------------ ключ вигляду і мініатюри (для полиці)

    /**
     * Ключ оформлення збірки: усі ванільні версії і .mrpack беруть vanilla, Fabric, Quilt, Forge, NeoForge свої групи,
     * решта за назвою паку (немає файлів bg_/logo_ - стандартні). Раніше це рахував FlatLauncherFrame3.
     */
    public static String lookKey(com.skcraft.launcher.Instance i) {
        if (i == null) return null;
        return i.isVanilla() ? com.gummer.launcher.vanilla.VanillaVersions.GROUP : i.isHorizon() ? com.gummer.launcher.horizon.Horizon.GROUP
                : i.isFabric() ? com.gummer.launcher.fabric.FabricVersions.GROUP
                : i.isQuilt() ? com.gummer.launcher.quilt.QuiltVersions.GROUP
                : i.isMrpack() ? com.gummer.launcher.manage.InstanceCopies.sectionOf(i) // 17.11.2026: оформлення свого завантажувача
                : i.isForgeLike() ? com.gummer.launcher.forge.ForgeVersions.kindOf(i).group : i.getName();
    }

    /** Те саме за назвою паку (до завантаження списку збірок, з config.lastInstance). */
    public static String lookKeyOfName(String last) {
        if (last == null) return null;
        return last.startsWith(com.gummer.launcher.vanilla.VanillaVersions.GROUP + "-") ? com.gummer.launcher.vanilla.VanillaVersions.GROUP : com.gummer.launcher.horizon.Horizon.isHorizonName(last) ? com.gummer.launcher.horizon.Horizon.GROUP
                : last.startsWith(com.gummer.launcher.fabric.FabricVersions.PREFIX) ? com.gummer.launcher.fabric.FabricVersions.GROUP
                : last.startsWith(com.gummer.launcher.quilt.QuiltVersions.PREFIX) ? com.gummer.launcher.quilt.QuiltVersions.GROUP
                : last.startsWith(com.gummer.launcher.modrinth.MrpackPacks.PREFIX) ? com.gummer.launcher.vanilla.VanillaVersions.GROUP
                : com.gummer.launcher.forge.ForgeVersions.kindOfName(last) != null ? com.gummer.launcher.forge.ForgeVersions.kindOfName(last).group : last;
    }

    /**
     * 18.11.2026 (сторож EdtWatch: клік по збірці в Бібліотеці масштабував фон у потоці інтерфейсу): ті самі розміри,
     * що порахує paintScene, наперед у фоні. false - якісь картинки ще розпаковуються.
     */
    private boolean prewarmBackgrounds(double ds) {
        int W = (int) Math.round(getWidth() * ds), H = (int) Math.round(getHeight() * ds);
        if (W <= 0 || H <= 0) return true;
        boolean all = true;
        for (String k : com.gummer.launcher.look.PackPrewarm.KEYS) {
            Image bg = "default".equals(k) ? defaultBackground : com.gummer.launcher.look.FrameImages.peek("ui/frame/bg_" + k + ".jpg");
            if (bg == null && !"default".equals(k)) {
                String from = layout(k).getProperty("background.from");
                if (from != null && from.matches("[a-z0-9_.-]+")) bg = com.gummer.launcher.look.FrameImages.peek("ui/frame/bg_" + from + ".jpg");
            }
            if (bg == null) {
                all &= com.gummer.launcher.look.FrameImages.warmedUp();
                continue;
            }
            int iw = bg.getWidth(null), ih = bg.getHeight(null);
            if (iw <= 0 || ih <= 0) continue;
            double kk = Math.max(W / (double) iw, H / (double) ih);
            com.gummer.launcher.look.DevicePixels.prewarm(bg, (int) Math.ceil(iw * kk), (int) Math.ceil(ih * kk), false);
        }
        return all;
    }

    private static final Map<String, Image> THUMB_SOURCES = new HashMap<>();

    /** Картинка фону для оформлення key (з background.from), або стандартний bg.jpg. Кешується. */
    public static synchronized Image backgroundFor(String key) {
        String k = key == null ? "" : key.toLowerCase(Locale.ROOT);
        if (THUMB_SOURCES.containsKey(k)) return THUMB_SOURCES.get(k);
        Image img = null;
        if (k.matches("[a-z0-9_.-]+")) {
            // 18.11.2026: зі спільного кешу, розпакованого у фоні від старту (раніше JPEG читався тут, у потоці
            // інтерфейсу, при першому показі Бібліотеки: сторож EdtWatch 0,26 с)
            img = com.gummer.launcher.look.FrameImages.get("ui/frame/bg_" + k + ".jpg");
            if (img == null) {
                Properties props = new Properties();
                try (InputStream in = com.gummer.launcher.look.FrameImages.layoutStream(k)) {
                    if (in != null) props.load(new InputStreamReader(in, StandardCharsets.UTF_8));
                } catch (IOException ignored) {
                    // без налаштувань
                }
                String from = props.getProperty("background.from");
                if (from != null && from.matches("[a-z0-9_.-]+")) img = com.gummer.launcher.look.FrameImages.get("ui/frame/bg_" + from + ".jpg");
            }
        }
        if (img == null) img = com.gummer.launcher.look.FrameImages.get("ui/frame/bg.jpg");
        THUMB_SOURCES.put(k, img);
        return img;
    }

}
