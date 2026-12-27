package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.lan.FriendNet;
import com.gummer.launcher.lan.LanAgent;
import com.skcraft.launcher.Instance;
import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** 27.12.2026: «Відкрити світ для друзів?» після «Грати» і заміна ретранслятора без релізу. */
public class FriendAskTest {

    private static Instance build(String mc) throws Exception {
        File dir = Files.createTempDirectory("gc-friend-ask").toFile();
        assertTrue(new File(dir, "minecraft/mods").mkdirs());
        Files.write(new File(dir, "mrpack.json").toPath(),
                ("{\"loader\":\"fabric\",\"loaderVersion\":\"0.18.4\",\"mc\":\"" + mc + "\"}").getBytes(StandardCharsets.UTF_8));
        Instance i = new Instance();
        i.setName("mrpack-ask-" + dir.getName());
        i.setDir(dir);
        return i;
    }

    @Test
    public void asksOnlyConfiguredBuilds() throws Exception {
        Instance i = build("1.21.1");
        assertFalse("звичайна збірка: жодних питань", FriendNet.asks(i));
        FriendPlay.setup(i, false, false);
        assertTrue(FriendNet.asks(i));

        FriendJoin.joinOnNextLaunch(i.getName(), "abc.eu.e4mc.link");
        assertFalse("цей запуск веде до друга", FriendNet.asks(i));
        FriendJoin.take(i);
        assertTrue(FriendNet.asks(i));

        LanAgent.hostOnNextLaunch(i.getName(), false);
        assertFalse("світ уже відкривається після «Граємо!»", FriendNet.asks(i));
    }

    @Test
    public void rememberedAnswerIsForgottenOnSetup() throws Exception {
        Instance i = build("1.21.1");
        FriendPlay.setup(i, false, false);
        assertNull(FriendNet.answer(i));
        FriendNet.answer(i, true);
        assertEquals(Boolean.TRUE, FriendNet.answer(i));
        FriendNet.answer(i, false);
        assertEquals(Boolean.FALSE, FriendNet.answer(i));
        FriendPlay.setup(i, true, false);
        assertNull("«Налаштувати заново» питає знову", FriendNet.answer(i));
    }

    @Test
    public void voiceOverInternetNeedsE4all() {
        FriendPlay.Result r = new FriendPlay.Result();
        r.slug = "e4mc";
        r.mode = FriendPlay.Mode.INTERNET;
        assertFalse(r.voiceNearOnly());
        r.voice = "voicechat";
        assertTrue(r.voiceNearOnly());
        r.mode = FriendPlay.Mode.LAN;
        assertFalse(r.voiceNearOnly());
        r.mode = FriendPlay.Mode.INTERNET;
        r.slug = "e4all";
        assertFalse(r.voiceNearOnly());
    }

    @Test
    public void relaysFromList() throws Exception {
        ObjectMapper m = new ObjectMapper();
        assertEquals("", ModSets.relays(m.readTree("{}")));
        assertEquals("https://a.example/x,https://b.example:8443/", ModSets.relays(m.readTree(
                "{\"relay\":[\"https://a.example/x\",\"http://plain.example/\",\"https://b.example:8443/\",\"https://c.example/ -Dx\"]}")));
    }
}
