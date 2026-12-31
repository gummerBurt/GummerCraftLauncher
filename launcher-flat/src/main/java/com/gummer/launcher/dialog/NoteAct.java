/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */
package com.gummer.launcher.dialog;

import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Party;
import com.gummer.launcher.ui.UiHooks;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер вибрав: «Сповіщення з дією»): куди веде сповіщення, рядком «вид:що», тож клік і кнопки в історії
 * працюють і після перезапуску лаунчера. Кнопки залежать від того, що є зараз: на заявку, яку вже прийнято, «Прийняти»
 * немає, залишається «Відкрити».
 */
final class NoteAct {

    /** Кнопка в рядку історії. */
    static final class Button {
        final String text;
        final boolean main;
        final Runnable run;

        Button(String text, boolean main, Runnable run) {
            this.text = text;
            this.main = main;
            this.run = run;
        }
    }

    private NoteAct() {
    }

    static String kind(String act) {
        int i = act == null ? -1 : act.indexOf(':');
        return i < 0 ? act == null ? "" : act : act.substring(0, i);
    }

    private static String ref(String act) {
        int i = act == null ? -1 : act.indexOf(':');
        return i < 0 ? "" : act.substring(i + 1);
    }

    /** Нове сповіщення про те саме замінює старе в історії (три листи від одного друга: один рядок). */
    static boolean single(String act) {
        String k = kind(act);
        return "dm".equals(k) || "req".equals(k) || "party".equals(k) || "chat".equals(k) || "ask".equals(k) || "likes".equals(k) || "want".equals(k) || "lobby".equals(k)
                || "support".equals(k) || "host".equals(k) || act.startsWith("said:lobby:");
    }

    /** У тексті такого сповіщення слова гравця, а не лаунчера: лист, чат, коментар. */
    static boolean words(String act) {
        String k = kind(act);
        return "dm".equals(k) || "chat".equals(k) || "said".equals(k) || "support".equals(k) || "host".equals(k) || "lobby".equals(k) || "pub".equals(k) || "shot".equals(k) || k.startsWith("wall");
    }

    /** Розділ, де видно все, про що такі сповіщення; null: у них своя сторінка чи вікно. */
    private static CommunityDock.Section section(String kind) {
        switch (kind) {
            case "req":
            case "people":
            case "want":
            case "calls":
            case "world":
                return CommunityDock.Section.PEOPLE;
            case "party":
            case "ask":
                return CommunityDock.Section.PARTY;
            case "chat":
                return CommunityDock.Section.CHAT;
            case "news":
                return CommunityDock.Section.NEWS;
            case "support":
                return CommunityDock.Section.SUPPORT;
            default:
                return null;
        }
    }

    /** 24.12.2026: розділ, куди веде сповіщення, зараз перед очима. */
    static boolean onScreen(String act) {
        CommunityDock.Section s = section(kind(act));
        return s != null && CommunityDock.looking(s);
    }

    /** Розділ відкрито чи вікно знову перед очима: сповіщення про нього переглянуто. */
    static void look() {
        Toasts.seen(x -> onScreen(x.act));
    }

    /** Стан друзів змінився: про прочитане, прийняте і скасоване сповіщати вже нема про що. */
    static void settle(Friends.State s) {
        Toasts.seen(x -> onScreen(x.act) || over(x.act, s));
    }

    static boolean over(String act, Friends.State s) {
        String r = ref(act);
        switch (kind(act)) {
            case "dm":
                if (r.isEmpty()) return s.unreadMessages() == 0;
                for (Friends.Friend f : s.talks()) if (f.nick.equalsIgnoreCase(r)) return f.unread == 0;
                return false;
            case "req":
                for (Friends.Request q : s.incoming) if (q.nick.equalsIgnoreCase(r)) return false;
                return true;
            case "people":
                return s.incoming.isEmpty() && s.pendingInvites() == 0 && s.unreadMessages() == 0;
            case "party":
                if (r.isEmpty()) return s.lfgAsks.isEmpty();
                for (Party.Call c : s.partyIn) if (String.valueOf(c.id).equals(r)) return false;
                return s.party(r) == null;
            default:
                return false;
        }
    }

