/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.Consumer;

import static com.gummer.launcher.dialog.KidUi.*;

/**
 * 26.11.2026 (власник: «гра з другом ... зробимо з цього кіллерфічу ... максимально юзер френдлі для новачка/дитини»):
 * помічник «Гра з другом». Питає, чи друг в одній мережі, ставить і сам налаштовує мод ({@link FriendPlay}), пояснює
 * кроками, що робити в грі, і дає кнопки замість текстів: брандмауер Windows, «Передати збірку другу», для ванільної
 * збірки «Зробити копію на Fabric».
 */
@Log
public final class FriendPlayDialog {

    private FriendPlayDialog() {
    }

    /**
     * @param share відкрити «Імпорт/Експорт» цієї збірки (передати другу), або null
     * @param switchTo вибрати іншу збірку в головному вікні (після копії на Fabric), або null
     */
    public static void open(Window owner, Launcher launcher, Instance instance, Runnable share, Consumer<String> switchTo) {
        open(owner, launcher, instance, share, switchTo, false);
    }

    /**
     * 29.12.2026: кроки для вже налаштованої збірки читають, поки пишуть другу в чат, тому лаунчер поруч працює. Доки мод
     * встановлюється, або після вікна гра запуститься далі ({@code launchFollows}), вікно блокує, як і раніше.
     *
     * @param setup одразу питання, навіть якщо збірку вже налаштовано
     */
    private static void open(final Window owner, final Launcher launcher, final Instance instance, final Runnable share,
                             final Consumer<String> switchTo, boolean setup) {
        final FriendPlay.Result had = FriendPlay.availability(instance) == FriendPlay.Availability.LOCKED || !FriendPlay.playable(instance)
                ? null : FriendPlay.existing(instance);
        final boolean beside = had != null && !setup && owner instanceof JFrame && !com.gummer.launcher.lan.LanAgent.launchFollows;
        final JDialog d = new com.gummer.launcher.look.SizedDialog(owner, SharedLocale.tr("friend.title"),
                beside ? Dialog.ModalityType.MODELESS : Dialog.ModalityType.DOCUMENT_MODAL);
        if (beside) DockUi.single(d, SharedLocale.tr("friend.title"));
        final LookTheme.Palette pal = LookTheme.palette();
        final CardLayout cards = new CardLayout();
        final JPanel root = new JPanel(cards);

        FriendPlay.Availability av = FriendPlay.availability(instance);
        if (av == FriendPlay.Availability.LOCKED) {
            root.add(page(pal, SharedLocale.tr("friend.title"), SharedLocale.tr("friend.locked"), closeRow(d)), "msg");
        } else if (!FriendPlay.playable(instance)) { // ваніль, старша за 1.8: лише через копію з модлоадером
            root.add(vanillaPage(d, pal, launcher, instance, share, switchTo), "msg");
        } else {
            // 26.11.2026 (власник: «якшо вже моди поставлені, нашо показувати те ж діалогове вікно?»): мод уже стоїть,
            // одразу кроки в грі; «Налаштувати заново» повертає питання (інший спосіб, друг без ліцензії, голос)
            if (had != null && !setup) {
                Runnable again = () -> {
                    if (beside) {
                        d.dispose();
                        open(owner, launcher, instance, share, switchTo, true);
                        return;
                    }
                    root.removeAll();
                    root.add(askPage(d, pal, cards, root, launcher, instance, share), "ask");
                    cards.show(root, "ask");
                    refit(d);
                };
                root.add(resultPage(d, pal, cards, root, launcher, instance, false, had.voice != null, had, share, again), "done");
            } else {
                root.add(askPage(d, pal, cards, root, launcher, instance, share), "ask");
            }
        }
        d.setContentPane(root);
        LookUi.decorate(d, owner);
        d.setMinimumSize(new Dimension(560, 10));
        refit(d);
        d.setVisible(true);
    }

    private static JPanel page(LookTheme.Palette pal, String title, String text, JComponent bottom) {
        JPanel p = new JPanel(Mig.of("insets 20 22 18 22, wrap 1, gap 0 10, fillx", "[grow,fill]", ""));
        p.setOpaque(false);
        p.add(LookUi.title(title, 18f));
        if (text != null) p.add(LookUi.body(text, false), "w 520!, wmin 0");
        if (bottom != null) p.add(bottom, "gaptop 8");
        return p;
    }

