/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import java.awt.image.BufferedImage;
import java.util.Arrays;

/**
 * 24.12.2026: скін на об'ємній фігурці для каталогу і малювалки ({@link SkinCatalogWindow}, {@link SkinPaint}). Пікселі 64x64
 * (ARGB), шість частин тіла по дві коробки (тіло і верхній шар), кожна грань лягає на екран паралелограмом, тож малює і
 * шукає піксель під мишею проста арифметика без OpenGL. Старі скіни 64x32 стають 64x64, як у самій грі.
 */
final class SkinModel {

    static final int S = 64, N = S * S;
    static final int HEAD = 0, BODY = 1, R_ARM = 2, L_ARM = 3, R_LEG = 4, L_LEG = 5;
    private static final int TOP = 0, BOTTOM = 1, RIGHT = 2, FRONT = 3, LEFT = 4, BACK = 5;
    /** Початок розгортки частини: тіло x, y і верхній шар x, y. */
    private static final int[][] AT = {{0, 0, 32, 0}, {16, 16, 16, 32}, {40, 16, 40, 32}, {32, 48, 48, 48}, {0, 16, 0, 32}, {16, 48, 0, 48}};
    private static final int[] MIRROR_PART = {HEAD, BODY, L_ARM, R_ARM, L_LEG, R_LEG};

    /** Одна грань: де вона на розгортці і де у просторі (кут u=0 v=0 та напрямки u і v; y вгору, z до глядача). */
    static final class Face {
        final int part, side, x, y, w, h;
        final boolean over;
        final double[] at, du, dv;

        Face(int part, boolean over, int side, int x, int y, int w, int h, double[] at, double[] du, double[] dv) {
            this.part = part;
            this.over = over;
            this.side = side;
            this.x = x;
            this.y = y;
            this.w = w;
            this.h = h;
            this.at = at;
            this.du = du;
            this.dv = dv;
        }

        boolean has(int px, int py) {
            return px >= x && py >= y && px < x + w && py < y + h;
        }
    }

    private static final Face[] CLASSIC = faces(4), SLIM = faces(3), CAPE = cape();

    private SkinModel() {
    }

    static Face[] faces(boolean slim) {
        return slim ? SLIM : CLASSIC;
    }

    private static Face[] faces(int arm) {
        Face[] f = new Face[72];
        int n = 0;
        for (int layer = 0; layer < 2; layer++) {
            for (int p = 0; p < 6; p++) {
                boolean head = p == HEAD, limb = p >= R_ARM;
                int w = head || p == BODY ? 8 : p <= L_ARM ? arm : 4, h = head ? 8 : 12, d = head ? 8 : 4;
                double x0 = !limb ? -4 : p == R_ARM ? -4 - arm : p == L_ARM ? 4 : p == R_LEG ? -4 : 0;
                double y0 = head ? 24 : p >= R_LEG ? 0 : 12, z0 = -d / 2.0;
                double k = layer == 0 ? 0 : head ? .5 : .25;
                double xa = x0 - k, xb = x0 + w + k, ya = y0 - k, yb = y0 + h + k, za = z0 - k, zb = z0 + d + k;
                int tx = AT[p][layer * 2], ty = AT[p][layer * 2 + 1];
                boolean o = layer == 1;
                double[] right = {xb - xa, 0, 0}, left = {xa - xb, 0, 0}, down = {0, ya - yb, 0}, near = {0, 0, zb - za}, far = {0, 0, za - zb};
                f[n++] = new Face(p, o, TOP, tx + d, ty, w, d, new double[]{xa, yb, za}, right, near);
                f[n++] = new Face(p, o, BOTTOM, tx + d + w, ty, w, d, new double[]{xa, ya, za}, right, near);
                f[n++] = new Face(p, o, RIGHT, tx, ty + d, d, h, new double[]{xa, yb, za}, near, down);
                f[n++] = new Face(p, o, FRONT, tx + d, ty + d, w, h, new double[]{xa, yb, zb}, right, down);
                f[n++] = new Face(p, o, LEFT, tx + d + w, ty + d, d, h, new double[]{xb, yb, zb}, far, down);
                f[n++] = new Face(p, o, BACK, tx + 2 * d + w, ty + d, w, h, new double[]{xb, yb, za}, left, down);
            }
        }
        return f;
    }

