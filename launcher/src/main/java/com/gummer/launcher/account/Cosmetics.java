/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.fasterxml.jackson.databind.JsonNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * 22.12.2026 (гаммер: «хочу ... підготувати все технічно до цього всього», про донат лаунчера): прикраси гравця, дії
 * {@code cos_*} у {@code launcherCosmetics.php}. Для гравців вимкнено на сервері: доки там немає {@code open}, сервер
 * прикрас ні в кого не віддає, і лаунчер нічого зайвого не показує. Приміряти може лише творець.
 *
 * <p>Прикраси їдуть разом зі значками рядками {@code c:<місце>:<назва>}. Аватарка знає лише нік, тож те, що сервер
 * сказав про гравця, запам'ятовується тут за ніком ({@link #learn}). Невідому назву лаунчер просто не малює.</p>
 */
public final class Cosmetics {

    public static final String FRAME = "frame", HAT = "hat", BG = "bg", NICK = "nick", BUBBLE = "bubble", CAPE = "cape";
    public static final String[] SLOTS = {FRAME, HAT, BG, NICK, BUBBLE, CAPE};

    /** Предмет гардероба. */
    public static final class Item {
        public final String id, slot, tier;
        /** Можна вдягнути. */
        public final boolean own;
        /** 22.12.2026: ціна назавжди в гривнях, 0: сервер її не назвав. */
        public final int price;
        /** 24.12.2026: ціна без знижки; знижки немає: те саме, що {@link #price}. */
        public final int full;
        /** 23.12.2026, «Крамничка»: видано саме цей предмет (у творця і мецената {@link #own} true, а це ні). */
        public final boolean got;
        /** До коли видано (с), 0: назавжди або не видано. */
        public final long until;
        /** Продається. */
        public final boolean sale;

        /**
         * 25.12.2026: прикраса лише для цих ніків (малими). Приходить творцю, щоб «Видати донат» показував її тільки в них;
         * звичайна прикраса: порожньо.
         */
        public final List<String> only;

        /** Чи можна видати її цьому гравцю. */
        public boolean fits(String nick) {
            return only.isEmpty() || only.contains(nick.toLowerCase(java.util.Locale.ROOT));
        }

        /** Уже мій назавжди: купувати нічого. */
        public boolean forever() {
            return got && until == 0;
        }

        Item(JsonNode n) {
            id = n.path("id").asText("");
            slot = n.path("slot").asText("");
            tier = n.path("tier").asText("");
            own = n.path("own").asBoolean(false);
            price = Math.max(0, n.path("price").asInt(0));
            full = Math.max(price, n.path("full").asInt(0));
            got = n.path("got").asBoolean(own);
            until = Math.max(0, n.path("until").asLong(0));
            sale = n.path("sale").asBoolean(true);
            List<String> o = new ArrayList<String>();
            for (JsonNode x : n.path("only")) o.add(x.asText("").toLowerCase(java.util.Locale.ROOT));
            only = Collections.unmodifiableList(o);
        }
    }

    /** 28.12.2026: набір з назвою («Магія поза сервером»): певні прикраси разом дешевше, ніж окремо. */
    public static final class Kit {
        public final String id;
        /** За все разом, грн. */
        public final int price;
        public final List<String> items;

        Kit(JsonNode n) {
            id = n.path("id").asText("");
            price = Math.max(0, n.path("price").asInt(0));
            List<String> l = new ArrayList<String>();
            for (JsonNode x : n.path("items")) l.add(x.asText(""));
            items = Collections.unmodifiableList(l);
        }
    }

    /** Мій гардероб. */
    public static final class Mine {
        /** Набори з назвою; старий сервер: порожньо. */
        public final List<Kit> kits;
        /** Магазин відкрито для всіх (інакше бачать лише тестери). */
        public final boolean open;
        /** З якого часу я меценат (с), 0: ні. */
        public final long patron;
        public final List<Item> items;
        /** Місце -> назва вдягнутого. */
        public final Map<String, String> on;
        /** 22.12.2026: «Меценат» на місяць і набір (рухомі рамка і фон, шапка, колір) у гривнях; 0: не продається. */
        public final int patronPrice, setPrice;
        /** 23.12.2026: до коли я меценат (с), 0: назавжди, не меценат або сервер старий. */
        public final long patronUntil;
        /** 24.12.2026: на мене чекає різдвяний подарунок. */
        public final boolean gift;
        /** 24.12.2026: знижка на все, % (0: немає), і до якого часу (с); ціни вже зі знижкою, повні окремо. */
        public final int off, patronFull, setFull;
        public final long offUntil;

        /** Знижка діє зараз. Скінчилась, а сервер ще не перепитали: ні. */
        public boolean onSale() {
            return off > 0 && offUntil * 1000 > System.currentTimeMillis();
        }

        public boolean patronForever() {
            return patron > 0 && patronUntil == 0;
        }