    /** Рядок «Мій сервер» унизу: гра без увімкненого комп'ютера друга. Вікно закривається, бо воно не пускає до чату підтримки. */
    private static void server(JDialog d, JPanel p) {
        if (com.gummer.launcher.lan.LanAgent.launchFollows) return; // після вікна одразу стартує гра
        JComponent row = HostShow.teaser(SharedLocale.tr("friend.server"), () -> {
            Window owner = d.getOwner();
            d.dispose();
            HostShow.openAny(owner);
        });
        if (row != null) p.add(row, "gaptop 6");
    }

    private static JPanel closeRow(JDialog d) {
        JPanel row = new JPanel(Mig.of("insets 0, gap 8", "push[]", ""));
        row.setOpaque(false);
        JButton ok = LookUi.secondary(new JButton(SharedLocale.tr("friend.close")));
        ok.addActionListener(e -> d.dispose());
        row.add(ok, "h 34!");
        return row;
    }

    // ------------------------------------------------------------------ 28.11.2026: дитячий вигляд
    // Власник: «"грати з другом" ... більш інтерактивним для дітей, з виразнішим текстом, іконками-емодзі». Великі
    // картки замість двох однакових кнопок, смужка кроків, кроки в грі з цифрами та іконками, «Друг не бачить гру?» і
    // сторінка для того, кого кличуть. Іконки малює FunIcon: справжні емодзі Java показує лише чорно-білими.

    private static Stepper stepper(int current) {
        return new Stepper(new String[]{SharedLocale.tr("friend.kid.step1"), SharedLocale.tr("friend.kid.step2"),
                SharedLocale.tr("friend.kid.step3"), SharedLocale.tr("friend.kid.step4")}, current);
    }

    private static void show(JDialog d, CardLayout cards, JPanel root, JPanel page, String name) {
        root.removeAll(); // інакше CardLayout бере висоту найбільшої сторінки і лишає порожнє місце
        root.add(page, name);
        cards.show(root, name);
        refit(d);
    }

    // ------------------------------------------------------------------ крок 1: питання

