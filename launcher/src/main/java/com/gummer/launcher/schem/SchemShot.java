/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.schem;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import javax.imageio.ImageIO;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.LinearGradientPaint;
import java.awt.RenderingHints;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.Closeable;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 22.12.2026: зображення схематики під кутом, з моделями і текстурами блоків з jar гри (і модів збірки), яка вже є на ПК.
 * Щоб автор не мусив робити скріншот у грі, а файл можна було впізнати. Моделі: коробки ({@code elements}), варіанти і
 * частини блокстейтів, поворот навколо вертикалі. Сундуки, банери і голови гра малює кодом, тут вони простою коробкою.
 */
public final class SchemShot implements Closeable {

    public static final int W = 1280, H = 720;
    private static final int UP = 0, SOUTH = 1, EAST = 2;
    private static final String[] SIDES = {"down", "up", "north", "south", "west", "east"};
    private static final int GRASS = 0x7FB85A, LEAVES = 0x5CA136, WATER = 0x3F76E4;
    /** Більше за це видимих граней не малюємо текстурами. */
    private static final double MIN_TEXTURED = 5;

    private final ObjectMapper json = new ObjectMapper();
    private final List<ZipFile> jars = new ArrayList<ZipFile>();
    private final Map<String, JsonNode> models = new HashMap<String, JsonNode>();
    private final Map<String, Tex> textures = new HashMap<String, Tex>();

    /** {@code files}: jar гри першим, далі моди. */
    public SchemShot(List<File> files) {
        for (File f : files) {
            try {
                jars.add(new ZipFile(f));
            } catch (IOException e) {
                // зайнятий чи битий jar: блоки з нього будуть простими
            }
        }
    }

    @Override
    public void close() {
        for (ZipFile z : jars) {
            try {
                z.close();
            } catch (IOException e) {
                // нічого не втрачаємо
            }
        }
    }

    private static final class Tex {
        BufferedImage img;
        int avg = 0xFF9A9A9A;
        boolean solid = true;
        /** Затемнена копія для кожної видимої грані і відтінку. */
        final Map<Integer, BufferedImage> shaded = new HashMap<Integer, BufferedImage>();
    }

    /** Одна коробка моделі: межі 0..16 і текстури трьох видимих граней. */
    private static final class Part {
        final double[] a = new double[3], b = new double[3];
        final Tex[] tex = new Tex[3];
        final double[][] uv = new double[3][];
        final int[] tint = {-1, -1, -1};
        boolean cross;
    }

    private static final class Look {
        final List<Part> parts = new ArrayList<Part>();
        /** Повний непрозорий куб: закриває сусідні грані. */
        boolean full;
    }

    // ------------------------------------------------------------------ малювання

