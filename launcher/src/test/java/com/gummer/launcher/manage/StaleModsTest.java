package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;
import org.junit.Test;

import static org.junit.Assert.*;

/** 24.12.2026, тікет #626: які моди зроблено для іншої версії гри, хоча самі про це мовчать. */
public class StaleModsTest {
    private static final JsonNode NONE = MissingNode.getInstance();

    private static JsonNode page(String games) throws Exception {
        return new ObjectMapper().readTree("{\"game_versions\":" + games + "}");
    }

    @Test
    public void byModrinthPage() throws Exception {
        assertTrue(StaleMods.stale("mcwifipnp-2.1.4-26.3-fabric.jar", "2.1.4", "26.4.1", page("[\"26.3\"]")));
        assertFalse(StaleMods.stale("mcwifipnp-2.1.4-26.4-fabric.jar", "2.1.4", "26.4.1", page("[\"26.4\",\"26.4.1\"]")));
        // сторінка важливіша за назву файла
        assertFalse(StaleMods.stale("some-26.3.jar", "1.0", "26.4.1", page("[\"26.3\",\"26.4.1\"]")));
    }

    @Test
    public void byFileName() {
        assertTrue(StaleMods.stale("mcwifipnp-2.1.4-26.3-fabric.jar", "2.1.4", "26.4.1", NONE));
        assertTrue(StaleMods.stale("thing.jar", "1.4.0+26.2", "26.4.1", NONE));
        assertFalse(StaleMods.stale("Xaeros-26.4-1.47.5.jar", "1.47.5", "26.4.1", NONE));
        assertFalse(StaleMods.stale("spawnermod-1.3.1.jar", "1.3.1", "26.4.1", NONE));
        assertTrue(StaleMods.stale("create-1.20.1-0.5.1.jar", "0.5.1", "1.21.1", NONE));
        assertFalse(StaleMods.stale("jei-1.21.1-forge-19.2.jar", "19.2", "1.21.1", NONE));
        assertFalse(StaleMods.stale("somemod-1.10.2.jar", "1.10.2", "1.21.1", NONE));
        assertFalse(StaleMods.stale("AppleSkin.jar", null, "26.4.1", NONE));
    }
}
