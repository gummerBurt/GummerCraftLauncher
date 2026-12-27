/*
 * GummerCraft Launcher
 */

package com.gummer.launcher.manage;

import com.gummer.launcher.curseforge.CurseBrowse;
import com.gummer.launcher.manage.ModrinthBrowse.Hit;
import com.gummer.launcher.manage.ModrinthBrowse.Kind;
import com.skcraft.launcher.Launcher;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 27.12.2026 (гаммер: «аби гравці могли надіслати окремо моди, шейдери, ресурспаки, схематики, мапи»): сторінка проєкту
 * Modrinth чи CurseForge у повідомленні. Самих файлів через наш сервер не передаємо: у чат іде звичайна адреса, лаунчер
 * малює з неї картку, а старий лаунчер і Discord показують посилання.
 */
public final class ProjectLink {

    private static final String TAIL = "([\\w!@$().+-]{2,64})/?(#[0-9]{2,10})?(?![\\w/#?=&%-])";
    private static final Pattern LINK = Pattern.compile("(?i)\\bhttps?://(?:www\\.)?(?:modrinth\\.com/(mod|shader|resourcepack|modpack)/"
            + "|curseforge\\.com/minecraft/(mc-mods|shaders|texture-packs|modpacks|worlds)/)" + TAIL);
    /** Адреса сама в рядку: замість неї малюється лише картка. */
    private static final Pattern ALONE = Pattern.compile("(?m)^[ \\t]*" + LINK.pattern() + "[ \\t]*$\\n?");

    public final boolean curse;
    public final Kind kind;
    public final String slug;
    /** Номер проєкту CurseForge з кінця адреси ({@code #238222}: так її пише лаунчер), 0: невідомий. */
    public final int id;

    private ProjectLink(boolean curse, Kind kind, String slug, int id) {
        this.curse = curse;
        this.kind = kind;
        this.slug = slug;
        this.id = id;
    }

    /** Адреси проєктів у тексті, кожна раз. */
    public static List<ProjectLink> in(String text) {
        List<ProjectLink> out = new ArrayList<ProjectLink>();
        if (text == null || !text.contains("://")) return out;
        Matcher m = LINK.matcher(text);
        List<String> had = new ArrayList<String>();
        while (m.find()) {
            ProjectLink l = of(m);
            if (had.contains(l.key())) continue;
            had.add(l.key());
            out.add(l);
        }
        return out;
    }

    private static ProjectLink of(Matcher m) {
        boolean curse = m.group(1) == null;
        String slug = m.group(3), n = m.group(4);
        // крапка чи дужка в кінці належить реченню, а не адресі
        while (slug.length() > 2 && ".!)".indexOf(slug.charAt(slug.length() - 1)) >= 0) slug = slug.substring(0, slug.length() - 1);
        return new ProjectLink(curse, kind((curse ? m.group(2) : m.group(1)).toLowerCase(Locale.ROOT)), slug, curse && n != null ? Integer.parseInt(n.substring(1)) : 0);
    }

    public static boolean has(String text) {
        return text != null && text.contains("://") && LINK.matcher(text).find();
    }

    /** Текст без адрес, які стоять окремим рядком. */
    public static String strip(String text) {
        return text.contains("://") ? ALONE.matcher(text).replaceAll("").trim() : text;
    }

    private static Kind kind(String path) {
        switch (path) {
            case "mod":
            case "mc-mods":
                return Kind.MOD;
            case "shader":
            case "shaders":
                return Kind.SHADER;
            case "resourcepack":
            case "texture-packs":
                return Kind.RESOURCEPACK;
            case "worlds":
                return Kind.WORLD;
            default:
                return Kind.MODPACK;
        }
    }

    public String key() {
        return (curse ? "cf:" : "mr:") + slug.toLowerCase(Locale.ROOT);
    }

    /** Адреса для повідомлення: сторінка проєкту, для CurseForge ще і його номер, щоб картка не шукала за назвою. */
    public static String of(Kind kind, Hit hit) {
        String url = ModrinthBrowse.projectUrl(kind, hit);
        return CurseBrowse.isCurseId(hit.id) && url.indexOf('#') < 0 ? url + "#" + hit.id.substring(CurseBrowse.ID_PREFIX.length()) : url;
    }

    /**
     * Проєкт для картки. Мережа, не з потоку інтерфейсу. {@link Hit#kind} каже сайт, а не адреса.
     *
     * @return null: такого проєкту немає
     */
    public Hit find(Launcher launcher) throws IOException, InterruptedException {
        return curse ? CurseBrowse.bySlug(launcher, kind, slug, id) : ModrinthBrowse.project(slug);
    }
}
