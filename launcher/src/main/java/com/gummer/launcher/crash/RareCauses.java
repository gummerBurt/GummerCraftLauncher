/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.gummer.launcher.crash;

import com.gummer.launcher.crash.CrashAnalyzer.Action;
import com.gummer.launcher.crash.CrashAnalyzer.Diagnosis;
import com.gummer.launcher.manage.BuildDoctor;
import com.gummer.launcher.manage.InstanceMods;
import com.gummer.launcher.manage.ModInfo;
import com.skcraft.launcher.Instance;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * 28.12.2026: розбір вильотів, які лаунчер називав «Причину визначити не вдалось», і перевірка вироку «Файли гри
 * пошкоджені» самими файлами. Викликає {@link CrashAnalyzer#analyze}.
 */
final class RareCauses {

    private RareCauses() {
    }

    // ------------------------------------------------------------------ перехід між серверами

    /**
     * Тікети #136 і #553 (Fabric 26.3 і 26.2): гравець переходив з одного сервера мережі на інший, гра прибрала світ, а мод
     * усе одно намалював кадр. Пакет переходу не оброблено, і наступний такт гри падає. У стеку лише код Minecraft, а
     * спільне в обох збірок Spatial GUI, який є лише в 5 з 445 збірок наших тікетів.
     */
    static Diagnosis worldSwitch(Instance instance, String crashText, File source) {
        if (crashText == null || !crashText.contains("MultiPlayerGameMode.tick()\" because \"this.gameMode\" is null")) return null;
        try {
            for (InstanceMods.Mod m : InstanceMods.list(instance)) {
                if (!m.enabled) continue;
                ModInfo info = ModInfo.of(m.file);
                if (!info.provides.contains("spatial_gui") && !"spatial_gui".equals(info.id)) continue;
                String name = info.name != null ? info.name : "Spatial GUI";
                return new Diagnosis("worldSwitch", m.locked ? Action.NONE : Action.DISABLE_MOD, null, source, m.locked ? null : m.file, name);
            }
        } catch (RuntimeException ignored) {
            // без назви мода
        }
        return new Diagnosis("worldSwitch", Action.NONE, null, source);
    }

    // ------------------------------------------------------------------ збій самої Java

    /** «# Problematic frame:» і рядок під ним: «# V  [jvm.dll+0x48e913]» чи «# C  [RTSSHooks64.dll+0x1a2b]». */
    private static final Pattern FRAME = Pattern.compile("# Problematic frame:\\s*\\r?\\n# [A-Za-z]+\\s+(?:\\[([A-Za-z0-9_.+-]+?)\\+0x)?");

    /**
     * Тікет #612: є звіт самої Java (hs_err), а жодне правило його не пояснило. Збій у jvm.dll чи в коді, який Java зібрала
     * на льоту, це jvmCrash; в іншій бібліотеці dllCrash з її назвою (мод, драйвер, програма поверх гри).
     */
    static Diagnosis nativeReport(String hsText, File source) {
        if (hsText == null) return null;
        Matcher m = FRAME.matcher(hsText);
        if (!m.find()) return null;
        String lib = m.group(1);
        if (lib == null || lib.matches("(?i)(?:lib)?(?:jvm|java|zip|jimage|verify|ntdll|kernelbase|kernel32|ucrtbase|msvcrt|vcruntime140|c)(?:\\.(?:dll|so|dylib).*)?")) {
            return new Diagnosis("jvmCrash", Action.NONE, null, source);
        }
        return new Diagnosis("dllCrash", Action.NONE, lib, source);
    }

    /** Драйвер відеокарти, який виконує виклики Vulkan. У NVIDIA той самий файл обслуговує і OpenGL, тож дивимось ще на стек. */
    private static final Pattern VULKAN_LIB = Pattern.compile("(?i)(?:igvk|amdvlk|nvoglv)(?:32|64)?\\.dll|vulkan-1\\.dll|lib(?:vulkan|nvidia|glx_nvidia|amdvlk).*");
    /** Java-кадр рушія Vulkan гри 26.x у hs_err: «J 46886 c2 com.mojang.renderpearl.backend.vulkan.VulkanCommandEncoder...». */
    private static final Pattern VULKAN_JAVA = Pattern.compile("(?m)^[Jj]\\s.*com\\.mojang\\.renderpearl\\.backend\\.vulkan\\.");

    /**
     * Тікет #787 (Intel HD 530, мод Orbital Laser, Minecraft 26.3): Java впала в драйвері {@code igvk64.dll}, а малювала гра
     * через Vulkan. Звіту самої гри тоді немає, і правило «vulkan» цього не бачило: гравець читав про оверлеї (dllCrash), а з
     * {@code nvoglv64.dll} про оновлення драйвера. Допомагає OpenGL. Програма поверх гри падає у власному файлі: це dllCrash.
     */
    static Diagnosis vulkanNative(String hsText, File source) {
        if (hsText == null) return null;
        Matcher m = FRAME.matcher(hsText);
        if (!m.find() || m.group(1) != null && !VULKAN_LIB.matcher(m.group(1)).matches()) return null;
        if (m.group(1) == null && !m.group().contains("# C")) return null;
        int end = hsText.indexOf("P R O C E S S");       // далі стеки не цього потоку
        Matcher java = VULKAN_JAVA.matcher(end < 0 ? hsText : hsText.substring(0, end));
        return java.find() ? new Diagnosis("vulkan", Action.USE_OPENGL, null, source) : null;
    }

    // ------------------------------------------------------------------ «файли пошкоджені» лише з доказом

    private static final Pattern NO_CLASS = Pattern.compile("java\\.lang\\.NoClassDefFoundError: ([A-Za-z0-9_$./]+)");
    /** Перший кадр мода нижче за код Java і завантажувача: «TRANSFORMER/libertyvillagers@2.0.0/com.x.Y.<clinit>(». */
    private static final Pattern FRAME_LINE = Pattern.compile("^\\s*at (?:[A-Za-z0-9_.\\-]+/)*(?:([a-z0-9_.\\-]+)@[^/\\s]+/)?/?([A-Za-z0-9_$.]+)\\.[A-Za-z0-9_$<>\\-]+\\(");

    /**
     * Тікет #729 (LibertyVillagers без Cloth Config, Forge 1.20.1): клас шукала сама Java ({@code defineClass1}), а хто
     * звернувся, видно на кілька кадрів нижче. Повертає {@code mod:id} (Forge, NeoForge називають модуль), клас мода або
     * null. {@code from}: кінець рядка з помилкою.
     */
    static String callerBelow(String text, int from) {
        int at = text.indexOf('\n', from);
        while (at >= 0) {
            int end = text.indexOf('\n', at + 1);
            String line = end < 0 ? text.substring(at + 1) : text.substring(at + 1, end);
            Matcher m = FRAME_LINE.matcher(line);
            if (!m.find()) return null;
            String module = m.group(1), cls = m.group(2);
            if (!CrashAnalyzer.platform(cls)) {
                // «cpw.mods.securejarhandler/...» і «fmlloader@...» відсіяв клас, «minecraft@1.20.1» теж
                return module != null && !module.contains(".") ? CrashAnalyzer.MOD_FRAME + module : cls;
            }
            at = end;
        }
        return null;
    }

    /**
     * Тікет #803 (Ice and Fire 1.9.1 без LLibrary, Forge 1.12.2): мод впав ще coremod'ом, до перевірки залежностей Forge, тож
     * лог називає лише клас. Чого мод вимагає, записано в його {@code @Mod} ({@code required-after:llibrary}): винний той jar,
     * де лежить клас з помилки. null: не до 1.13, не знайдено чи все потрібне на місці.
     */
    static Diagnosis legacyDep(Instance instance, Diagnosis d, String text) {
        if (!com.gummer.launcher.manage.PreLaunchCheck.legacyForge(instance)) return null;
        java.util.Set<String> lost = new java.util.LinkedHashSet<String>(), have = new java.util.HashSet<String>();
        Matcher m = NO_CLASS.matcher(text);
        while (m.find()) lost.add(m.group(1).replace('.', '/') + ".class");
        List<InstanceMods.Mod> mods = InstanceMods.list(instance);
        for (InstanceMods.Mod mod : mods) if (mod.enabled) have.addAll(ModInfo.of(mod.file).provides);
        for (InstanceMods.Mod mod : mods) {
            if (!mod.enabled) continue;
            boolean owner = false;
            try (ZipFile z = new ZipFile(mod.file)) {
                for (String c : lost) owner |= z.getEntry(c) != null;
            } catch (IOException e) {
                continue;
            }
            if (!owner) continue;
            for (String id : ModInfo.legacyRequired(mod.file)) {
                if (have.contains(id)) continue;
                ModInfo info = ModInfo.of(mod.file);
                String name = info.name != null ? info.name : mod.name;
                Diagnosis out = new Diagnosis("missingDep", mod.locked ? Action.NONE : Action.DISABLE_MOD, name + " → " + id, d.source,
                        mod.locked ? null : mod.file, name);
                out.depId = id;
                out.depName = id;
                return out;
            }
        }
        return null;
    }

    /**
     * Чи файли справді пошкоджені. Биті jar модів: назвати їх, бо перевстановлення збірки модів гравця не чіпає. Битих
     * немає, а бракує класу мода: клас є в цілому jar збірки, то Java втратила доступ до нього посеред гри ({@code
     * jarClosed}), немає ніде, то це {@code codeMissing}. Бракує коду самої гри чи бібліотек: вирок лишається.
     */
    static Diagnosis proven(Instance instance, Diagnosis d, String text, String crashText) {
        try {
            List<InstanceMods.Mod> broken = BuildDoctor.brokenJars(instance, Collections.<String>emptyList());
            if (!broken.isEmpty()) {
                List<String> names = new ArrayList<String>();
                for (InstanceMods.Mod m : broken) if (names.size() < 3) names.add(m.name);
                return new Diagnosis("corrupt", d.action, null, d.source, null, String.join(", ", names));
            }
            boolean mods = false;
            for (InstanceMods.Mod mod : InstanceMods.list(instance)) mods |= mod.enabled;
            if (!mods) return d;
            String missing = null;
            Matcher m = NO_CLASS.matcher(crashText != null ? crashText : text);
            while (m.find()) missing = m.group(1); // найглибша причина остання
            if (missing == null || CrashAnalyzer.platform(missing.replace('/', '.'))) return d;
            String entry = missing.replace('.', '/') + ".class";
            for (InstanceMods.Mod mod : InstanceMods.list(instance)) {
                if (!mod.enabled) continue;
                try (ZipFile z = new ZipFile(mod.file)) {
                    ZipEntry e = z.getEntry(entry);
                    if (e == null) continue;
                    byte[] buf = new byte[8192];
                    try (InputStream in = z.getInputStream(e)) {
                        while (in.read(buf) > 0) { // CRC звіряється наприкінці
                        }
                    }
                    ModInfo info = ModInfo.of(mod.file);
                    return new Diagnosis("jarClosed", Action.NONE, info.name != null ? info.name : mod.name, d.source);
                } catch (IOException | RuntimeException bad) {
                    return d; // саме цей файл і не читається
                }
            }
            Diagnosis named = legacyDep(instance, d, crashText != null ? crashText : text);
            return named != null ? named : new Diagnosis("codeMissing", Action.NONE, missing.replace('/', '.'), d.source);
        } catch (RuntimeException e) {
            return d;
        }
    }
}
