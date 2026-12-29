/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.prefs.LauncherPrefs;

import javax.swing.*;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * Повідомлення в дорозі, як у Telegram.
 * <p>
 * 29.12.2026 (гаммер: «Після ентер нехай пвд одразу покажеться в чаті, а всі обробки серверні йдуть на фоні»): Enter
 * одразу ставить повідомлення в чат з годинником, поле вільне для наступного, а сервер відповідає у фоні. Черга в кожної
 * розмови своя, повідомлення йдуть по одному і в тому порядку, як їх писали. Повільний режим загального чату вона
 * перечікує сама. Не надіслалось: червона позначка, «Надіслати ще раз» чи «Видалити», а текст лишається і після
 * перезапуску лаунчера.
 * <p>
 * Усе, крім {@link Carrier#send}, лише в потоці вікна.
 */
final class Outbox {

    /** Надсилає одне повідомлення (мережа, у фоні) і повертає його номер на сервері, 0: сервер його не сказав. */
    interface Carrier {
        long send(Item i) throws IOException;
    }

    static final class Item {
        /** Від'ємний: справжні номери дає сервер. */
        final long id;
        final long at;
        final String text;
        /** Найновіше повідомлення розмови, коли писали це: старіше за нього вже точно не воно. */
        final long after;
        final File pic;
        int picW, picH;
        long reply;
        String replyNick = "", replyText = "";
        /** Картинку вже вивантажено (повтор не вивантажує її вдруге). */
        volatile String aid = "";
        /** Номер на сервері: надіслано, чекаємо, доки воно прийде разом з розмовою. */
        long sentAs;
        boolean sent;
        /** Не надіслалось: пояснення для гравця. */
        String failed;
        /** Зв'язок обірвався посеред надсилання: сервер міг його отримати. */
        private boolean unsure;
        /** Вже йшло на сервер: лише таке може виявитись одним зі справжніх. */
        private boolean tried;
        private final long born = System.nanoTime();

        Item(long id, long at, String text, long after, File pic) {
            this.id = id;
            this.at = at;
            this.text = text;
            this.after = after;
            this.pic = pic;
        }

        /** Годинник з'являється не одразу: зазвичай сервер відповідає швидше, ніж його встигають помітити. */
        boolean clock() {
            return !sent && failed == null && System.nanoTime() - born > CLOCK_MS * 1000000L;
        }
    }

    static final int CLOCK_MS = 350;
    private static final Map<String, Outbox> ALL = new HashMap<String, Outbox>();
    private static long ids;

    /** Черга розмови {@code key} мого акаунта. */
    static Outbox of(String key, Carrier c) {
        String k = ServerAccount.own("outbox." + key.toLowerCase(java.util.Locale.ROOT));
        Outbox o = ALL.get(k);
        if (o == null) ALL.put(k, o = new Outbox(k, ServerAccount.savedNick(), c));
        return o;
    }

    private final String pref, owner;
    private final Carrier carrier;
    private final List<Item> items = new ArrayList<Item>();
    private final List<Runnable> listeners = new ArrayList<Runnable>();
    private boolean busy;
    private Timer wait;
    private int version;

    Outbox(String pref, String owner, Carrier carrier) {
        this.pref = pref;
        this.owner = owner;
        this.carrier = carrier;
        load();
    }

    /** Показані повідомлення: від давніших до новіших. */
    List<Item> items() {
        return Collections.unmodifiableList(items);
    }

    /** Змінилось, що показувати. */
    int version() {
        return version;
    }

    void listen(Runnable r) {
        if (!listeners.contains(r)) listeners.add(r);
    }

    void unlisten(Runnable r) {
        listeners.remove(r);
    }

    private void changed() {
        version++;
        save();
        for (Runnable r : new ArrayList<Runnable>(listeners)) r.run();
    }

    /** Нове повідомлення; {@code after}: найновіше в розмові. Показ оновлює той, хто додав. */
    Item add(String text, long after, File pic) {
        Item i = new Item(--ids, Community.clock(), text, after, pic);
        if (pic != null) {
            Dimension d = ChatPics.size(pic);
            i.picW = d.width;
            i.picH = d.height;
        }
        items.add(i);
        version++;
        save();
        SwingUtilities.invokeLater(this::next); // той, хто додав, ще допише, на що це відповідь
        return i;
    }

    private void next() {
        if (busy || wait != null) return;
        Item to = null;
        for (Item i : items) if (!i.sent && i.failed == null) {
            to = i;
            break;
        }
        if (to == null) return;
        final Item i = to;
        busy = i.tried = true;
        CommunityDock.background(() -> {
            // поки чекало своєї черги, на цьому ПК увійшли в інший акаунт: від чужого імені не надсилати
            if (!owner.equalsIgnoreCase(ServerAccount.savedNick())) throw new ServerAccount.AccountException("token_invalid", 0, null);
            if (i.pic != null && i.aid.isEmpty()) i.aid = ChatPics.upload(i.pic);
            return carrier.send(i);
        }, id -> {
            busy = false;
            i.sent = true;
            i.sentAs = id;
            changed();
            next();
        }, ex -> {
            busy = false;
            failed(i, ex);
            next();
        });
    }

    private void failed(Item i, Throwable ex) {
        ServerAccount.AccountException ae = ex instanceof ServerAccount.AccountException ? (ServerAccount.AccountException) ex : null;
        String code = ae == null ? "" : ae.code;
        if ("chat_slow".equals(code) && ae.body != null) {
            // повільний режим: повідомлення чекає і піде саме
            wait = new Timer(Math.max(1, ae.body.path("wait").asInt(3)) * 1000 + 300, e -> {
                wait = null;
                next();
            });
            wait.setRepeats(false);
            wait.start();
            return;
        }
        if ("chat_repeat".equals(code) && i.unsure) { // перша спроба таки дійшла, обірвалась лише відповідь
            i.sent = true;
            changed();
            return;
        }
        if ("forum_att_gone".equals(code)) i.aid = "";
        i.unsure |= ae == null || "network".equals(code);
        i.failed = CommunityDock.errorText(ex);
        changed();
    }

    void retry(Item i) {
        if (i.failed == null || !items.contains(i)) return;
        i.failed = null;
        changed();
        next();
    }

    void drop(Item i) {
        if (items.remove(i)) changed();
    }

    /** Моє справжнє повідомлення в розмові. */
    static final class Real {
        final long id;
        final String text, img;

        Real(long id, String text, String img) {
            this.id = id;
            this.text = text;
            this.img = img;
        }
    }

    /** Справжні, яким уже знайшлась пара: два однакові «ок» поспіль це два різні повідомлення. */
    private final Set<Long> taken = new HashSet<Long>();

    /** Найдавніше, після чого можна шукати пару; {@link Long#MAX_VALUE}: нічого не в дорозі. */
    long since() {
        long s = Long.MAX_VALUE;
        for (Item i : items) s = Math.min(s, i.after);
        return s;
    }

    /**
     * Розмова оновилась. {@code mine}: мої справжні в ній, новіші за {@link #since}, від давніших; {@code newest}:
     * найновіше, що прийшло. Те, що вже видно справжнім, більше не показується двічі. true: щось прибрано.
     */
    boolean settle(List<Real> mine, long newest) {
        boolean any = false;
        for (Item i : new ArrayList<Item>(items)) {
            boolean here = i.sentAs > 0 && newest >= i.sentAs; // прийшло або його вже сховали
            for (Real r : mine) {
                if (taken.contains(r.id) || !same(i, r)) continue;
                taken.add(r.id);
                here = true;
                break;
            }
            if (here) any |= items.remove(i);
        }
        if (any) {
            version++;
            save();
        }
        return any;
    }

    /** Чи справжнє моє повідомлення це саме {@code i}. */
    private static boolean same(Item i, Real r) {
        final long id = r.id;
        final String text = r.text, img = r.img;
        if (i.sentAs > 0) return i.sentAs == id;
        if (!i.tried || id <= i.after) return false;
        if (i.pic != null) return !i.aid.isEmpty() && i.aid.equals(img);
        return img.isEmpty() && i.text.trim().equals(text.trim());
    }

    // ------------------------------------------------------------------ пам'ять

    private static final ObjectMapper JSON = new ObjectMapper();

    private void save() {
        ArrayNode a = JSON.createArrayNode();
        for (Item i : items) {
            if (i.sent) continue;
            ObjectNode n = a.addObject();
            n.put("text", i.text).put("at", i.at).put("after", i.after);
            if (i.pic != null) n.put("pic", i.pic.getAbsolutePath());
            if (i.reply > 0) n.put("reply", i.reply).put("rn", i.replyNick).put("rt", i.replyText);
        }
        String s = a.size() == 0 ? "" : a.toString();
        if (!s.equals(LauncherPrefs.getString(pref, ""))) LauncherPrefs.set(pref, s);
    }

    private void load() {
        String s = LauncherPrefs.getString(pref, "");
        if (s.isEmpty()) return;
        try {
            for (JsonNode n : JSON.readTree(s)) {
                String pic = n.path("pic").asText("");
                Item i = new Item(--ids, n.path("at").asLong(), n.path("text").asText(""), n.path("after").asLong(), pic.isEmpty() ? null : new File(pic));
                if (i.pic != null) {
                    if (!i.pic.isFile() && i.text.isEmpty()) continue;
                    Dimension d = ChatPics.size(i.pic);
                    i.picW = d.width;
                    i.picH = d.height;
                }
                i.reply = n.path("reply").asLong();
                i.replyNick = n.path("rn").asText("");
                i.replyText = n.path("rt").asText("");
                i.unsure = i.tried = true;
                i.failed = tr("chat.unsent.closed"); // лаунчер закрили раніше, ніж воно пішло: надсилати чи ні, вирішує гравець
                items.add(i);
            }
        } catch (IOException e) {
            LauncherPrefs.set(pref, "");
        }
    }

    // ------------------------------------------------------------------ позначка

    /** Меню повідомлення в дорозі: скопіювати, надіслати ще раз, видалити. */
    void menu(final Item i, Component at, int x, int y) {
        JPopupMenu m = DockUi.menu();
        if (i.failed != null) DockUi.item(m, FunIcon.Kind.SEND, tr("chat.unsent.retry"), () -> retry(i));
        if (!i.text.isEmpty()) DockUi.item(m, FunIcon.Kind.COPY, tr("community.menu.copy"), () -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(BuildShare.plain(i.text)), null));
        if (i.failed != null) DockUi.item(m, FunIcon.Kind.TRASH, tr("community.menu.delete"), () -> drop(i));
        if (m.getComponentCount() > 0) DockUi.showInside(m, at, x, y);
    }

    /** Права кнопка по всьому повідомленню, а по ненадісланому і ліва. */
    void hook(final Item i, Component c) {
        MouseAdapter a = new MouseAdapter() {
            @Override
            public void mouseReleased(MouseEvent e) {
                if (SwingUtilities.isRightMouseButton(e) || i.failed != null && SwingUtilities.isLeftMouseButton(e)) menu(i, e.getComponent(), e.getX(), e.getY());
            }
        };
        hook(c, a);
    }

    private static void hook(Component c, MouseAdapter a) {
        if (c instanceof AbstractButton) return;
        c.addMouseListener(a);
        if (c instanceof Container) for (Component x : ((Container) c).getComponents()) hook(x, a);
    }

    /** Годинник, а коли не надіслалось, червоний знак оклику. Місце займає завжди, тож нічого не зсуває. */
    static final class Mark implements Icon {
        private static final int S = 14;
        private final Item i;

        Mark(Item i) {
            this.i = i;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            if (i.failed == null && !i.clock()) return;
            Graphics2D g = DockUi.smooth(g0);
            if (i.failed != null) paintFailed(g, x, y, S);
            else paintClock(g, x + 1.5, y + 1.5, S - 3, LookTheme.palette().text3);
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return S;
        }

        @Override
        public int getIconHeight() {
            return S;
        }
    }

    static void paintFailed(Graphics2D g, double x, double y, double s) {
        g.setColor(LookTheme.palette().danger);
        g.fill(new java.awt.geom.Ellipse2D.Double(x, y, s, s));
        g.setColor(Color.WHITE);
        g.fill(new java.awt.geom.RoundRectangle2D.Double(x + s / 2 - 0.9, y + s * 0.22, 1.8, s * 0.34, 1.6, 1.6));
        g.fill(new java.awt.geom.Ellipse2D.Double(x + s / 2 - 1, y + s * 0.68, 2, 2));
    }

    static void paintClock(Graphics2D g, double x, double y, double s, Color c) {
        g.setColor(c);
        g.setStroke(new BasicStroke(1.3f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(new java.awt.geom.Ellipse2D.Double(x, y, s, s)); // edge-ok: лінія іконки, далеко від краю
        java.awt.geom.Path2D p = new java.awt.geom.Path2D.Double();
        p.moveTo(x + s / 2, y + s * 0.24);
        p.lineTo(x + s / 2, y + s / 2);
        p.lineTo(x + s * 0.7, y + s * 0.6);
        g.draw(p);
    }

    /** Позначка окремим написом: сама з'являється, коли минув час на швидку відповідь. */
    static JLabel mark(final Item i) {
        final JLabel l = new JLabel(new Mark(i));
        if (i.failed != null) {
            l.setToolTipText(i.failed);
            l.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        } else later(l);
        return l;
    }

    /** Перемалювати, коли прийде час годинника. */
    static void later(final Component c) {
        Timer t = new Timer(CLOCK_MS + 30, e -> c.repaint());
        t.setRepeats(false);
        t.start();
    }
}