        Mine(JsonNode n) {
            patronUntil = Math.max(0, n.path("patron_until").asLong(0));
            gift = n.path("gift").asBoolean(false);
            patronPrice = Math.max(0, n.path("price_patron").asInt(0));
            setPrice = Math.max(0, n.path("price_set").asInt(0));
            off = Math.max(0, Math.min(99, n.path("sale_off").asInt(0)));
            offUntil = Math.max(0, n.path("sale_until").asLong(0));
            patronFull = Math.max(patronPrice, n.path("full_patron").asInt(0));
            setFull = Math.max(setPrice, n.path("full_set").asInt(0));
            open = n.path("open").asBoolean(false);
            patron = n.path("patron").asLong(0);
            List<Item> l = new ArrayList<Item>();
            for (JsonNode x : n.path("items")) l.add(new Item(x));
            l.sort((a, b) -> Boolean.compare(fresh(b.id), fresh(a.id))); // решта в порядку сервера
            items = Collections.unmodifiableList(l);
            List<Kit> k = new ArrayList<Kit>();
            for (JsonNode x : n.path("sets")) k.add(new Kit(x));
            kits = Collections.unmodifiableList(k);
            Map<String, String> m = new LinkedHashMap<String, String>();
            for (String s : SLOTS) if (n.path("on").hasNonNull(s)) m.put(s, n.path("on").path(s).asText(""));
            on = Collections.unmodifiableMap(m);
        }
    }

    /** 28.12.2026 (гаммер: «нові додані прикраси став у списку прикрас першими»): додане останнім. Нові прикраси: замінити перелік. */
    private static final java.util.Set<String> FRESH = new java.util.HashSet<String>(java.util.Arrays.asList("fr_magic", "ht_sage", "wd_castle", "cp_owl"));

    public static boolean fresh(String id) {
        return FRESH.contains(id);
    }

    /** 22.12.2026: що видано гравцю (відповідь творцю). */
    public static final class Given {
        /** Усі предмети гардероба (у творця вони всі є). */
        public final List<Item> items;
        /** Предмет чи {@code patron} -> до коли (с), 0: назавжди. */
        public final Map<String, Long> until;

        Given(List<Item> items, JsonNode n) {
            this.items = items;
            Map<String, Long> m = new LinkedHashMap<String, Long>();
            for (JsonNode x : n.path("own")) m.put(x.path("id").asText(""), x.path("until").asLong(0));
            until = Collections.unmodifiableMap(m);
        }
    }

    /** Спільна ціль: скільки зібрано з потрібного. */
    public static final class Goal {
        public final String title, cur, url;
        public final double have, need;

        Goal(JsonNode n) {
            title = n.path("title").asText("");
            cur = n.path("cur").asText("");
            url = n.path("url").asText("");
            have = Math.max(0, n.path("have").asDouble(0));
            need = Math.max(1, n.path("need").asDouble(1));
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Goal && ((Goal) o).title.equals(title) && ((Goal) o).have == have && ((Goal) o).need == need && ((Goal) o).url.equals(url);
        }

        @Override
        public int hashCode() {
            return title.hashCode();
        }
    }

    private static final Map<String, Map<String, String>> SEEN = new ConcurrentHashMap<String, Map<String, String>>();
    private static final List<Runnable> LISTENERS = new CopyOnWriteArrayList<Runnable>();
    private static volatile Mine mine;
    private static volatile String mineFor = "";
    private static volatile Goal goal;

    private Cosmetics() {
    }

    /** Мої прикраси чи ціль змінились (з будь-якого потоку). */
    public static void addListener(Runnable r) {
        LISTENERS.add(r);
    }

    private static String key(String nick) {
        return nick == null ? "" : nick.toLowerCase(Locale.ROOT);
    }

    /**
     * Значки гравця з відповіді сервера: запам'ятати прикраси за ніком. Повертає ті самі значки, а для мене в закритому
     * режимі ще й мої прикраси (сервер їх тоді не віддає нікому).
     */
    static List<String> learn(String nick, List<String> badges) {
        String k = key(nick);
        if (k.isEmpty()) return badges;
        Mine m = mineFor.equals(k) ? mine : null;
        if (m != null && !m.open && !m.on.isEmpty()) {
            badges = new ArrayList<String>(badges);
            for (Map.Entry<String, String> e : m.on.entrySet()) badges.add("c:" + e.getKey() + ":" + e.getValue());
        }
        Map<String, String> w = parse(badges);
        Map<String, String> was = w.isEmpty() ? SEEN.remove(k) : SEEN.put(k, w);
        if (!w.equals(was == null ? Collections.<String, String>emptyMap() : was)) LOOKS.incrementAndGet();
        return badges;
    }

    private static final java.util.concurrent.atomic.AtomicInteger LOOKS = new java.util.concurrent.atomic.AtomicInteger();

