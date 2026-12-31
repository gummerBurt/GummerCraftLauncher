/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.Push;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.manage.HostApi;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.support.SupportMessage;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;
import lombok.extern.java.Log;

import javax.swing.*;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 25.12.2026 (гаммер: «В лаунчері має бути окремий канал підтримки для ГК хоста. Той самий, що на сайті ГК хоста ... відповідь
 * на них має йти і на сайт гк хоста, і в лаунчер гк хоста тому ж гравцю»): розмова з підтримкою ГК хоста. Вона одна на
 * акаунт, живе в сервісі хоста, тож написане на сайті видно тут і навпаки, а прочитане тут прочитане і там.
 *
 * <p>Нову відповідь приносить подія {@code host} ({@link Push#addHostListener}); без події сервіс питаємо лише на старті
 * і після обриву з'єднання.</p>
 */
@Log
public final class HostTalk {

    private static Launcher launcher;
    private static List<SupportMessage> items = Collections.emptyList();
    private static int unread;
    /** Відповідь, про яку вже сказано карткою. */
    private static long told;
    private static boolean loaded, asking, again, failed;
    private static String nick = "";
    private static final List<Runnable> listeners = new ArrayList<Runnable>();
    private static JWindow card;

    private HostTalk() {
    }

    /** Раз на запуск лаунчера, після {@link Push#start}. */
    public static synchronized void start(Launcher l) {
        if (launcher != null) return;
        launcher = l;
        Push.addHostListener(() -> SwingUtilities.invokeLater(() -> {
            load();
            servers(true);
        }));
        Push.addStateListener(() -> SwingUtilities.invokeLater(() -> {
            if (!Push.authed()) return;
            quietly(); // поки зв'язку не було, відповідь могла прийти без події
            servers(before); // сервер теж могли видати або створити без нас. Після запуску лаунчера його вже питає refresh()
            before = true;
        }));
        ServerMaker.addOpenListener(() -> SwingUtilities.invokeLater(() -> {
            CommunityDock.hostChanged();
            quietly();
        }));
        ServerAccount.addAccountListener(() -> SwingUtilities.invokeLater(HostTalk::account));
        ServerMaker.refresh();
        SwingUtilities.invokeLater(HostShow::greet);
    }

    /** З'єднання з подіями в цьому запуску вже було. */
    private static boolean before;

    /** 31.12.2026: сервер видали, створили або видалили. Відкрите вікно оновлюється зараз, {@code ask}: кнопки і меню теж дізнаються. */
    private static void servers(boolean ask) {
        HostWindow.news();
        HostShow.news();
        if (ask) CommunityDock.background(() -> {
            ServerMaker.recheck();
            return null;
        }, n -> CommunityDock.hostChanged(), e -> log.log(Level.FINE, "Host servers not rechecked", e));
    }

    static Launcher launcher() {
        return launcher;
    }

    /** Для проби вигляду: лаунчер без мережі. */
    static void probe(Launcher l) {
        launcher = l;
    }

    // Далі лише потік Swing.

    static int unread() {
        return unread;
    }

    static List<SupportMessage> items() {
        return items;
    }

    static boolean loaded() {
        return loaded;
    }

    static boolean failed() {
        return failed;
    }

    static void listen(Runnable r) {
        listeners.add(r);
    }

    static void quiet(Runnable r) {
        listeners.remove(r);
    }

    private static void fire() {
        CommunityDock.hostChanged();
        for (Runnable r : new ArrayList<Runnable>(listeners)) r.run();
    }

    private static void account() {
        if (ServerAccount.savedNick().equals(nick)) return;
        items = Collections.emptyList();
        unread = 0;
        told = 0;
        loaded = false;
        fire();
    }

    /** Без події питаємо лише за тих, кому сторінку відкрито. */
    private static void quietly() {
        if (ServerMaker.open()) load();
    }

    static void load() {
        if (ServerAccount.saved() == null) return;
        if (asking) {
            again = true;
            return;
        }
        asking = true;
        final String who = ServerAccount.savedNick();
        CommunityDock.background(() -> HostApi.get("/api/chat"), n -> {
            asking = false;
            if (who.equals(ServerAccount.savedNick())) {
                nick = who;
                got(n);
            }
            more();
        }, e -> {
            asking = false;
            failed = true;
            log.log(Level.INFO, "Host chat not loaded: " + e);
            fire();
            more();
        });
    }

    private static void more() {
        if (!again) return;
        again = false;
        load();
    }

    private static void got(JsonNode n) {
        items = read(n);
        unread = n.path("unread").asInt();
        loaded = true;
        failed = false;
        fire();
        SupportMessage last = null;
        for (SupportMessage m : items) if (m.messageType == 1) last = m;
        if (last == null || unread == 0 || last.id <= told) return;
        told = last.id;
        if (HostWindow.chatOn()) return; // розмова перед очима
        log.info("Host support: new reply " + last.id);
        String body = last.content == null ? "" : last.content.trim().replaceAll("\\s+", " ");
        if (body.isEmpty()) body = tr("support.popupAttachment");
        if (body.length() > 140) body = body.substring(0, 140) + "...";
        final boolean playing = !visible();
        close();
        // 28.12.2026: клік під час гри відкриє розмову, коли лаунчер повернеться (CommunityDock.follow)
        card = Toasts.news(FunIcon.Kind.CHAT, tr("host.replyTitle"), playing ? "«" + body + "» " + tr("host.replyLater") : body, "host");
    }

    private static boolean visible() {
        java.awt.Window w = CommunityDock.mainWindow();
        return w != null && w.isShowing();
    }

    static List<SupportMessage> read(JsonNode n) {
        List<SupportMessage> out = new ArrayList<SupportMessage>();
        for (JsonNode x : n.path("items")) {
            SupportMessage m = new SupportMessage();
            m.id = x.path("id").asLong();
            m.messageType = x.path("type").asInt();
            m.content = x.path("text").asText("");
            m.createdAt = x.path("at").asLong() * 1000;
            m.senderName = x.path("who").asText("");
            for (JsonNode f : x.path("files")) m.attachments.add(f.asText());
            out.add(m);
        }
        return out;
    }

    /** Клік по сповіщенню. Кому сторінку в лаунчері ще не відкрито, тому та сама розмова на сайті. */
    static void open() {
        java.awt.Window w = CommunityDock.mainWindow();
        if (w instanceof java.awt.Frame) {
            java.awt.Frame f = (java.awt.Frame) w;
            if ((f.getExtendedState() & java.awt.Frame.ICONIFIED) != 0) f.setExtendedState(f.getExtendedState() & ~java.awt.Frame.ICONIFIED);
        }
        if (w != null) w.toFront();
        if (ServerMaker.open()) HostWindow.open(w, null, HostWindow.CHAT);
        else CommunityDock.background(() -> ServerMaker.panelUrl(""), u -> SwingHelper.openURL(u, w), e -> {
        });
    }

    private static void close() {
        if (card != null) Toasts.close(card);
        card = null;
    }

    /** Розмову прочитано: число, картка і дзвіночок більше не потрібні. */
    static void seen() {
        close();
        final String title = tr("host.replyTitle");
        Toasts.seen(x -> title.equals(x.title));
        if (unread == 0) return;
        unread = 0;
        fire();
        CommunityDock.background(() -> HostApi.post("/api/chat/seen", null), n -> {
        }, e -> log.log(Level.FINE, "Host chat not marked as read", e));
    }
}
