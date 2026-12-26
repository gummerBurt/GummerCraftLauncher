package com.gummer.launcher.horizon;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.skcraft.launcher.util.Environment;
import com.skcraft.launcher.util.Platform;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** 24.12.2026, тікет #622: Windows заблокувала нову щоденну збірку Horizon, а попередня в гравця йшла. */
public class HorizonBlockedBuildTest {

    private static final String OLD = sha('a'), NEW = sha('b'), STALE = sha('c');

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private File root;
    private Horizon.Build have, fresh;

    private static String sha(char c) {
        return new String(new char[64]).replace('\0', c);
    }

    private static void write(File f, String s) throws IOException {
        f.getParentFile().mkdirs();
        Files.write(f.toPath(), s.getBytes(StandardCharsets.UTF_8));
    }

    private Horizon.Build build(String sha, String version) throws IOException {
        File dir = new File(root, "builds/" + sha.substring(0, 16));
        String ext = Environment.getInstance().getPlatform() == Platform.WINDOWS ? ".exe" : "";
        write(new File(dir, "horizon-client" + ext), "x");
        write(new File(dir, "horizon-prepare" + ext), "x");
        return new Horizon.Build(dir, sha, version);
    }

    @Before
    public void installed() throws IOException {
        root = tmp.newFolder("horizon");
        have = build(OLD, "nightly-2026-12-20");
        write(new File(have.dir, "horizon-version.txt"), have.version);
        write(new File(root, "current.txt"), OLD);
        fresh = build(NEW, "?");
    }

    private static JsonNode api() throws IOException {
        return new ObjectMapper().readTree("{\"launch_api\":\"0.1.0\",\"horizon\":\"nightly-2026-12-23\",\"minecraft\":\"" + Horizon.DEFAULT_MINECRAFT + "\"}");
    }

    /** Windows блокує програму {@code name} нової збірки. */
    private Horizon.Api blocks(String name) {
        return exe -> {
            if (exe.getPath().contains(NEW.substring(0, 16)) && exe.getName().startsWith(name)) {
                throw new Horizon.Blocked(new IOException("CreateProcess error=4551, blocked"), true);
            }
            return api();
        };
    }

    private void staysOnOld(String blocked) throws Exception {
        File stale = build(STALE, "?").dir;
        assertSame(have, Horizon.adopt(root, fresh, have, blocks(blocked)));
        assertEquals(OLD, Horizon.installedIn(root).sha256);
        assertEquals("nightly-2026-12-20", Horizon.installedIn(root).version);
        assertTrue("нова лишається для наступної спроби", fresh.dir.isDirectory());
        assertFalse("давніша заблокована не накопичується", stale.exists());
        Horizon.BlockMark m = Horizon.BlockMark.read(root, () -> true);
        assertNotNull(m);
        assertFalse(m.game);
        // гра на попередній збірці пішла: попередження про нову лишається
        Horizon.BlockMark.started(root);
        assertNotNull(Horizon.BlockMark.read(root, () -> true));
    }

    @Test
    public void blockedPrepareKeepsThePreviousBuild() throws Exception {
        staysOnOld("horizon-prepare");
    }

    @Test
    public void blockedClientKeepsThePreviousBuild() throws Exception {
        staysOnOld("horizon-client");
    }

    @Test
    public void firstInstallHasNothingToFallBackTo() throws Exception {
        try {
            Horizon.adopt(root, fresh, null, blocks("horizon-prepare"));
            fail();
        } catch (Horizon.Blocked e) {
            assertTrue(e.sac);
        }
    }

    @Test
    public void otherErrorsAreNotHidden() throws Exception {
        try {
            Horizon.adopt(root, fresh, have, exe -> {
                throw new IOException("exit 3");
            });
            fail();
        } catch (IOException e) {
            assertEquals("exit 3", e.getMessage());
        }
        assertNull(Horizon.BlockMark.read(root, () -> true));
    }

    @Test
    public void allowedBuildBecomesCurrentAndClearsTheMark() throws Exception {
        Horizon.BlockMark.write(root, false, true);
        assertEquals("nightly-2026-12-23", Horizon.adopt(root, fresh, have, exe -> api()).version);
        assertEquals(NEW, Horizon.installedIn(root).sha256);
        assertTrue("попередня лишається", have.dir.isDirectory());
        assertNull(Horizon.BlockMark.read(root, () -> true));
    }

    @Test
    public void gameMarkGoesAwayWhenWindowsLetsTheGameStart() {
        Horizon.BlockMark.write(root, true, true);
        assertTrue(Horizon.BlockMark.read(root, () -> true).game);
        assertNull("Smart App Control вимкнули", Horizon.BlockMark.read(root, () -> false));
        Horizon.BlockMark.started(root);
        assertNull(Horizon.BlockMark.read(root, () -> true));
        // політика адміністратора від Smart App Control не залежить
        Horizon.BlockMark.write(root, true, false);
        assertNotNull(Horizon.BlockMark.read(root, () -> false));
    }

    /** Повністю розпакована збірка: з нею можна працювати без завантаження. */
    private Horizon.Build ready(Horizon.Build b) throws IOException {
        write(new File(b.dir, Horizon.COMPLETE), b.sha256);
        return b;
    }

    @Test
    public void blockedCurrentBuildGivesWayToAnotherOneOnDisk() throws Exception {
        ready(fresh);
        Horizon.Build b = Horizon.otherAllowed(root, have, exe -> api());
        assertEquals(NEW, b.sha256);
        assertEquals("nightly-2026-12-23", b.version);
        assertEquals(NEW, Horizon.installedIn(root).sha256);
        assertTrue("заблокована лишається: Windows може змінити рішення", have.dir.isDirectory());
    }

    @Test
    public void noOtherBuildToStart() throws Exception {
        assertNull("нова розпакована не повністю", Horizon.otherAllowed(root, have, exe -> api()));
        ready(fresh);
        assertNull("нова теж заблокована", Horizon.otherAllowed(root, have, blocks("horizon-client")));
        assertEquals(OLD, Horizon.installedIn(root).sha256);
        assertEquals("nightly-2026-12-20", Horizon.installedIn(root).version);
    }

    @Test
    public void otherMinecraftVersionIsNotTaken() throws Exception {
        ready(fresh);
        write(new File(root, "minecraft.txt"), "26.4");
        assertNull("світи назад не конвертуються", Horizon.otherAllowed(root, have, exe -> api()));
        assertEquals(OLD, Horizon.installedIn(root).sha256);
    }
}
