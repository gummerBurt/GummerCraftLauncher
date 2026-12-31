/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.lanagent;

import java.lang.instrument.ClassFileTransformer;
import java.lang.instrument.Instrumentation;
import java.security.ProtectionDomain;
import java.util.List;

/**
 * Java-агент «Гри з другом» (29.11.2026). Лаунчер GummerCraft додає його до гри ({@code -javaagent:...=параметри})
 * лише тоді, коли він потрібен. Параметри через кому:
 * <ul>
 * <li>{@code autolan=1}: щойно гравець з'явився в одиночному світі, світ відкривається для мережі, як кнопкою
 *     «Відкрити для мережі» (режим гри і чити як у світі, порт вільний). Лише з цим параметром: звичайні запуски
 *     світів не відкривають.</li>
 * <li>{@code admit=1}: хост пускає в LAN-світ гравця, якого сервери Mojang не підтвердили (локальний акаунт), з
 *     офлайн-UUID ({@code OfflinePlayer:нік}); ліцензійних перевіряє як раніше; гравця з ніком {@code host} без
 *     підтвердження не пускає.</li>
 * <li>{@code join=1}: гравець з локальним акаунтом не обриває вхід у LAN-світ друга, коли сервери Mojang відмовили на
 *     {@code joinServer}.</li>
 * <li>{@code host=нік}: нік того, хто запустив гру.</li>
 * <li>{@code standby=1} (29.11.2026): світ закритий, поки лаунчер не попросить: файл {@code gummer-lan-control.txt} у
 *     теці гри з рядками {@code open} (відкрити світ для мережі зараз) і {@code admit=нік1,нік2} (кого пускати без
 *     підтвердження Mojang). Так «Пустити» у відповідь на «Попроситись у гру» працює посеред гри.</li>
 * <li>{@code skins=1} (07.12.2026): гравець без скіна отримує скін GummerCraft ({@link Skins}); {@code dayz=1}: якщо
 *     скіна GummerCraft немає, скін StalDayZ.</li>
 * <li>{@code net=1} (27.12.2026): відкритий світ отримує адресу в інтернеті без мода у збірці ({@link Net}); без цього
 *     параметра лише тоді, коли лаунчер попросив (рядок {@code net} у файлі керування).</li>
 * <li>{@code wire=1} (26.12.2026): гра одразу заходить на сервер (автовхід). Мережа гри ще «холодна», і в версіях до
 *     1.20.1 вимкнення читання з'єднання могло спрацювати після ввімкнення: гра нічого не отримувала і через 30 с
 *     писала «Час вичерпано» ({@link Hook#onWire}).</li>
 * <li>{@code hold=с} (27.12.2026): гра гостя стартує ще до того, як друг відкрив світ. Вхід за умовною адресою
 *     {@link Hook#HOLD_HOST}:{@link Hook#HOLD_PORT} чекає до {@code с} секунд, доки лаунчер напише рядок {@code join=адреса}
 *     у файл керування, і тоді йде за справжньою адресою ({@link Hook#onHold}).</li>
 * <li>{@code world=1} (31.12.2026): гра на Forge одразу відкриває світ гравця («Продовжити останній світ»): перед входом
 *     вмикаються події Forge, бо в частині версій він сам робить це запізно ({@link ForgeStart}).</li>
 * </ul>
 *
 * <p>Де і що міняється, шукається не за іменами класів гри (вони зашифровані і різні в кожній версії), а за тим, що
 * однакове всюди: authlib ({@code com.mojang.authlib}, імена відкриті) і рядки в коді гри (повідомлення в лозі).
 * Якщо щось не знайшлось чи пішло не так, агент нічого не робить і гра працює як без нього.</p>
 */
public final class Agent {

    static final String KEY = "gummer.lan.hook";