    private static JPanel askPage(JDialog d, LookTheme.Palette pal, CardLayout cards, JPanel root, Launcher launcher,
                                  Instance instance, Runnable share) {
        JPanel p = column();
        p.add(header(FunIcon.Kind.FRIENDS, SharedLocale.tr("friend.kid.title"), SharedLocale.tr("friend.kid.intro")));
        p.add(stepper(0), "gaptop 4");
        // 21.12.2026 (гаммер: «На 26.4 треба зробити попередження що гри з другом немає ... Вже кілька людей на це
        // жалілись»): під цю версію мода для гри через інтернет немає, сказати до вибору, а не після встановлення
        final boolean noNet = Boolean.FALSE.equals(FriendPlay.netModKnown(instance)), anywhere = FriendPlay.internetPossible(instance);
        if (noNet) {
            DockUi.Box warn = new DockUi.Box(Mig.of("insets 10 12 10 12, gap 10 0, fillx", "[][0:0:,grow,fill]", ""),
                    new Color(0xD8, 0x2A, 0x2A, 46), 14, null);
            warn.add(FunIcon.label(FunIcon.Kind.CONFUSED, 26));
            JTextArea t = new JTextArea(SharedLocale.tr("friend.kid.noNet", FriendPlay.netVersionOf(instance)));
            t.setLineWrap(true);
            t.setWrapStyleWord(true);
            t.setEditable(false);
            t.setFocusable(false);
            t.setOpaque(false);
            t.setFont(UIManager.getFont("Label.font").deriveFont(13f));
            t.setForeground(pal.text);
            warn.add(t, "wmin 0, w 470!");
            p.add(warn, "gaptop 2");
        }

        final JCheckBox offline = new JCheckBox((String) null, true);
        final JCheckBox voice = new JCheckBox((String) null, false);
        final JPanel[] self = new JPanel[1];

        Runnable go = () -> setUp(d, pal, cards, root, launcher, instance, offline.isSelected(), voice.isSelected(), share);

        p.add(toggleRow(FunIcon.Kind.UNLOCK, SharedLocale.tr("friend.kid.offline"), SharedLocale.tr("friend.kid.offlineSub"), SharedLocale.tr("friend.kid.offlineTip"), offline), "gaptop 4");
        // голосовий чат це мод: у ванільну збірку його не встановити
        if (FriendPlay.availability(instance) == FriendPlay.Availability.OK) {
            p.add(toggleRow(FunIcon.Kind.MIC, SharedLocale.tr("friend.kid.voice"), SharedLocale.tr("friend.kid.voiceSub"), SharedLocale.tr("friend.voiceTip"), voice));
        }
        // 27.12.2026 (гаммер: «на питаннях "близько чи далеко" сипалось багато гравців»): де друг, не питаємо, світ
        // відкривається обома шляхами
        JPanel two = new JPanel(Mig.of("insets 0, gap 12, fillx", "[264!,fill][264!,fill]", "[fill]"));
        two.setOpaque(false);
        two.add(choiceCard(FunIcon.Kind.GLOBE, SharedLocale.tr("friend.kid.open"), SharedLocale.tr(anywhere ? "friend.kid.openSub" : "friend.kid.openSubNear"), go));
        // 29.11.2026, друзі етап 3: покликати друга зі списку акаунта ГК (збірка їде до нього через наш сервер)
        two.add(choiceCard(FunIcon.Kind.FRIENDS, SharedLocale.tr("friend.kid.fromList"), SharedLocale.tr("friend.kid.fromListSub"),
                () -> FriendInvite.pickFriendAndSend(d, launcher, instance, d::dispose)));
        p.add(two, "gaptop 4");

        JButton invited = iconButton(LookUi.secondary(new JButton(SharedLocale.tr("friend.kid.invited"))), FunIcon.Kind.HAND);
        invited.addActionListener(e -> show(d, cards, root, friendSidePage(d, cards, root, self[0]), "friend"));
        p.add(invited, "h 34!, growx 0, gaptop 6, gapbottom 8");
        server(d, p);
        self[0] = p;
        return p;
    }

    /** Налаштувати збірку: сторінка «Готуємо», далі сторінка з кроками. */
    private static void setUp(JDialog d, LookTheme.Palette pal, CardLayout cards, JPanel root, Launcher launcher,
                              Instance instance, boolean offline, boolean voice, Runnable share) {
        JPanel work = column();
        work.add(header(FunIcon.Kind.BOX, SharedLocale.tr("friend.kid.workingTitle"), SharedLocale.tr("friend.working")));
        work.add(stepper(1), "gaptop 4");
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        work.add(bar, "h 8!, gaptop 6");
        final String[] hints = {SharedLocale.tr("friend.kid.work1"), SharedLocale.tr("friend.kid.work2"),
                SharedLocale.tr("friend.kid.work3"), SharedLocale.tr("friend.kid.work4")};
        final JLabel hint = new JLabel(hints[0]);
        hint.setForeground(pal.text2);
        hint.setFont(hint.getFont().deriveFont(13f));
        work.add(hint);
        final int[] at = {0};
        final Timer t = new Timer(2500, e -> hint.setText(hints[Math.min(++at[0], hints.length - 1)]));
        t.start();
        show(d, cards, root, work, "work");
        new SwingWorker<FriendPlay.Result, Void>() {
            @Override
            protected FriendPlay.Result doInBackground() throws Exception {
                return FriendPlay.setup(instance, offline, voice);
            }

            @Override
            protected void done() {
                t.stop();
                FriendPlay.Result r;
                try {
                    r = get();
                } catch (Exception ex) {
                    log.log(java.util.logging.Level.WARNING, "Friend play setup failed", ex);
                    r = null;
                }
                show(d, cards, root, resultPage(d, pal, cards, root, launcher, instance, offline, voice, r, share, null), "done");
            }
        }.execute();
    }

