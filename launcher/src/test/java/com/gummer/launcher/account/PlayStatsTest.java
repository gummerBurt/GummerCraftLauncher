/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.account;

import com.gummer.launcher.util.PlayTime;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.persistence.Persistence;
import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

/** 29.12.2026: час у збірках належить акаунту, а не лаунчеру. */
public class PlayStatsTest {

    @Rule
    public final TemporaryFolder tmp = new TemporaryFolder();

    private Instance build(String title, long sec) throws Exception {
        File dir = tmp.newFolder();
        Instance i = Persistence.load(new File(dir, "instance.json"), Instance.class);
        i.setDir(dir);
        i.setName(dir.getName());
        i.setTitle(title);
        i.setInstalled(true);
        i.setPlaySeconds(sec);
        Persistence.commit(i);
        return i;
    }

    private static Instance disk(Instance i) {
        return Persistence.load(new File(i.getDir(), "instance.json"), Instance.class);
    }

    @Test
    public void oldTimeGoesToTheFirstAccountAndOthersStartFromZero() throws Exception {
        Instance i = build("Проба", 360_000);
        assertEquals("без входу видно все", 360_000, PlayTime.of(i, ""));
        PlayTime.claim(i, "Vemchik");
        PlayTime.claim(i, "Other"); // пізніше: вже чуже
        assertEquals("vemchik", disk(i).getPlayOwner());
        assertEquals(360_000, PlayTime.of(i, "VEMCHIK"));
        assertEquals(0, PlayTime.of(i, "Other"));

        PlayTime.add(i, 7_200_000, "Other");
        PlayTime.add(i, 3_600_000, "Vemchik");
        PlayTime.add(i, 1_800_000, ""); // грали без входу: господарю збірки
        assertEquals(7200, PlayTime.of(i, "other"));
        assertEquals(360_000 + 3600 + 1800, PlayTime.of(i, "Vemchik"));
        assertEquals("ПК загалом", 360_000 + 7200 + 3600 + 1800, PlayTime.of(i, ""));
        assertEquals("усе на диску", 7200, PlayTime.of(disk(i), "Other"));
    }

    @Test
    public void newBuildBelongsToWhoPlayedFirst() throws Exception {
        Instance i = build("Нова", 0);
        PlayTime.add(i, 600_000, "Other");
        PlayTime.add(i, 300_000, "Vemchik");
        assertEquals(600, PlayTime.of(i, "Other"));
        assertEquals(300, PlayTime.of(i, "Vemchik"));
    }

    /** Оновлення застало в лаунчері другий акаунт, а сервер уже знає цю збірку за першим. */
    @Test
    public void serverKnowsWhoseTimeItWas() throws Exception {
        Instance i = build("Проба", 360_000);
        String id = PlayTime.id(i);
        Map<String, Instance> byId = new HashMap<String, Instance>();
        byId.put(id, i);
        PlayTime.claim(i, "Other");
        PlayStats.apply("Other", byId, Collections.<PlayStats.Row>emptyList(), Collections.singletonList(id));
        assertEquals("чужого не дістав", 0, PlayTime.of(i, "Other"));
        PlayTime.add(i, 600_000, "Other");
        assertEquals(600, PlayTime.of(i, "Other"));
        PlayStats.apply("Other", byId, Collections.singletonList(new PlayStats.Row(id, "own", "Проба", "", 600)), Collections.<String>emptyList());
        assertEquals("своя ж відповідь господарем не робить", 600, PlayTime.of(i, "Other"));

        PlayStats.apply("Vemchik", byId, Collections.singletonList(new PlayStats.Row(id, "own", "Проба", "", 360_000)), Collections.<String>emptyList());
        assertEquals(360_000, PlayTime.of(i, "Vemchik"));
        assertEquals(600, PlayTime.of(i, "Other"));
        assertEquals(360_600, i.getPlaySeconds());
    }

    @Test
    public void catchesUpWithTheServer() throws Exception {
        Instance i = build("Проба", 100);
        String id = PlayTime.id(i);
        PlayTime.claim(i, "Vemchik");
        PlayStats.apply("Vemchik", Collections.singletonMap(id, i), Collections.singletonList(new PlayStats.Row(id, "own", "Проба", "", 5000)), Collections.<String>emptyList());
        assertEquals(5000, PlayTime.of(i, "Vemchik"));
        PlayStats.apply("Vemchik", Collections.singletonMap(id, i), Collections.singletonList(new PlayStats.Row(id, "own", "Проба", "", 5000)), Collections.<String>emptyList());
        assertEquals("вдруге не додається", 5000, PlayTime.of(i, "Vemchik"));
    }

    @Test
    public void reinstalledBuildKeepsItsTime() throws Exception {
        Instance big = build("Проба", 3000), small = build("Проба", 60), other = build("Інша", 60);
        for (Instance i : Arrays.asList(big, small, other)) {
            PlayTime.id(i);
            PlayTime.claim(i, "Vemchik");
        }
        List<Instance> in = Arrays.asList(small, big, other);
        List<PlayStats.Row> rows = Arrays.asList(new PlayStats.Row(big.getPlayId(), "gc", "Проба", "", 3000),
                new PlayStats.Row("00000000000000aa", "gc", "ПРОБА", "mr:AAAAAAAA", 7000), new PlayStats.Row("00000000000000bb", "own", "Видалена", "", 90_000));
        Map<String, Long> away = PlayStats.elsewhere(in, "Vemchik", rows);
        assertEquals("лише одній з двох однакових", Collections.singletonMap(big.getPlayId(), 7000L), away);

        List<PlayStats.Build> all = PlayStats.builds(in, "Vemchik", rows);
        assertEquals(3, all.size());
        assertEquals("Видалена", all.get(0).title);
        assertNull(all.get(0).instance);
        assertEquals(10_060, all.get(1).sec);
        assertEquals(big, all.get(1).instance);
        assertTrue("інший акаунт цього не бачить", PlayStats.builds(in, "Other", Collections.<PlayStats.Row>emptyList()).isEmpty());
    }

    @Test
    public void timeMovesWithTheBuild() throws Exception {
        Instance from = build("Проба", 1000), to = build("Проба", 1000), copy = build("Копія", 0);
        PlayTime.claim(from, "Vemchik");
        PlayTime.add(from, 60_000, "Other");
        to.setPlaySeconds(from.getPlaySeconds());
        PlayTime.moved(from, to);
        assertEquals(60, PlayTime.of(to, "Other"));
        assertEquals(1000, PlayTime.of(to, "Vemchik"));
        PlayTime.moved(null, copy);
        assertNull(copy.getPlayOwner());
        assertNull(copy.getPlayBy());
    }
}