    static final String[] MOVED = {"moved too quickly!"};
    /** Рядок у методі інтегрованого сервера, що відкриває світ для мережі (різні версії гри). */
    static final String[] LAN_LOG = {"Started serving on", "Published LAN server on port", "Started on {}", "Started on "};

    /** Потік, у якому гра заходить на сервер: в усіх версіях окремий {@code Thread} з цим рядком і методом {@code run}. */
    static final String CONNECT = "Couldn't connect to server";

    /**
     * 28.12.2026: Essential, від якого відкрита збірка з модом на NeoForge не пускала друга: мод шле свої дані кожному,
     * хто зайшов, навіть якщо в друга мода немає або він старіший, гра відповідає винятком і викидає друга
     * («Недійсні дані гравця»). Див. {@link Hook#essential}.
     */
    static final String ESSENTIAL = "gg/essential/sps/packets/SpsNet";

    /** Клас з'єднання гри: єдиний, що вмикає читання сокета через налаштування каналу Netty. */
    static final String READ = "setAutoRead";

    private Agent() {
    }

    public static void premain(String args, Instrumentation inst) {
        try {
            Hook.Config cfg = Hook.Config.parse(args);
            // 29.11.2026: агент підключено двічі (свої аргументи JVM гравця, проба): другий лише додає свої прапорці до
            // першого, інакше другий Hook затирав би перший у System.getProperties() і обгортки кликали б не той
            Object was = System.getProperties().get(KEY);
            if (was instanceof Hook) {
                ((Hook) was).merge(cfg);
                return;
            }
            Hook hook = new Hook(cfg);
            System.getProperties().put(KEY, hook);
            inst.addTransformer(new Transformer(cfg, hook));
            Hook.log("agent on: " + cfg);
        } catch (Throwable t) {
            // агент ніколи не має зупиняти гру
            try {
                System.out.println("[GummerLAN] agent failed to start: " + t);
            } catch (Throwable ignored) {
                // нічого
            }
        }
    }

    static final class Transformer implements ClassFileTransformer {
        private final Hook.Config cfg;
        private final Hook hook;
        private final byte[][] moved, lan, read, connect;
        private volatile boolean failedOnce;

        Transformer(Hook.Config cfg, Hook hook) {
            this.cfg = cfg;
            this.hook = hook;
            this.moved = bytes(MOVED);
            this.lan = bytes(LAN_LOG);
            this.read = bytes(new String[]{READ});
            this.connect = bytes(new String[]{CONNECT});
        }

        private static byte[][] bytes(String[] s) {
            byte[][] out = new byte[s.length][];
            for (int i = 0; i < s.length; i++) out[i] = ClassEdit.Mutf8.ascii(s[i]);
            return out;
        }

        @Override
        public byte[] transform(ClassLoader loader, String className, Class<?> redefined, ProtectionDomain pd, byte[] b) {
            if (className == null || b == null) return null;
            try {
                if (className.startsWith("com/mojang/authlib/")) {
                    return (cfg.admit || cfg.join || cfg.standby || cfg.skins) ? authlib(b) : null;
                }
                if (className.equals(ForgeMark.CLASS) || className.equals(ForgeMark.DETAILS)) return forgeMark(b);
                if (className.equals(ForgeStart.QUICK_PLAY)) return cfg.world ? quickPlay(b) : null;
                if (className.equals(ESSENTIAL)) return cfg.autolan || cfg.standby || cfg.net ? essential(b) : null;
                if (!(cfg.autolan || cfg.standby || cfg.wire || cfg.net || cfg.hold > 0) || skip(className)) return null;
                if ((cfg.hold > 0 || cfg.wire) && any(b, connect)) {
                    byte[] out = hold(b);
                    if (out != null) return out;
                }
                if (cfg.wire && any(b, read)) return wire(b);
                if (!(cfg.autolan || cfg.standby || cfg.net)) return null;
                boolean hasMoved = (cfg.autolan || cfg.standby) && any(b, moved), hasLan = any(b, lan);
                if (!hasMoved && !hasLan) return null;
                return game(b, hasMoved, hasLan);
            } catch (Throwable t) {
                if (!failedOnce) {
                    failedOnce = true;
                    Hook.log("could not inspect " + className + ": " + t);
                }
                return null;
            }
        }