    /** Сторінка для того, кого кличуть: як отримати ту саму збірку і зайти. */
    private static JPanel friendSidePage(JDialog d, CardLayout cards, JPanel root, JPanel back) {
        JPanel p = column();
        p.add(header(FunIcon.Kind.HAND, SharedLocale.tr("friend.kid.invitedTitle"), SharedLocale.tr("friend.kid.invitedSub")));
        p.add(stepRow(1, FunIcon.Kind.BOX, SharedLocale.tr("friend.kid.inv1")), "gaptop 6");
        p.add(stepRow(2, FunIcon.Kind.COPY, SharedLocale.tr("friend.kid.inv2")));
        p.add(stepRow(3, FunIcon.Kind.PLAY, SharedLocale.tr("friend.kid.inv3")));
        p.add(stepRow(4, FunIcon.Kind.HOUSE, SharedLocale.tr("friend.kid.inv4")));
        p.add(stepRow(5, FunIcon.Kind.GLOBE, SharedLocale.tr("friend.kid.inv5")));
        p.add(backRow(d, cards, root, back), "gaptop 8");
        return p;
    }

    private static JPanel backRow(JDialog d, CardLayout cards, JPanel root, JPanel back) {
        JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[]push[]", ""));
        row.setOpaque(false);
        JButton b = iconButton(LookUi.secondary(new JButton(SharedLocale.tr("friend.kid.back"))), FunIcon.Kind.BACK);
        b.addActionListener(e -> show(d, cards, root, back, "back"));
        row.add(b, "h 34!");
        JButton close = LookUi.secondary(new JButton(SharedLocale.tr("friend.close")));
        close.addActionListener(e -> d.dispose());
        row.add(close, "h 34!");
        return row;
    }

    // ------------------------------------------------------------------ крок 2: що далі

