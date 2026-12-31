package com.gummer.launcher.lan;

import org.junit.After;
import org.junit.Test;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.InputStream;
import java.lang.instrument.ClassFileTransformer;
import java.lang.reflect.Constructor;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.Collections;

import static org.junit.Assert.*;

/**
 * 31.12.2026: «Продовжити останній світ» на Forge 1.20.6 - 1.21.5: події Forge мають бути ввімкнені до входу у світ.
 * Справжній агент з ресурсів лаунчера, гра підставна ({@code net.minecraft}, {@code net.minecraftforge} у тестах).
 */
public class ForgeWorldTest {

    private static final String KEY = "gummer.lan.hook", QUICK = "net.minecraft.client.quickplay.QuickPlay";
    private final Object before = System.getProperties().get(KEY);

    @After
    public void back() {
        if (before == null) System.getProperties().remove(KEY);
        else System.getProperties().put(KEY, before);
    }

    @Test
    public void eventsAreOnBeforeTheWorld() throws Exception {
        assertEquals(Arrays.asList("events on", "world Probe"), new Game("world=1", true).play(false));
    }

    @Test
    public void brokenModsKeepTheWorldClosed() throws Exception {
        assertEquals(Collections.emptyList(), new Game("world=1", true).play(true));
    }

    @Test
    public void otherLoadersOpenTheWorldAsBefore() throws Exception {
        assertEquals(Collections.singletonList("world Probe"), new Game("world=1", false).play(false));
    }

    @Test
    public void withoutTheFlagTheGameIsNotTouched() throws Exception {
        Game g = new Game("join=1", true);
        assertEquals(Collections.singletonList("world Probe"), g.play(false));
        assertFalse(g.changed);
    }

    /** Гра, класи якої проходять через агента, як у справжній. */
    private static final class Game extends ClassLoader {
        private final ClassFileTransformer agent;
        private final boolean forge;
        boolean changed;

        Game(String args, boolean forge) throws Exception {
            super(ForgeWorldTest.class.getClassLoader());
            this.forge = forge;
            File jar = File.createTempFile("gc-agent", ".jar");
            jar.deleteOnExit();
            try (InputStream in = LanAgent.class.getResourceAsStream(LanAgent.RESOURCE)) {
                assertNotNull("агента немає в ресурсах", in);
                Files.copy(in, jar.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            ClassLoader l = new URLClassLoader(new URL[]{jar.toURI().toURL()}, null);
            Class<?> config = l.loadClass("com.gummer.lanagent.Hook$Config"), hook = l.loadClass("com.gummer.lanagent.Hook");
            Method parse = config.getDeclaredMethod("parse", String.class);
            parse.setAccessible(true);
            Object cfg = parse.invoke(null, args);
            Constructor<?> h = hook.getDeclaredConstructor(config);
            h.setAccessible(true);
            Object k = h.newInstance(cfg);
            System.getProperties().put(KEY, k);
            Constructor<?> t = l.loadClass("com.gummer.lanagent.Agent$Transformer").getDeclaredConstructor(config, hook);
            t.setAccessible(true);
            agent = (ClassFileTransformer) t.newInstance(cfg, k);
        }

        @Override
        protected Class<?> loadClass(String name, boolean resolve) throws ClassNotFoundException {
            if (!name.startsWith("net.minecraft")) return super.loadClass(name, resolve);
            if (!forge && name.startsWith("net.minecraftforge.")) throw new ClassNotFoundException(name);
            Class<?> c = findLoadedClass(name);
            if (c != null) return c;
            String file = name.replace('.', '/');
            try (InputStream in = getParent().getResourceAsStream(file + ".class")) {
                ByteArrayOutputStream o = new ByteArrayOutputStream();
                byte[] b = new byte[8192];
                for (int n; (n = in.read(b)) > 0; ) o.write(b, 0, n);
                byte[] raw = o.toByteArray(), out = agent.transform(this, file, null, null, raw);
                if (out != null) changed = true;
                return defineClass(name, out == null ? raw : out, 0, (out == null ? raw : out).length);
            } catch (Exception e) {
                throw new ClassNotFoundException(name, e);
            }
        }

        Object play(boolean broken) throws Exception {
            if (broken) loadClass("net.minecraftforge.client.loading.ClientModLoader").getMethod("fail").invoke(null);
            Class<?> game = loadClass("net.minecraft.client.Minecraft"), data = loadClass("net.minecraft.client.main.GameConfig$QuickPlayData");
            loadClass(QUICK).getMethod("connect", game, data, Object.class).invoke(null, game.newInstance(), data.newInstance(), null);
            return game.getField("STEPS").get(null);
        }
    }
}
