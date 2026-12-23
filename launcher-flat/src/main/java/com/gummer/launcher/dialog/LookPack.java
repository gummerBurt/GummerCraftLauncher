/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.look.UiPlace;
import com.gummer.launcher.manage.InstanceArt;
import com.gummer.launcher.prefs.UiLayout;
import com.gummer.launcher.swing.MovingImage;
import com.skcraft.launcher.Instance;

import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * 20.12.2026: файл інтерфейсу для «Інтерфейсів спільноти». Той самий zip, що «Зберегти у файл» редактора ({@code look.json}
 * і {@code img/}), тож його відкриє і редактор; додатково вигляд другого режиму (вікно чи весь екран), фон і логотип
 * збірки. Чужий файл читається як ненадійний: межі на записи, картинки розбираються і записуються заново.
 */
final class LookPack {

    /** Наші дані всередині look.json: {@code win} (для якого режиму вигляд) і {@code other} (вигляд іншого режиму). */
    private static final String EXTRA = "gcHub";
    private static final String BACK = "bg.jpg", LOGO = "logo.png";
    private static final long PIC_MAX = 15L << 20, ALL_MAX = 60L << 20;
    private static final long PIXELS_MAX = 40_000_000L;

    private LookPack() {
    }

    /** Чи є що публікувати: свій вигляд у якомусь режимі, фон чи логотип. */
    static boolean any(UiPlace p, Instance in) {
        for (boolean win : new boolean[]{false, true}) {
            if (!UiLayout.loadMode(p.lookId(), in.getName(), win, p.screenShare()).copyWithoutSide().isDefault()) return true;
        }
        return InstanceArt.backgroundFile(in).isFile() || InstanceArt.logoFile(in).isFile();
    }

    /** Чи рухається щось в інтерфейсі цієї збірки. Потік вікна. */
    static boolean moves(UiPlace p, Instance in) {
        Set<String> pics = new LinkedHashSet<String>();
        pics(UiLayout.loadMode(p.lookId(), in.getName(), p.windowed(), p.screenShare()), in.getName(), pics);
        for (String n : pics) if (n.endsWith(".gif")) return true;
        return false;
    }