        private static boolean skip(String n) {
            return n.startsWith("java/") || n.startsWith("javax/") || n.startsWith("jdk/") || n.startsWith("sun/")
                    || n.startsWith("com/sun/") || n.startsWith("org/lwjgl/") || n.startsWith("io/netty/")
                    || n.startsWith("com/google/") || n.startsWith("it/unimi/") || n.startsWith("org/apache/")
                    || n.startsWith("com/fasterxml/") || n.startsWith("org/slf4j/") || n.startsWith("org/objectweb/")
                    || n.startsWith("com/gummer/lanagent/");
        }

        private byte[] authlib(byte[] b) {
            ClassEdit c = new ClassEdit(b);
            if ((c.access & ClassEdit.ACC_INTERFACE) != 0) return null;
            int n = 0;
            StringBuilder what = new StringBuilder();
            for (ClassEdit.Method m : new java.util.ArrayList<ClassEdit.Method>(c.methods)) {
                String name = c.name(m), desc = c.desc(m);
                if ((m.access & (ClassEdit.ACC_STATIC | ClassEdit.ACC_ABSTRACT | ClassEdit.ACC_NATIVE)) != 0) continue;
                if (c.attr(m, "Code") == null) continue;
                String ret = ClassEdit.returns(desc);
                // 07.12.2026: скіни (Skins): до 1.20.1 getTextures(GameProfile, boolean), з 1.20.2 getPackedTextures і unpackTextures
                if (cfg.skins && c.className().endsWith("SessionService")) {
                    String tag = null;
                    if (name.equals("getTextures") && desc.startsWith("(Lcom/mojang/authlib/GameProfile;Z)") && ret.equals("Ljava/util/Map;")) tag = "tex";
                    else if (name.equals("getPackedTextures") && desc.equals("(Lcom/mojang/authlib/GameProfile;)Lcom/mojang/authlib/properties/Property;")) tag = "packed";
                    else if (name.equals("unpackTextures") && desc.startsWith("(Lcom/mojang/authlib/properties/Property;)L")) tag = "unpack";
                    if (tag != null) {
                        c.wrap(m, "gummerlan$" + name + "$" + n++, KEY, tag, false);
                        what.append(' ').append(name).append(desc);
                        continue;
                    }
                }
                if (!refsOnly(desc)) continue;
                if (name.equals("joinServer") && ret.equals("V") && cfg.join) {
                    c.wrap(m, "gummerlan$joinServer$" + n++, KEY, "join", false);
                    what.append(" joinServer").append(desc);
                } else if (name.equals("hasJoinedServer") && ret.startsWith("L") && (cfg.admit || cfg.standby)) {
                    c.wrap(m, "gummerlan$hasJoinedServer$" + n++, KEY, "has", false);
                    what.append(" hasJoinedServer").append(desc);
                }
            }
            if (n == 0) return null;
            Hook.log("patched " + c.className() + ":" + what);
            return c.toBytes();
        }

        /** Відправка даних Essential другові: {@code send(гравець, дані)}, нічого не повертає. */
        private static byte[] essential(byte[] b) {
            ClassEdit c = new ClassEdit(b);
            int n = 0;
            for (ClassEdit.Method m : new java.util.ArrayList<ClassEdit.Method>(c.methods)) {
                if ((m.access & (ClassEdit.ACC_STATIC | ClassEdit.ACC_ABSTRACT | ClassEdit.ACC_NATIVE)) != 0) continue;
                String desc = c.desc(m);
                if (!c.name(m).equals("send") || !ClassEdit.returns(desc).equals("V") || !refsOnly(desc)) continue;
                c.wrap(m, "gummerlan$send$" + n++, KEY, "essential", false);
            }
            if (n == 0) return null;
            Hook.log("watching what Essential sends to friends");
            return c.toBytes();
        }