    /** Плащ 10x16x1 за спиною, трохи відхилений донизу, як у грі. */
    private static Face[] cape() {
        double t = Math.toRadians(6), y = 24, z = -2.3;
        double[] down = {0, -16 * Math.cos(t), -16 * Math.sin(t)}, out = {0, Math.sin(t), -Math.cos(t)}, in = {0, -out[1], -out[2]};
        double[] right = {10, 0, 0}, left = {-10, 0, 0};
        double[] far = {-5, y + out[1], z + out[2]};
        return new Face[]{
                new Face(BODY, false, TOP, 1, 0, 10, 1, far, right, in),
                new Face(BODY, false, BOTTOM, 11, 0, 10, 1, new double[]{-5, far[1] + down[1], far[2] + down[2]}, right, in),
                new Face(BODY, false, RIGHT, 0, 1, 1, 16, far, in, down),
                new Face(BODY, false, FRONT, 12, 1, 10, 16, new double[]{-5, y, z}, right, down),
                new Face(BODY, false, LEFT, 11, 1, 1, 16, new double[]{5, y, z}, out, down),
                new Face(BODY, false, BACK, 1, 1, 10, 16, new double[]{5, far[1], far[2]}, left, down)};
    }

    // ------------------------------------------------------------------ пікселі

    /** Грань, якій належить піксель розгортки, або null (порожнє місце розгортки). */
    static Face faceOf(int i, boolean slim) {
        int x = i % S, y = i / S;
        for (Face f : faces(slim)) if (f.has(x, y)) return f;
        return null;
    }

    /** Той самий піксель з іншого боку тіла (ліва рука замість правої, друга половина обличчя) або -1. */
    static int mirror(int i, boolean slim) {
        Face f = faceOf(i, slim);
        if (f == null) return -1;
        int side = f.side == RIGHT ? LEFT : f.side == LEFT ? RIGHT : f.side;
        for (Face m : faces(slim)) {
            if (m.part == MIRROR_PART[f.part] && m.side == side && m.over == f.over) {
                return (m.y + i / S - f.y) * S + m.x + f.w - 1 - (i % S - f.x);
            }
        }
        return -1;
    }

    /** Пікселі скіна 64x64; старий 64x32 доповнюється лівою рукою і ногою. null: це не скін. */
    static int[] pixels(BufferedImage img) {
        if (img == null || img.getWidth() != S || img.getHeight() != S && img.getHeight() != S / 2) return null;
        int[] p = new int[N];
        img.getRGB(0, 0, S, img.getHeight(), p, 0, S);
        if (img.getHeight() == S) return p;
        for (Face f : CLASSIC) {
            if (f.over || f.part != L_ARM && f.part != L_LEG) continue;
            for (int y = f.y; y < f.y + f.h; y++) for (int x = f.x; x < f.x + f.w; x++) p[y * S + x] = p[mirror(y * S + x, false)];
        }
        // як у грі: повністю непрозорий «капюшон» старого скіна це тло, а не шар
        boolean solid = true;
        for (int y = 0; y < 16 && solid; y++) for (int x = 32; x < 64; x++) if (p[y * S + x] >>> 24 < 128) solid = false;
        if (solid) for (int y = 0; y < 16; y++) Arrays.fill(p, y * S + 32, y * S + 64, 0);
        return p;
    }

    static BufferedImage image(int[] p) {
        BufferedImage b = new BufferedImage(S, S, BufferedImage.TYPE_INT_ARGB);
        b.setRGB(0, 0, S, S, p, 0, S);
        return b;
    }

    /**
     * Чи це справді скін гравця: у галереї багато заготовок, де намальовано лише голову чи шматок. Намальоване лише на
     * верхньому шарі теж рахується (27.12.2026: з 856 скінів гравців через це хибно не проходили 2 з 4).
     */
    static boolean whole(int[] p) {
        if (p == null) return false;
        for (Face f : CLASSIC) {
            if (f.over || f.side != FRONT) continue;
            Face top = null;
            for (Face t : CLASSIC) if (t.over && t.side == FRONT && t.part == f.part) top = t;
            int n = 0, w = f.part == R_ARM || f.part == L_ARM ? 3 : f.w;
            for (int y = 0; y < f.h; y++) for (int x = 0; x < w; x++) {
                if (p[(f.y + y) * S + f.x + x] >>> 24 >= 128 || p[(top.y + y) * S + top.x + x] >>> 24 >= 128) n++;
            }
            if (n * 10 < w * f.h * 9) return false;
        }
        return true;
    }