    /** null: малювати нічого. Не в потоці інтерфейсу. */
    public BufferedImage draw(Schem s) {
        if (!s.drawable()) return null;
        Look[] looks = new Look[s.palette.length];
        for (int i = 1; i < looks.length; i++) looks[i] = look(s.palette[i]);
        // рамка зайнятого місця: порожні краї не зменшують споруду
        int[] lo = {s.w, s.h, s.l}, hi = {-1, -1, -1};
        for (int y = 0, i = 0; y < s.h; y++) for (int z = 0; z < s.l; z++) for (int x = 0; x < s.w; x++, i++) {
            if (s.cells[i] == 0) continue;
            lo[0] = Math.min(lo[0], x);
            lo[1] = Math.min(lo[1], y);
            lo[2] = Math.min(lo[2], z);
            hi[0] = Math.max(hi[0], x);
            hi[1] = Math.max(hi[1], y);
            hi[2] = Math.max(hi[2], z);
        }
        // справжні межі малюнка: вежа по діагоналі не лишає пів картинки порожньою
        double x0 = 1e9, x1 = -1e9, y0 = 1e9, y1 = -1e9;
        for (int y = lo[1]; y <= hi[1]; y++) for (int z = lo[2]; z <= hi[2]; z++) for (int x = lo[0]; x <= hi[0]; x++) {
            if (s.cells[(y * s.l + z) * s.w + x] == 0) continue;
            int px = x - lo[0], py = y - lo[1], pz = z - lo[2];
            x0 = Math.min(x0, (px - pz - 1) * 0.866);
            x1 = Math.max(x1, (px + 1 - pz) * 0.866);
            y0 = Math.min(y0, (px + pz) * 0.5 - py - 1);
            y1 = Math.max(y1, (px + pz + 2) * 0.5 - py);
        }
        double k = Math.min(Math.min((W - 120) / (x1 - x0), (H - 80) / (y1 - y0)), 90);
        BufferedImage out = new BufferedImage(W, H, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setPaint(new LinearGradientPaint(0, 0, 0, H, new float[]{0, 1}, new Color[]{new Color(0x33475E), new Color(0x161C25)}));
        g.fillRect(0, 0, W, H);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, k >= 16 ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_SPEED);
        double ox = W / 2.0 - (x0 + x1) / 2 * k, oy = H / 2.0 - (y0 + y1) / 2 * k;
        for (int y = lo[1]; y <= hi[1]; y++) for (int z = lo[2]; z <= hi[2]; z++) for (int x = lo[0]; x <= hi[0]; x++) {
            int c = s.cells[(y * s.l + z) * s.w + x];
            if (c == 0) continue;
            boolean up = !hides(s, looks, x, y + 1, z), south = !hides(s, looks, x, y, z + 1), east = !hides(s, looks, x + 1, y, z);
            Look k0 = looks[c];
            if (!up && !south && !east) continue;
            double px = x - lo[0], py = y - lo[1], pz = z - lo[2];
            for (Part p : k0.parts) {
                if (p.cross) {
                    cross(g, p, px, py, pz, k, ox, oy);
                    continue;
                }
                if (up || p.b[1] < 16) face(g, p, UP, px, py, pz, k, ox, oy);
                if (south || p.b[2] < 16) face(g, p, SOUTH, px, py, pz, k, ox, oy);
                if (east || p.b[0] < 16) face(g, p, EAST, px, py, pz, k, ox, oy);
            }
        }
        g.dispose();
        return out;
    }

    private static boolean hides(Schem s, Look[] looks, int x, int y, int z) {
        if (x >= s.w || y >= s.h || z >= s.l) return false;
        int c = s.cells[(y * s.l + z) * s.w + x];
        return c != 0 && looks[c].full;
    }

    private static double sx(double x, double z, double k, double ox) {
        return ox + (x - z) * 0.866 * k;
    }

    private static double sy(double x, double y, double z, double k, double oy) {
        return oy + (x + z) * 0.5 * k - y * k;
    }

    /** Грань: чотири кути в просторі блоків, ліва верхня точка текстури першою. */
    private void face(Graphics2D g, Part p, int f, double x, double y, double z, double k, double ox, double oy) {
        Tex t = p.tex[f];
        if (t == null) return;
        double x0 = x + p.a[0] / 16, x1 = x + p.b[0] / 16, y0 = y + p.a[1] / 16, y1 = y + p.b[1] / 16, z0 = z + p.a[2] / 16, z1 = z + p.b[2] / 16;
        double[] o, u, v;
        if (f == UP) {
            o = new double[]{x0, y1, z0};
            u = new double[]{x1, y1, z0};
            v = new double[]{x0, y1, z1};
        } else if (f == SOUTH) {
            o = new double[]{x0, y1, z1};
            u = new double[]{x1, y1, z1};
            v = new double[]{x0, y0, z1};
        } else {
            o = new double[]{x1, y1, z1};
            u = new double[]{x1, y1, z0};
            v = new double[]{x1, y0, z1};
        }
        paint(g, t, p.uv[f], f, p.tint[f], sx(o[0], o[2], k, ox), sy(o[0], o[1], o[2], k, oy), sx(u[0], u[2], k, ox), sy(u[0], u[1], u[2], k, oy),
                sx(v[0], v[2], k, ox), sy(v[0], v[1], v[2], k, oy), k);
    }

