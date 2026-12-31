package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.look.Beat;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.swing.Mig;

import javax.swing.*;
import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.logging.Logger;

/**
 * 30.12.2026 (гаммер: «зроби одноразовий сплеш скрін після оновлення ... те саме вікно що "мій сервер" для того хто не має
 * сервера але з цим написом зверху, гарно і який привертає увагу»): після оновлення лаунчера один раз відкривається
 * {@link HostShow} з яскравою плашкою вгорі. «Що нового» чекає, доки гравець його закриє.
 *
 * <p>Напис приходить із сервісу ({@code show.json}, {@code fresh}). Без нього, без мережі або коли продаж закрито, вікна
 * немає: лаунчер спробує під час наступного запуску. Хто вже має сервер чи доступ до панелі, новинки не бачить.</p>
 *
 * <p>Тестовий лаунчер: {@code -Dgc.preview=host} у {@code GummerCraft.l4j.ini} показує новинку всім і на кожному старті, а
 * тексти бере з {@code host-preview-uk.json} у теці лаунчера, якщо він є: так їх видно до викладення сервісу.</p>
 */
final class HostNews {
    private static final Logger log = Logger.getLogger(HostNews.class.getName());
    private static final String STATE = "host.news", WAIT = "wait", SEEN = "seen";
    /** Довше за це «Що нового» на відповідь сервісу не чекає, мс. */
    private static final int PATIENCE = 5000;

    private HostNews() {
    }

    /** Нова установка: для неї хост не новинка, розділ «Мій сервер» там від початку. */
    static void skip() {
        LauncherPrefs.set(STATE, SEEN);
    }

    /** Чи питати сервіс: {@code updated} лаунчер щойно оновився, інакше лише коли минулого разу не вийшло. */
    static boolean due(String state, boolean updated) {
        return !SEEN.equals(state) && (updated || WAIT.equals(state));
    }

    /** Чи є що показати: продаж відкрито, а напис із сервісу не порожній. */
    static boolean ready(JsonNode page) {
        return page != null && page.path("sale").asBoolean() && !page.path("fresh").path("text").asText().isEmpty();
    }

    /** Сторінка хоста: із сервісу, а в тестовому лаунчері з файла. Мережа. */
    static JsonNode page(boolean quiet) throws ServerMaker.Refused {
        java.io.File f = new java.io.File(LauncherPrefs.baseDir(), "host-preview-" + ("uk".equals(com.skcraft.launcher.util.SharedLocale.getLocale().getLanguage()) ? "uk" : "en") + ".json");
        if (XmasGift.preview("host") && f.isFile()) {
            try {
                return com.gummer.launcher.util.Json.newMapper().readTree(f);
            } catch (java.io.IOException e) {
                log.info("Host page preview is unreadable: " + e);
            }
        }
        return ServerMaker.show(quiet);
    }

    /** Після появи головного вікна. {@code then}: що показати після новинки або замість неї. Потік Swing. */
    static void start(final Window owner, boolean updated, final Runnable then) {
        final boolean preview = XmasGift.preview("host");
        if (!preview && !due(LauncherPrefs.getString(STATE, ""), updated)) {
            then.run();
            return;
        }
        if (!preview) LauncherPrefs.set(STATE, WAIT);
        final boolean[] over = {false};
        final Timer patience = new Timer(PATIENCE, e -> {
            if (over[0]) return;
            over[0] = true;
            log.info("Host news: no answer yet, waiting for the next start");
            then.run();
        });
        patience.setRepeats(false);
        patience.start();
        CommunityDock.background(() -> {
            ServerMaker.check(); // чи немає вже свого сервера
            return ServerMaker.mine() && !preview ? null : page(true);
        }, n -> {
            if (over[0]) return;
            over[0] = true;
            patience.stop();
            if (n == null && !preview) LauncherPrefs.set(STATE, SEEN);
            if (!ready(n) || !HostShow.fresh(owner, n, then)) {
                log.info("Host news: " + (n == null ? "has a server already" : "nothing to show"));
                then.run();
                return;
            }
            if (!preview) LauncherPrefs.set(STATE, SEEN);
            log.info("Host news: shown");
        }, e -> {
            if (over[0]) return;
            over[0] = true;
            patience.stop();
            log.info("Host news: " + e + ", waiting for the next start");
            then.run();
        });
    }

    /** Золота плашка з написом. Перші секунди по ній пробігає відблиск і мерехтять іскри, далі вона нерухома. */
    static final class Banner extends JPanel {
        private static final Color GOLD = new Color(0xFFC94A), WARM = new Color(0xFF9F43), EDGE = new Color(0xB8621B), DARK = new Color(0x38200A);
        private static final double LAST = 3.2;
        private static final int SPARKS = 26, EDGE_H = 5;
        private long from;
        private double time;
        private boolean started;
        private Runnable stop;
        private final JPanel words = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6, fillx", "[0:0:,grow,fill]", ""));

        Banner(String tag, String text) {
            super(Mig.of("insets 14 18 19 18, gap 16 0, fillx", "[][0:0:,grow,fill]", "[center]"));
            setOpaque(false);
            add(HostSkin.picture("mega", 60));
            words.setOpaque(false);
            words.add(new Tag(tag), "growx 0");
            JTextArea say = HostSkin.bold(text, 17.5f);
            say.setForeground(DARK);
            words.add(say, "wmin 0");
            add(words, "wmin 0");
        }

