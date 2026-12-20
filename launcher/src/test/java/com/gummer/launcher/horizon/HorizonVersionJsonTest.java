/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.horizon;

import com.skcraft.launcher.util.Environment;
import org.junit.Before;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

/** Mojang перевипустив JSON версії, якого збірка Horizon ще не знає (14.12.2026, 26.3). Без мережі. */
public class HorizonVersionJsonTest {

    private static final String PACKAGES = "https://piston-meta.mojang.com/v1/packages/";
    private static final byte[] JAR = "library".getBytes(StandardCharsets.UTF_8);

    @Rule
    public TemporaryFolder tmp = new TemporaryFolder();

    private final Map<String, byte[]> web = new HashMap<String, byte[]>();
    private final List<String> asked = new ArrayList<String>();
    private final HorizonVersionJson.Fetch fetch = url -> {
        asked.add(url);
        byte[] b = web.get(url);
        if (b == null) throw new FileNotFoundException(url);
        return b;
    };

    private final byte[] first = json("index-1", "lib-1");
    private final byte[] second = json("index-2", "lib-1");
    private final byte[] third = json("index-3", "lib-2");
    private File cache;

    @Before
    public void setUp() throws IOException {
        cache = new File(tmp.getRoot(), "version-json");
        for (byte[] b : Arrays.asList(first, second, third)) web.put(url(b), b);
    }

    @Test
    public void knownFileIsUsedAsIs() throws Exception {
        File current = current(second);
        assertEquals(current, pick(current, lock(first, second, third)));
        assertTrue(asked.isEmpty());
    }

    @Test
    public void unknownFileIsReplacedByTheNewestKnown() throws Exception {
        File got = pick(current(json("index-4", "lib-2")), lock(first, second, third));
        assertArrayEquals(third, Files.readAllBytes(got.toPath()));
        assertEquals(Collections.singletonList(url(third)), asked);
        // удруге з диска
        pick(current(json("index-4", "lib-2")), lock(first, second, third));
        assertEquals(1, asked.size());
    }

    @Test
    public void knownFileWithTheSameLibrariesIsPreferred() throws Exception {
        File got = pick(current(json("index-4", "lib-1")), lock(first, second, third));
        assertArrayEquals(second, Files.readAllBytes(got.toPath()));
    }

    @Test
    public void otherLibrariesFallBackToTheNewestAndAreDownloaded() throws Exception {
        File got = pick(current(json("index-4", "lib-3")), lock(first, second, third));
        assertArrayEquals(third, Files.readAllBytes(got.toPath()));
        web.put("https://libraries.minecraft.net/lib-2.jar", JAR);
        File libs = new File(tmp.getRoot(), "libraries");
        HorizonVersionJson.libraries(got, libs, Environment.getInstance(), fetch);
        assertArrayEquals(JAR, Files.readAllBytes(new File(libs, "lib-2.jar").toPath()));
    }

    @Test
    public void onlyPinnedHashInTheLock() throws Exception {
        File got = pick(current(json("index-4", "lib-1")), lock(first));
        assertArrayEquals(first, Files.readAllBytes(got.toPath()));
    }

    @Test
    public void wrongContentIsRefused() throws Exception {
        web.put(url(third), "{}".getBytes(StandardCharsets.UTF_8));
        File got = pick(current(json("index-4", "lib-2")), lock(first, second, third));
        assertArrayEquals(second, Files.readAllBytes(got.toPath()));
    }

    @Test
    public void damagedCacheIsDownloadedAgain() throws Exception {
        cache.mkdirs();
        Files.write(new File(cache, HorizonVersionJson.sha1(third) + ".json").toPath(), new byte[]{1});
        File got = pick(current(json("index-4", "lib-2")), lock(first, second, third));
        assertArrayEquals(third, Files.readAllBytes(got.toPath()));
    }

    @Test
    public void nothingDownloadedIsAnError() throws Exception {
        web.clear();
        try {
            pick(current(json("index-4", "lib-1")), lock(first, second, third));
            fail("must not pass an unknown file to horizon-prepare");
        } catch (IOException expected) {
            assertEquals(3, asked.size());
        }
    }

    @Test
    public void buildWithoutTheListDecidesItself() throws Exception {
        File current = current(json("index-4", "lib-1"));
        assertEquals(current, pick(current, new File(tmp.getRoot(), "no-such-lock.json")));
    }

    private File pick(File current, File lock) throws Exception {
        return HorizonVersionJson.pick(current, lock, cache, "26.3", fetch);
    }

    private File current(byte[] body) throws IOException {
        File f = new File(tmp.getRoot(), "mojang-version.json");
        Files.write(f.toPath(), body);
        return f;
    }

    /** research-lock.json: перший хеш закріплений, решта прийняті, нові в кінці. */
    private File lock(byte[] pinned, byte[]... accepted) throws IOException {
        StringBuilder sb = new StringBuilder("{\"minecraft\":{\"manifest_sha1\":\"" + HorizonVersionJson.sha1(pinned) + "\"");
        if (accepted.length > 0) {
            sb.append(",\"accepted_manifest_sha1\":[");
            for (int i = 0; i < accepted.length; i++) {
                sb.append(i > 0 ? "," : "").append('"').append(HorizonVersionJson.sha1(accepted[i])).append('"');
            }
            sb.append(']');
        }
        File f = new File(tmp.getRoot(), "research-lock.json");
        Files.write(f.toPath(), sb.append("}}").toString().getBytes(StandardCharsets.UTF_8));
        return f;
    }

    private static String url(byte[] body) {
        return PACKAGES + HorizonVersionJson.sha1(body) + "/26.3.json";
    }

    private static byte[] json(String index, String lib) {
        return ("{\"id\":\"26.3\",\"assetIndex\":{\"id\":\"34\",\"sha1\":\"" + index + "\"},\"libraries\":[{\"name\":\"a.b:" + lib
                + ":1\",\"downloads\":{\"artifact\":{\"path\":\"" + lib + ".jar\",\"url\":\"https://libraries.minecraft.net/" + lib
                + ".jar\",\"sha1\":\"" + HorizonVersionJson.sha1(JAR) + "\",\"size\":7}}}]}").getBytes(StandardCharsets.UTF_8);
    }

    /** 15.12.2026 (тікет #441): інтернет зник на кілька секунд. */
    @Test
    public void retriesWhenConnectionDrops() throws Exception {
        int[] calls = {0};
        HorizonVersionJson.Fetch f = HorizonVersionJson.retrying(url -> {
            if (++calls[0] < 3) throw new java.net.UnknownHostException("piston-meta.mojang.com");
            return new byte[]{7};
        }, 1, 1);
        org.junit.Assert.assertEquals(7, f.get("x")[0]);
        org.junit.Assert.assertEquals(3, calls[0]);
        calls[0] = -10;
        try {
            f.get("x");
            org.junit.Assert.fail();
        } catch (java.net.UnknownHostException e) {
            org.junit.Assert.assertEquals(-9, calls[0]); // паузи вже витрачено
        }
    }
}
