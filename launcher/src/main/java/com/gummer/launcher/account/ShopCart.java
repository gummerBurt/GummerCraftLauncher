/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.account;

import com.gummer.launcher.prefs.LauncherPrefs;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 23.12.2026 (гаммер: «з цінами згоден, роби крамничку. Купівлю наразі здійснюємо написанням в техпідтримку»): кошик
 * «Крамнички» і рахунок. Кошик живе в налаштуваннях лаунчера окремо для кожного ніка; ціни завжди з сервера.
 *
 * <p>Набір: рухома рамка, рухомий фон, шапка (будь-яка) і колір (ніку чи повідомлень). Зібрався в кошику, знижка рахується
 * одразу; дві повні четвірки це два набори. Набори з назвою: {@link Cosmetics.Kit}. Викликати лише з потоку інтерфейсу.</p>
 */
public final class ShopCart {

    /** Меценат на місяць у кошику поряд з предметами. */
    public static final String PATRON = "patron";
    /** Частини набору. */
    public static final String[] PARTS = {"frame", "bg", "hat", "color"};

    private final String key;
    private final List<String> ids = new ArrayList<String>();

    public ShopCart(String nick) {
        key = "shop.cart." + nick.toLowerCase(Locale.ROOT);
        for (String s : LauncherPrefs.getString(key, "").split(",")) if (!s.isEmpty() && !ids.contains(s)) ids.add(s);
    }

    public List<String> ids() {
        return Collections.unmodifiableList(ids);
    }

    public boolean has(String id) {
        return ids.contains(id);
    }

    public boolean isEmpty() {
        return ids.isEmpty();
    }

    public void add(String id) {
        if (ids.contains(id)) return;
        ids.add(id);
        save();
    }

    public void remove(String id) {
        if (ids.remove(id)) save();
    }

    public void clear() {
        ids.clear();
        save();
    }

    private void save() {
        LauncherPrefs.set(key, String.join(",", ids));
    }

    /** Прибрати те, чого вже не купити: видане, зняте з продажу, невідоме. Повертає, чи щось прибрано. */
    public boolean clean(Cosmetics.Mine m) {
        boolean gone = ids.removeIf(id -> PATRON.equals(id) ? m.patronPrice <= 0 || m.patronForever() : !sold(find(m, id)));
        if (gone) save();
        return gone;
    }

    /** Чи можна купити предмет цьому гравцю. */
    public static boolean sold(Cosmetics.Item i) {
        return i != null && i.sale && i.price > 0 && !i.forever();
    }

    public static Cosmetics.Item find(Cosmetics.Mine m, String id) {
        for (Cosmetics.Item i : m.items) if (i.id.equals(id)) return i;
        return null;
    }

    /** Предмети кошика за порядком додавання (без мецената). */
    public List<Cosmetics.Item> items(Cosmetics.Mine m) {
        List<Cosmetics.Item> l = new ArrayList<Cosmetics.Item>();
        for (String id : ids) {
            Cosmetics.Item i = find(m, id);
            if (i != null) l.add(i);
        }
        return l;
    }

    /** Яка це частина набору, або null: у набір не входить. */
    public static String part(Cosmetics.Item i) {
        switch (i.slot) {
            case Cosmetics.FRAME:
                return i.id.startsWith("fr_") ? "frame" : null;
            case Cosmetics.BG:
                return i.id.startsWith("bg_") ? "bg" : null;
            case Cosmetics.HAT:
                return "hat";
            case Cosmetics.NICK:
            case Cosmetics.BUBBLE:
                return "color";
            default:
                return null;
        }
    }

    /** Рахунок. */
    public static final class Sum {
        /** Без знижки, знижка, до сплати, скільки повних наборів. */
        public final int full, off, total, sets;

        Sum(int full, int off, int sets) {
            this.full = full;
            this.off = off;
            this.sets = sets;
            total = full - off;
        }
    }

    /** Порахувати: у набір ідуть найдорожчі з кожної частини, щоб гравцю вийшло дешевше. */
    public static Sum sum(Collection<Cosmetics.Item> items, boolean patron, int patronPrice, int setPrice) {
        return sum(items, patron, patronPrice, setPrice, Collections.<Cosmetics.Kit>emptyList());
    }

    /** {@code kits}: набори з назвою. Вони рахуються першими, і їхні прикраси у звичайний набір уже не йдуть: дві знижки на одне не складаються. */
    public static Sum sum(Collection<Cosmetics.Item> items, boolean patron, int patronPrice, int setPrice, List<Cosmetics.Kit> kits) {
        int full = patron ? patronPrice : 0, off = 0, sets = 0;
        List<Cosmetics.Item> free = new ArrayList<Cosmetics.Item>(items);
        for (Cosmetics.Kit k : kits) {
            int s = whole(free, k);
            if (s == 0) continue;
            free.removeIf(i -> k.items.contains(i.id));
            full += s;
            off += s - k.price;
        }
        Map<String, List<Integer>> parts = new LinkedHashMap<String, List<Integer>>();
        for (String p : PARTS) parts.put(p, new ArrayList<Integer>());
        for (Cosmetics.Item i : free) {
            full += i.price;
            String p = part(i);
            if (p != null) parts.get(p).add(i.price);
        }
        for (List<Integer> l : parts.values()) l.sort(Collections.<Integer>reverseOrder());
        while (setPrice > 0) {
            int s = 0;
            boolean whole = true;
            for (List<Integer> l : parts.values()) {
                if (l.size() <= sets) whole = false;
                else s += l.get(sets);
            }
            if (!whole || s <= setPrice) break;
            off += s - setPrice;
            sets++;
        }
        return new Sum(full, off, sets);
    }

    public Sum sum(Cosmetics.Mine m) {
        return sum(items(m), has(PATRON), m.patronPrice, m.setPrice, m.kits);
    }

    /** Скільки прикраси набору коштують окремо, якщо тут він увесь і разом дешевше; інакше 0. */
    private static int whole(List<Cosmetics.Item> items, Cosmetics.Kit k) {
        int s = 0, n = 0;
        for (Cosmetics.Item i : items) {
            if (!k.items.contains(i.id)) continue;
            s += i.price;
            n++;
        }
        return k.price > 0 && n > 0 && n == k.items.size() && s > k.price ? s : 0;
    }

    /** Що з набору ще можна купити. */
    public static List<Cosmetics.Item> left(Cosmetics.Mine m, Cosmetics.Kit k) {
        List<Cosmetics.Item> l = new ArrayList<Cosmetics.Item>();
        for (String id : k.items) if (sold(find(m, id))) l.add(find(m, id));
        return l;
    }

    /** Набір, у який входить прикраса і який цей гравець ще може купити цілим; null: немає. */
    public static Cosmetics.Kit kit(Cosmetics.Mine m, String id) {
        for (Cosmetics.Kit k : m.kits) if (k.price > 0 && k.items.contains(id) && left(m, k).size() == k.items.size()) return k;
        return null;
    }

    /** Що зі звичайного набору вже в кошику: частина -> предмет (перший доданий). Прикраси набору з назвою сюди не рахуються. */
    public Map<String, Cosmetics.Item> parts(Cosmetics.Mine m) {
        Map<String, Cosmetics.Item> out = new LinkedHashMap<String, Cosmetics.Item>();
        List<Cosmetics.Item> l = items(m);
        for (Cosmetics.Kit k : m.kits) if (whole(l, k) > 0) l.removeIf(i -> k.items.contains(i.id));
        for (Cosmetics.Item i : l) {
            String p = part(i);
            if (p != null && !out.containsKey(p)) out.put(p, i);
        }
        return out;
    }
}
