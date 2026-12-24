/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher;

import com.gummer.launcher.dialog.LauncherFrameFlat;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.swing.WebpagePanel;
import lombok.NonNull;

import javax.swing.*;
import java.io.IOException;

public class FlatLauncherFrame extends LauncherFrameFlat {

    /** Фонова панель вікна; заповнюється в createContainerPanel (той кличеться з конструктора батька), тому без ініціалізатора. */
    private FlatBackgroundPanel backgroundPanel;

    /**
     * Create a new frame.
     *
     * @param launcher the launcher
     */
    public FlatLauncherFrame(@NonNull Launcher launcher) throws IOException {
        super(launcher);

        setSize(800, 500);
        setLocationRelativeTo(null);
        // 17.11.2026 (власник: «треба щоб лаунчер пам'ятав про повноекранку»): launcher-ui.json, windowMaximized
        com.gummer.launcher.look.Zoom.rememberMaximized(this);

        SwingHelper.removeOpaqueness(getInstancesTable());
        SwingHelper.removeOpaqueness(getInstanceScroll());
        getInstanceScroll().setBorder(BorderFactory.createEmptyBorder());

        // дизайн 1.35: редактор розкладки (код ↑↑↓↓←→←→BA), правки в <--dir>/launcher/frame-edit
        if (backgroundPanel != null) {
            backgroundPanel.setSplashAvoid(splashAvoid());
            LayoutEditor.install(this, backgroundPanel, new java.io.File(launcher.getBaseDir(), "launcher/frame-edit"));
            // 16.12.2026: редактор інтерфейсу гравця тягає логотип і фон вибраної збірки
            if (uiPlace() != null) {
                uiPlace().setScenery(backgroundPanel.scenery());
                backgroundPanel.setDecorPainter(uiPlace()::paintDecor); // свої картинки гравця під кнопками
                final com.gummer.launcher.look.UiPlace place = uiPlace();
                backgroundPanel.setSplashText(place::splashText); // 16.12.2026 ~19:00: свій пульсуючий текст
            }
        }

        // одразу вигляд останньої вибраної збірки (ще до завантаження списку збірок) - без "стандартний, а потім перемикання"
        // копія збірки (copy-...): вигляд оригіналу з її instance.json (17.11.2026)
        String last = com.gummer.launcher.manage.InstanceCopies.kindNameOf(launcher.getInstancesDir(), launcher.getConfig().getLastInstance());
        if (backgroundPanel != null && last != null) {
            String look = last.startsWith(com.gummer.launcher.vanilla.VanillaVersions.GROUP + "-") ? com.gummer.launcher.vanilla.VanillaVersions.GROUP : com.gummer.launcher.horizon.Horizon.isHorizonName(last) ? com.gummer.launcher.horizon.Horizon.GROUP
                    : last.startsWith(com.gummer.launcher.fabric.FabricVersions.PREFIX) ? com.gummer.launcher.fabric.FabricVersions.GROUP
                    : last.startsWith(com.gummer.launcher.quilt.QuiltVersions.PREFIX) ? com.gummer.launcher.quilt.QuiltVersions.GROUP
                    : last.startsWith(com.gummer.launcher.modrinth.MrpackPacks.PREFIX) ? com.gummer.launcher.vanilla.VanillaVersions.GROUP
                    : com.gummer.launcher.forge.ForgeVersions.kindOfName(last) != null ? com.gummer.launcher.forge.ForgeVersions.kindOfName(last).group : last;
            backgroundPanel.showPack(look, false);
            showPackButtons(look.toLowerCase(java.util.Locale.ROOT));
        }

        // фон міняється разом із вибраною збіркою (FlatBackgroundPanel.showPack); перший вибір після старту - без переходу
        getInstancesTable().getSelectionModel().addListSelectionListener(e -> {
            if (e.getValueIsAdjusting()) return;
            pageLeaving(); // 19.12.2026: знімок вікна до зміни фону і сторінки
            updatePackBackground();
        });
        updatePackBackground();
        com.gummer.launcher.look.PackAhead.hook(getInstancesTable(), launcher.getAssets().getDir(), () -> launcher.getConfig().isInstalledOnly(), (i, art) -> {
            com.gummer.launcher.look.UiPlace p = com.gummer.launcher.look.UiPlace.current();
            if (backgroundPanel != null) backgroundPanel.ahead(art, p == null ? null : p.sceneAhead(i.getName()));
        });
    }