    private static JPanel resultPage(JDialog d, LookTheme.Palette pal, CardLayout cards, JPanel root, Launcher launcher,
                                     Instance instance, boolean offline, boolean voice, FriendPlay.Result r,
                                     Runnable share, Runnable again) {
        final boolean lan = r != null && r.mode == FriendPlay.Mode.LAN; // через інтернет ця збірка не вміє
        JPanel p = column();
        if (r == null || r.mod == null) {
            String why = r != null && r.why != null ? SharedLocale.tr(r.why) : SharedLocale.tr(r != null && r.retry ? "friend.noneRetro" : "friend.noneLan");
            p.add(header(FunIcon.Kind.CONFUSED, SharedLocale.tr(r != null && r.why != null ? "friend.failTitle" : "friend.noneTitle"), null));
            p.add(text(why, 14f, false), "w " + W + "!, wmin 0");
            JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[]push[]", ""));
            row.setOpaque(false);
            if (r != null && r.retry) {
                JButton get = LookUi.primary(new JButton(SharedLocale.tr("community.retry")));
                get.addActionListener(e -> setUp(d, pal, cards, root, launcher, instance, offline, voice, share));
                row.add(get, "h 34!");
            }
            JButton close = LookUi.secondary(new JButton(SharedLocale.tr("friend.close")));
            close.addActionListener(e -> d.dispose());
            row.add(close, "h 34!, skip " + (r != null && r.retry ? 0 : 1));
            p.add(row, "gaptop 8");
            return p;
        }
        // 27.12.2026 (гаммер: «нахуя гравцю про це взагалі знати?»): чи є в збірці мод і який, тут не пишемо
        StringBuilder what = new StringBuilder(r.preexisting ? SharedLocale.tr("friend.ownAlready") : "");
        boolean near = r.voiceNearOnly();
        if (near) what.append(' ').append(SharedLocale.tr("friend.voiceNear"));
        else if (r.preexisting) {
            if (r.voice != null) what.append(' ').append(SharedLocale.tr("friend.alreadyVoice"));
        } else if (voice) what.append(' ').append(r.voice != null ? SharedLocale.tr("friend.gotVoice") : SharedLocale.tr("friend.noVoice"));
        if (offline && ("mcwifipnp".equals(r.slug) || "mcwifipnp".equals(r.offlineSlug))) what.append(' ').append(SharedLocale.tr("friend.offlineWorlds", r.worldsConfigured));
        else if (offline && "e4all".equals(r.slug)) what.append(' ').append(SharedLocale.tr("friend.offlineE4all"));
        p.add(header(FunIcon.Kind.PARTY, SharedLocale.tr("friend.kid.readyTitle"), what.length() == 0 ? null : what.toString().trim()));
        p.add(stepper(2), "gaptop 4");
        if (again != null) {
            JButton redo = LookUi.secondary(new JButton(SharedLocale.tr("friend.again")));
            redo.setToolTipText(SharedLocale.tr("friend.againTip"));
            redo.setFocusable(false);
            redo.addActionListener(e -> again.run());
            p.add(redo, "h 30!, growx 0");
        }

        p.add(LookUi.title(SharedLocale.tr("friend.kid.stepsTitle"), 16f), "gaptop 4");
        int n = 1;
        p.add(stepRow(n++, FunIcon.Kind.PLAY, SharedLocale.tr("friend.kid.s.start")));
        // 29.11.2026: світ відкривається для мережі сам (агент LanAgent), якщо гру запущено кнопкою «Граємо!»
        p.add(stepRow(n++, FunIcon.Kind.ESC, SharedLocale.tr("friend.kid.s.openAuto")));
        if (lan) {
            p.add(stepRow(n++, FunIcon.Kind.FRIENDS, SharedLocale.tr("friend.kid.s.lanFriend")));
            p.add(tipRow(FunIcon.Kind.GLOBE, SharedLocale.tr(r.why != null ? r.why : r.retry ? "friend.noneRetro" : "friend.noneNet")));
            if (r.retry) {
                JButton get = LookUi.secondary(new JButton(SharedLocale.tr("community.retry")));
                get.addActionListener(e -> setUp(d, pal, cards, root, launcher, instance, offline, voice, share));
                p.add(get, "h 34!, growx 0, alignx left, gapleft 36");
            }
        } else if (com.gummer.launcher.account.ServerAccount.saved() != null) {
            // 27.12.2026: з акаунтом ГК друг з лаунчера заходить без адреси, вона лише для того, хто грає без нього
            p.add(stepRow(n++, FunIcon.Kind.FRIENDS, SharedLocale.tr("friend.kid.s.netInvite")));
            p.add(stepRow(n++, FunIcon.Kind.SEND, SharedLocale.tr("friend.kid.s.netOther")));
        } else {
            p.add(stepRow(n++, FunIcon.Kind.CHAT, SharedLocale.tr("friend.kid.s.netCopy")));
            p.add(stepRow(n++, FunIcon.Kind.SEND, SharedLocale.tr("friend.kid.s.netSend")));
        }
        if (offline && ("mcwifipnp".equals(r.slug) || "mcwifipnp".equals(r.offlineSlug))) p.add(tipRow(FunIcon.Kind.UNLOCK, SharedLocale.tr("friend.kid.s.offlineNew")));
        // 26.11.2026: OfflineLAN не має файлу налаштувань (перемикач лише у вікні гри), тож щоразу руками
        if (offline && ("offlinelan".equals(r.slug) || "offlinelan".equals(r.offlineSlug))) p.add(tipRow(FunIcon.Kind.UNLOCK, SharedLocale.tr("friend.kid.s.offlineEvery")));
        if (voice && r.voice != null && !near) p.add(tipRow(FunIcon.Kind.MIC, SharedLocale.tr("friend.kid.s.voice")));
        if (!lan) {
            p.add(tipRow(FunIcon.Kind.HOUSE, SharedLocale.tr("friend.kid.s.near")));
            p.add(tipRow(FunIcon.Kind.SHIELD, SharedLocale.tr("friend.kid.s.netSecret")));
        }

        if (com.gummer.launcher.lan.FriendNet.asksCheats(instance)) { // 28.12.2026: у грі їх уже не ввімкнути
            final JCheckBox cheats = new JCheckBox((String) null, com.gummer.launcher.lan.FriendNet.cheats(instance));
            cheats.addItemListener(e -> com.gummer.launcher.lan.FriendNet.cheats(instance, cheats.isSelected()));
            p.add(toggleRow(FunIcon.Kind.WRENCH, SharedLocale.tr("friend.cheats"), SharedLocale.tr("friend.cheatsSub"), SharedLocale.tr("friend.cheatsTip"), cheats), "gaptop 4");
        }

        final JPanel[] self = new JPanel[1];
        JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[][]push[]", ""));
        row.setOpaque(false);
        JButton help = iconButton(LookUi.secondary(new JButton(SharedLocale.tr("friend.kid.cantSee"))), FunIcon.Kind.CONFUSED);
        help.addActionListener(e -> show(d, cards, root, helpPage(d, cards, root, lan, self[0]), "help"));
        row.add(help, "h 36!");
        if (share != null) {
            JButton sh = iconButton(LookUi.secondary(new JButton(SharedLocale.tr("friend.share"))), FunIcon.Kind.SEND);
            sh.setToolTipText(SharedLocale.tr("friend.shareTip"));
            sh.addActionListener(e -> {
                d.dispose();
                share.run();
            });
            row.add(sh, "h 36!");
        } else {
            row.add(new JLabel());
        }
        JButton done = iconButton(LookUi.primary(new JButton(SharedLocale.tr("friend.kid.go"))), FunIcon.Kind.PLAY);
        done.setToolTipText(SharedLocale.tr("friend.kid.goTip"));
        // 29.11.2026: «Граємо!» запускає гру, і світ, у який гравець зайде, сам відкривається для мережі (java-агент,
        // LanAgent); друзів без ліцензії хост пускає, якщо стоїть галочка «У друга немає ліцензії» (для вже готової
        // збірки, де галочки не було, так само, як галочка за замовчуванням). Звичайний «Грати» світ не відкриває.
        final boolean admit = offline || r.preexisting && r.offline;
        done.addActionListener(e -> {
            com.gummer.launcher.lan.LanAgent.hostOnNextLaunch(instance.getName(), admit);
            Window owner = d.getOwner();
            d.dispose();
            // 30.11.2026 (власник: «Хост у «Грі з другом»: ✓ світ відкрито, ✓ адресу отримано, ◌ друг підключається,
            // ✓ друг зайшов»): вікно з кроками стежить за логом гри (HostWatch) до її закриття
            FriendWait.host(owner, launcher, instance, lan);
            java.util.function.Consumer<Instance> go = com.gummer.launcher.ui.UiHooks.launchInstance;
            if (!com.gummer.launcher.lan.LanAgent.launchFollows && go != null) go.accept(instance);
        });
        row.add(done, "h 36!");
        p.add(row, "gaptop 10");
        server(d, p);
        self[0] = p;
        return p;
    }

