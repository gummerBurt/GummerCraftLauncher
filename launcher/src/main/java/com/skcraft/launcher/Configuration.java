/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher;

import com.gummer.launcher.i18n.Lang;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.skcraft.launcher.launch.runtime.JavaRuntime;
import com.skcraft.launcher.launch.runtime.JavaRuntimeFinder;
import lombok.Data;


/**
 * The configuration for the launcher.
 * </p>
 * Default values are stored as field values. Note that if a default
 * value is changed after the launcher has been deployed, it may not take effect
 * for users who have already used the launcher because the old default
 * values would have been written to disk.
 */
@Data
@JsonIgnoreProperties(ignoreUnknown = true)
public class Configuration {

    private boolean offlineEnabled = false;
    private JavaRuntime javaRuntime;
    private String jvmArgs;
    private int minMemory = 1024;
    private int maxMemory = 0; // Updated in Launcher
    /**
     * 22.11.2026 (тікет #97: гравець поставив 4 ГБ, а збірка Modrinth з 347 модами запустилась на 6): гравець сам змінив
     * загальну пам'ять у налаштуваннях лаунчера. Тоді вона точна для всіх збірок без своєї пам'яті, порада за кількістю
     * модів і список модпаків її не піднімають (MemoryAdvice.effective).
     */
    private boolean memoryChosen;
    private int permGen = 256;
    private boolean enforceRuntime = false;
    private boolean consoleUseColors = false;
    private boolean showLauncherConsole = false;
    private boolean showConsole = false;
    private boolean enableDebug = false;
    private int windowWidth = 854;
    private int windowHeight = 480;
    private boolean proxyEnabled = false;
    private String proxyHost = "localhost";
    private int proxyPort = 8080;
    private String proxyUsername;
    private String proxyPassword;
    private String gameKey;
    private boolean serverEnabled = false;
    private String serverHost;
    private int serverPort = 25565;

    private String customInstancesDirectory = null; // by default use homedir
    // 21.11.2026: без значення в config.json (нова тека даних) мову вибирає I18n.load за мовою системи
    private String lang = null;
    /** 17.11.2026: лівий список «Встановлені» (кожна збірка на диску окремо) замість «Усі». Запам'ятовується. */
    private boolean installedOnly = false;
    private String lastInstance = null; // назва останньої вибраної збірки: її вибрано й оформлено одразу при старті
    /** 17.11.2026: останній вибір у «Усі» (може бути рядок Modrinth) і у «Встановлені», окремо (ListMemory). */
    private String lastInstanceAll = null;
    private String lastInstanceInstalled = null;
    private String launcherLook = "glass"; // вигляд головного вікна (16.11.2026): glass = Liquid Glass, classic = Класика, library = Бібліотека
    /** 02.12.2026: скільки разів на старті пропонували ярлик на робочий стіл (ShortcutOffer); 99: гравець відповів. */
    private int shortcutOffer = 0;
    private boolean manageTipSeen = false; // 17.11.2026: вікно «Збірка» вже відкривали, підказку і рамку на кнопці не показувати
    /**
     * 1.36.3: Java оновлюється сама (Java гри перед запуском і при оновленні збірки, Java лаунчера новим exe). Вимкнено:
     * наявну Java лаунчер не чіпає, оновлення лише кнопкою в налаштуваннях («Оновлення Java»).
     */
    private boolean javaAutoUpdate = true;
    /** 27.11.2026 (тікети #134, #138): корінь тек Java поза текою даних (JavaPlace), або null: <тека даних>/runtime. */
    private String javaRuntimeDir = null;
    /** 21.11.2026: статус у Discord (com.gummer.launcher.discord.DiscordPresence), гравець може вимкнути в налаштуваннях. */
    private boolean discordPresence = true;
    /** 1.36.3: Java гри, відкочені гравцем («17/windows-x64»): не оновлюються самі, доки гравець не натисне «Оновити». */
    private java.util.Set<String> javaPinned = new java.util.LinkedHashSet<String>();
    /** 21.11.2026: згорнуті розділи «Встановлених» (gummercraft, vanilla, fabric, quilt, forge, neoforge, other). */
    private java.util.Set<String> collapsedSections = new java.util.LinkedHashSet<String>();
    private String autoUpdatedTo = null; // версія, яку лаунчер уже ставив автоматично (запобіжник від циклу оновлення-перезапуску)

    // social links
    private String discordUrl = "https://go.gummer.cc/out/discord?src=launcher-sidebar";
    private String telegramUrl = "https://go.gummer.cc/out/telegram?src=launcher-sidebar";
    private String siteUrl = "https://go.gummer.cc/out/site?src=launcher-sidebar";
    private String wikiUrl = "https://go.gummer.cc/out/wiki?src=launcher-sidebar";

    @Override
    public boolean equals(Object o) {
        return super.equals(o);
    }

    @Override
    public int hashCode() {
        return super.hashCode();
    }

    /**
     * Backwards compatibility for old configs with the misspelling.
     */
    public void setWidowHeight(int height) {
        this.windowHeight = height;
    }

    /**
     * Backwards compatibility for old configs with jvmPaths
     */
    public void setJvmPath(String jvmPath) {
        if (jvmPath != null) {
            this.javaRuntime = JavaRuntimeFinder.getRuntimeFromPath(jvmPath);
        }
    }
}