    static void open(String act) {
        String r = ref(act);
        switch (kind(act)) {
            case "dm":
                if (!CommunityDock.openMail(r)) account();
                break;
            case "req":
            case "people":
            case "want":
                DockView people = CommunityDock.openView(CommunityDock.Section.PEOPLE);
                if (people != null && people.canBack()) people.goBack(); // заявки на головній розділу, а відкрито було запрошення в гру
                break;
            case "calls":
            case "world":
                CommunityDock.openCalls();
                break;
            case "party":
                PartyView.open(r.isEmpty() ? null : r);
                break;
            case "lobby":
                LobbyView.openPage(r);
                break;
            case "ask":
                CommunityDock.openSection(CommunityDock.Section.PARTY);
                break;
            case "pub":
                CommunityDock.openPub(r);
                break;
            case "shot":
                CommunityDock.openShotPage(r);
                break;
            case "likes": // «likes:pub:номер» чи «likes:shot:номер»
                open(r);
                break;
            case "said": // 28.12.2026: коментар: «said:pub:номер», «said:shot:номер», «said:lobby:номер», одразу на ньому
                if ("lobby".equals(kind(r))) LobbyView.openPage(ref(r), true);
                else CommunityDock.openSaid(ref(r), "shot".equals(kind(r)));
                break;
            case "topic":
                CommunityDock.openTopic(number(r), true);
                break;
            case "wall":
                ProfileWindow.openWall(CommunityDock.front(), r);
                break;
            case "player":
                PlayerCard.open(CommunityDock.front(), r);
                break;
            case "chat": // «chat:номер повідомлення»; без номера: записи до 1.48.6
                CommunityDock.openChat(number(r));
                break;
            case "support":
                CommunityDock.openSupport();
                break;
            case "host":
                HostTalk.open();
                break;
            case "hosting": // 30.12.2026: ГК хост відкрився
                HostShow.openAny(CommunityDock.mainWindow());
                break;
            case "cos":
                Wardrobe.open(CommunityDock.front());
                break;
            case "awards":
                AwardsWindow.open(CommunityDock.front(), null);
                break;
            case "news":
                CommunityDock.openSection(CommunityDock.Section.NEWS);
                break;
            default:
                account();
        }
    }

    /** 0: номера немає чи запис історії зіпсований. */
    private static long number(String s) {
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            return 0;
        }
    }

    private static void account() {
        Runnable r = UiHooks.openAccount;
        if (r != null) r.run();
    }

    /** Кнопки для сповіщення зараз; порожньо, якщо вести нікуди. */
    static List<Button> buttons(String act) {
        final String r = ref(act);
        Friends.State s = Friends.state();
        List<Button> out = new ArrayList<Button>();
        switch (kind(act)) {
            case "":
            case "world": // клік одразу заходить у світ друга
                return Collections.emptyList();
            case "req":
                if (s != null) for (Friends.Request q : s.incoming) if (q.nick.equalsIgnoreCase(r)) {
                    out.add(new Button(tr("friends.accept"), true, () -> answer(r, true)));
                    out.add(new Button(tr("friends.decline"), false, () -> answer(r, false)));
                    return out;
                }
                out.add(new Button(tr("notify.act.open"), false, () -> PlayerCard.open(CommunityDock.front(), r)));
                return out;
            case "party":
                if (s != null) for (final Party.Call c : s.partyIn) if (String.valueOf(c.id).equals(r)) {
                    out.add(new Button(tr("community.party.join"), true, () -> CommunityDock.background(() -> {
                        Party.answer(c.id, true);
                        return null;
                    }, x -> PartyView.open(c.id), CommunityDock::toastError)));
                    out.add(new Button(tr("community.party.no"), false, () -> CommunityDock.background(() -> {
                        Party.answer(c.id, false);
                        return null;
                    }, x -> {
                    }, CommunityDock::toastError)));
                }
                return out;
            case "dm":
                out.add(r.isEmpty() ? new Button(tr("notify.act.open"), false, () -> open(act)) : new Button(tr("notify.act.reply"), true, () -> open(act)));
                return out;
            default:
                out.add(new Button(tr("notify.act.open"), false, () -> open(act)));
                return out;
        }
    }

    private static void answer(final String nick, final boolean yes) {
        CommunityDock.background(() -> Friends.act("answer", "nick", nick, "accept", yes ? "1" : "0"), x -> {
        }, CommunityDock::toastError);
    }
}