        /** Мітка Forge в адресі, за якою заходять: {@link ForgeMark}. */
        private static byte[] forgeMark(byte[] b) {
            ClassEdit c = new ClassEdit(b);
            int n = 0;
            for (ClassEdit.Method m : new java.util.ArrayList<ClassEdit.Method>(c.methods)) {
                String name = c.name(m), desc = c.desc(m);
                boolean still = (m.access & ClassEdit.ACC_STATIC) != 0;
                if (still && name.equals(ForgeMark.SENDS) && desc.equals("(Ljava/lang/String;)Ljava/lang/String;")) {
                    c.wrap(m, "gummerlan$" + name, KEY, "marksent", false);
                    n++;
                } else if (!still && name.equals(ForgeMark.READS) && desc.equals("(Ljava/lang/String;)V")) {
                    c.wrap(m, "gummerlan$" + name, KEY, "markread", false);
                    n++;
                } else if (!still && name.equals(ForgeMark.SENDS_NOW) && desc.equals("()Ljava/lang/String;")) {
                    c.wrap(m, "gummerlan$" + name, KEY, "marksent", false);
                    n++;
                } else if (still && name.equals(ForgeMark.READS_NOW) && ClassEdit.params(desc).size() == 1 && refsOnly(desc)) {
                    c.wrap(m, "gummerlan$" + name, KEY, "markreadnow", false);
                    n++;
                }
            }
            if (n > 0) Hook.log("address for the relay: " + n + " of 2 in " + c.className());
            return n == 0 ? null : c.toBytes();
        }

        /**
         * Вхід у світ одразу після завантаження гри: {@code connect(Minecraft, QuickPlayData, ...)}, статичний. За формою, а
         * не за іменем: до 1.20.6 методи на Forge мають імена SRG.
         */
        private static byte[] quickPlay(byte[] b) {
            ClassEdit c = new ClassEdit(b);
            for (ClassEdit.Method m : new java.util.ArrayList<ClassEdit.Method>(c.methods)) {
                String desc = c.desc(m);
                if ((m.access & ClassEdit.ACC_STATIC) == 0 || !ClassEdit.returns(desc).equals("V") || !refsOnly(desc)) continue;
                if (!desc.startsWith("(Lnet/minecraft/client/Minecraft;") || !desc.contains("$QuickPlayData;")) continue;
                c.wrap(m, "gummerlan$quickPlay", KEY, "world", false);
                Hook.log("watching the way into the world");
                return c.toBytes();
            }
            return null;
        }

        /** Обгортка навколо {@code run()} потоку входу: спершу {@link Hook#onHold}, далі гра як завжди. */
        private byte[] hold(byte[] b) {
            ClassEdit c = new ClassEdit(b);
            for (ClassEdit.Method m : new java.util.ArrayList<ClassEdit.Method>(c.methods)) {
                if ((m.access & (ClassEdit.ACC_STATIC | ClassEdit.ACC_ABSTRACT | ClassEdit.ACC_NATIVE)) != 0) continue;
                if (!c.name(m).equals("run") || !c.desc(m).equals("()V")) continue;
                c.wrap(m, "gummerlan$connect", KEY, "hold", true);
                Hook.log("watching the way to a server in " + c.className());
                return c.toBytes();
            }
            return null;
        }