    /** «Друг не бачить гру?»: короткі перевірки по черзі. */
    private static JPanel helpPage(JDialog d, CardLayout cards, JPanel root, boolean lan, JPanel back) {
        JPanel p = column();
        p.add(header(FunIcon.Kind.CONFUSED, SharedLocale.tr("friend.kid.helpTitle"), SharedLocale.tr("friend.kid.helpSub")));
        String[] keys = lan ? new String[]{"friend.kid.h.same", "friend.kid.h.open", "friend.kid.h.wifi", "friend.kid.h.fw", "friend.kid.h.direct", "friend.kid.h.license"}
                : new String[]{"friend.kid.h.same", "friend.kid.h.open", "friend.kid.h.addr", "friend.kid.h.again", "friend.kid.h.license"};
        boolean first = true;
        for (String k : keys) {
            p.add(tipRow(FunIcon.Kind.CHECK, SharedLocale.tr(k)), first ? "gaptop 6" : "");
            first = false;
        }
        p.add(tipRow(FunIcon.Kind.HAND, SharedLocale.tr("friend.kid.h.support")), "gaptop 4");
        p.add(backRow(d, cards, root, back), "gaptop 8");
        return p;
    }

    // ------------------------------------------------------------------ ванільна збірка

    /**
     * 27.11.2026 (власник: «додати наклейку "грати з другом" на ваніль, але нехай воно створить
     * фордж-фабрік-неофордж тієї ж версії, фактично копію ванілі, але з лоадером для гри онлайн»). Кнопка робить
     * нову збірку-копію з завантажувачем тієї ж версії гри ({@link #loaderFor}: Fabric, а де його немає, NeoForge чи
     * Forge), переносить туди світи, налаштування і ресурспаки ({@link #copyFromVanilla}), ставить гру і відкриває
     * помічника вже в новій збірці. Ванільна збірка не змінюється.
     */
    private static JPanel vanillaPage(JDialog d, LookTheme.Palette pal, Launcher launcher, Instance instance,
                                      Runnable share, Consumer<String> switchTo) {
        final String mc = com.gummer.launcher.manage.ModrinthBrowse.gameVersionOf(instance); // 23.12.2026: і для ванілі з .mrpack
        JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[]push[]", ""));
        row.setOpaque(false);
        final Instance base = loaderFor(launcher, mc);
        final String loaderTitle = base == null ? "" : InstanceCopies.kindTitleOf(base);
        final JButton copy = com.gummer.launcher.look.Loading.autoDots(LookUi.primary(new JButton(SharedLocale.tr("friend.vanillaMake", loaderTitle)))); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
        JButton close = LookUi.secondary(new JButton(SharedLocale.tr("friend.close")));
        close.addActionListener(e -> d.dispose());
        row.add(copy, "h 38!");
        row.add(close, "h 38!");
        if (base == null) copy.setVisible(false);
        copy.addActionListener(e -> {
            copy.setEnabled(false);
            copy.setText(SharedLocale.tr("friend.vanillaMaking"));
            final String title = SharedLocale.tr("friend.vanillaCopyTitle", mc);
            final InstanceCopies.Copier copier = new InstanceCopies.Copier(launcher, base, title,
                    java.util.EnumSet.noneOf(InstanceCopies.Part.class));
            new SwingWorker<Instance, Void>() {
                @Override
                protected Instance doInBackground() throws Exception {
                    return withLoader(launcher, instance, base, copier);
                }

                @Override
                protected void done() {
                    final Instance made;
                    try {
                        made = get();
                    } catch (Exception ex) {
                        log.log(java.util.logging.Level.WARNING, "Friend play: loader copy of vanilla failed", ex);
                        copy.setText(SharedLocale.tr("friend.vanillaMake", loaderTitle));
                        copy.setEnabled(true);
                        com.skcraft.launcher.swing.SwingHelper.showErrorDialog(d, SharedLocale.tr("friend.vanillaFailed"),
                                SharedLocale.tr("errorTitle"), ex.getCause() != null ? ex.getCause() : ex);
                        return;
                    }
                    final Window owner = d.getOwner();
                    d.dispose();
                    // гру ставимо одразу (бібліотеки та Java вже є від ванілі), далі помічник у новій збірці
                    InstanceManageDialog.installOnly(owner, launcher, made, () -> {
                        if (Fetch.quiet()) return; // гравець уже в іншому місці: збірка готова, сповіщення є
                        if (switchTo != null) switchTo.accept(made.getName());
                        open(owner, launcher, made, null, switchTo);
                    });
                }
            }.execute();
        });
        String text = base == null ? SharedLocale.tr("friend.vanillaNoLoader", mc == null ? "" : mc)
                : SharedLocale.tr("friend.vanillaLoader", mc == null ? "" : mc, loaderTitle);
        JPanel p = page(pal, SharedLocale.tr("friend.title"), text, row);
        server(d, p);
        return p;
    }