    /** Руки стали тонкими чи звичайними: стовпчики рук перекладаються на нові місця розгортки. */
    static void arms(int[] p, boolean toSlim) {
        int[] was = p.clone();
        Face[] from = faces(!toSlim), to = faces(toSlim);
        for (Face f : from) if (f.part == R_ARM || f.part == L_ARM) for (int y = f.y; y < f.y + f.h; y++) Arrays.fill(p, y * S + f.x, y * S + f.x + f.w, 0);
        for (int i = 0; i < to.length; i++) {
            Face a = from[i], b = to[i];
            if (b.part != R_ARM && b.part != L_ARM) continue;
            for (int v = 0; v < b.h; v++) for (int u = 0; u < b.w; u++) p[(b.y + v) * S + b.x + u] = was[(a.y + v) * S + a.x + u * a.w / b.w];
        }
    }

    // ------------------------------------------------------------------ вигляд

    /** Звідки дивимось. Кути в радіанах: yaw 0 спереду, pitch більше нуля згори. */
    static final class View {
        double yaw = .45, pitch = .18;
        /** Точок екрана на піксель скіна і середина фігурки на екрані. */
        double scale = 8, cx, cy;

        double[] point(double x, double y, double z) {
            double[] r = turn(x, y - 16, z);
            return new double[]{cx + scale * r[0], cy - scale * r[1], r[2]};
        }

        private double[] turn(double x, double y, double z) {
            double sy = Math.sin(yaw), cy = Math.cos(yaw), sp = Math.sin(pitch), cp = Math.cos(pitch);
            double x1 = x * cy + z * sy, z1 = z * cy - x * sy;
            return new double[]{x1, y * cp - z1 * sp, y * sp + z1 * cp};
        }

        /** Вписати фігурку в поле. */
        View fit(int w, int h) {
            scale = Math.min(h / 35.0, w / 20.0);
            cx = w / 2.0;
            cy = h / 2.0;
            return this;
        }
    }

    /** Грань на екрані: кут, напрямки, обернена матриця. */
    private static final class Flat {
        final double x, y, z, ux, uy, uz, vx, vy, vz, det;

        Flat(Face f, View v) {
            double[] a = v.point(f.at[0], f.at[1], f.at[2]), du = v.turn(f.du[0], f.du[1], f.du[2]), dv = v.turn(f.dv[0], f.dv[1], f.dv[2]);
            x = a[0];
            y = a[1];
            z = a[2];
            ux = du[0] * v.scale;
            uy = -du[1] * v.scale;
            uz = du[2];
            vx = dv[0] * v.scale;
            vy = -dv[1] * v.scale;
            vz = dv[2];
            det = ux * vy - uy * vx;
        }

        /** Повернута до нас: на розгортці видно зовнішній бік; низ на розгортці дзеркальний. */
        boolean near(Face f) {
            return f.side == BOTTOM ? det < -1e-6 : det > 1e-6;
        }
    }

    /** Що і як малювати. */
    static final class Look {
        boolean slim, over = true;
        /** Малюємо на верхньому шарі: на прозорих місцях видно його сітку. */
        boolean paintOver;
        boolean grid;
        final boolean[] off = new boolean[6];
        /** Підсвічені пікселі розгортки або null. */
        boolean[] hot;
        /** Розгортка плаща ({@link Trinkets#capeSkin}) або null. */
        int[] cape;
    }

    /** Фігурка в {@code out} (ARGB, w x h), решта прозора. */
    static void render(int[] out, int w, int h, int[] skin, View v, Look l) {
        Arrays.fill(out, 0);
        float[] depth = new float[w * h];
        Arrays.fill(depth, -1e9f);
        for (Face f : faces(l.slim)) {
            if (l.off[f.part] || f.over && !l.over) continue;
            Flat t = new Flat(f, v);
            boolean near = t.near(f);
            if (!near && !f.over || Math.abs(t.det) < 1e-6) continue;
            face(out, depth, w, h, skin, f, t, l, v, near);
        }
        if (l.cape != null) for (Face f : CAPE) {
            Flat t = new Flat(f, v);
            if (t.near(f)) face(out, depth, w, h, l.cape, f, t, l, v, true);
        }
    }