        /** Метод зміни стану з'єднання: один параметр (стан), нічого не повертає, вмикає читання. */
        private byte[] wire(byte[] b) {
            ClassEdit c = new ClassEdit(b);
            int n = 0;
            for (ClassEdit.Method m : new java.util.ArrayList<ClassEdit.Method>(c.methods)) {
                if ((m.access & (ClassEdit.ACC_STATIC | ClassEdit.ACC_ABSTRACT | ClassEdit.ACC_NATIVE)) != 0) continue;
                String desc = c.desc(m);
                List<String> ps = ClassEdit.params(desc);
                if (!ClassEdit.returns(desc).equals("V") || ps.size() != 1) continue;
                String p = ps.get(0);
                if (!p.startsWith("L") || p.startsWith("Ljava/") || p.startsWith("Lio/netty/") || !c.codeCalls(m, READ)) continue;
                c.wrap(m, "gummerlan$wire$" + n++, KEY, "wire", true);
            }
            if (n == 0) return null;
            Hook.log("watching the connection in " + c.className());
            return c.toBytes();
        }

        private byte[] game(byte[] b, boolean hasMoved, boolean hasLan) {
            ClassEdit c = new ClassEdit(b);
            boolean changed = false;
            if (hasLan) {
                for (String s : LAN_LOG) {
                    List<Integer> idx = c.stringsContaining(s);
                    if (idx.isEmpty()) continue;
                    for (ClassEdit.Method m : new java.util.ArrayList<ClassEdit.Method>(c.methods)) {
                        if ((m.access & ClassEdit.ACC_STATIC) != 0 || !c.codeLoads(m, idx)) continue;
                        String desc = c.desc(m);
                        if (!publishShape(desc)) continue;
                        if (hook.lanMethodFound(c.className().replace('/', '.'), c.name(m), desc) && Net.available()) {
                            c.wrap(m, "gummerlan$publish", KEY, "lan", false);
                            changed = true;
                        }
                    }
                    break;
                }
            }
            if (hasMoved) {
                List<Integer> idx = new java.util.ArrayList<Integer>();
                for (String s : MOVED) idx.addAll(c.stringsContaining(s));
                int n = 0;
                for (ClassEdit.Method m : new java.util.ArrayList<ClassEdit.Method>(c.methods)) {
                    if ((m.access & (ClassEdit.ACC_STATIC | ClassEdit.ACC_ABSTRACT | ClassEdit.ACC_NATIVE)) != 0) continue;
                    String desc = c.desc(m);
                    if (!ClassEdit.returns(desc).equals("V") || ClassEdit.params(desc).isEmpty()) continue;
                    if (!c.codeLoads(m, idx)) continue;
                    c.wrap(m, "gummerlan$moved$" + n++, KEY, "move", true);
                    changed = true;
                }
                if (changed) Hook.log("watching player movement in " + c.className());
            }
            return changed ? c.toBytes() : null;
        }

        /** Відкриття світу: лише параметри enum / boolean / int і результат boolean чи рядок (порт). */
        private static boolean publishShape(String desc) {
            String ret = ClassEdit.returns(desc);
            if (!ret.equals("Z") && !ret.equals("Ljava/lang/String;")) return false;
            List<String> ps = ClassEdit.params(desc);
            if (ps.isEmpty() || ps.size() > 3) return false;
            for (String p : ps) {
                if (!p.equals("Z") && !p.equals("I") && !(p.startsWith("L") && !p.startsWith("Ljava/"))) return false;
            }
            return true;
        }

        private static boolean refsOnly(String desc) {
            for (String p : ClassEdit.params(desc)) if (!p.startsWith("L") && !p.startsWith("[")) return false;
            return true;
        }

        private static boolean any(byte[] hay, byte[][] needles) {
            for (byte[] n : needles) if (indexOf(hay, n) >= 0) return true;
            return false;
        }

        static int indexOf(byte[] hay, byte[] n) {
            byte first = n[0];
            int max = hay.length - n.length;
            outer:
            for (int i = 0; i <= max; i++) {
                if (hay[i] != first) continue;
                for (int k = 1; k < n.length; k++) if (hay[i + k] != n[k]) continue outer;
                return i;
            }
            return -1;
        }
    }
}
