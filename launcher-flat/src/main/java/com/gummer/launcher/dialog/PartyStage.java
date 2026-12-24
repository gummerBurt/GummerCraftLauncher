/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.account.FriendHeads;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.Beat;
import com.gummer.launcher.look.LookTheme;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Random;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 24.12.2026 (гаммер: «Для такої події треба щось гарніше і нестандартне»): сцена привітання з 10 000 гравців
 * ({@link UsersParty}). Золоті блоки падають з неба і складаються в число, натовп гравців та мобів унизу пускає хвилю,
 * посередині сам гравець зі своїм обличчям, над ними салют (кола, серця, зірки, кріпери). Клік по сцені пускає ракету
 * туди, куди клацнули. Усе намальовано кодом.
 */
final class PartyStage extends JComponent {

    static final int W = 580, H = 350;
    /** Коли число складено, с. */
    private static final double BUILT = 2.6;
    private static final int U = 15, GROUND = H - 58;

    private static final String[] ONE = {".#.", "##.", ".#.", ".#.", ".#.", ".#.", "###"};
    private static final String[] ZERO = {".###.", "#...#", "#...#", "#...#", "#...#", "#...#", ".###."};

    /** Блок числа: клітинка, коли починає падати, відтінок. */
    private static final class Block {
        int c, r, tone;
        double from;
    }

    /** Гравець чи моб у натовпі: малюнок обличчя 8x8, одяг, штани. */
    private static final class Guest {
        double x, base, u, phase;
        int[] face;
        BufferedImage skin;
        int arm, shirt, legs;
        final BufferedImage[] pose = new BufferedImage[2];
        double scale;
    }

    private static final class Rocket {
        double x, y, tx, ty, v;
        int shape;
        Color color;
    }

    private static final class Spark {
        double x, y, dx, dy, age, life;
        int size;
        Color color;
    }

    private static final Color[] BRIGHT = {new Color(0xFF5A52), new Color(0xFFD23F), new Color(0x55B4FF), new Color(0x86FF7F), new Color(0xFF86D8), new Color(0xB48CFF), new Color(0x5CFFE4)};
    private static final int[] SHIRTS = {0x2BA6A6, 0xC7433A, 0x3D62C9, 0x4B9A3C, 0xD98A2B, 0x8A4FC0, 0xE0E0E0, 0x35383F, 0xD65C9C, 0xD9C13B};
    private static final int[] SKINS = {0xE8B796, 0xC98F6B, 0x8D5B3E, 0xF3CDB0, 0xB57A55};
    private static final int[] HAIRS = {0x3B2415, 0x1E1A18, 0xB5812F, 0x7A3B1D, 0xD8C07A, 0x5A5F6B, 0xB2452C};
    private static final String[] CREEPER = {"gggggggg", "ghggghgg", "gkkggkkg", "gkkggkkg", "gggkkggg", "ggkkkkgg", "ggkkkkgg", "ggkggkgg"};
    private static final String[] PIG = {"pppppppp", "pppppppp", "pppppppp", "kwppppwk", "ppqqqqpp", "ppqrrqpp", "ppqqqqpp", "pppppppp"};
    private static final String[] BONE = {"wwwwwwww", "wwwwwwww", "wwwwwwww", "wwwwwwww", "wkkwwkkw", "wwwkkwww", "wkkkkkkw", "wwwwwwww"};
    private static final String[] ENDER = {"kkkkkkkk", "kkkkkkkk", "kkkkkkkk", "kkkkkkkk", "vovkkvov", "kkkkkkkk", "kkkkkkkk", "kkkkkkkk"};
    private static final String[] HEART = {".##.##.", "#######", "#######", "#######", ".#####.", "..###..", "...#..."};
    private static final String[] STAR = {"...#...", "...#...", "#######", ".#####.", "..###..", ".##.##.", "##...##"};

