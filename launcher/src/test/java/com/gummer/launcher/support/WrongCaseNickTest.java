package com.gummer.launcher.support;

import org.junit.Test;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 20.12.2026, тікети #524-#527: відмова через регістр ніка будь-якою мовою, з логу гри. */
public class WrongCaseNickTest {

    private static final String LOG = "[23:50:01] [Render thread/INFO]: Connecting to mc.minepix.net, 25565\n"
            + "[23:50:03] [Render thread/WARN]: Client disconnected with reason: Не вдалося приєднатись до сервера lobby: Регістр у вашому нікнеймі відрізняється від регістру при реєстрації.\n"
            + "Поточний регістр: §costap§r.  Валідний регістр: §aOstap.\nБудь ласка, перезайдіть з валідним регістром!\n"
            + "[23:50:04] [Render thread/INFO]: Stopping OSTAP\n";

    private static String iso(String s) {
        return new String(s.getBytes(StandardCharsets.UTF_8), StandardCharsets.ISO_8859_1);
    }

    private static DisconnectReport kicked(String reason) throws Exception {
        java.lang.reflect.Constructor<?> c = DisconnectReport.class.getDeclaredConstructors()[0];
        c.setAccessible(true);
        return (DisconnectReport) c.newInstance("disconnect", "", "gummercraft", 0L, "play.gummercraft.fun", "", reason, "test");
    }

    /** 27.12.2026 (тікет #722): слова AuthMe саме з наших серверів. */
    @Test
    public void loginMessagesOfOurServers() throws Exception {
        DisconnectReport wrong = kicked("З’єднання втрачено: Невірний пароль!");
        assertTrue(wrong.isOurServer());
        assertTrue(wrong.isWrongPassword());
        assertTrue(wrong.isAuthTimeout());
        DisconnectReport late = kicked("Час для авторизації сплинув. Будь ласка, спробуйте ще раз!");
        assertTrue(late.isAuthTimeout());
        assertFalse(late.isWrongPassword());
        assertFalse(kicked("З’єднання втрачено: Час вичерпано").isAuthTimeout());
    }

    @Test
    public void ukrainianAuthMeOnForeignServer() throws Exception {
        File dir = Files.createTempDirectory("gc-case").toFile();
        assertTrue(new File(dir, "logs").mkdirs());
        Files.write(new File(dir, "logs/latest.log").toPath(), LOG.getBytes(StandardCharsets.UTF_8));
        DisconnectReport r = DisconnectReport.wrongCaseInLog(dir, iso(LOG), "ostap");
        assertNotNull(r);
        assertArrayEquals(new String[]{"Ostap", "ostap"}, r.wrongCaseNick());
        assertEquals("mc.minepix.net", r.server);
        assertFalse(r.isOurServer());
        assertTrue(r.reason, r.reason.startsWith("Не вдалося приєднатись"));
        assertNull(DisconnectReport.wrongCaseInLog(dir, iso(LOG), "Petro"));
    }

    @Test
    public void ourAuthMeStillWorks() {
        assertArrayEquals(new String[]{"Danik", "danik"}, DisconnectReport.wrongCaseNick("You should join using username Danik, not danik."));
    }

    @Test
    public void otherReasonsAreNotAboutTheCase() {
        assertNull(DisconnectReport.otherCase("Ostap is already online", "ostap"));
        assertNull(DisconnectReport.otherCase("ostap: banned", "ostap"));
        assertNull(DisconnectReport.otherCase("ostap Ostap OSTAP", "ostap"));
        assertNull(DisconnectReport.otherCase("ostap125 ostap", "ostap"));
    }

    /** Останнє відключення не через нік: вікна немає. */
    @Test
    public void onlyTheLastDisconnectCounts() {
        assertNull(DisconnectReport.wrongCaseInLog(new File("none"), iso(LOG) + "[23:51:00] [x]: Client disconnected with reason: Timed out\n", "ostap"));
    }
}
