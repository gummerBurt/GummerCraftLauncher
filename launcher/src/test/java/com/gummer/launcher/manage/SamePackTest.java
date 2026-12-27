package com.gummer.launcher.manage;

import com.gummer.launcher.account.BuildId;
import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.launcher.Instance;
import org.junit.After;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.junit.Assert.*;

/** 27.12.2026 (відгук у TikTok): збірка друга не качається, коли з моєю у його світ і так пускає. */
public class SamePackTest {

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();
    private final Map<String, String[]> known = new HashMap<String, String[]>();
    private SamePack.Facts was;

    @Before
    public void setUp() throws Exception {
        LauncherPrefs.init(tmp.newFolder());
        LauncherPrefs.set("friendPacks", "");
        was = SamePack.facts;
        SamePack.facts = (Collection<String> h) -> known;
    }

    @After
    public void tearDown() {
        SamePack.facts = was;
    }

    /** Файл мода: вміст різний, як і розмір. */
    private static byte[] mod(String name) {
        StringBuilder b = new StringBuilder(name);
        for (int i = 0; i < 100 + name.length() * 3; i++) b.append(name.charAt(i % name.length()));
        return b.toString().getBytes(StandardCharsets.UTF_8);
    }

    private static String sha(String name) throws Exception {
        return SamePack.sha1(new ByteArrayInputStream(mod(name)));
    }

    private Instance build(String mc, String loader, String... mods) throws Exception {
        File d = tmp.newFolder();
        Files.write(new File(d, "mrpack.json").toPath(),
                ("{\"name\":\"X\",\"mc\":\"" + mc + "\",\"loader\":\"" + loader + "\",\"loaderVersion\":\"0.16.10\"}").getBytes(StandardCharsets.UTF_8));
        File m = new File(d, "minecraft/mods");
        assertTrue(m.mkdirs());
        for (String n : mods) Files.write(new File(m, n + ".jar").toPath(), mod(n));
        Instance in = new Instance();
        in.setName("mrpack-" + d.getName());
        in.setTitle("X");
        in.setDir(d);
        in.setLocal(true);
        in.setInstalled(true);
        return in;
    }

    /** Файл збірки друга: перший мод лежить у самому файлі, решта посиланнями. */
    private File pack(String mc, String... mods) throws Exception {
        File f = tmp.newFile();
        StringBuilder b = new StringBuilder("{\"game\":\"minecraft\",\"dependencies\":{\"minecraft\":\"" + mc + "\",\"fabric-loader\":\"0.16.10\"},\"files\":[");
        for (int i = 1; i < mods.length; i++) {
            b.append(i > 1 ? "," : "").append("{\"path\":\"mods/").append(mods[i]).append("-friend.jar\",\"fileSize\":").append(mod(mods[i]).length)
                    .append(",\"hashes\":{\"sha1\":\"").append(sha(mods[i])).append("\"}}");
        }
        try (ZipOutputStream z = new ZipOutputStream(new FileOutputStream(f))) {
            z.putNextEntry(new ZipEntry("modrinth.index.json"));
            z.write(b.append("]}").toString().getBytes(StandardCharsets.UTF_8));
            z.closeEntry();
            z.putNextEntry(new ZipEntry("overrides/mods/" + mods[0] + ".jar"));
            z.write(mod(mods[0]));
            z.closeEntry();
        }
        return f;
    }

    private static final String[] MODS = {"create", "farmersdelight", "waystones", "lithostitched", "fabricapi", "balm"};

    private static String[] plus(String... more) {
        String[] r = Arrays.copyOf(MODS, MODS.length + more.length);
        System.arraycopy(more, 0, r, MODS.length, more.length);
        return r;
    }

    @Test
    public void sameModsUnderAnotherNumberAndNames() throws Exception {
        Instance mine = build("1.21.1", "fabric", MODS);
        assertSame(mine, SamePack.find(pack("1.21.1", MODS), Collections.singletonList(mine)));
        assertNull("інша версія гри", SamePack.find(pack("1.20.1", MODS), Collections.singletonList(mine)));
        assertNull("інший завантажувач", SamePack.find(pack("1.21.1", MODS), Collections.singletonList(build("1.21.1", "quilt", MODS))));
    }