    /** Нова збірка на {@code base} з усім своїм з ванільної: світи, налаштування, ресурспаки. Не потік Swing. */
    static Instance withLoader(Launcher launcher, Instance vanilla, Instance base, InstanceCopies.Copier copier) throws Exception {
        String name = copier.call();
        File dir = new File(launcher.getInstancesDir(), name);
        Instance made = com.skcraft.launcher.persistence.Persistence.load(new File(dir, "instance.json"), Instance.class);
        made.setDir(dir);
        made.setName(name);
        // 28.11.2026: без адреси маніфесту гри (її ставить лише перечитування списку) Updater падав з
        // «Необхідне оновлення»; та сама, що в збірки, з якої копія
        made.setManifestURL(base.getManifestURL() != null ? base.getManifestURL() : vanilla.getManifestURL());
        int n = copyFromVanilla(vanilla, made.getContentDir());
        log.info("Vanilla " + vanilla.getName() + " -> copy " + name + " on " + base.getName() + ", worlds " + n);
        return made;
    }

    /** Розділ лаунчера з завантажувачем для версії гри mc: Fabric, інакше NeoForge, інакше Forge, або null. */
    static Instance loaderFor(Launcher launcher, String mc) {
        if (mc == null) return null;
        Instance f = fabricFor(launcher, mc);
        if (f != null) return f;
        for (com.gummer.launcher.forge.ForgeVersions.Kind k : new com.gummer.launcher.forge.ForgeVersions.Kind[]{
                com.gummer.launcher.forge.ForgeVersions.Kind.NEOFORGE, com.gummer.launcher.forge.ForgeVersions.Kind.FORGE}) {
            String name = com.gummer.launcher.forge.ForgeVersions.nameOf(k, mc);
            for (Instance i : launcher.getInstances().getInstances()) {
                if (name.equalsIgnoreCase(i.getName())) return i;
            }
        }
        return null;
    }