    /** Інше число: чиясь прикраса змінилась, і намальоване з ними варто оновити. */
    public static int looks() {
        return LOOKS.get();
    }

    private static Map<String, String> parse(List<String> badges) {
        Map<String, String> out = Collections.emptyMap();
        for (String b : badges) {
            if (!b.startsWith("c:")) continue;
            int i = b.indexOf(':', 2);
            if (i < 0) continue;
            if (out.isEmpty()) out = new LinkedHashMap<String, String>();
            out.put(b.substring(2, i), b.substring(i + 1));
        }
        return out;
    }

    /*
     * 22.12.2026 (гаммер: «дати "приміряти", коли гравець обиратиме, як в його профілі це виглядатиме»): приміряне бачу лише я
     * і лише доки відкрито «Прикраси»: сервер про нього не знає.
     */
    private static volatile Map<String, String> trial = Collections.emptyMap();

    /** Місце -> приміряний предмет. */
    public static Map<String, String> trial() {
        return trial;
    }

    /** Приміряти на себе ({@code item} null: зняти приміряне з цього місця; {@code slot} null: зняти все). */
    public static void tryOn(String slot, String item) {
        Map<String, String> m = new LinkedHashMap<String, String>(trial);
        if (slot == null) m.clear();
        else if (item == null) m.remove(slot);
        else m.put(slot, item);
        if (m.equals(trial)) return;
        trial = Collections.unmodifiableMap(m);
        changed();
    }

    /** Що в гравця на місці {@code slot}, або null. */
    public static String of(String nick, String slot) {
        String t = trial.isEmpty() ? null : trial.get(slot);
        if (t != null && mineFor.equals(key(nick))) return t;
        Map<String, String> w = SEEN.isEmpty() ? null : SEEN.get(key(nick));
        if (w == null) { // 24.12.2026: про себе знаю і з гардеробу, хоч би сервер ще нічого зі значками не надіслав
            Mine m = mine;
            return m != null && mineFor.equals(key(nick)) ? m.on.get(slot) : null;
        }
        return w.get(slot);
    }

    /** Те саме з уже наявних значків. */
    public static String of(List<String> badges, String slot) {
        String p = "c:" + slot + ":";
        for (String b : badges) if (b.startsWith(p)) return b.substring(p.length());
        return null;
    }

    /** Мій гардероб з пам'яті; null: ще не питали або для мене закрито. */
    public static Mine mineNow() {
        ServerAccount.Login l = ServerAccount.saved();
        return l != null && mineFor.equals(key(l.nick)) ? mine : null;
    }

    /** Мій гардероб з сервера; null: закрито (гравець про нього і не знає) чи старий сервер. */
    public static Mine mine() throws IOException {
        try {
            return take(Friends.ask("cos_mine"));
        } catch (ServerAccount.AccountException e) {
            if ("cos_closed".equals(e.code) || "bad_request".equals(e.code)) return null;
            throw e;
        }
    }

    /** Вдягнути ({@code item} порожній: зняти). */
    public static Mine wear(String slot, String item) throws IOException {
        return take(Friends.ask("cos_wear", "slot", slot, "item", item == null ? "" : item));
    }

    /** 24.12.2026: відкрити різдвяний подарунок. Назва прикраси, яка випала; вона вже моя назавжди. */
    public static String openGift() throws IOException {
        JsonNode n = Friends.ask("cos_gift");
        String id = n.path("given").asText("");
        if (id.isEmpty()) throw new IOException("no gift in the answer");
        take(n);
        return id;
    }

    public static Given given(String nick) throws IOException {
        Mine m = mineNow();
        if (m == null) m = mine();
        if (m == null) throw new IOException("cosmetics are closed");
        return new Given(m.items, Friends.ask("cos_of", "nick", nick));
    }

    /** Видати чи забрати ({@code days} -1) предмети через кому; 0 днів: назавжди. */
    public static void grant(String nick, String items, int days) throws IOException {
        Friends.ask("cos_grant", "nick", nick, "item", items, "days", String.valueOf(days));
    }

    private static Mine take(JsonNode n) {
        ServerAccount.Login l = ServerAccount.saved();
        Mine m = new Mine(n);
        if (l == null) return m;
        String k = key(l.nick);
        mine = m;
        mineFor = k;
        if (m.on.isEmpty()) SEEN.remove(k);
        else SEEN.put(k, new LinkedHashMap<String, String>(m.on));
        changed();
        return m;
    }

    public static Goal goal() {
        return goal;
    }

    static void takeGoal(JsonNode n) {
        Goal now = n.isObject() ? new Goal(n) : null, was = goal;
        if (now == null ? was == null : now.equals(was)) return;
        goal = now;
        changed();
    }

    private static void changed() {
        LOOKS.incrementAndGet();
        for (Runnable r : LISTENERS) r.run();
    }
}