    @Test
    public void clientModsDoNotMatter() throws Exception {
        known.put(sha("sodium"), new String[]{"CLIENT", "sodium"});
        known.put(sha("jade"), new String[]{"ANY", "jade"});
        known.put(sha("e4mc"), new String[]{"BOTH", "e4mc"});
        Instance mine = build("1.21.1", "fabric", plus("sodium"));
        assertSame(mine, SamePack.find(pack("1.21.1", plus("jade", "e4mc")), Collections.singletonList(mine)));
    }

    @Test
    public void contentModMatters() throws Exception {
        Instance mine = build("1.21.1", "fabric", MODS);
        assertNull("Modrinth не знає", SamePack.find(pack("1.21.1", plus("biomes")), Collections.singletonList(mine)));
        known.put(sha("biomes"), new String[]{"BOTH", "biomes"});
        assertNull(SamePack.find(pack("1.21.1", plus("biomes")), Collections.singletonList(mine)));
        known.put(sha("probe"), new String[]{"ANY", "theoneprobe"});
        assertNull("предмет у грі", SamePack.find(pack("1.21.1", plus("probe")), Collections.singletonList(mine)));
        assertNull("зайвий у мене", SamePack.find(pack("1.21.1", MODS), Collections.singletonList(build("1.21.1", "fabric", plus("biomes")))));
    }

    @Test
    public void packIdMatchesWithoutTheFile() throws Exception {
        Instance friend = build("1.21.1", "fabric", MODS), mine = build("1.21.1", "fabric", MODS), other = build("1.21.1", "fabric", plus("biomes"));
        String id = BuildId.packId(BuildId.ensure(friend.getDir()), BuildId.fingerprint(friend));
        assertSame(mine, BuildId.match(Arrays.asList(other, mine), id, "1.21.1", "fabric"));
        assertNull(BuildId.match(Arrays.asList(other, mine), id, "1.20.1", "fabric"));
        assertNull(BuildId.match(Arrays.asList(other, mine), id, "1.21.1", "quilt"));
        // звірена раніше збірка з іншим набором: доки мої моди ті самі
        FriendJoin.rememberSame(id, other);
        assertSame(other, BuildId.match(Collections.singletonList(other), id, "1.21.1", "fabric"));
        Files.write(new File(other.getDir(), "minecraft/mods/new.jar").toPath(), mod("new"));
        new File(other.getDir(), "minecraft/mods").setLastModified(System.currentTimeMillis() + 5000);
        assertNull(BuildId.match(Collections.singletonList(other), id, "1.21.1", "fabric"));
    }

    @Test
    public void emptyBuildsNeedKnownVersionAndLoader() throws Exception {
        Instance friend = build("1.21.1", "fabric"), mine = build("1.21.1", "fabric");
        String id = BuildId.packId(BuildId.ensure(friend.getDir()), BuildId.fingerprint(friend));
        assertSame(mine, BuildId.match(Collections.singletonList(mine), id, "1.21.1", "fabric"));
        assertNull(BuildId.match(Collections.singletonList(mine), id, "", "fabric"));
        assertNull(BuildId.match(Collections.singletonList(mine), id, "1.21.1", null));
    }

    @Test
    public void filesOnDiskAreFoundBySizeAndHash() throws Exception {
        File root = tmp.newFolder(), mods = new File(root, "a/minecraft/mods");
        assertTrue(mods.mkdirs());
        Files.write(new File(mods, "create.jar").toPath(), mod("create"));
        SamePack.OnDisk disk = new SamePack.OnDisk(root);
        assertArrayEquals(mod("create"), disk.get(mod("create").length, sha("create")));
        assertNull(disk.get(mod("create").length, sha("sodium")));
        assertNull(disk.get(0, sha("create")));
        assertNull(disk.get(mod("create").length, null));
    }
}