    private boolean firstSelection = true;

    @Override
    protected void freezePage() {
        if (backgroundPanel != null) backgroundPanel.freezePage();
    }

    @Override
    protected void pageSwapped() {
        if (backgroundPanel != null) backgroundPanel.startPage();
    }

    @Override
    protected void sidebarWidthChanged(int width) {
        if (backgroundPanel != null) backgroundPanel.setSidebarWidth(width);
    }

    @Override
    protected void packArtChanged() {
        updatePackBackground();
    }

    /** 16.12.2026: свій логотип збірки з редактора інтерфейсу (InstanceArt.logo), як і свій фон лише у «Встановлених». */
    private java.awt.image.BufferedImage packLogo(com.skcraft.launcher.Instance selected) {
        return launcher.getConfig().isInstalledOnly() ? com.gummer.launcher.manage.InstanceArt.logo(selected) : null;
    }

    /**
     * Свій фон збірки у «Встановлених»: свій чи картинка модпака (InstanceArt), інакше (28.11.2026, власник: «скріншот +
     * панорама») останній скріншот цієї збірки чи панорама її версії гри (AutoBackground, готується у фоні; коли готова,
     * фон оновлюється, якщо збірка ще вибрана). У «Усі» null: там оформлення завантажувача.
     */
    private java.awt.image.BufferedImage packArt(final com.skcraft.launcher.Instance selected) {
        if (!launcher.getConfig().isInstalledOnly()) return null;
        com.gummer.launcher.manage.ModSets.prefetchLater(selected); // 28.11.2026: набори вибраної збірки наперед (нова збірка теж)
        java.awt.image.BufferedImage own = com.gummer.launcher.manage.InstanceArt.background(selected);
        if (own != null) return own;
        if (!com.gummer.launcher.manage.AutoBackground.isWarmed()) {
            java.util.List<com.skcraft.launcher.Instance> all;
            synchronized (launcher.getInstances()) {
                all = new java.util.ArrayList<com.skcraft.launcher.Instance>(launcher.getInstances().getInstances());
            }
            com.gummer.launcher.manage.AutoBackground.warmOnce(all, launcher.getAssets().getDir());
            com.gummer.launcher.manage.ModSets.prefetchAll(all); // 28.11.2026: «Набори модів» з першого відкриття вже з написами
        }
        return com.gummer.launcher.manage.AutoBackground.of(selected, launcher.getAssets().getDir(), () -> {
            // за назвою: тихе оновлення списку тим часом дає нові об'єкти збірок
            com.skcraft.launcher.Instance now = getSelectedInstance();
            if (now != null && selected.getName() != null && selected.getName().equals(now.getName())) updatePackBackground();
        });
    }

    /** 16.12.2026: фон «Робочого столу» змінився (меню «Оформлення столу»). */
    @Override
    protected void desktopBackgroundChanged() {
        updatePackBackground();
    }

    /** 17.12.2026: нова збірка чекає свій фон, а не перескакує через стандартний. */
    private final BackgroundHold hold = new BackgroundHold();