    private static void face(int[] out, float[] depth, int w, int h, int[] skin, Face f, Flat t, Look l, View view, boolean near) {
        double minX = t.x + Math.min(0, t.ux) + Math.min(0, t.vx), maxX = t.x + Math.max(0, t.ux) + Math.max(0, t.vx);
        double minY = t.y + Math.min(0, t.uy) + Math.min(0, t.vy), maxY = t.y + Math.max(0, t.uy) + Math.max(0, t.vy);
        int x0 = Math.max(0, (int) Math.floor(minX)), x1 = Math.min(w - 1, (int) Math.ceil(maxX));
        int y0 = Math.max(0, (int) Math.floor(minY)), y1 = Math.min(h - 1, (int) Math.ceil(maxY));
        double shade = f.side == BOTTOM ? .8 : f.side == RIGHT || f.side == LEFT ? .9 : 1;
        boolean active = near && f.over == l.paintOver, lines = l.grid && active;
        // товщина лінії сітки в частках пікселя скіна: одна точка екрана
        double eu = f.w / Math.max(1e-6, Math.hypot(t.ux, t.uy)), ev = f.h / Math.max(1e-6, Math.hypot(t.vx, t.vy));
        for (int py = y0; py <= y1; py++) {
            for (int px = x0; px <= x1; px++) {
                double dx = px + .5 - t.x, dy = py + .5 - t.y;
                double a = (dx * t.vy - dy * t.vx) / t.det, b = (dy * t.ux - dx * t.uy) / t.det;
                if (a < 0 || b < 0 || a >= 1 || b >= 1) continue;
                double z = t.z + a * t.uz + b * t.vz;
                int o = py * w + px;
                if (z < depth[o]) continue;
                double fu = a * f.w, fv = b * f.h;
                int i = (f.y + (int) fv) * S + f.x + (int) fu, c = skin[i];
                boolean empty = f.over && c >>> 24 < 26;
                boolean line = lines && (fu - (int) fu < eu || fv - (int) fv < ev), hot = active && l.hot != null && l.hot[i];
                if (empty && !line && !hot) continue;
                int was = empty ? out[o] : 0xFF000000 | dim(c, shade);
                if (line) was = mix(was, light(was) ? 0xFF000000 : 0xFFFFFFFF, empty ? .30 : .16);
                if (hot) was = mix(was, light(was) ? 0xFF000000 : 0xFFFFFFFF, .38);
                out[o] = was;
                if (!empty) depth[o] = (float) z;
            }
        }
    }

    private static int dim(int c, double k) {
        if (k == 1) return c & 0xFFFFFF;
        return (int) ((c >> 16 & 255) * k) << 16 | (int) ((c >> 8 & 255) * k) << 8 | (int) ((c & 255) * k);
    }

    private static boolean light(int c) {
        return (c >>> 24) > 100 && (c >> 16 & 255) * 3 + (c >> 8 & 255) * 6 + (c & 255) > 1400;
    }

    private static int mix(int a, int b, double k) {
        int aa = a >>> 24;
        if (aa == 0) return (int) (255 * k) << 24 | b & 0xFFFFFF;
        int r = (int) ((a >> 16 & 255) * (1 - k) + (b >> 16 & 255) * k), g = (int) ((a >> 8 & 255) * (1 - k) + (b >> 8 & 255) * k);
        return Math.min(255, aa + (int) (255 * k)) << 24 | r << 16 | g << 8 | (int) ((a & 255) * (1 - k) + (b & 255) * k);
    }

    /** Піксель розгортки під точкою екрана на шарі, який малюють, або -1. */
    static int pick(double px, double py, View v, Look l) {
        double best = -1e9;
        int hit = -1;
        for (Face f : faces(l.slim)) {
            if (l.off[f.part] || f.over != l.paintOver) continue;
            Flat t = new Flat(f, v);
            if (!t.near(f)) continue;
            double dx = px - t.x, dy = py - t.y, a = (dx * t.vy - dy * t.vx) / t.det, b = (dy * t.ux - dx * t.uy) / t.det;
            if (a < 0 || b < 0 || a >= 1 || b >= 1) continue;
            double z = t.z + a * t.uz + b * t.vz;
            if (z <= best) continue;
            best = z;
            hit = (f.y + (int) (b * f.h)) * S + f.x + (int) (a * f.w);
        }
        return hit;
    }
}