    /** Квітка чи трава: одна площина до глядача. */
    private void cross(Graphics2D g, Part p, double x, double y, double z, double k, double ox, double oy) {
        Tex t = p.tex[UP];
        if (t == null) return;
        double cx = sx(x + 0.5, z + 0.5, k, ox), bottom = sy(x + 0.5, y, z + 0.5, k, oy) + 0.1 * k, w = 0.8 * k;
        paint(g, t, null, UP, p.tint[UP], cx - w / 2, bottom - w, cx + w / 2, bottom - w, cx - w / 2, bottom, k);
    }

    private void paint(Graphics2D g, Tex t, double[] uv, int f, int tint, double ox, double oy, double ux, double uy, double vx, double vy, double k) {
        if (k < MIN_TEXTURED || t.img == null) {
            Path2D q = new Path2D.Double();
            q.moveTo(ox, oy);
            q.lineTo(ux, uy);
            q.lineTo(ux + vx - ox, uy + vy - oy);
            q.lineTo(vx, vy);
            q.closePath();
            if ((t.avg >>> 24) < 40) return;
            g.setColor(new Color(shade(tinted(t.avg, tint), f), true));
            g.fill(q);
            return;
        }
        BufferedImage im = t.shaded.get(tint * 3 + f);
        if (im == null) {
            im = new BufferedImage(t.img.getWidth(), t.img.getHeight(), BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < im.getHeight(); y++) for (int x = 0; x < im.getWidth(); x++) im.setRGB(x, y, shade(tinted(t.img.getRGB(x, y), tint), f));
            t.shaded.put(tint * 3 + f, im);
        }
        int s = im.getWidth();
        int u0 = 0, v0 = 0, uw = s, vh = im.getHeight();
        if (uv != null) {
            u0 = clamp((int) Math.round(Math.min(uv[0], uv[2]) * s / 16), 0, s - 1);
            v0 = clamp((int) Math.round(Math.min(uv[1], uv[3]) * s / 16), 0, s - 1);
            uw = clamp((int) Math.round(Math.abs(uv[2] - uv[0]) * s / 16), 1, s - u0);
            vh = clamp((int) Math.round(Math.abs(uv[3] - uv[1]) * s / 16), 1, im.getHeight() - v0);
        }
        // клаптик на піксель більший, інакше між сусідніми гранями видно щілини
        double grow = 0.6 / k;
        double ax = (ux - ox) * (1 + grow) / uw, ay = (uy - oy) * (1 + grow) / uw, bx = (vx - ox) * (1 + grow) / vh, by = (vy - oy) * (1 + grow) / vh;
        g.drawImage(uw == s && vh == im.getHeight() ? im : im.getSubimage(u0, v0, uw, vh), new AffineTransform(ax, ay, bx, by, ox, oy), null);
    }

    private static int clamp(int v, int lo, int hi) {
        return Math.max(lo, Math.min(hi, v));
    }

    private static int tinted(int c, int tint) {
        if (tint < 0) return c;
        return c & 0xFF000000 | (c >> 16 & 255) * (tint >> 16 & 255) / 255 << 16 | (c >> 8 & 255) * (tint >> 8 & 255) / 255 << 8 | (c & 255) * (tint & 255) / 255;
    }

    private static int shade(int c, int f) {
        int m = f == UP ? 256 : f == SOUTH ? 205 : 160;
        return c & 0xFF000000 | (c >> 16 & 255) * m >> 8 << 16 | (c >> 8 & 255) * m >> 8 << 8 | (c & 255) * m >> 8;
    }

    // ------------------------------------------------------------------ моделі

