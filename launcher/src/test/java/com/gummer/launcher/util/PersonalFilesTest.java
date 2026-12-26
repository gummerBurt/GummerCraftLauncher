package com.gummer.launcher.util;

import org.junit.Test;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

/** 26.12.2026: у збірку для друга, «Спільноти» і сервера не йдуть ключі входу та адреси серверів гравця. */
public class PersonalFilesTest {
    @Test
    public void keysAndAddressesStayAtHome() {
        for (String x : new String[]{"config/ias.json", "config/ias/accounts.json", "config/reauth.toml", "config/litematica/litematica_play.server.fun_25565.json",
            "config/minihud/minihud_My world.json", "config/voicechat/username-cache.json", "config/jade/usernamecache.json", "overrides/config/IAS.json"}) assertTrue(x, PersonalFiles.is(x));
        for (String x : new String[]{"config/litematica.json", "config/malilib.json", "config/bias.json", "config/iasmod.toml", "config/jade/jade.json",
            "config/voicechat/voicechat-client.properties", "kubejs/server_scripts/x.js", "config/litematica/render.json"}) assertFalse(x, PersonalFiles.is(x));
    }
}