    private void updatePackBackground() {
        if (backgroundPanel == null) return;
        com.skcraft.launcher.Instance selected = getSelectedInstance();
        if (selected == null) return; // нічого не вибрано (список ще вантажиться) - лишаємо поточний вигляд
        // 17.11.2026: рядок Modrinth (сторінка модпаків) не збірка: свій фон bg_modrinth.jpg без лого збірки
        // (раніше лишався фон і лого попередньої збірки, напр. StalDayZ), вибір не запам'ятовується
        if (com.skcraft.launcher.swing.InstanceTableModel.isBrowser(selected)) {
            if (!restoringSelection) com.gummer.launcher.manage.ListMemory.remember(launcher.getConfig(), selected); // 17.11.2026: Modrinth теж пам'ять «Усі»
            if (com.skcraft.launcher.swing.InstanceTableModel.isDesktopRow(selected)) { // 16.12.2026: свій фон столу на все вікно
                backgroundPanel.showDesktop(com.gummer.launcher.dialog.DesktopPage.windowBackground(),
                        com.gummer.launcher.dialog.DesktopPage.backgroundFit(), !firstSelection);
            } else backgroundPanel.showPack(com.skcraft.launcher.swing.InstanceTableModel.isCurseRow(selected) ? FlatBackgroundPanel.CURSE_LOOK // 24.11.2026: свій фон CurseForge
                    : com.skcraft.launcher.swing.InstanceTableModel.isDesktopRow(selected) ? FlatBackgroundPanel.DESKTOP_LOOK // 25.11.2026: свій фон «Робочого столу»
                    : FlatBackgroundPanel.BROWSER_LOOK, !firstSelection, null);
            firstSelection = false;
            return;
        }
        String name = selected.getName();
        // усі ванільні версії (vanilla-1.21.1, vanilla-26.3, ...) мають одне оформлення: bg_vanilla.jpg і logo_vanilla.png
        // 1.33: Fabric має своє оформлення (bg_fabric.jpg, logo_fabric.png, власник 13.11)
        // Forge і NeoForge мають своє оформлення (bg_forge.jpg, logo_forge.png, logo_neoforge.png, власник 13.11)
        String look = selected.isVanilla() ? com.gummer.launcher.vanilla.VanillaVersions.GROUP : selected.isHorizon() ? com.gummer.launcher.horizon.Horizon.GROUP
                : selected.isFabric() ? com.gummer.launcher.fabric.FabricVersions.GROUP
                : selected.isQuilt() ? com.gummer.launcher.quilt.QuiltVersions.GROUP
                : selected.isMrpack() ? com.gummer.launcher.manage.InstanceCopies.sectionOf(selected) // 17.11.2026: оформлення свого завантажувача
                : selected.isForgeLike() ? com.gummer.launcher.forge.ForgeVersions.kindOf(selected).group : name;
        // 17.11.2026 ~23:35 (власник: «Усі хибно підтягує картинки з модпаків ... цим бекграундам місце у встановлених»):
        // у «Усі» рядок розділу показує оформлення свого завантажувача, навіть якщо у виборі версії модпак; свій фон лише у «Встановлених»
        java.awt.image.BufferedImage art = packArt(selected);
        if (!hold.keep(selected, art, firstSelection, this::updatePackBackground))
        backgroundPanel.showPack(look, !firstSelection, art, uiScene(selected), packLogo(selected)); // 16.12.2026: і логотип та фон гравця
        showPackButtons(look != null ? look.toLowerCase(java.util.Locale.ROOT) : null);
        firstSelection = false;

        // запам'ятати вибір гравця (config.json) - наступного разу лаунчер одразу відкриється з цією збіркою;
        // вибір, який лаунчер відновлює сам (restoringSelection), не запам'ятовуємо
        // 17.11.2026: окремо для «Усі» і «Встановлені» (ListMemory), плюс lastInstance для старту
        if (!restoringSelection) com.gummer.launcher.manage.ListMemory.remember(launcher.getConfig(), selected);
    }

    /** Вікі вибраної збірки (wiki.url у frame_&lt;назва&gt;.properties), інакше - загальна. */
    @Override
    protected String wikiUrl() {
        String own = backgroundPanel != null ? backgroundPanel.packSetting("wiki.url") : null;
        return own != null ? own : super.wikiUrl();
    }

    /** Telegram вибраної збірки (telegram.url), інакше - загальний. */
    @Override
    protected String telegramUrl() {
        String own = backgroundPanel != null ? backgroundPanel.packSetting("telegram.url") : null;
        return own != null ? own : super.telegramUrl();
    }

    /** Discord вибраної збірки (discord.url), інакше - загальний. */
    @Override
    protected String discordUrl() {
        String own = backgroundPanel != null ? backgroundPanel.packSetting("discord.url") : null;
        return own != null ? own : super.discordUrl();
    }

    @Override
    protected JPanel createContainerPanel() {
        backgroundPanel = new FlatBackgroundPanel();
        backgroundPanel.setLogoLimit(this::logoLimit);
        return backgroundPanel;
    }

    @Override
    protected WebpagePanel createNewsPanel() {
        WebpagePanel panel = super.createNewsPanel();
        //panel.setBrowserBorder(BorderFactory.createEmptyBorder());
        panel.setBrowserBorder(null); // hide news panel border
        return panel;
    }

}