    private Look look(String state) {
        Look k = new Look();
        String block = Schem.block(state);
        int c = block.indexOf(':');
        String ns = c < 0 ? "minecraft" : block.substring(0, c), id = block.substring(c + 1);
        try {
            if (id.equals("water") || id.equals("lava") || id.equals("bubble_column")) {
                Part p = box(texture("minecraft:block/" + (id.equals("lava") ? "lava_still" : "water_still")), id.equals("lava") ? -1 : WATER);
                p.b[1] = 14;
                k.parts.add(p);
                return k;
            }
            JsonNode bs = json("assets/" + ns + "/blockstates/" + id + ".json");
            Map<String, String> props = props(state);
            if (bs != null) {
                JsonNode v = bs.path("variants");
                if (v.isObject()) {
                    JsonNode hit = null;
                    for (java.util.Iterator<Map.Entry<String, JsonNode>> it = v.fields(); it.hasNext() && hit == null; ) {
                        Map.Entry<String, JsonNode> e = it.next();
                        if (fits(e.getKey(), props)) hit = e.getValue();
                    }
                    if (hit == null && v.size() > 0) hit = v.elements().next();
                    if (hit != null) add(k, hit, ns, id);
                }
                for (JsonNode part : bs.path("multipart")) if (when(part.path("when"), props)) add(k, part.path("apply"), ns, id);
            }
        } catch (IOException | RuntimeException e) {
            k.parts.clear();
        }
        if (k.parts.isEmpty()) {
            Tex t = texture(ns + ":block/" + id);
            k.parts.add(box(t, tint(id)));
        }
        for (Part p : k.parts) {
            if (p.cross || p.a[0] > 0 || p.a[1] > 0 || p.a[2] > 0 || p.b[0] < 16 || p.b[1] < 16 || p.b[2] < 16) continue;
            boolean solid = true;
            for (Tex t : p.tex) solid &= t != null && t.solid;
            k.full |= solid;
        }
        return k;
    }

    private static Part box(Tex t, int tint) {
        Part p = new Part();
        for (int i = 0; i < 3; i++) {
            p.b[i] = 16;
            p.tex[i] = t;
            p.tint[i] = tint;
        }
        return p;
    }

    private static int tint(String id) {
        if (id.contains("leaves") || id.equals("vine")) return id.startsWith("spruce") ? 0x619961 : id.startsWith("birch") ? 0x80A755 : id.startsWith("cherry") || id.startsWith("azalea") || id.startsWith("flowering") ? -1 : LEAVES;
        if (id.contains("water") || id.equals("bubble_column")) return WATER;
        return id.contains("grass") || id.contains("fern") || id.equals("sugar_cane") || id.equals("lily_pad") ? GRASS : -1;
    }

    private static Map<String, String> props(String state) {
        Map<String, String> m = new HashMap<String, String>();
        int a = state.indexOf('[');
        if (a > 0 && state.endsWith("]")) for (String s : state.substring(a + 1, state.length() - 1).split(",")) {
            int e = s.indexOf('=');
            if (e > 0) m.put(s.substring(0, e).trim(), s.substring(e + 1).trim());
        }
        return m;
    }

    private static boolean fits(String key, Map<String, String> props) {
        for (String s : key.split(",")) {
            int e = s.indexOf('=');
            if (e <= 0) continue;
            String have = props.get(s.substring(0, e));
            if (have != null && !have.equals(s.substring(e + 1))) return false;
        }
        return true;
    }

    private static boolean when(JsonNode w, Map<String, String> props) {
        if (!w.isObject()) return true;
        if (w.has("OR")) {
            for (JsonNode x : w.path("OR")) if (when(x, props)) return true;
            return false;
        }
        if (w.has("AND")) {
            for (JsonNode x : w.path("AND")) if (!when(x, props)) return false;
            return true;
        }
        for (java.util.Iterator<Map.Entry<String, JsonNode>> it = w.fields(); it.hasNext(); ) {
            Map.Entry<String, JsonNode> e = it.next();
            String have = props.get(e.getKey());
            if (have == null || !java.util.Arrays.asList(e.getValue().asText().split("\\|")).contains(have)) return false;
        }
        return true;
    }

