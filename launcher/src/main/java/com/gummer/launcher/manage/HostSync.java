package com.gummer.launcher.manage;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.FriendPackCheck;
import com.gummer.launcher.modrinth.MrpackUpdate;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import java.util.logging.Logger;

/**
 * 26.12.2026 (гаммер: синхрон збірки і сервера з однією згодою, пункт 2 з 5): збірка власника і його сервер ГК хоста мають
 * однакові моди. Що саме змінилось і з якого боку, каже сервіс ({@code Sync} у gc-host): він пам'ятає останній збіг. Тут лише
 * список модів збірки і сама робота після згоди гравця.
 */
public final class HostSync {

    private static final Logger log = Logger.getLogger(HostSync.class.getName());
    private static final ObjectMapper MAPPER = new ObjectMapper();
    private static final String K_LATER = "myServer.later.";

    private HostSync() {
    }

    public static final class Mod {
        public final String sha, name, title;
        /** Сума мода, замість якого прийшов цей, або порожньо. */
        public final String old;
        /** Потрібен лише гравцям. */
        public final boolean client;

        Mod(JsonNode n) {
            sha = n.path("sha").asText();
            name = n.path("name").asText();
            title = n.path("title").asText(name);
            old = n.path("old").asText("");
            client = n.path("client").asBoolean();
        }
    }

    public static final class Diff {
        /** Додано у збірці, прибрано зі збірки, з'явилось на сервері, прибрано з сервера. */
        public final List<Mod> send, gone, take, drop;
        /** Скільки людей грає на сервері, чи він увімкнений. */
        public final int online;
        public final boolean on;
        /** Збірка мало схожа на сервер: гравець обрав для нього зовсім іншу, і різниця в ній ні про що не каже. */
        final boolean other;

        Diff(JsonNode n) {
            send = list(n.path("send"));
            gone = list(n.path("gone"));
            take = list(n.path("take"));
            drop = list(n.path("drop"));
            online = n.path("online").asInt();
            on = n.path("on").asBoolean();
            other = n.path("all").asInt() > 0 && n.path("same").asInt() * 2 < n.path("all").asInt();
        }

        private static List<Mod> list(JsonNode a) {
            List<Mod> l = new ArrayList<Mod>();
            for (JsonNode m : a) l.add(new Mod(m));
            return l;
        }

        /** Моди, які гравець прибрав у себе, а сервер з ними досі працює. */
        public boolean lost() {
            for (Mod m : gone) if (!m.client) return true;
            return false;
        }

        /** Без цих модів на сервер, найімовірніше, не зайти. */
        public boolean must() {
            return !take.isEmpty() || lost();
        }

        /** Самі лише прибрані клієнтські моди серверу байдужі, тому про них не питаємо. */
        public boolean empty() {
            return other || send.isEmpty() && take.isEmpty() && drop.isEmpty() && !lost();
        }

        /** Чи зміниться щось на сервері, а не лише у збірці друзів. */
        public boolean server(boolean cut) {
            for (Mod m : send) if (!m.client) return true;
            return cut && lost();
        }

        String mark() {
            TreeSet<String> s = new TreeSet<String>();
            for (Mod m : send) s.add("+" + m.sha);
            for (Mod m : drop) s.add("-" + m.sha);
            return s.size() + "." + Integer.toHexString(s.hashCode());
        }
    }

    /** Гравець вирішив залишити все як є: про ті самі зміни вдруге не питаємо. */
    public static void later(String server, Diff d) {
        LauncherPrefs.set(K_LATER + server, d.mark());
    }

    public static boolean isLater(String server, Diff d) {
        return !d.must() && d.mark().equals(LauncherPrefs.getString(K_LATER + server, ""));
    }

    private static List<File> mods(Instance instance) {
        return ServerMaker.mods(instance, InstanceCopies.minecraftVersionOf(instance));
    }

    /** Порівняти збірку з сервером. Перший раз читає всі моди, далі їхні суми вже відомі. Мережа: не з потоку вікна. */
    public static Diff look(Instance instance, String server) throws IOException {
        ObjectNode q = MAPPER.createObjectNode();
        ArrayNode a = q.putArray("mods");
        for (File f : mods(instance)) {
            ObjectNode m = a.addObject().put("name", f.getName()).put("sha", ModSides.sha1Cached(f)).put("size", f.length());
            String id = ModInfo.of(f).id;
            if (id != null) m.put("id", id);
        }
        return new Diff(ServerMaker.call("POST", "/api/servers/" + server + "/sync", q));
    }

    /** Те, на що погодився гравець: спершу сервер, бо він може відмовити, потім збірка. Повертає те, що сервер не взяв. */
    public static final class Work implements Callable<List<String[]>>, ProgressObservable {
        private final Launcher launcher;
        private final Instance instance;
        private final String server;
        private final Diff diff;
        private final boolean cut;
        private final Predicate<FriendPackCheck.Report> trust;
        private volatile String status = SharedLocale.tr("hostSync.stepSend");
        private volatile double progress = -1;
        private volatile MrpackUpdate update;

