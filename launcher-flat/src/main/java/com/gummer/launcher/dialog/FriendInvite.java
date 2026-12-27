package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.BuildId;
import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.account.FriendPackCheck;
import com.gummer.launcher.account.FriendTransfer;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.PlayLink;
import com.gummer.launcher.account.Friends.Invite;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.modrinth.MrpackExport;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.google.common.util.concurrent.ListenableFuture;
import com.gummer.launcher.swing.Mig;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.util.SwingExecutor;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 29.11.2026, друзі етап 3: збірка їде до друга.
 *
 * <p>{@link #send}: той, хто кличе. Поставити мод для гри через інтернет (e4mc, як «Гра з другом»), якщо його ще нема;
 * файл збірки ({@link MrpackExport}: моди з Modrinth і CurseForge посиланнями, решта jar, конфіги і ресурспаки у файлі);
 * запрошення на сервері; файл на сервер ({@link FriendTransfer}). Не вийшло надіслати: запрошення скасовується.</p>
 *
 * <p>{@link #install}: друг. Скачати файл, перевірити ({@link FriendPackCheck}: шляхи, типи файлів, ознаки шкідників,
 * пошук jar на Modrinth і CurseForge), попередити про моди не з Modrinth і CurseForge, встановити як збірку Modrinth
 * ({@link MrpackPacks}) і запам'ятати, яка збірка відповідає збірці друга ({@link FriendJoin}).</p>
 */
@Log
final class FriendInvite {

    private FriendInvite() {
    }

    // ------------------------------------------------------------------ надіслати

    /** Покликати {@code who} у збірку {@code in}: з вікном прогресу; {@code done} у потоці інтерфейсу після успіху. */
    static void send(Window owner, Launcher launcher, Instance in, String who, Runnable done) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return; // 20.12.2026: поки йде встановлення
        if (warnNoMod(owner, in)) return;
        SendTask task = new SendTask(launcher, in, who);
        run(owner, launcher, task, tr("friends.sendTitle"), tr("friends.sendText", who, in.getTitle()), ok -> {
            // 29.11.2026: наступний запуск цієї збірки сам відкриє світ для мережі і пустить друга без ліцензії (LanAgent)
            com.gummer.launcher.lan.LanAgent.hostOnNextLaunch(in.getName(), true);
            JOptionPane.showMessageDialog(owner, tr("friends.inviteSent", who, in.getTitle()) + "\n\n" + tr("friends.inviteAutoOpen"),
                    tr("friends.invite"), JOptionPane.INFORMATION_MESSAGE);
            if (done != null) done.run();
        });
    }

    /**
     * 21.12.2026 (гаммер: «На 26.4 треба зробити попередження що гри з другом немає ... і в запросити. Вже кілька людей на
     * це жалілись»): під версію збірки мода для гри через інтернет немає (пошук вже пройшов, {@link FriendPlay#netModKnown}),
     * тож друг не зайде. Попередити одразу, а не після відправки збірки. true: попереджено, далі не йти.
     */
    static boolean warnNoMod(Window owner, Instance in) {
        if (!Boolean.FALSE.equals(com.gummer.launcher.manage.FriendPlay.netModKnown(in))) return false;
        JOptionPane.showMessageDialog(owner, shown(panel(tr("friends.noModFor", com.gummer.launcher.manage.FriendPlay.netVersionOf(in), in.getTitle()), null)),
                tr("friends.invite"), JOptionPane.WARNING_MESSAGE);
        return true;
    }

    /**
     * 29.11.2026: «Пустити» посеред гри другу, в якого ще немає цієї збірки: та сама відправка, що і «Запросити в гру»,
     * але без вікна «Тепер запусти збірку» (гра вже йде, світ відкриває агент); наприкінці лише сповіщення.
     */
    static void sendForJoin(Window owner, Launcher launcher, Instance in, String who) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return; // 20.12.2026: поки йде встановлення
        SendTask task = new SendTask(launcher, in, who);
        run(owner, launcher, task, tr("friends.sendTitle"), tr("friends.sendText", who, in.getTitle()), ok ->
                Toasts.done(FunIcon.Kind.SEND, tr("friends.join.packSentTitle", who), tr("friends.join.packSent", who, in.getTitle())));
    }

    /**
     * Картка «Зі списку друзів» у «Грі з другом»: вибрати друга і покликати його в цю збірку. Без входу в акаунт ГК
     * чи без друзів: підказка, що зробити.
     */
    static void pickFriendAndSend(Window owner, Launcher launcher, Instance in, Runnable done) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return; // 20.12.2026: поки йде встановлення
        if (warnNoMod(owner, in)) return;
        if (com.gummer.launcher.account.ServerAccount.saved() == null) {
            JOptionPane.showMessageDialog(owner, shown(panel(tr("friends.needLogin"), null)), tr("friends.invite"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Friends.State s = Friends.state();
        if (s == null || s.friends.isEmpty()) {
            JOptionPane.showMessageDialog(owner, shown(panel(s == null ? tr("friends.noNet") : tr("friends.noFriendsYet"), null)),
                    tr("friends.invite"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        java.util.List<Friends.Friend> sorted = new java.util.ArrayList<Friends.Friend>(s.friends);
        sorted.sort((a, b) -> a.online != b.online ? (a.online ? -1 : 1) : a.nick.compareToIgnoreCase(b.nick));
        JComboBox<Friends.Friend> box = new JComboBox<Friends.Friend>(sorted.toArray(new Friends.Friend[0]));
        box.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int idx, boolean sel, boolean focus) {
                Friends.Friend f = (Friends.Friend) v;
                String text = f == null ? "" : f.nick + "   (" + (f.online ? tr("friends.online") : PeopleView.status(s, f)) + ")";
                return super.getListCellRendererComponent(l, text, idx, sel, focus);
            }
        });
        JPanel p = panel(tr("friends.pickFriend", in.getTitle()), null);
        p.add(box, "gaptop 6");
        JTextArea how = new JTextArea(tr("friends.inviteHow"));
        how.setLineWrap(true);
        how.setWrapStyleWord(true);
        how.setEditable(false);
        how.setOpaque(false);
        p.add(how, "gaptop 10, wmin 0");
        Object[] options = {tr("friends.inviteSend"), tr("friends.cancel")};
        // 30.11.2026 (власник: «тисну "запросити в гру" ... нічого не стається»): без freeze JOptionPane падав з NPE
        // «xTotal is null» (FlatLaf + MigLayout з текстом, що переноситься, як 18.11), і вікно не з'являлось
        com.gummer.launcher.look.LookUi.freeze(p);
        int r = JOptionPane.showOptionDialog(owner, p, tr("friends.invite"), JOptionPane.OK_CANCEL_OPTION,
                JOptionPane.PLAIN_MESSAGE, null, options, options[0]);
        Friends.Friend f = (Friends.Friend) box.getSelectedItem();
        if (r != 0 || f == null) return;
        send(owner, launcher, in, f.nick, done);
    }

    static final class SendTask implements Callable<String>, ProgressObservable {
        private final Launcher launcher;
        private final Instance in;
        private final String who;
        private volatile String status = tr("friends.stepPrepare");
        private volatile double progress = -1;
        private volatile ProgressObservable inner;
        private volatile java.util.List<String> exportedMods = java.util.Collections.emptyList();

        SendTask(Launcher launcher, Instance in, String who) {
            this.launcher = launcher;
            this.in = in;
            this.who = who;
        }

        @Override
        public String call() throws Exception {
            // 1. мод для гри через інтернет: без нього друг не зайде (світ не відкриється для інтернету)
            if (!FriendPlay.readyForInternet(in)) {
                status = tr("friends.stepMod");
                FriendPlay.Result r = FriendPlay.setup(in, true, false);
                // 17.12.2026 (тікет #473, Fabric 26.4.1): мода для гри через інтернет під цю версію гри ще немає (e4mc до 26.3,
                // e4all лише для snapshot і rc 26.4). Раніше запрошення все одно йшло, світ відкривався лише для локальної
                // мережі, і друг з іншого дому не міг зайти. Тепер запрошення не надсилається, і гравець бачить чому
                if (r == null || !r.internet()) throw FriendTransfer.error("no_friend_mod");
            }
            // 2. файл збірки: спершу з ресурспаками і шейдерами, завеликий: без них
            File tmp = new File(launcher.getTemporaryDir(), "friend-" + System.currentTimeMillis() + ".mrpack");
            tmp.getParentFile().mkdirs();
            String id = null;
            try {
                export(tmp, true);
                if (tmp.length() > FriendTransfer.MAX_SIZE) {
                    log.info("Friend pack with resource packs is " + tmp.length() + " bytes, exporting without them");
                    export(tmp, false);
                }
                if (tmp.length() > FriendTransfer.MAX_SIZE) throw FriendTransfer.error("pack_too_big");
                // 3. запрошення
                inner = null;
                status = tr("friends.stepInvite");
                progress = -1;
                String[] ld = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
                String mc = ModrinthBrowse.gameVersionOf(in);
                // 03.12.2026: у pack_id номер збірки і відбиток модів, які поїхали у файлі (BuildId): у кого вже є та сама
                // збірка з тими самими модами (автор, друг, якому її передали файлом), той не качає її ще раз
                String packId = BuildId.packId(BuildId.ensure(in.getDir()), BuildId.fingerprint(exportedMods));
                JsonNode resp = Friends.act("invite", "nick", who, "pack", in.getTitle(), "pack_id", packId,
                        "mc", mc == null ? "" : mc, "loader", ld == null || ld.length == 0 ? "" : ld[0]);
                id = resp.path("id").asText("");
                if (id.isEmpty()) throw FriendTransfer.error("server_error");
                // 4. файл на сервер
                final long total = tmp.length();
                status = tr("friends.stepUpload", mb(0), mb(total));
                progress = 0;
                FriendTransfer.upload(id, tmp, have -> {
                    status = tr("friends.stepUpload", mb(have), mb(total));
                    progress = total > 0 ? (double) have / total : -1;
                });
                id = null; // успіх: не скасовувати
                Friends.refreshNow();
                return "ok";
            } finally {
                tmp.delete();
                if (id != null) cancelQuietly(id);
            }
        }

        private void export(File tmp, boolean packs) throws Exception {
            MrpackExport ex = new MrpackExport(in, tmp, packs, false);
            ex.launcher = launcher;
            ex.writeBuildId = false; // номер у pack_id
            inner = ex;
            ex.call();
            exportedMods = ex.exportedMods;
        }

        @Override
        public double getProgress() {
            ProgressObservable i = inner;
            return i != null ? i.getProgress() : progress;
        }

        @Override
        public String getStatus() {
            ProgressObservable i = inner;
            return i != null ? tr("friends.stepExport") + " " + i.getStatus() : status;
        }
    }

    private static void cancelQuietly(String id) {
        try {
            Friends.act("invite_cancel", "id", id);
        } catch (Exception e) {
            log.log(Level.INFO, "Could not cancel the invite after a failed upload", e);
        }
    }

    static String mb(long bytes) {
        return String.format(java.util.Locale.ROOT, "%.1f", bytes > 0 ? Math.max(0.1, bytes / 1048576.0) : 0); // мала збірка не «0.0 МБ»
    }

    // ------------------------------------------------------------------ 18.12.2026: збірка в чаті та особистих

    /**
     * Гаммер: «Додай можливість ділитись збіркою в чаті та в пп». Файл збірки (як у запрошенні, без мода для гри через
     * інтернет) на сервер на 7 днів; {@code tag} отримує позначку {@code [gcpack:id]} для повідомлення.
     */
    /**
     * 20.12.2026, паті «Грати разом»: та сама збірка для всіх у паті. Спершу мод для гри через інтернет (без нього світ
     * не відкриється), далі файл на сервер; {@code tag} отримує позначку збірки.
     */
    static void shareForParty(Window owner, Launcher launcher, Instance in, Consumer<String> tag) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return;
        ShareTask task = new ShareTask(launcher, in);
        task.friendMod = true;
        run(owner, launcher, task, tr("share.sendTitle"), tr("share.sendText", in.getTitle()), tag);
    }

    /** 20.12.2026: лідер паті відкриває світ, а мода для гри через інтернет у збірці ще немає: поставити і далі. */
    static void prepareHost(Window owner, Launcher launcher, final Instance in, Runnable then) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return;
        class Prepare implements Callable<Boolean>, ProgressObservable {
            @Override
            public Boolean call() throws Exception {
                FriendPlay.Result r = FriendPlay.setup(in, true, false);
                if (r == null || !r.internet() || !FriendPlay.hasFriendMod(in)) throw FriendTransfer.error("no_friend_mod");
                return true;
            }

            @Override
            public double getProgress() {
                return -1;
            }

            @Override
            public String getStatus() {
                return tr("friends.stepMod");
            }
        }
        run(owner, launcher, new Prepare(), tr("community.party.host"), tr("friends.stepMod"), ok -> then.run());
    }

    static void share(Window owner, Launcher launcher, Instance in, Consumer<String> tag) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return; // 20.12.2026: поки йде встановлення
        run(owner, launcher, new ShareTask(launcher, in), tr("share.sendTitle"), tr("share.sendText", in.getTitle()), tag);
    }

    static final class ShareTask implements Callable<String>, ProgressObservable {
        private final Launcher launcher;
        private final Instance in;
        private volatile String status = tr("friends.stepPrepare");
        private volatile double progress = -1;
        private volatile ProgressObservable inner;
        /** Спершу поставити мод для гри через інтернет, якщо його немає. */
        private boolean friendMod;
        /** 27.12.2026: файл для посилання «Гра з другом» ({@link PlayLink}), {@link #call} поверне його номер. */
        boolean play;
        /** Файл уже їде на сервер. */
        volatile boolean uploading;

        ShareTask(Launcher launcher, Instance in) {
            this.launcher = launcher;
            this.in = in;
        }

        @Override
        public String call() throws Exception {
            if (friendMod && !FriendPlay.readyForInternet(in)) {
                status = tr("friends.stepMod");
                FriendPlay.Result r = FriendPlay.setup(in, true, false);
                if (r == null || !r.internet()) throw FriendTransfer.error("no_friend_mod");
            }
            String[] ld = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
            String mc = ModrinthBrowse.gameVersionOf(in), loader = ld == null || ld.length == 0 ? "" : ld[0];
            PlayLink.Made made = play ? PlayLink.make(com.gummer.launcher.account.PlayingNow.title(in),
                    BuildId.packId(BuildId.ensure(in.getDir()), BuildId.fingerprint(in)), mc, loader) : null;
            if (made != null && made.ready) return made.id;
            File tmp = new File(launcher.getTemporaryDir(), "share-" + System.currentTimeMillis() + ".mrpack");
            tmp.getParentFile().mkdirs();
            String id = null;
            try {
                java.util.List<String> mods = export(tmp, true);
                if (tmp.length() > FriendTransfer.MAX_SIZE) mods = export(tmp, false);
                if (tmp.length() > FriendTransfer.MAX_SIZE) throw FriendTransfer.error("pack_too_big");
                inner = null;
                progress = -1;
                if (made == null) {
                    id = com.gummer.launcher.account.Community.shareNew(in.getTitle(), BuildId.packId(BuildId.ensure(in.getDir()), BuildId.fingerprint(mods)), mc, loader);
                    if (id.isEmpty()) throw FriendTransfer.error("server_error");
                }
                final long total = tmp.length();
                status = tr("friends.stepUpload", mb(0), mb(total));
                progress = 0;
                uploading = true;
                FriendTransfer.upload(made == null ? id : made.id, tmp, have -> {
                    status = tr("friends.stepUpload", mb(have), mb(total));
                    progress = total > 0 ? (double) have / total : -1;
                });
                if (made != null) return made.id;
                String tag = com.gummer.launcher.account.Community.shareTag(id);
                id = null;
                return tag;
            } finally {
                tmp.delete();
                if (id != null) cancelQuietly(id);
            }
        }

        private java.util.List<String> export(File tmp, boolean packs) throws Exception {
            MrpackExport ex = new MrpackExport(in, tmp, packs, false);
            ex.launcher = launcher;
            ex.writeBuildId = false;
            inner = ex;
            ex.call();
            return ex.exportedMods;
        }

        @Override
        public double getProgress() {
            ProgressObservable i = inner;
            return i != null ? i.getProgress() : progress;
        }

        @Override
        public String getStatus() {
            ProgressObservable i = inner;
            return i != null ? tr("friends.stepExport") + " " + i.getStatus() : status;
        }
    }

    /** Встановити збірку з повідомлення: та сама перевірка файлу, що і в запрошенні. Вже є така сама: просто вибрати. */
    static void installShare(Window owner, Launcher launcher, Invite i) {
        installShare(owner, launcher, i, null, null);
    }

    /**
     * 20.12.2026: і збірка зі спільноти ({@code pub}: публікація, файл з неї, а не з запрошення); {@code done} отримує
     * мою збірку, нову чи ту, що вже була.
     */
    static void installShare(Window owner, Launcher launcher, Invite i, com.gummer.launcher.account.Hub.Item pub, Consumer<Instance> done) {
        installShare(owner, launcher, i, pub, false, done);
    }

    /** {@code stranger}: збірка від незнайомого гравця (публічне лоббі), моди без перевірки встановити не можна. */
    static void installShare(Window owner, Launcher launcher, Invite i, com.gummer.launcher.account.Hub.Item pub, boolean stranger, Consumer<Instance> done) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return; // 20.12.2026: поки йде встановлення
        Instance mine = installedFor(launcher, i);
        if (mine != null) {
            launcher.getConfig().setLastInstance(mine.getName());
            Consumer<String> show = com.gummer.launcher.ui.UiHooks.showInstance;
            if (show != null) show.accept(mine.getName());
            Toasts.done(FunIcon.Kind.BOX, tr("share.installedTitle"), tr("share.already", mine.getTitle(), i.nick));
            if (done != null) done.accept(mine);
            return;
        }
        CheckTask check = new CheckTask(launcher, i);
        check.pub = pub;
        check.done = done;
        check.stranger = stranger;
        run(owner, launcher, check, tr("share.installTitle"), tr("friends.installText", i.nick, i.pack),
                report -> afterCheck(owner, launcher, i, check, report, true));
    }

    // ------------------------------------------------------------------ встановити

    /** Встановити збірку з запрошення {@code i} (його вже прийнято, файл на сервері). */
    static void install(Window owner, Launcher launcher, Invite i) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return; // 20.12.2026: поки йде встановлення
        // 03.12.2026 (власник: «мене вем запросив зі збіркою з якою я його запрошував, і в мене її скачує ше раз»): та
        // сама збірка з тими самими модами вже є (моя власна, яку друг отримав від мене, чи від іншого друга, чи з
        // файлу): не качаємо, одразу чекаємо світ друга
        Instance mine = installedFor(launcher, i);
        if (mine != null) {
            log.info("Friend invite " + i.id + ": the build is already here as " + mine.getName() + ", not downloading it again");
            FriendJoin.rememberInvite(i.id, mine.getName());
            FriendWait.afterInstall(owner, launcher, i, mine.getName(), "");
            return;
        }
        CheckTask check = new CheckTask(launcher, i);
        run(owner, launcher, check, tr("friends.installTitle"), tr("friends.installText", i.nick, i.pack),
                report -> afterCheck(owner, launcher, i, check, report, false));
    }

    /** 27.12.2026: збірка за посиланням «Гра з другом»: те саме, що з запрошення, але без акаунта. */
    static void installLink(Window owner, Launcher launcher, PlayLink.Info link) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return;
        Invite i = link.toInvite();
        CheckTask check = new CheckTask(launcher, i);
        check.link = link;
        run(owner, launcher, check, tr("friends.installTitle"), tr("friends.installText", i.nick, i.pack),
                report -> afterCheck(owner, launcher, i, check, report, false));
    }

    static final class CheckTask implements Callable<FriendPackCheck.Report>, ProgressObservable {
        private final Launcher launcher;
        private final Invite i;
        final File dir;
        /** 20.12.2026: файл публікації спільноти (null: запрошення чи збірка з чату) і що зробити після встановлення. */
        private com.gummer.launcher.account.Hub.Item pub;
        private Consumer<Instance> done;
        private boolean stranger;
        private PlayLink.Info link;
        /** Моя збірка, з якою зайду до друга і без цієї, або null. */
        private volatile Instance mine;
        private volatile String status = tr("friends.stepDownload", mb(0), "?");
        private volatile double progress = -1;

        /** 22.12.2026: збірка зі «Спільноти» чи з лоббі незнайомця це не «Збірка від друга». */
        private String title() {
            return tr(pub != null || stranger ? "share.installTitle" : "friends.installTitle");
        }

        CheckTask(Launcher launcher, Invite i) {
            this.launcher = launcher;
            this.i = i;
            this.dir = new File(launcher.getTemporaryDir(), "friend-pack-" + System.currentTimeMillis());
        }

        @Override
        public FriendPackCheck.Report call() throws Exception {
            dir.mkdirs();
            File file = new File(dir, "pack.mrpack");
            // 21.12.2026: автор міг оновити збірку, поки сторінка чи список були відкриті: беремо файл, що є зараз
            if (pub != null) pub = com.gummer.launcher.account.Hub.info(pub.id).item;
            final long total = pub != null ? pub.size : i.packSize;
            java.util.function.LongConsumer step = got -> {
                status = tr("friends.stepDownload", mb(got), total > 0 ? mb(total) : "?");
                progress = total > 0 ? (double) got / total : -1;
            };
            if (pub != null) com.gummer.launcher.account.Hub.download(pub, file, step);
            else if (link != null) PlayLink.download(link, file, step);
            else FriendTransfer.download(i.id, i.packSize, i.packSha, file, step);
            status = tr("friends.stepCheck");
            progress = -1;
            FriendPackCheck.Report r = FriendPackCheck.check(file, dir);
            file.delete();
            if (pub == null && !r.blocked()) mine = com.gummer.launcher.manage.SamePack.find(r.clean, builds(launcher));
            Friends.refreshNow();
            return r;
        }

        @Override
        public double getProgress() {
            return progress;
        }

        @Override
        public String getStatus() {
            return status;
        }
    }

    /**
     * 27.12.2026 (відгук у TikTok): файл друга вже тут, і видно, що збірка з потрібними модами в мене є: друга копія не
     * ставиться. {@code share}: збірка з чату чи особистих, світу друга не чекаємо.
     */
    private static void already(Window owner, Launcher launcher, Invite i, CheckTask check, Instance mine, boolean share) {
        log.info("Friend pack " + i.id + ": the same mods are already here as " + mine.getName() + ", not installing it again");
        cleanup(check.dir);
        FriendJoin.rememberSame(i.packId, mine);
        launcher.getConfig().setLastInstance(mine.getName());
        Consumer<String> show = com.gummer.launcher.ui.UiHooks.showInstance;
        if (show != null) show.accept(mine.getName());
        if (share) {
            FriendJoin.rememberInvite(i.id, mine.getName());
            Toasts.done(FunIcon.Kind.BOX, tr("share.installedTitle"), tr("share.already", mine.getTitle(), i.nick));
            if (check.done != null) check.done.accept(mine);
            return;
        }
        FriendJoin.remember(i.id, i.nick, i.pack, mine.getName());
        Friends.refreshNow();
        FriendWait.afterInstall(owner, launcher, i, mine.getName(), "", check.link);
    }

    private static void afterCheck(Window owner, Launcher launcher, Invite i, CheckTask check, FriendPackCheck.Report r, boolean share) {
        if (r.blocked()) {
            String why = !r.malware.isEmpty() ? tr("friends.packMalware", i.nick, String.join("\n", r.malware))
                    : tr("friends.packBroken", i.nick);
            JOptionPane.showMessageDialog(owner, shown(panel(why, null)), check.title(), JOptionPane.ERROR_MESSAGE);
            cleanup(check.dir);
            return;
        }
        if (check.mine != null) {
            already(owner, launcher, i, check, check.mine, share);
            return;
        }
        File pack = r.clean;
        if (r.doubtful()) {
            // 20.12.2026 (Іззя): можна взяти збірку без цих модів; у публікації спільноти їх не буває зовсім, тож «довіряю» там немає
            boolean hub = check.pub != null || check.stranger;
            Object[] options = hub ? new Object[]{tr("friends.packWithout"), tr("friends.cancel")}
                    : new Object[]{tr("friends.packWithout"), tr("friends.packInstallAnyway"), tr("friends.cancel")};
            int a = JOptionPane.showOptionDialog(owner, shown(panel(doubts(r, i.nick), doubtful(r))),
                    check.title(), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
            if (a == 0) {
                try {
                    pack = r.withoutUnknown();
                } catch (java.io.IOException e) {
                    cleanup(check.dir);
                    showError(owner, e);
                    return;
                }
            } else if (hub || a != 1) {
                cleanup(check.dir);
                return;
            }
        }
        final File clean = pack;
        MrpackPacks importer = new MrpackPacks();
        if (check.pub != null) importer.fromHub(check.pub);
        ListenableFuture<String> task = launcher.getExecutor().submit(() -> importer.importFile(launcher, clean));
        ObservableFuture<String> future = new ObservableFuture<String>(task, importer);
        ProgressDialog.showProgress(owner, future, check.title(), tr("mrpack.progressText", i.pack));
        future.addListener(() -> {
            cleanup(check.dir);
            String name;
            try {
                name = task.get();
            } catch (Exception e) {
                installError(owner, i.pack, e);
                return;
            }
            if (name == null) return;
            if (share) {
                // 18.12.2026: збірка з чату чи особистих: без очікування світу друга, просто вибрати її
                launcher.getConfig().setLastInstance(name);
                Consumer<String> show = com.gummer.launcher.ui.UiHooks.showInstance;
                if (show != null) show.accept(name);
                Toasts.done(FunIcon.Kind.BOX, tr("share.installedTitle"), tr("share.installed", i.pack, i.nick));
                FriendJoin.rememberInvite(i.id, name); // 20.12.2026: «Встановлено» на картці і без другої копії з неї ж
                if (check.done != null) whenListed(launcher, name, check.done);
                return;
            }
            FriendJoin.remember(i.id, i.nick, i.pack, name);
            whenListed(launcher, name, in -> FriendJoin.rememberSame(i.packId, in));
            // 03.12.2026: номер збірки друга (файл від нового лаунчера його вже приніс, це на випадок, якщо ні)
            String[] b = BuildId.parse(i.packId);
            Instance added = find(launcher.getInstances(), name);
            if (b != null && added != null && BuildId.of(added.getDir()) == null) BuildId.setQuietly(added.getDir(), b[0]);
            launcher.getConfig().setLastInstance(name);
            Consumer<String> show = com.gummer.launcher.ui.UiHooks.showInstance;
            if (show != null) show.accept(name);
            Friends.refreshNow();
            String extra = r.removed.isEmpty() ? "" : tr("friends.packRemoved", r.removed.size());
            // 30.11.2026 (власник: «вікно з індикаторами ... щоб гравець побачив, коли його друг відкриє світ»): замість
            // тексту «Готово! ... натисни «Приєднатись до друга»» вікно саме чекає світ друга і заходить
            FriendWait.afterInstall(owner, launcher, i, name, extra, check.link);
        }, SwingExecutor.INSTANCE);
    }

    /** 26.12.2026: збірка сервера ГК хоста: та сама перевірка файлу, що і в збірки від друга, і та сама згода на невідомі моди. */
    static void installHost(final Window owner, final Launcher launcher, final com.gummer.launcher.manage.HostInvite.Info h, final Consumer<Instance> done) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return;
        final HostTask look = new HostTask(launcher, h);
        final String title = tr("hostGuest.title"), text = tr("hostGuest.installing", h.name);
        run(owner, launcher, look, title, text, r -> {
            if (r.blocked()) {
                JOptionPane.showMessageDialog(owner, shown(panel(r.malware.isEmpty() ? tr("hostGuest.broken") : tr("hostGuest.malware", String.join("\n", r.malware)), null)),
                        title, JOptionPane.ERROR_MESSAGE);
                cleanup(look.dir);
                return;
            }
            if (r.doubtful() && !trust(owner, r, title)) {
                cleanup(look.dir);
                return;
            }
            final MrpackPacks importer = new MrpackPacks();
            importer.fromHost(h);
            final ListenableFuture<String> task = launcher.getExecutor().submit(() -> importer.importFile(launcher, r.clean));
            ObservableFuture<String> future = new ObservableFuture<String>(task, importer);
            ProgressDialog.showProgress(owner, future, title, text);
            future.addListener(() -> {
                cleanup(look.dir);
                String name;
                try {
                    name = task.get();
                } catch (Exception e) {
                    installError(owner, h.name, e);
                    return;
                }
                if (name == null) return;
                FriendJoin.rememberInvite(h.key(), name);
                launcher.getConfig().setLastInstance(name);
                Consumer<String> show = com.gummer.launcher.ui.UiHooks.showInstance;
                if (show != null) show.accept(name);
                whenListed(launcher, name, done);
            }, SwingExecutor.INSTANCE);
        });
    }

    private static final class HostTask implements Callable<FriendPackCheck.Report>, ProgressObservable {
        private final com.gummer.launcher.manage.HostInvite.Info h;
        final File dir;
        private volatile String status = tr("friends.stepPrepare");

        HostTask(Launcher launcher, com.gummer.launcher.manage.HostInvite.Info h) {
            this.h = h;
            this.dir = new File(launcher.getTemporaryDir(), "host-pack-" + System.currentTimeMillis());
        }

        @Override
        public FriendPackCheck.Report call() throws Exception {
            dir.mkdirs();
            File file = new File(dir, "pack.mrpack");
            boolean ok = false;
            try {
                com.gummer.launcher.manage.HostInvite.download(h.code, file, got -> status = tr("friends.stepDownload", mb(got), "?"));
                status = tr("friends.stepCheck");
                FriendPackCheck.Report r = FriendPackCheck.check(file, dir);
                file.delete();
                ok = true;
                return r;
            } finally {
                if (!ok) cleanup(dir);
            }
        }

        @Override
        public double getProgress() {
            return -1;
        }

        @Override
        public String getStatus() {
            return status;
        }
    }

    /** Моди, яких немає на сайтах, або підозрілі: гравець вирішує, встановлювати чи ні. */
    static boolean trust(Window owner, FriendPackCheck.Report r, String title) {
        Object[] o = {tr("friends.packInstallAnyway"), tr("friends.cancel")};
        return JOptionPane.showOptionDialog(owner, shown(panel(doubts(r, null), doubtful(r))), title, JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, o, o[1]) == 0;
    }

    /** Текст про моди, яким лаунчер не може довіряти: спершу підробки, далі невідомі та підозрілі. */
    private static String doubts(FriendPackCheck.Report r, String nick) {
        StringBuilder t = new StringBuilder();
        if (r.fakes()) t.append(tr("friends.packFake"));
        if (!r.unknown.isEmpty()) {
            if (t.length() > 0) t.append("\n\n");
            t.append(nick == null ? tr("friends.packUnknownFile", r.unknown.size()) : tr("friends.packUnknown", nick, r.unknown.size()));
        }
        if (!r.suspicious.isEmpty()) {
            if (t.length() > 0) t.append("\n\n");
            t.append(nick == null ? tr("friends.packSuspiciousFile") : tr("friends.packSuspicious", nick));
        }
        return t.toString();
    }

    private static String doubtful(FriendPackCheck.Report r) {
        StringBuilder names = new StringBuilder();
        for (FriendPackCheck.Unknown u : r.unknown) if (u.pretends != null) names.append("⛔ ").append(tr("friends.packFakeLine", u.name, u.pretends)).append('\n');
        for (FriendPackCheck.Unknown u : r.unknown) if (u.pretends == null) names.append("• ").append(u.name).append('\n');
        for (String x : r.suspicious) names.append("⚠ ").append(x).append('\n');
        return names.toString().trim();
    }

    /** Перевірка файлу збірки, обраного на ПК. */
    private static final class LookTask implements Callable<FriendPackCheck.Report>, ProgressObservable {
        private final File file, dir;

        LookTask(File file, File dir) {
            this.file = file;
            this.dir = dir;
        }

        @Override
        public FriendPackCheck.Report call() throws Exception {
            dir.mkdirs();
            try {
                return FriendPackCheck.look(file, dir);
            } catch (java.io.IOException e) {
                log.info("Pack file check failed: " + e); // без мережі чи дивний zip: імпорт сам скаже, що не так
                return null;
            } finally {
                cleanup(dir);
            }
        }

        @Override
        public double getProgress() {
            return -1;
        }

        @Override
        public String getStatus() {
            return tr("friends.stepCheck");
        }
    }

    /**
     * 20.12.2026 (Іззя: «взлом легкий насправді виходить зараз тупо через підробку мода»): перед імпортом файлу .mrpack чи
     * .zip з ПК (його міг скинути хтось у Discord) ті самі перевірки модів, що в збірки від друга. {@code go}: імпортувати
     * цей файл (той самий або 23.12.2026 копію без невідомих модів).
     */
    static void trusted(final Window owner, Launcher launcher, File file, final Consumer<File> go) {
        if (file.isDirectory()) {
            go.accept(file);
            return;
        }
        File dir = new File(launcher.getTemporaryDir(), "pack-look-" + System.currentTimeMillis());
        run(owner, launcher, new LookTask(file, dir), tr("mrpack.progressTitle"), tr("mrpack.progressText", file.getName()), r -> {
            if (r == null) {
                go.accept(file);
                return;
            }
            if (!r.malware.isEmpty()) {
                JOptionPane.showMessageDialog(owner, shown(panel(tr("friends.packMalwareFile", String.join("\n", r.malware)), null)),
                        tr("mrpack.progressTitle"), JOptionPane.ERROR_MESSAGE);
                return;
            }
            Object[] options = {tr("friends.packWithout"), tr("friends.packInstallAnyway"), tr("friends.cancel")};
            int a = JOptionPane.showOptionDialog(owner, shown(panel(doubts(r, null), doubtful(r))), tr("mrpack.progressTitle"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[0]);
            if (a == 1) go.accept(file);
            else if (a == 0) run(owner, launcher, new SafeTask(launcher, file, r), tr("mrpack.progressTitle"), tr("mrpack.progressText", file.getName()), go);
        });
    }

    /** Копія файлу збірки без модів, яким лаунчер не довіряє, у тимчасовій теці; зникає разом із закриттям лаунчера. */
    private static final class SafeTask implements Callable<File>, ProgressObservable {
        private final Launcher launcher;
        private final File file;
        private final FriendPackCheck.Report report;

        SafeTask(Launcher launcher, File file, FriendPackCheck.Report report) {
            this.launcher = launcher;
            this.file = file;
            this.report = report;
        }

        @Override
        public File call() throws Exception {
            File dir = new File(launcher.getTemporaryDir(), "pack-safe-" + System.currentTimeMillis());
            dir.mkdirs();
            dir.deleteOnExit();
            File out = new File(dir, file.getName());
            out.deleteOnExit();
            return report.withoutUnknown(out);
        }

        @Override
        public double getProgress() {
            return -1;
        }

        @Override
        public String getStatus() {
            return tr("friends.stepCheck");
        }
    }

    /** Список збірок перечитується у фоні, тож нова збірка з'являється в ньому за мить після встановлення. */
    private static void whenListed(final Launcher launcher, final String name, final Consumer<Instance> done) {
        final long until = System.currentTimeMillis() + 15_000;
        final javax.swing.Timer t = new javax.swing.Timer(150, null);
        t.addActionListener(e -> {
            Instance in = find(launcher.getInstances(), name);
            if (in == null && System.currentTimeMillis() < until) return;
            t.stop();
            done.accept(in);
        });
        t.setInitialDelay(0);
        t.start();
    }

    private static void cleanup(File dir) {
        File[] files = dir.listFiles();
        if (files != null) for (File f : files) {
            if (f.isDirectory()) cleanup(f);
            else f.delete();
        }
        dir.delete();
    }

    // ------------------------------------------------------------------ приєднатись

    /**
     * Моя збірка для цього запрошення або null (тоді качати). По черзі: встановлена саме з цього запрошення; та сама
     * збірка за номером і відбитком модів ({@link BuildId}, друг на лаунчері від 1.43.6); у друга старий лаунчер: як
     * раніше, за «нік друга + назва збірки».
     */
    static Instance installedFor(Launcher launcher, Invite i) {
        if (launcher == null) return null;
        com.skcraft.launcher.InstanceList all = launcher.getInstances();
        String name = FriendJoin.instanceForInvite(i.id, n -> find(all, n) != null);
        if (name != null) return find(all, name);
        if (BuildId.parse(i.packId) != null) return BuildId.match(builds(launcher), i.packId, i.mc, i.loader);
        name = FriendJoin.instanceFor(null, i.nick, i.pack, n -> find(all, n) != null);
        return name == null ? null : find(all, name);
    }

    /** Знімок списку збірок. */
    static java.util.List<Instance> builds(Launcher launcher) {
        com.skcraft.launcher.InstanceList all = launcher.getInstances();
        java.util.List<Instance> list = new java.util.ArrayList<Instance>();
        for (int k = 0; k < all.size(); k++) list.add(all.get(k));
        return list;
    }

    static Instance find(com.skcraft.launcher.InstanceList all, String name) {
        for (int k = 0; k < all.size(); k++) {
            Instance in = all.get(k);
            if (name.equals(in.getName()) && in.isLocal()) return in;
        }
        return null;
    }

    /** Запустити мою збірку і одразу зайти у світ друга. */
    static void join(Window owner, Instance mine, String address) {
        if (com.skcraft.launcher.dialog.ProgressDialog.refuseWhileBusy(owner)) return; // 20.12.2026: поки йде встановлення
        Consumer<Instance> launch = com.gummer.launcher.ui.UiHooks.launchInstance;
        if (launch == null) {
            JOptionPane.showMessageDialog(owner, tr("friends.joinManual", address), tr("friends.join"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // 22.12.2026: вхід з оверлею посеред гри. Другий Minecraft поруч нікому не потрібен: спершу закрити цей
        final com.gummer.launcher.util.RunningGame now = GameOverlay.game();
        if (now != null) {
            Object[] o = {tr("overlay.switch.go"), tr("friends.cancel")};
            if (JOptionPane.showOptionDialog(GameOverlay.window(), KidUi.dialogText(tr("overlay.switch.text"), 380), tr("overlay.switch.title"), JOptionPane.DEFAULT_OPTION,
                    JOptionPane.QUESTION_MESSAGE, null, o, o[0]) != 0) return;
            GameOverlay.leave(now, () -> join(null, mine, address));
            return;
        }
        FriendJoin.joinOnNextLaunch(mine.getName(), address);
        if (owner != null) owner.dispose();
        launch.accept(mine);
    }

    // ------------------------------------------------------------------ спільне

    static <T> void run(Window owner, Launcher launcher, Callable<T> work, String title, String text, Consumer<T> ok) {
        ListenableFuture<T> task = launcher.getExecutor().submit(work);
        ObservableFuture<T> future = new ObservableFuture<T>(task, (ProgressObservable) work);
        ProgressDialog.showProgress(owner, future, title, text);
        future.addListener(() -> {
            T r;
            try {
                r = task.get();
            } catch (Exception e) {
                showError(owner, e);
                return;
            }
            ok.accept(r);
        }, SwingExecutor.INSTANCE);
    }

    /** 25.12.2026 (тікет #669): збірка не встановилась: вікно з причиною, а не «Щось пішло не так (IOException)». */
    private static void installError(Window owner, String pack, Exception e) {
        Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
        if (t instanceof CancellationException || t instanceof InterruptedException) return;
        if (t instanceof com.gummer.launcher.account.ServerAccount.AccountException) {
            showError(owner, e);
            return;
        }
        com.skcraft.launcher.swing.SwingHelper.showErrorDialog(owner, tr("friends.packInstallFailed", pack), tr("friends.tab"), t);
    }

    private static void showError(Window owner, Exception e) {
        Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
        if (t instanceof CancellationException || t instanceof InterruptedException) return;
        JOptionPane.showMessageDialog(owner, FriendsPanel.errorText(t), tr("friends.tab"), JOptionPane.WARNING_MESSAGE);
    }

    /**
     * 30.11.2026: панель з текстом, що переноситься, для JOptionPane лише з розміром, порахованим наперед
     * ({@link com.gummer.launcher.look.LookUi#freeze}), інакше FlatLaf падає з NPE «xTotal is null» і вікно не з'являється.
     */
    private static JPanel shown(JPanel p) {
        return com.gummer.launcher.look.LookUi.freeze(p);
    }

    private static JPanel panel(String text, String list) {
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, fillx", "[440:440:,grow,fill]", ""));
        JTextArea t = new JTextArea(text) {
            @Override
            public FontMetrics getFontMetrics(Font f) { // 23.12.2026: на 125% довгий рядок обрізався на пів літери
                return com.gummer.launcher.look.ScreenMetrics.of(f, super.getFontMetrics(f), getGraphicsConfiguration());
            }
        };
        t.setLineWrap(true);
        t.setWrapStyleWord(true);
        t.setEditable(false);
        t.setOpaque(false);
        t.setBorder(null);
        p.add(t, "wmin 0");
        if (list != null) {
            JTextArea l = new JTextArea(list, Math.min(8, list.split("\n").length), 30);
            l.setEditable(false);
            JScrollPane sp = new JScrollPane(l);
            p.add(sp, "gaptop 8");
        }
        return p;
    }
}