    private final Random rnd = new Random();
    private final List<Block> blocks = new ArrayList<Block>();
    private final List<Guest> back = new ArrayList<Guest>(), front = new ArrayList<Guest>();
    private final List<Rocket> rockets = new ArrayList<Rocket>();
    private final List<Spark> sparks = new ArrayList<Spark>();
    private final Guest me;
    private final Runnable built;
    private Runnable beat;
    /** Небо; {@code full}: небо з сяйвом і складеним числом, вони після {@link #BUILT} уже не міняються. */
    private BufferedImage sky, full;
    private double skyScale, t, next = BUILT;
    private long last = System.nanoTime();
    private boolean told;
    private int cols;

    /** {@code built}: число склалось. */
    PartyStage(Runnable built) {
        this.built = built;
        String[][] digits = {ONE, ZERO, ZERO, ZERO, ZERO};
        int c = 0;
        for (int d = 0; d < digits.length; d++) {
            for (int r = 0; r < 7; r++) {
                for (int i = 0; i < digits[d][r].length(); i++) {
                    if (digits[d][r].charAt(i) != '#') continue;
                    Block b = new Block();
                    b.c = c + i;
                    b.r = r;
                    b.tone = rnd.nextInt(3);
                    b.from = .3 + b.c * .043 + (6 - r) * .05 + rnd.nextDouble() * .12; // зліва направо, знизу вгору
                    blocks.add(b);
                }
            }
            c += digits[d][0].length() + (d == 1 ? 3 : 1);
        }
        cols = c - 1;
        Random q = new Random(10000);
        for (int i = 0; i < 14; i++) back.add(guest(q, 20 + i * 41.5, H - 30, 2.5, i == 3 ? BONE : i == 9 ? ENDER : null));
        for (int i = 0; i < 13; i++) {
            double x = 2 + i * 48;
            if (Math.abs(x - W / 2.0) > 36) front.add(guest(q, x, H - 6, 2.8, i == 2 ? CREEPER : i == 10 ? PIG : null));
        }
        me = guest(new Random(5), W / 2.0, H - 4, 3.7, null);
        ServerAccount.Login l = ServerAccount.saved();
        if (l != null && l.uuid != null && !l.uuid.isEmpty()) me.skin = FriendHeads.face(l.nick, l.uuid, "");
        me.shirt = 0x4B9A3C;
        setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        addMouseListener(new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                if (SwingUtilities.isLeftMouseButton(e) && rockets.size() < 8) launch(e.getX(), Math.min(e.getY(), GROUND - 30));
            }
        });
    }

    @Override
    public void addNotify() {
        super.addNotify();
        stop();
        last = System.nanoTime();
        beat = Beat.run("party", this, this::tick);
    }

    @Override
    public void removeNotify() {
        stop();
        super.removeNotify();
    }

    void stop() {
        if (beat != null) beat.run();
        beat = null;
    }

    // ------------------------------------------------------------------ хто прийшов

    private static Guest guest(Random q, double x, double base, double u, String[] mob) {
        Guest g = new Guest();
        g.x = x;
        g.base = base;
        g.u = u;
        g.phase = q.nextDouble();
        g.shirt = SHIRTS[q.nextInt(SHIRTS.length)];
        g.legs = q.nextBoolean() ? 0x2F3F7A : 0x3A3A42;
        int skin = SKINS[q.nextInt(SKINS.length)], hair = HAIRS[q.nextInt(HAIRS.length)], eye = new int[]{0x3B5BB5, 0x3C7A3C, 0x4A2E1B}[q.nextInt(3)];
        boolean longHair = q.nextInt(3) == 0, beard = !longHair && q.nextInt(3) == 0;
        g.arm = skin;
        g.face = new int[64];
        for (int r = 0; r < 8; r++) {
            for (int c = 0; c < 8; c++) {
                int v = skin;
                if (r < 2 || r == 2 && (c == 0 || c == 7) || longHair && (c == 0 || c == 7)) v = hair;
                else if (r == 3 && (c == 1 || c == 6)) v = 0xFFFFFF;
                else if (r == 3 && (c == 2 || c == 5)) v = eye;
                else if (r == 5 && (c == 2 || c == 5) || r == 6 && (c == 3 || c == 4)) v = dark(skin, .45); // усмішка
                else if (beard && r > 4) v = hair;
                g.face[r * 8 + c] = v;
            }
        }
        if (mob != null) {
            for (int i = 0; i < 64; i++) g.face[i] = tone(mob[i / 8].charAt(i % 8));
            g.arm = g.shirt = g.legs = mob == CREEPER ? 0x4FA83D : mob == PIG ? 0xF0A3A3 : mob == BONE ? 0xC9C9C9 : 0x15131A;
        }
        return g;
    }

    private static int tone(char c) {
        switch (c) {
            case 'g': return 0x5CC04A;
            case 'h': return 0x7BD968;
            case 'p': return 0xF0A3A3;
            case 'q': return 0xE08585;
            case 'r': return 0x9A4B4B;
            case 'w': return 0xE2E2E2;
            case 'v': return 0xCC5CFF;
            case 'o': return 0xF3D2FF;
            default: return 0x17151C;
        }
    }

    private static int dark(int rgb, double k) {
        return (int) ((rgb >> 16 & 255) * k) << 16 | (int) ((rgb >> 8 & 255) * k) << 8 | (int) ((rgb & 255) * k);
    }

    // ------------------------------------------------------------------ час

    private void tick() {
        long now = System.nanoTime();
        double dt = Math.min(.05, (now - last) / 1e9);
        last = now;
        t += dt;
        if (!told && t > BUILT) {
            told = true;
            launch(70, 70);
            launch(W - 70, 70);
            built.run();
        }
        if (t > next + .5) {
            next = t + (LookTheme.LITE ? .4 : 0) + rnd.nextDouble() * .35;
            // здебільшого по боках і під числом, щоб число читалось
            if (rnd.nextInt(3) == 0) launch(110 + rnd.nextInt(W - 220), 185 + rnd.nextInt(30));
            else launch(rnd.nextBoolean() ? 30 + rnd.nextInt(70) : W - 100 + rnd.nextInt(70), 45 + rnd.nextInt(130));
        }
        for (Iterator<Rocket> i = rockets.iterator(); i.hasNext(); ) {
            Rocket r = i.next();
            r.y -= r.v * dt;
            r.x += (r.tx - r.x) * Math.min(1, dt * 5);
            if (rnd.nextInt(2) == 0) spark(r.x, r.y + 6, (rnd.nextDouble() - .5) * 8, 14, .35, 3, new Color(0xFFE9A8));
            if (r.y <= r.ty) {
                i.remove();
                burst(r);
            }
        }
        for (Iterator<Spark> i = sparks.iterator(); i.hasNext(); ) {
            Spark s = i.next();
            s.age += dt;
            if (s.age > s.life) i.remove();
        }
    }

    private void launch(double x, double y) {
        Rocket r = new Rocket();
        r.tx = x;
        r.ty = y;
        r.x = x + (rnd.nextDouble() - .5) * 60;
        r.y = GROUND;
        r.v = 330 + rnd.nextInt(80);
        r.shape = rnd.nextInt(5);
        r.color = BRIGHT[rnd.nextInt(BRIGHT.length)];
        rockets.add(r);
    }

    private void spark(double x, double y, double dx, double dy, double life, int size, Color c) {
        Spark s = new Spark();
        s.x = x;
        s.y = y;
        s.dx = dx;
        s.dy = dy;
        s.life = life;
        s.size = size;
        s.color = c;
        sparks.add(s);
    }

    private void burst(Rocket r) {
        String[] art = r.shape == 0 ? HEART : r.shape == 1 ? STAR : r.shape == 2 ? CREEPER : null;
        if (art != null) {
            Color c = r.shape == 0 ? BRIGHT[0] : r.shape == 1 ? BRIGHT[1] : new Color(0x6CE05A);
            double m = (art.length - 1) / 2.0, step = r.shape == 2 ? 11 : 13;
            for (int y = 0; y < art.length; y++) {
                for (int x = 0; x < art[y].length(); x++) {
                    char q = art[y].charAt(x);
                    if (q != '.' && q != 'k') spark(r.x, r.y, (x - m) * step, (y - m) * step, 1.5 + rnd.nextDouble() * .4, 5, c);
                }
            }
            return;
        }
        int n = LookTheme.LITE ? 36 : 64;
        Color two = BRIGHT[rnd.nextInt(BRIGHT.length)];
        for (int i = 0; i < n; i++) {
            double a = 2 * Math.PI * i / n + rnd.nextDouble() * .1, d = i % 2 == 0 ? 58 : 34 + rnd.nextInt(8);
            spark(r.x, r.y, Math.cos(a) * d, Math.sin(a) * d, 1.1 + rnd.nextDouble() * .7, 4, i % 2 == 0 ? r.color : two);
        }
    }

    // ------------------------------------------------------------------ малюнок

    private static void rect(Graphics2D g, double x, double y, double w, double h) {
        int x0 = (int) Math.round(x), y0 = (int) Math.round(y);
        g.fillRect(x0, y0, (int) Math.round(x + w) - x0, (int) Math.round(y + h) - y0);
    }

    private static BufferedImage sky(double k) {
        BufferedImage im = new BufferedImage((int) Math.ceil(W * k), (int) Math.ceil(H * k), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = DockUi.smooth(im.createGraphics());
        g.scale(k, k);
        g.setPaint(new LinearGradientPaint(0, 0, 0, GROUND, new float[]{0f, .45f, .8f, 1f}, new Color[]{new Color(0x140F33), new Color(0x3B2168), new Color(0x9A3F7E), new Color(0xF08A5D)}));
        g.fillRect(0, 0, W, H);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        Random r = new Random(7);
        for (int i = 0; i < 80; i++) {
            double y = r.nextDouble() * GROUND * .6;
            g.setColor(new Color(255, 255, 255, (int) ((1 - y / (GROUND * .65)) * (60 + r.nextInt(170)))));
            int s = r.nextInt(6) == 0 ? 3 : 2;
            g.fillRect(r.nextInt(W), (int) y, s, s);
        }
        // дві гряди пагорбів сходинками, як у грі
        for (int row = 0; row < 2; row++) {
            g.setColor(new Color(row == 0 ? 0x5A2C66 : 0x33204F));
            for (int x = 0; x < W; x += 12) {
                double h = (row == 0 ? 62 : 36) + 22 * Math.sin(x / (row == 0 ? 83.0 : 61.0) + row * 2) + 9 * Math.sin(x / 27.0 + row);
                int top = GROUND - (int) (Math.round(h / 12) * 12);
                g.fillRect(x, top, 12, GROUND - top);
            }
        }
        // трава і земля блоками
        int b = 20;
        for (int x = 0; x < W; x += b) {
            for (int y = GROUND; y < H; y += b) {
                for (int i = 0; i < 25; i++) {
                    boolean grass = y == GROUND && i / 5 < 1 + r.nextInt(2);
                    double k2 = .82 + r.nextDouble() * .3;
                    g.setColor(new Color(dark(grass ? 0x4F9A38 : 0x6E4A2C, Math.min(1, k2))));
                    g.fillRect(x + i % 5 * 4, y + i / 5 * 4, 4, 4);
                }
            }
        }
        g.dispose();
        return im;
    }

    /** Падіння з відскоком: 0 угорі, 1 на місці. */
    private static double bounce(double p) {
        if (p < .62) return p / .62 * (p / .62);
        double q = (p - .62) / .38;
        return 1 - Math.sin(Math.PI * q) * .07;
    }

    @Override
    protected void paintComponent(Graphics g0) {
        Graphics2D g = DockUi.smooth(g0);
        g.clip(new java.awt.geom.RoundRectangle2D.Double(0, 0, getWidth(), getHeight(), 20, 20));
        double k = Math.max(1, g.getTransform().getScaleX());
        double party = Math.max(0, Math.min(1, (t - BUILT) * 2));
        if (sky == null || skyScale != k) {
            sky = sky(skyScale = k);
            full = null;
        }
        if (full == null && party >= 1) full = full(k);
        Graphics2D b = (Graphics2D) g.create();
        b.scale(1 / k, 1 / k);
        b.drawImage(full != null ? full : sky, 0, 0, null);
        b.dispose();
        if (full == null) light(g, party);

        Graphics2D p = (Graphics2D) g.create();
        p.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        number(p, full == null, true);
        for (Rocket r : rockets) {
            p.setColor(r.color);
            rect(p, r.x - 2, r.y - 5, 4, 10);
            p.setColor(new Color(0xFFF3C8));
            rect(p, r.x - 1, r.y + 5, 2, 5);
        }
        for (Spark s : sparks) {
            double go = 1 - Math.exp(-4.5 * s.age), left = 1 - s.age / s.life;
            // наприкінці іскри мерехтять, як у грі
            double a = left < .4 ? left / .4 * (.55 + .45 * Math.sin(s.age * 40 + s.dx)) : 1;
            p.setColor(DockUi.alpha(s.color, (int) (255 * Math.max(0, Math.min(1, a)))));
            rect(p, s.x + s.dx * go - s.size / 2.0, s.y + s.dy * go + 16 * s.age * s.age - s.size / 2.0, s.size, s.size);
        }
        for (Guest q : back) stand(p, q, party, k);
        p.setColor(new Color(20, 10, 35, 60)); // дальній ряд трохи в тіні
        p.fillRect(0, GROUND - 16, W, H);
        for (Guest q : front) stand(p, q, party, k);
        double top = guest(p, me, party);
        p.dispose();
        if (party > 0) XmasGift.tag(g, tr("party.users.you"), W / 2.0, top - 32 + 2 * Math.sin(t * 2.4), W, new Color(0x3F9A2F));
        g.dispose();
    }

    private static void light(Graphics2D g, double party) {
        XmasArt.glow(g, W / 2.0, 96, 290, new Color(0xFFC04A), 26 + 70 * party);
    }

    private BufferedImage full(double k) {
        BufferedImage im = new BufferedImage(sky.getWidth(), sky.getHeight(), BufferedImage.TYPE_INT_RGB);
        Graphics2D g = DockUi.smooth(im.createGraphics());
        g.drawImage(sky, 0, 0, null);
        g.scale(k, k);
        light(g, 1);
        g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
        number(g, true, false);
        g.dispose();
        return im;
    }

    /** {@code gold}: самі блоки; {@code glint}: відблиск на них. */
    private void number(Graphics2D g, boolean gold, boolean glint) {
        double x0 = (W - cols * U) / 2.0, y0 = 40;
        // відблиск раз на 3,4 с пробігає числом навскіс
        double shine = t < BUILT ? -99 : (t - BUILT) % 3.4 * 34 - 4;
        for (Block b : blocks) {
            double q = (t - b.from) / .75;
            if (q <= 0) continue;
            double fall = bounce(Math.min(1, q)), x = x0 + b.c * U, home = y0 + b.r * U, y = home - (1 - fall) * (home + 60);
            double lit = Math.max(0, 1 - Math.abs(b.c + b.r * .6 - shine) / 2.2);
            if (glint && lit > 0 && !gold) shine(g, x, y, lit);
            if (!gold) continue;
            int face = b.tone == 0 ? 0xF7C531 : b.tone == 1 ? 0xFBD048 : 0xF2BB26;
            g.setColor(new Color(30, 10, 40, 90));
            rect(g, x + 3, y + 4, U, U);
            g.setColor(new Color(face));
            rect(g, x, y, U, U);
            g.setColor(new Color(0xFFF0A0));
            rect(g, x, y, U, 2);
            rect(g, x, y, 2, U);
            g.setColor(new Color(0xB9781A));
            rect(g, x, y + U - 2, U, 2);
            rect(g, x + U - 2, y, 2, U);
            g.setColor(new Color(0xFFE173));
            rect(g, x + 4, y + 4, 4, 3);
            g.setColor(new Color(0xDC9F22));
            rect(g, x + 8, y + 9, 3, 2);
            if (glint && lit > 0) shine(g, x, y, lit);
        }
    }

    private static void shine(Graphics2D g, double x, double y, double lit) {
        g.setColor(new Color(255, 255, 240, (int) (190 * lit)));
        rect(g, x, y, U, U);
    }

    /** Гість готовою картинкою (руки внизу чи вгорі): 70 клітинок на кожного щокадру забирали половину кадру. */
    private void stand(Graphics2D g, Guest q, double party, double k) {
        double u = q.u, up = up(q, party);
        int pose = hands(q, party) ? 1 : 0, w = (int) Math.ceil(14 * u), h = (int) Math.ceil(22 * u);
        if (q.scale != k) {
            q.scale = k;
            q.pose[0] = q.pose[1] = null;
        }
        if (q.pose[pose] == null) {
            BufferedImage im = new BufferedImage((int) Math.ceil(w * k), (int) Math.ceil(h * k), BufferedImage.TYPE_INT_ARGB);
            Graphics2D p = im.createGraphics();
            p.scale(k, k);
            body(p, q, 7 * u, h, pose == 1);
            p.dispose();
            q.pose[pose] = im;
        }
        Graphics2D p = (Graphics2D) g.create();
        p.translate(q.x - 7 * u, q.base - up - h);
        java.awt.geom.AffineTransform a = p.getTransform();
        // рух цілими пікселями екрана, а не логічними: при 125% гості не смикаються
        p.setTransform(java.awt.geom.AffineTransform.getTranslateInstance(Math.rint(a.getTranslateX()), Math.rint(a.getTranslateY())));
        p.drawImage(q.pose[pose], 0, 0, null);
        p.dispose();
    }

    private double wave(Guest q) {
        return Math.sin(t * 5.2 - q.x * .017 + q.phase * .5);
    }

    private double up(Guest q, double party) {
        return party > 0 ? Math.max(0, wave(q)) * 13 * party : Math.max(0, Math.sin(t * 3 + q.phase * 9) - .85) * 26;
    }

    private boolean hands(Guest q, double party) {
        return party > 0 && wave(q) > -.25;
    }

    /** Гість стоїть ногами на {@code base}; повертає верх голови. */
    private double guest(Graphics2D g, Guest q, double party) {
        return body(g, q, q.x, q.base - up(q, party), hands(q, party));
    }

    private static double body(Graphics2D g, Guest q, double mid, double foot, boolean hands) {
        double u = q.u, x = mid - 4 * u, y = foot - 20 * u;
        g.setColor(new Color(q.legs));
        rect(g, x, y + 15 * u, 8 * u, 5 * u);
        g.setColor(new Color(dark(q.legs, .75)));
        rect(g, x + 3.6 * u, y + 15 * u, .8 * u, 5 * u);
        g.setColor(new Color(q.shirt));
        rect(g, x, y + 8 * u, 8 * u, 7 * u);
        // руки: рукав і долоня
        for (int side = 0; side < 2; side++) {
            double ax = side == 0 ? x - 2.6 * u : x + 8 * u, from = hands ? y - u : y + 8 * u;
            g.setColor(new Color(dark(q.shirt, .85)));
            rect(g, ax, hands ? from + 4 * u : from, 2.6 * u, hands ? 7 * u : 4 * u);
            g.setColor(new Color(q.arm));
            rect(g, ax, hands ? from : from + 4 * u, 2.6 * u, 4 * u);
        }
        if (q.skin != null) {
            Object was = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
            g.drawImage(q.skin, (int) Math.round(x), (int) Math.round(y), (int) Math.round(8 * u), (int) Math.round(8 * u), null);
            if (was != null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, was);
        } else {
            for (int i = 0; i < 64; i++) {
                g.setColor(new Color(q.face[i]));
                rect(g, x + i % 8 * u, y + i / 8 * u, u, u);
            }
        }
        return y;
    }
}