        /**
         * @param cut   прибрані моди: true прибрати і з сервера, false повернути у збірку
         * @param trust гравець погоджується на моди сервера, яких немає на сайтах; викликається з фонового потоку
         */
        public Work(Launcher launcher, Instance instance, String server, Diff diff, boolean cut, Predicate<FriendPackCheck.Report> trust) {
            this.launcher = launcher;
            this.instance = instance;
            this.server = server;
            this.diff = diff;
            this.cut = cut;
            this.trust = trust;
        }

        @Override
        public List<String[]> call() throws Exception {
            List<String[]> left = send();
            local();
            BuildDoctor.Badges.touched(instance);
            LauncherPrefs.set(K_LATER + server, "");
            return left;
        }

        private List<String[]> send() throws IOException {
            boolean away = cut && !diff.gone.isEmpty();
            if (diff.send.isEmpty() && !away) return Collections.emptyList();
            Map<String, File> files = new HashMap<String, File>();
            for (File f : mods(instance)) files.put(ModSides.sha1Cached(f), f);
            ObjectNode q = MAPPER.createObjectNode().put("action", "sync");
            ArrayNode a = q.putArray("mods"), old = q.putArray("old"), gone = q.putArray("cut");
            for (Mod m : diff.send) {
                File f = files.get(m.sha);
                if (f == null) throw new IOException("The mod is gone from the build: " + m.name);
                a.addObject().put("name", f.getName()).put("sha", m.sha).put("size", f.length());
                if (!m.old.isEmpty()) old.add(m.old);
            }
            if (away) for (Mod m : diff.gone) gone.add(m.sha);
            final ServerMaker.Job j = new ServerMaker.Job(instance.getName(), "", server);
            JsonNode n = ServerMaker.call("POST", j.url(), q);
            j.ref = n.path("ref").asText();
            List<String> need = new ArrayList<String>();
            long all = 0, done = 0;
            for (JsonNode s : n.path("need")) {
                if (!files.containsKey(s.asText())) throw new IOException("Unknown file requested: " + s.asText());
                need.add(s.asText());
            }
            ObjectNode cf = ServerMaker.curse(launcher, need, files);
            need = ServerMaker.left(j, need, cf);
            for (String sha : need) all += files.get(sha).length();
            j.listen(() -> {
                progress = j.pct / 100.0;
                if (!j.step.isEmpty()) status = j.step;
            });
            for (String sha : need) {
                ServerMaker.upload(j, sha, files.get(sha), done, all);
                done += files.get(sha).length();
            }
            ObjectNode go = MAPPER.createObjectNode().put("action", "go").put("ref", j.ref);
            if (cf.size() > 0) go.set("cf", cf);
            ServerMaker.call("POST", j.url(), go);
            j.state = ServerMaker.State.MAKING;
            ServerMaker.follow(j);
            if (j.state == ServerMaker.State.FAILED) throw new ServerMaker.Refused(502, j.error, null);
            log.info("Server " + server + ": sent " + diff.send.size() + " mods, removed " + gone.size() + ", refused " + j.left.size());
            return j.left;
        }

        private void local() throws Exception {
            status = SharedLocale.tr("hostSync.stepTake");
            progress = -1;
            // сервер міг додати бібліотеку, без якої надіслані моди не працюють, тому список беремо заново
            List<Mod> take = new ArrayList<Mod>(diff.send.isEmpty() ? diff.take : look(instance, server).take);
            if (!cut) for (Mod m : diff.gone) if (!m.client) take.add(m);
            Map<String, File> here = new HashMap<String, File>();
            for (File f : mods(instance)) here.put(ModSides.sha1Cached(f), f);
            Map<String, String> want = new LinkedHashMap<String, String>();
            Map<String, File> replace = new HashMap<String, File>();
            Map<String, InstanceMods.Mod> off = new HashMap<String, InstanceMods.Mod>();
            for (InstanceMods.Mod m : InstanceMods.list(instance)) if (!m.enabled) off.put(ModSides.sha1Cached(m.file), m);
            for (Mod m : take) {
                if (off.containsKey(m.sha)) InstanceMods.setEnabled(instance, off.get(m.sha), true);
                else {
                    want.put(m.name, m.sha);
                    if (here.containsKey(m.old)) replace.put(m.name, here.get(m.old));
                }
            }
            if (!want.isEmpty()) {
                String code = HostInvite.code(ServerMaker.call("GET", "/api/servers/" + server + "/invite", null).path("url").asText());
                if (code == null) throw new IOException("No invite code");
                MrpackUpdate u = new MrpackUpdate(launcher, instance);
                update = u;
                try {
                    u.take(code, want, replace, trust);
                } finally {
                    update = null;
                }
            }
            for (Mod d : diff.drop) for (InstanceMods.Mod m : InstanceMods.list(instance)) {
                if (m.enabled && d.sha.equals(ModSides.sha1Cached(m.file))) InstanceMods.setEnabled(instance, m, false);
            }
            // сервіс запам'ятовує, що тепер з обох боків однаково
            look(instance, server);
        }

        @Override
        public double getProgress() {
            MrpackUpdate u = update;
            return u != null ? u.getProgress() : progress;
        }

        @Override
        public String getStatus() {
            MrpackUpdate u = update;
            return u != null && u.getStatus() != null && !u.getStatus().isEmpty() ? u.getStatus() : status;
        }
    }
}