    /** Чи є у файлі інтерфейсу рухомі картинки. */
    static boolean moves(File f) {
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(f)) {
            for (java.util.Enumeration<? extends ZipEntry> e = z.entries(); e.hasMoreElements(); ) if (e.nextElement().getName().endsWith(".gif")) return true;
        } catch (IOException e) {
            return false;
        }
        return false;
    }

    static void write(UiPlace p, Instance in, File out) throws IOException {
        String look = p.lookId(), build = in.getName();
        boolean win = p.windowed();
        UiLayout.Look l = UiLayout.loadMode(look, build, win, p.screenShare());
        ObjectNode json = UiLayout.shareJson(l, build, true);
        json.remove("side");
        Set<String> pics = new LinkedHashSet<String>();
        pics(l, build, pics);
        ObjectNode extra = json.putObject(EXTRA);
        extra.put("win", win);
        if (UiLayout.hasMode(look, build, !win)) {
            UiLayout.Look o = UiLayout.load(UiLayout.modeLook(look, !win), build);
            ObjectNode oj = UiLayout.shareJson(o, build, true);
            oj.remove("side");
            extra.set("other", oj);
            pics(o, build, pics);
        }
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(out))) {
            z.putNextEntry(new ZipEntry("look.json"));
            z.write(json.toString().getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            for (String n : pics) put(z, n, new File(UiLayout.imageDir(), n));
            put(z, BACK, InstanceArt.backgroundFile(in));
            put(z, LOGO, InstanceArt.logoFile(in));
        }
    }

    private static void pics(UiLayout.Look l, String build, Set<String> out) {
        for (UiLayout.Style st : l.styles.values()) if (st.img != null) out.add(st.img);
        for (UiLayout.Decor d : l.decor) if (d.build == null || d.build.equals(build)) out.add(d.file);
    }

    private static void put(ZipOutputStream z, String name, File f) throws IOException {
        if (!UiLayout.imageName(name) || !f.isFile()) return;
        z.putNextEntry(new ZipEntry("img/" + name));
        Files.copy(f.toPath(), z);
        z.closeEntry();
    }

    /** Розібраний чужий файл: картинки вже переписані в теку картинок лаунчера. */
    static final class Read {
        private String json, other;
        private boolean win;
        private final Map<String, String> names = new HashMap<String, String>();
        private BufferedImage back, logo;

        boolean hasBack() {
            return back != null;
        }

        boolean hasArt() {
            return back != null || logo != null;
        }
    }

    /** {@code null}: файл зламаний або це не інтерфейс. */
    static Read read(File f) throws IOException {
        Read r = new Read();
        Map<String, byte[]> pics = new java.util.LinkedHashMap<String, byte[]>();
        long all = 0;
        int count = 0;
        try (ZipInputStream z = new ZipInputStream(new FileInputStream(f))) {
            ZipEntry e;
            while ((e = z.getNextEntry()) != null && ++count <= 128) {
                boolean main = "look.json".equals(e.getName());
                byte[] data = limited(z, main ? 2L * UiLayout.SHARE_MAX : PIC_MAX);
                if (data == null) continue;
                all += data.length;
                if (all > ALL_MAX) break;
                if (main) r.json = new String(data, StandardCharsets.UTF_8);
                else if (e.getName().startsWith("img/") && UiLayout.imageName(e.getName().substring(4))) pics.put(e.getName().substring(4), data);
            }
        }
        if (r.json == null) return null;
        JsonNode n;
        try {
            n = new ObjectMapper().readTree(r.json);
        } catch (IOException e) {
            return null;
        }
        if (n == null || !n.isObject()) return null;
        r.win = n.path(EXTRA).path("win").asBoolean(false);
        if (n.path(EXTRA).path("other").isObject()) r.other = n.path(EXTRA).path("other").toString();
        for (Map.Entry<String, byte[]> e : pics.entrySet()) {
            // 22.12.2026: анімація лишається анімацією (розміри і кадри перевірено); фон і логотип завжди нерухомі
            if (!BACK.equals(e.getKey()) && !LOGO.equals(e.getKey()) && e.getValue().length <= MovingImage.FILE_MAX && MovingImage.animated(e.getValue())) {
                File to = UiPlace.newImageFile(".gif");
                InstanceArt.writeMoving(e.getValue(), to);
                r.names.put(e.getKey(), to.getName());
                continue;
            }
            BufferedImage img = picture(e.getValue());
            if (img == null) continue;
            if (BACK.equals(e.getKey())) {
                r.back = img;
            } else if (LOGO.equals(e.getKey())) {
                r.logo = img;
            } else {
                File to = UiPlace.newImageFile();
                if (to.getParentFile() != null) to.getParentFile().mkdirs();
                ImageIO.write(img, "png", to);
                r.names.put(e.getKey(), to.getName());
            }
        }
        return r;
    }

    private static byte[] limited(InputStream in, long max) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) {
            bo.write(buf, 0, n);
            if (bo.size() > max) return null;
        }
        return bo.toByteArray();
    }

    /** Справжня картинка розумного розміру: розміри читаються з заголовка до розпакування. */
    static BufferedImage picture(byte[] data) {
        try (ImageInputStream in = ImageIO.createImageInputStream(new ByteArrayInputStream(data))) {
            Iterator<ImageReader> it = ImageIO.getImageReaders(in);
            if (!it.hasNext()) return null;
            ImageReader r = it.next();
            try {
                r.setInput(in, true, true);
                if ((long) r.getWidth(0) * r.getHeight(0) > PIXELS_MAX) return null;
                return r.read(0);
            } finally {
                r.dispose();
            }
        } catch (IOException | RuntimeException e) {
            return null;
        }
    }

    private static UiLayout.Look look(String json, Read r, String build) {
        UiLayout.Look l = UiLayout.fromShareJson(json, build);
        if (l == null) return null;
        for (Map.Entry<String, UiLayout.Style> e : new ArrayList<Map.Entry<String, UiLayout.Style>>(l.styles.entrySet())) {
            String img = e.getValue().img;
            if (img != null) l.setStyle(e.getKey(), e.getValue().withImage(r.names.get(img)));
        }
        for (Iterator<UiLayout.Decor> it = l.decor.iterator(); it.hasNext(); ) {
            UiLayout.Decor d = it.next();
            d.file = r.names.get(d.file);
            if (d.file == null) it.remove();
        }
        return l;
    }

    /**
     * Поставити інтерфейс збірці {@code in} у вигляді лаунчера {@code lookId} (потік Swing); {@code from}: вигляд автора. Повертає дію «повернути як
     * було» або null, якщо файл не розібрався.
     */
    static Runnable apply(Read r, final String lookId, String from, final Instance in, boolean art, String title) throws IOException {
        final String build = in.getName();
        UiLayout.Look main = UiLayout.sourced(look(r.json, r, build), from);
        if (main == null) return null;
        UiLayout.Look other = r.other == null ? null : UiLayout.sourced(look(r.other, r, build), from);
        UiPlace p = UiPlace.current();
        double share = p == null ? 0.7 : p.screenShare();
        if (other == null) other = UiLayout.transfer(main, !r.win, share < 1 ? share : 0.7);

        final boolean[] had = new boolean[2];
        final UiLayout.Look[] was = new UiLayout.Look[2];
        for (int i = 0; i < 2; i++) {
            had[i] = UiLayout.hasMode(lookId, build, i == 1);
            was[i] = UiLayout.load(UiLayout.modeLook(lookId, i == 1), build);
        }
        // попередній вигляд ще й пресетом: «Повернути» на картці живе недовго
        int mine = p != null && p.windowed() ? 1 : 0;
        boolean kept = had[mine] && !was[mine].copyWithoutSide().isDefault();
        if (kept) UiLayout.savePreset(lookId, com.skcraft.launcher.util.SharedLocale.tr("community.look.before", title), was[mine], build);
        if (p != null && p.lookId().equals(lookId) && p.ownBuild() != null && build.equals(p.ownBuild().getName())) p.fit(p.windowed() == r.win ? main : other);
        put(lookId, build, r.win, main);
        put(lookId, build, !r.win, other);

        // 23.12.2026: фон і логотип у збірки одні на всі вигляди лаунчера, а кнопки в кожного вигляду свої: з чужим фоном
        // старі кнопки іншого вигляду давали суміш двох інтерфейсів. Без свого запису той вигляд бере щойно встановлений
        final Map<String, UiLayout.Look> rest = art ? UiLayout.takeOther(lookId, build) : Collections.<String, UiLayout.Look>emptyMap();
        for (Map.Entry<String, UiLayout.Look> e : rest.entrySet())
            if (!kept && UiLayout.isMode(e.getKey(), mine == 1) && !e.getValue().copyWithoutSide().isDefault()) // назва пресета одна на всі вигляди
                kept = UiLayout.savePreset(UiLayout.plainLook(e.getKey()), com.skcraft.launcher.util.SharedLocale.tr("community.look.before", title), e.getValue(), build);

        final List<File[]> files = new ArrayList<File[]>();
        if (art && InstanceArt.supported(in)) {
            if (r.back != null) {
                keep(files, InstanceArt.backgroundFile(in));
                InstanceArt.writeBackground(r.back, InstanceArt.backgroundFile(in));
            }
            if (r.logo != null) {
                keep(files, InstanceArt.logoFile(in));
                File tmp = new File(InstanceArt.logoFile(in).getPath() + ".hub");
                ImageIO.write(r.logo, "png", tmp);
                try {
                    InstanceArt.setLogo(in, tmp);
                } finally {
                    Files.deleteIfExists(tmp.toPath());
                }
            }
        }
        reload();
        return () -> {
            for (int i = 0; i < 2; i++) {
                if (had[i]) UiLayout.save(UiLayout.modeLook(lookId, i == 1), build, was[i]);
                else UiLayout.forget(UiLayout.modeLook(lookId, i == 1), build);
            }
            for (Map.Entry<String, UiLayout.Look> e : rest.entrySet()) UiLayout.save(e.getKey(), build, e.getValue());
            for (File[] f : files) {
                try {
                    if (f[1] == null) InstanceArt.clear(f[0]);
                    else Files.move(f[1].toPath(), f[0].toPath(), StandardCopyOption.REPLACE_EXISTING);
                    InstanceArt.forget(f[0]);
                } catch (IOException e) {
                    CommunityDock.toastError(e);
                }
            }
            reload();
        };
    }

    private static UiLayout.Look sided(UiLayout.Look l, double side) {
        l.side = side;
        return l;
    }

    /** Ширина бокового меню одна на все вікно: з чужого вигляду не береться. */
    private static void put(String lookId, String build, boolean win, UiLayout.Look l) {
        String key = UiLayout.modeLook(lookId, win);
        UiLayout.save(key, build, sided(l, UiLayout.load(key, null).side));
    }

    private static void keep(List<File[]> files, File f) throws IOException {
        File bak = null;
        if (f.isFile()) {
            bak = new File(f.getPath() + ".before-hub");
            Files.copy(f.toPath(), bak.toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        files.add(new File[]{f, bak});
    }

    private static void reload() {
        UiPlace p = UiPlace.current();
        if (p != null) p.reload();
    }
}