        @Override
        public void addNotify() {
            super.addNotify();
            if (started || LookTheme.LITE) return;
            started = true;
            SwingUtilities.invokeLater(() -> {
                if (!isDisplayable()) return;
                from = System.nanoTime();
                stop = Beat.run("host-news", this, () -> {
                    time = (System.nanoTime() - from) / 1e9;
                    if (time < LAST) return;
                    time = 0; // останній кадр такий самий, як нерухома плашка
                    stop.run();
                    repaint();
                });
            });
        }

        /** Золоте тло і, коли плашка вже нерухома, іскри: готова картинка у фізичних пікселях. */
        private BufferedImage ground;
        private String groundIs = "";

        /** 30.12.2026: згладжена фігура з переливом на кожен кадр прокрутки коштувала третину всієї сторінки. */
        private void ground(Graphics2D g0, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            AffineTransform at = g.getTransform();
            double s = at.getScaleX();
            boolean still = time == 0;
            if (!DevicePixels.plain(at) || Math.abs(at.getScaleY() - s) > 1e-6) {
                plate(g, w, h);
                if (still) sparks(g, w, h);
                g.dispose();
                return;
            }
            int pw = (int) Math.round(w * s), ph = (int) Math.round(h * s);
            String is = pw + "x" + ph + "|" + s + "|" + still;
            if (ground == null || !is.equals(groundIs)) {
                ground = new BufferedImage(pw, ph, BufferedImage.TYPE_INT_ARGB_PRE);
                Graphics2D b = ground.createGraphics();
                b.scale(pw / (double) w, ph / (double) h);
                plate(b, w, h);
                if (still) sparks(b, w, h);
                b.dispose();
                groundIs = is;
            }
            g.setTransform(new AffineTransform());
            g.drawImage(ground, HostScene.snap(at.getTranslateX()), HostScene.snap(at.getTranslateY()), null);
            g.dispose();
        }

        private static void plate(Graphics2D g0, int w, int h) {
            Graphics2D g = DockUi.smooth(g0);
            HostSkin.round(g, 0, 0, w, h, 12, EDGE);
            g.setPaint(new GradientPaint(0, 0, GOLD, w, 0, WARM));
            g.fill(new java.awt.geom.RoundRectangle2D.Float(0, 0, w, h - EDGE_H, 12, 12));
            g.dispose();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            int w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            ground((Graphics2D) g0, w, h);
            if (time == 0) return;
            Graphics2D g = DockUi.smooth(g0);
            g.clipRect(6, 0, w - 12, h - EDGE_H); // прямокутник, а не заокруглення: інакше відеокарта малює це повільно
            double at = time % 1.6 / 1.1;
            if (at < 1) {
                int x = (int) (-160 + at * (w + 320)), lean = h / 2;
                g.setColor(new Color(255, 255, 255, 70));
                g.fillPolygon(new int[]{x + lean, x + lean + 70, x + 70 - lean, x - lean}, new int[]{0, 0, h, h}, 4);
                g.fillPolygon(new int[]{x + lean + 86, x + lean + 100, x + 100 - lean, x + 86 - lean}, new int[]{0, 0, h, h}, 4);
            }
            sparks(g, w, h);
            g.dispose();
        }

        private void sparks(Graphics2D g0, int w, int h) {
            Graphics2D g = (Graphics2D) g0.create();
            g.clipRect(6, 0, w - 12, h - EDGE_H);
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
            HostSkin.Dice dice = new HostSkin.Dice("news");
            Rectangle say = words.getBounds();
            for (int i = 0; i < SPARKS; i++) {
                int x = dice.roll(Math.max(1, w)), y = dice.roll(Math.max(1, h - 12)), size = 2 + dice.roll(3), phase = dice.roll(100);
                if (say.contains(x, y)) continue; // під написом чисто
                double k = time > 0 ? .5 + .5 * Math.sin(time * 7 + phase) : phase / 100.0;
                g.setColor(new Color(255, 255, 255, (int) (50 + 150 * k)));
                g.fillRect(x, y, size, size);
                if (time > 0 && k > .8) { // іскра хрестиком
                    g.fillRect(x - size, y, size, size);
                    g.fillRect(x + size, y, size, size);
                    g.fillRect(x, y - size, size, size);
                    g.fillRect(x, y + size, size, size);
                }
            }
            g.dispose();
        }
    }

    /** «Новинка!» червоним блоком. */
    private static final class Tag extends JPanel {
        private final String text;

        Tag(String text) {
            this.text = text;
            setOpaque(false);
            setFont(HostSkin.font(20f, true));
            getAccessibleContext().setAccessibleName(text);
        }

        @Override
        public Dimension getPreferredSize() {
            FontMetrics m = DockUi.metrics(getFont());
            return new Dimension(m.stringWidth(text) + 28, m.getHeight() + 11);
        }

        @Override
        public Dimension getMinimumSize() {
            return getPreferredSize();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            int w = getWidth(), h = getHeight();
            HostSkin.round(g, 0, 0, w, h, 8, HostSkin.RED_EDGE);
            HostSkin.round(g, 0, 0, w, h - 3, 8, HostSkin.RED);
            g.setFont(getFont());
            FontMetrics m = g.getFontMetrics();
            g.setColor(Color.WHITE);
            g.drawString(text, (w - m.stringWidth(text)) / 2, (h - 3 - m.getHeight()) / 2 + m.getAscent());
            g.dispose();
        }
    }
}
