package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.Test;

import java.util.Base64;
import java.util.Random;

import static org.junit.Assert.*;

/** 22.12.2026: хмара: запис вміщається в межу сервера, чужий чи зіпсований вміст нічого не ламає. */
public class CloudTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    private static ObjectNode data(int builds, int mods) {
        Random rnd = new Random(7);
        ObjectNode d = MAPPER.createObjectNode().put("v", 1);
        ArrayNode l = d.putArray("builds");
        for (int i = 0; i < builds; i++) {
            ObjectNode b = l.addObject().put("k", "own").put("t", "Збірка " + i).put("mc", "1.21.1").put("l", "fabric-loader").put("lv", "0.16.9").put("n", mods);
            ArrayNode m = b.putArray("m");
            for (int j = 0; j < mods; j++) {
                byte[] sha = new byte[20];
                rnd.nextBytes(sha);
                m.addArray().add("mod-" + j + ".jar").add(Base64.getEncoder().withoutPadding().encodeToString(sha)).add(String.valueOf(rnd.nextInt(Integer.MAX_VALUE)));
            }
        }
        return d;
    }

    @Test
    public void smallComesBackTheSame() throws Exception {
        ObjectNode d = data(3, 5);
        assertEquals(d.toString(), String.valueOf(Cloud.unsqueeze(Base64.getEncoder().encodeToString(Cloud.squeeze(d)))));
        Cloud.Build b = new Cloud.Build(d.path("builds").path(0));
        assertEquals(5, b.files.size());
        assertFalse(b.cut());
        assertEquals("fabric", b.loaderName());
        assertTrue(b.files.get(0)[1].matches("[0-9a-f]{40}"));
    }

    /** Завеликий запис втрачає списки модів старіших збірок, а самі збірки залишаються. */
    @Test
    public void bigFitsTheLimit() throws Exception {
        byte[] z = Cloud.squeeze(data(Cloud.BUILDS, 400));
        assertTrue("байтів " + z.length, z.length <= Cloud.BYTES);
        JsonNode d = Cloud.unsqueeze(Base64.getEncoder().encodeToString(z));
        assertEquals(Cloud.BUILDS, d.path("builds").size());
        assertFalse(new Cloud.Build(d.path("builds").path(0)).cut());
        assertTrue(new Cloud.Build(d.path("builds").path(Cloud.BUILDS - 1)).cut());
    }

    @Test
    public void badDataIsIgnored() throws Exception {
        assertNull(Cloud.unsqueeze("***"));
        assertNull(Cloud.unsqueeze(""));
        assertNull(Cloud.unsqueeze(Base64.getEncoder().encodeToString(new byte[]{1, 2, 3})));
        String sha = Base64.getEncoder().withoutPadding().encodeToString(new byte[20]);
        ObjectNode b = MAPPER.createObjectNode().put("k", "own").put("n", 4);
        ArrayNode m = b.putArray("m");
        for (String name : new String[]{"../evil.jar", "a\\b.jar", "run.exe", "ok mod+1.2.jar"}) m.addArray().add(name).add(sha).add("1");
        m.addArray().add("short.jar").add("AAAA").add("1");
        m.addArray().add("print.jar").add(sha).add("abc");
        Cloud.Build x = new Cloud.Build(b);
        assertEquals(1, x.files.size());
        assertEquals("ok mod+1.2.jar", x.files.get(0)[0]);
    }
}
