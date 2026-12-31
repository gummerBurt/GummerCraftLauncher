/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.lang.reflect.Field;

/**
 * 31.12.2026: «Продовжити останній світ» на Forge. Forge вмикає свої події ({@code EVENT_BUS.start()}) в
 * {@code ClientModLoader.completeModLoading()}. До 1.20.1 гра робила це перед входом у світ з
 * {@code --quickPlaySingleplayer}, а на Forge для Minecraft 1.20.2 - 1.21.5 цей виклик стоїть після входу
 * ({@code Minecraft}: спершу {@code onResourceLoadFinished}, потім {@code completeModLoading}). Світ вантажився з
 * вимкненими подіями: ні Forge, ні моди не реєстрували своїх даних і команд, а перша ж річ, що випала з блока, закривала
 * гру («Can not retrieve LootModifierManager until resources have loaded once»).
 *
 * <p>Тут повернуто порядок 1.20.1: події вмикаються перед входом у світ. Повторний {@code start()} самого Forge нічого не
 * міняє. Де порядок і так правильний або події вмикати не треба (EventBus 7, NeoForge), усе лишається як було.</p>
 */
final class ForgeStart {

    /** Клас гри, що відкриває світ зі швидкого входу: з 1.20, на Forge ім'я відкрите в усіх версіях. */
    static final String QUICK_PLAY = "net/minecraft/client/quickplay/QuickPlay";

    private ForgeStart() {
    }

    /**
     * Увімкнути події Forge, якщо моди завантажились.
     *
     * @param game завантажувач класів гри
     * @return false: Forge не зміг завантажити моди. Він покаже свій екран з причиною, а світ відкривати не можна: без
     * частини модів гра викинула б з нього їхні блоки і предмети
     */
    static boolean ready(ClassLoader game) throws Exception {
        Class<?> loading;
        try {
            loading = Class.forName("net.minecraftforge.client.loading.ClientModLoader", false, game);
        } catch (ClassNotFoundException e) {
            return true; // не Forge
        }
        Object error = value(loading, "error");
        if (error != null) {
            Hook.log("Forge could not load the mods, the world stays closed: " + error);
            return false;
        }
        Class<?> forge = Class.forName("net.minecraftforge.common.MinecraftForge", true, game);
        Object bus = value(forge, "EVENT_BUS");
        if (bus == null) return true; // EventBus 7 (Minecraft 1.21.6 і новіші): вмикати нічого
        java.lang.reflect.Method start;
        try {
            // метод інтерфейсу: клас самої шини може бути закритий для нас
            start = forge.getField("EVENT_BUS").getType().getMethod("start");
        } catch (NoSuchMethodException e) {
            return true;
        }
        start.invoke(bus);
        Hook.log("Forge events are on before the world opens");
        return true;
    }

    /** Значення статичного поля або null, якщо такого поля в цій версії немає. */
    private static Object value(Class<?> c, String field) throws Exception {
        Field f;
        try {
            f = c.getDeclaredField(field);
        } catch (NoSuchFieldException e) {
            return null;
        }
        f.setAccessible(true);
        return f.get(null);
    }
}