    private void add(Look k, JsonNode v, String ns, String id) throws IOException {
        if (v.isArray()) v = v.path(0);
        String name = v.path("model").asText("");
        if (name.isEmpty()) return;
        Map<String, String> tx = new HashMap<String, String>();
        JsonNode elements = null;
        for (int i = 0; i < 12 && !name.isEmpty(); i++) {
            JsonNode m = model(name);
            if (m == null) break;
            for (java.util.Iterator<Map.Entry<String, JsonNode>> it = m.path("textures").fields(); it.hasNext(); ) {
                Map.Entry<String, JsonNode> e = it.next();
                JsonNode t = e.getValue(); // 26.x: рядок чи {sprite}
                if (!tx.containsKey(e.getKey())) tx.put(e.getKey(), t.isObject() ? t.path("sprite").asText("") : t.asText(""));
            }
            if (elements == null && m.path("elements").isArray()) elements = m.path("elements");
            name = m.path("parent").asText("");
        }
        int turn = (v.path("y").asInt(0) / 90 % 4 + 4) % 4, flip = (v.path("x").asInt(0) / 90 % 4 + 4) % 4;
        if (elements == null) { // малює код гри: коробка з кольором частинок
            Part p = box(texture(resolve(tx, "#particle")), tint(id));
            p.a[0] = p.a[2] = 1;
            p.b[0] = p.b[2] = 15;
            p.b[1] = 14;
            k.parts.add(p);
            return;
        }
        for (JsonNode e : elements) {
            JsonNode faces = e.path("faces");
            if (Math.abs(e.path("rotation").path("angle").asDouble(0)) == 45 && thin(e)) {
                if (!k.parts.isEmpty() && k.parts.get(k.parts.size() - 1).cross) continue; // друга площина тієї ж квітки
                JsonNode f = faces.elements().hasNext() ? faces.elements().next() : null;
                if (f == null) continue;
                Part p = new Part();
                p.cross = true;
                p.tex[UP] = texture(resolve(tx, f.path("texture").asText("")));
                p.tint[UP] = f.has("tintindex") ? tint(id) : -1;
                k.parts.add(p);
                continue;
            }
            Part p = new Part();
            for (int i = 0; i < 3; i++) {
                p.a[i] = e.path("from").path(i).asDouble(0);
                p.b[i] = e.path("to").path(i).asDouble(16);
            }
            // яка грань моделі після повороту дивиться вгору, на південь і на схід
            int[] at = {1, 3, 5};
            for (int i = 0; i < turn; i++) turnY(p);
            for (int i = 0; i < 3; i++) at[i] = from(at[i], turn, flip);
            if (flip == 2) {
                double t = p.a[1];
                p.a[1] = 16 - p.b[1];
                p.b[1] = 16 - t;
                t = p.a[turn % 2 == 0 ? 2 : 0];
                int ax = turn % 2 == 0 ? 2 : 0;
                p.a[ax] = 16 - p.b[ax];
                p.b[ax] = 16 - t;
            } else if (flip != 0) {
                lay(p, turn, flip);
            }
            for (int i = 0; i < 3; i++) {
                JsonNode f = faces.path(SIDES[at[i]]);
                if (!f.isObject()) continue;
                p.tex[i] = texture(resolve(tx, f.path("texture").asText("")));
                p.tint[i] = f.has("tintindex") ? tint(id) : -1;
                if (f.path("uv").size() == 4) {
                    p.uv[i] = new double[]{f.path("uv").path(0).asDouble(), f.path("uv").path(1).asDouble(), f.path("uv").path(2).asDouble(), f.path("uv").path(3).asDouble()};
                } else if (i == UP) {
                    p.uv[i] = new double[]{p.a[0], p.a[2], p.b[0], p.b[2]};
                } else {
                    int ax = i == SOUTH ? 0 : 2;
                    p.uv[i] = new double[]{p.a[ax], 16 - p.b[1], p.b[ax], 16 - p.a[1]};
                }
            }
            k.parts.add(p);
        }
    }

    private static boolean thin(JsonNode e) {
        for (int i = 0; i < 3; i++) if (Math.abs(e.path("to").path(i).asDouble(0) - e.path("from").path(i).asDouble(0)) < 0.01) return true;
        return false;
    }

    /** Чверть оберту навколо вертикалі, як {@code y: 90} у блокстейті: північ стає сходом. */
    private static void turnY(Part p) {
        double x0 = p.a[0], x1 = p.b[0], z0 = p.a[2], z1 = p.b[2];
        p.a[0] = 16 - z1;
        p.b[0] = 16 - z0;
        p.a[2] = x0;
        p.b[2] = x1;
    }