    /**
     * 27.11.2026: з ванільної збірки в теку гри нової: світи (крім тих, що там уже є), налаштування гри (options*.txt,
     * servers.dat, hotbar.nbt) і ресурспаки. Моди не чіпаються, у ванілі їх немає. Повертає кількість світів.
     */
    static int copyFromVanilla(Instance from, File dst) throws IOException {
        int n = copyWorlds(from, dst);
        File src = from.getContentDir();
        File[] top = src.listFiles(File::isFile);
        if (top != null) {
            for (File f : top) {
                String low = f.getName().toLowerCase(java.util.Locale.ROOT);
                boolean setting = low.startsWith("options") && low.endsWith(".txt") || low.equals("servers.dat") || low.equals("hotbar.nbt");
                File t = new File(dst, f.getName());
                if (setting && !t.exists()) {
                    dst.mkdirs();
                    Files.copy(f.toPath(), t.toPath());
                }
            }
        }
        File packs = new File(src, "resourcepacks");
        File[] list = packs.listFiles();
        if (list != null) {
            for (File p : list) {
                File t = new File(new File(dst, "resourcepacks"), p.getName());
                if (t.exists()) continue;
                if (p.isDirectory()) copyTree(p.toPath(), t.toPath());
                else {
                    t.getParentFile().mkdirs();
                    Files.copy(p.toPath(), t.toPath());
                }
            }
        }
        return n;
    }

    static Instance fabricFor(Launcher launcher, String mc) {
        if (mc == null) return null;
        String name = com.gummer.launcher.fabric.FabricVersions.nameOf(mc);
        for (Instance i : launcher.getInstances().getInstances()) {
            if (name.equalsIgnoreCase(i.getName())) return i;
        }
        return null;
    }

    /** Світи і options.txt з ванільної збірки у Fabric тієї ж версії; наявне там не перезаписується. */
    static int copyWorlds(Instance from, Instance to) throws IOException {
        return copyWorlds(from, to.getContentDir());
    }

    static int copyWorlds(Instance from, File dst) throws IOException {
        File src = from.getContentDir();
        int n = 0;
        File[] worlds = new File(src, "saves").listFiles(File::isDirectory);
        if (worlds != null) {
            for (File w : worlds) {
                File t = new File(new File(dst, "saves"), w.getName());
                if (t.exists()) continue;
                copyTree(w.toPath(), t.toPath());
                n++;
            }
        }
        File opt = new File(src, "options.txt"), optTo = new File(dst, "options.txt");
        if (opt.isFile() && !optTo.exists()) {
            dst.mkdirs();
            Files.copy(opt.toPath(), optTo.toPath());
        }
        return n;
    }

    static void copyTree(final java.nio.file.Path from, final java.nio.file.Path to) throws IOException {
        Files.walkFileTree(from, new java.nio.file.SimpleFileVisitor<java.nio.file.Path>() {
            @Override
            public java.nio.file.FileVisitResult preVisitDirectory(java.nio.file.Path dir, java.nio.file.attribute.BasicFileAttributes a) throws IOException {
                Files.createDirectories(to.resolve(from.relativize(dir).toString()));
                return java.nio.file.FileVisitResult.CONTINUE;
            }

            @Override
            public java.nio.file.FileVisitResult visitFile(java.nio.file.Path file, java.nio.file.attribute.BasicFileAttributes a) throws IOException {
                if (!file.getFileName().toString().equals("session.lock")) {
                    Files.copy(file, to.resolve(from.relativize(file).toString()), StandardCopyOption.COPY_ATTRIBUTES);
                }
                return java.nio.file.FileVisitResult.CONTINUE;
            }
        });
    }
}
