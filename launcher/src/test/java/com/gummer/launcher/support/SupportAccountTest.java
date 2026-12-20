/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.support;

import com.gummer.launcher.util.Json;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.*;

/** 19.12.2026, тест гаммера (158): «Був тестом, перейшов на гаммер. Пишу в підтримку - пвд прийшло від теста». */
public class SupportAccountTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private File dir;

    @Before
    public void folder() {
        dir = tmp.getRoot();
    }

    private void put(String json) throws IOException {
        Files.write(new File(dir, "support.json").toPath(), json.getBytes(StandardCharsets.UTF_8));
    }

    private SupportState now() throws IOException {
        return Json.newMapper().readValue(new File(dir, "support.json"), SupportState.class);
    }

    @Test
    public void everyAccountHasItsOwnConversation() throws IOException {
        put("{\"sourceId\":\"s-test\",\"nick\":\"test\",\"conversationId\":7,\"lastSeenMessageId\":40,\"account\":\"test\"}");
        assertTrue(SupportService.switchAccount(dir, "gummer"));
        SupportState g = now();
        assertNull("перше звернення нового акаунта створює свій контакт", g.sourceId);
        assertEquals(0, g.conversationId);
        assertEquals("gummer", g.nick);
        assertEquals("gummer", g.account);

        assertTrue("назад: та сама розмова, великі літери ніка не важать", SupportService.switchAccount(dir, "Test"));
        assertEquals("s-test", now().sourceId);
        assertEquals(7, now().conversationId);
        assertEquals(40, now().lastSeenMessageId);
    }

    @Test
    public void oldLauncherConversationIsNotLost() throws IOException {
        put("{\"sourceId\":\"s-old\",\"nick\":\"vasya_pro\",\"conversationId\":3}");
        assertFalse("звернення без власника лишається перед очима", SupportService.switchAccount(dir, "Vasya"));
        assertEquals("s-old", now().sourceId);
        assertEquals("Vasya", now().account);
        assertTrue(SupportService.switchAccount(dir, "other"));
        assertNull(now().sourceId);
    }

    @Test
    public void signingOutOrSameAccountChangesNothing() throws IOException {
        put("{\"sourceId\":\"s\",\"conversationId\":3,\"account\":\"test\"}");
        assertFalse(SupportService.switchAccount(dir, ""));
        assertFalse(SupportService.switchAccount(dir, "TEST"));
        assertEquals("s", now().sourceId);
        assertFalse(new File(dir, "support-accounts.json").exists());
    }

    @Test
    public void nobodyWroteYet() {
        assertFalse(SupportService.switchAccount(dir, "test"));
        assertFalse(new File(dir, "support.json").exists());
    }
}