    /** {@code x: 90|270}: колода чи поршень лягає на бік; далі поворот навколо вертикалі вже зроблено. */
    private static void lay(Part p, int turn, int flip) {
        for (int i = 0; i < (4 - turn) % 4; i++) turnY(p);
        for (int i = 0; i < flip; i++) {
            double y0 = p.a[1], y1 = p.b[1], z0 = p.a[2], z1 = p.b[2];
            p.a[1] = 16 - z1;
            p.b[1] = 16 - z0;
            p.a[2] = y0;
            p.b[2] = y1;
            // верх (y+) дивиться на північ: z = 16 - y
            double t = p.a[2];
            p.a[2] = 16 - p.b[2];
            p.b[2] = 16 - t;
            t = p.a[1];
            p.a[1] = 16 - p.b[1];
            p.b[1] = 16 - t;
        }
        for (int i = 0; i < turn; i++) turnY(p);
    }

    /** Номер грані моделі, яка після {@code x: flip * 90} і {@code y: turn * 90} опиняється на місці грані {@code side}. */
    private static int from(int side, int turn, int flip) {
        int[] ring = {2, 5, 3, 4}; // північ, схід, південь, захід
        for (int i = 0; i < 4; i++) if (ring[i] == side) {
            side = ring[(i - turn + 4) % 4];
            break;
        }
        int[] over = {1, 2, 0, 3}; // x: 90: верх іде на північ, північ униз, низ на південь
        for (int i = 0; i < 4; i++) if (over[i] == side) {
            side = over[(i - flip + 4) % 4];
            break;
        }
        return side;
    }

    private static String resolve(Map<String, String> tx, String t) {
        for (int i = 0; i < 10 && t != null && t.startsWith("#"); i++) t = tx.get(t.substring(1));
        return t == null ? "" : t;
    }

    private JsonNode model(String name) throws IOException {
        if (models.containsKey(name)) return models.get(name);
        int c = name.indexOf(':');
        JsonNode m = json("assets/" + (c < 0 ? "minecraft" : name.substring(0, c)) + "/models/" + name.substring(c + 1) + ".json");
        models.put(name, m);
        return m;
    }

    private Tex texture(String name) {
        Tex t = textures.get(name);
        if (t != null) return t;
        t = new Tex();
        textures.put(name, t);
        int c = name.indexOf(':');
        String path = "assets/" + (c < 0 ? "minecraft" : name.substring(0, c)) + "/textures/" + name.substring(c + 1) + ".png";
        try (InputStream in = name.isEmpty() ? null : open(path)) {
            BufferedImage src = in == null ? null : ImageIO.read(in);
            if (src == null) return t;
            int s = src.getWidth(); // анімована текстура: кадри один під одним, береться перший
            BufferedImage im = new BufferedImage(s, Math.min(s, src.getHeight()), BufferedImage.TYPE_INT_ARGB);
            long r = 0, g = 0, b = 0, a = 0;
            for (int y = 0; y < im.getHeight(); y++) for (int x = 0; x < s; x++) {
                int p = src.getRGB(x, y), al = p >>> 24;
                im.setRGB(x, y, p);
                a += al;
                r += (p >> 16 & 255) * al;
                g += (p >> 8 & 255) * al;
                b += (p & 255) * al;
                if (al < 250) t.solid = false;
            }
            t.img = im;
            if (a > 0) t.avg = (int) (a / (s * im.getHeight())) << 24 | (int) (r / a) << 16 | (int) (g / a) << 8 | (int) (b / a);
        } catch (IOException | RuntimeException e) {
            // текстури немає: сірий колір
        }
        return t;
    }

    private JsonNode json(String path) throws IOException {
        try (InputStream in = open(path)) {
            return in == null ? null : json.readTree(in);
        }
    }

    private InputStream open(String path) throws IOException {
        for (ZipFile z : jars) {
            ZipEntry e = z.getEntry(path);
            if (e != null) return z.getInputStream(e);
        }
        return null;
    }
}
