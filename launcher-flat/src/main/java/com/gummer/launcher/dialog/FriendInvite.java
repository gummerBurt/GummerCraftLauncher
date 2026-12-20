package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.BuildId;
import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.account.FriendPackCheck;
import com.gummer.launcher.account.FriendTransfer;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.Friends.Invite;
import com.gummer.launcher.manage.FriendPlay;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.modrinth.MrpackExport;
import com.gummer.launcher.modrinth.MrpackPacks;
import com.google.common.util.concurrent.ListenableFuture;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.util.SwingExecutor;
import lombok.extern.java.Log;
import net.miginfocom.swing.MigLayout;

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
     * 29.11.2026: «Пустити» посеред гри другу, в якого ще немає цієї збірки: та сама відправка, що і «Запросити в гру»,
     * але без вікна «Тепер запусти збірку» (гра вже йде, світ відкриває агент); наприкінці лише сповіщення.
     */
    static void sendForJoin(Window owner, Launcher launcher, Instance in, String who) {
        SendTask task = new SendTask(launcher, in, who);
        run(owner, launcher, task, tr("friends.sendTitle"), tr("friends.sendText", who, in.getTitle()), ok ->
                Toasts.show(FunIcon.Kind.SEND, tr("friends.join.packSentTitle", who), tr("friends.join.packSent", who, in.getTitle()), null));
    }

    /**
     * Картка «Зі списку друзів» у «Грі з другом»: вибрати друга і покликати його в цю збірку. Без входу в акаунт ГК
     * чи без друзів: підказка, що зробити.
     */
    static void pickFriendAndSend(Window owner, Launcher launcher, Instance in, Runnable done) {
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
                String text = f == null ? "" : f.nick + "   (" + tr(f.online ? "friends.online" : "friends.offline") + ")";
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
        JTextArea relay = new JTextArea(tr("friends.relayNote"));
        relay.setLineWrap(true);
        relay.setWrapStyleWord(true);
        relay.setEditable(false);
        relay.setOpaque(false);
        relay.setFont(relay.getFont().deriveFont(12f));
        p.add(relay, "gaptop 6, wmin 0");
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
            if (!FriendPlay.hasFriendMod(in)) {
                status = tr("friends.stepMod");
                FriendPlay.Result r = FriendPlay.setup(in, FriendPlay.Mode.INTERNET, true, false);
                // 17.12.2026 (тікет #473, Fabric 26.4.1): мода для гри через інтернет під цю версію гри ще немає (e4mc до 26.3,
                // e4all лише для snapshot і rc 26.4). Раніше запрошення все одно йшло, світ відкривався лише для локальної
                // мережі, і друг з іншого дому не міг зайти. Тепер запрошення не надсилається, і гравець бачить чому
                if (r == null || r.mod == null) throw FriendTransfer.error("no_friend_mod");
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
        return String.format(java.util.Locale.ROOT, "%.1f", bytes / 1048576.0);
    }

    // ------------------------------------------------------------------ 18.12.2026: збірка в чаті та особистих

    /**
     * Гаммер: «Додай можливість ділитись збіркою в чаті та в пп». Файл збірки (як у запрошенні, без мода для гри через
     * інтернет) на сервер на 7 днів; {@code tag} отримує позначку {@code [gcpack:id]} для повідомлення.
     */
    static void share(Window owner, Launcher launcher, Instance in, Consumer<String> tag) {
        run(owner, launcher, new ShareTask(launcher, in), tr("share.sendTitle"), tr("share.sendText", in.getTitle()), tag);
    }

    static final class ShareTask implements Callable<String>, ProgressObservable {
        private final Launcher launcher;
        private final Instance in;
        private volatile String status = tr("friends.stepPrepare");
        private volatile double progress = -1;
        private volatile ProgressObservable inner;

        ShareTask(Launcher launcher, Instance in) {
            this.launcher = launcher;
            this.in = in;
        }

        @Override
        public String call() throws Exception {
            File tmp = new File(launcher.getTemporaryDir(), "share-" + System.currentTimeMillis() + ".mrpack");
            tmp.getParentFile().mkdirs();
            String id = null;
            try {
                java.util.List<String> mods = export(tmp, true);
                if (tmp.length() > FriendTransfer.MAX_SIZE) mods = export(tmp, false);
                if (tmp.length() > FriendTransfer.MAX_SIZE) throw FriendTransfer.error("pack_too_big");
                inner = null;
                progress = -1;
                String[] ld = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
                String mc = ModrinthBrowse.gameVersionOf(in);
                String packId = BuildId.packId(BuildId.ensure(in.getDir()), BuildId.fingerprint(mods));
                id = com.gummer.launcher.account.Community.shareNew(in.getTitle(), packId, mc, ld == null || ld.length == 0 ? "" : ld[0]);
                if (id.isEmpty()) throw FriendTransfer.error("server_error");
                final long total = tmp.length();
                status = tr("friends.stepUpload", mb(0), mb(total));
                progress = 0;
                FriendTransfer.upload(id, tmp, have -> {
                    status = tr("friends.stepUpload", mb(have), mb(total));
                    progress = total > 0 ? (double) have / total : -1;
                });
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
        Instance mine = installedFor(launcher, i);
        if (mine != null) {
            launcher.getConfig().setLastInstance(mine.getName());
            Consumer<String> show = com.gummer.launcher.ui.UiHooks.showInstance;
            if (show != null) show.accept(mine.getName());
            Toasts.show(FunIcon.Kind.BOX, tr("share.installedTitle"), tr("share.already", mine.getTitle(), i.nick), null);
            return;
        }
        CheckTask check = new CheckTask(launcher, i);
        run(owner, launcher, check, tr("share.installTitle"), tr("friends.installText", i.nick, i.pack),
                report -> afterCheck(owner, launcher, i, check, report, true));
    }

    // ------------------------------------------------------------------ встановити

    /** Встановити збірку з запрошення {@code i} (його вже прийнято, файл на сервері). */
    static void install(Window owner, Launcher launcher, Invite i) {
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

    static final class CheckTask implements Callable<FriendPackCheck.Report>, ProgressObservable {
        private final Launcher launcher;
        private final Invite i;
        final File dir;
        private volatile String status = tr("friends.stepDownload", mb(0), "?");
        private volatile double progress = -1;

        CheckTask(Launcher launcher, Invite i) {
            this.launcher = launcher;
            this.i = i;
            this.dir = new File(launcher.getTemporaryDir(), "friend-pack-" + System.currentTimeMillis());
        }

        @Override
        public FriendPackCheck.Report call() throws Exception {
            dir.mkdirs();
            File file = new File(dir, "pack.mrpack");
            final long total = i.packSize;
            FriendTransfer.download(i.id, i.packSize, i.packSha, file, got -> {
                status = tr("friends.stepDownload", mb(got), total > 0 ? mb(total) : "?");
                progress = total > 0 ? (double) got / total : -1;
            });
            status = tr("friends.stepCheck");
            progress = -1;
            FriendPackCheck.Report r = FriendPackCheck.check(file, dir);
            file.delete();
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

    private static void afterCheck(Window owner, Launcher launcher, Invite i, CheckTask check, FriendPackCheck.Report r, boolean share) {
        if (r.blocked()) {
            String why = !r.malware.isEmpty() ? tr("friends.packMalware", i.nick, String.join("\n", r.malware))
                    : tr("friends.packBroken", i.nick);
            JOptionPane.showMessageDialog(owner, shown(panel(why, null)), tr("friends.installTitle"), JOptionPane.ERROR_MESSAGE);
            cleanup(check.dir);
            return;
        }
        if (!r.unknown.isEmpty() || !r.suspicious.isEmpty()) {
            StringBuilder names = new StringBuilder();
            for (FriendPackCheck.Unknown u : r.unknown) names.append("• ").append(u.name).append('\n');
            for (String x : r.suspicious) names.append("⚠ ").append(x).append('\n');
            String text = r.unknown.isEmpty() ? "" : tr("friends.packUnknown", i.nick, r.unknown.size());
            if (!r.suspicious.isEmpty()) text += (text.isEmpty() ? "" : "\n\n") + tr("friends.packSuspicious", i.nick);
            Object[] options = {tr("friends.packInstallAnyway"), tr("friends.cancel")};
            int a = JOptionPane.showOptionDialog(owner, shown(panel(text, names.toString().trim())),
                    tr("friends.installTitle"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE, null, options, options[1]);
            if (a != 0) {
                cleanup(check.dir);
                return;
            }
        }
        File clean = r.clean;
        MrpackPacks importer = new MrpackPacks();
        ListenableFuture<String> task = launcher.getExecutor().submit(() -> importer.importFile(launcher, clean));
        ObservableFuture<String> future = new ObservableFuture<String>(task, importer);
        ProgressDialog.showProgress(owner, future, tr("friends.installTitle"), tr("mrpack.progressText", i.pack));
        future.addListener(() -> {
            cleanup(check.dir);
            String name;
            try {
                name = task.get();
            } catch (Exception e) {
                showError(owner, e);
                return;
            }
            if (name == null) return;
            if (share) {
                // 18.12.2026: збірка з чату чи особистих: без очікування світу друга, просто вибрати її
                launcher.getConfig().setLastInstance(name);
                Consumer<String> show = com.gummer.launcher.ui.UiHooks.showInstance;
                if (show != null) show.accept(name);
                Toasts.show(FunIcon.Kind.BOX, tr("share.installedTitle"), tr("share.installed", i.pack, i.nick), null);
                return;
            }
            FriendJoin.remember(i.id, i.nick, i.pack, name);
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
            FriendWait.afterInstall(owner, launcher, i, name, extra);
        }, SwingExecutor.INSTANCE);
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
        String[] b = BuildId.parse(i.packId);
        if (b != null) {
            java.util.List<Instance> list = new java.util.ArrayList<Instance>();
            for (int k = 0; k < all.size(); k++) list.add(all.get(k));
            return BuildId.find(list, b[0], b[1]);
        }
        name = FriendJoin.instanceFor(null, i.nick, i.pack, n -> find(all, n) != null);
        return name == null ? null : find(all, name);
    }

    private static Instance find(com.skcraft.launcher.InstanceList all, String name) {
        for (int k = 0; k < all.size(); k++) {
            Instance in = all.get(k);
            if (name.equals(in.getName()) && in.isLocal()) return in;
        }
        return null;
    }

    /** Запустити мою збірку і одразу зайти у світ друга. */
    static void join(Window owner, Instance mine, String address) {
        Consumer<Instance> launch = com.gummer.launcher.ui.UiHooks.launchInstance;
        if (launch == null) {
            JOptionPane.showMessageDialog(owner, tr("friends.joinManual", address), tr("friends.join"), JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        FriendJoin.joinOnNextLaunch(mine.getName(), address);
        if (owner != null) owner.dispose();
        launch.accept(mine);
    }

    // ------------------------------------------------------------------ спільне

    private static <T> void run(Window owner, Launcher launcher, Callable<T> work, String title, String text, Consumer<T> ok) {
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
        JPanel p = new JPanel(new MigLayout("insets 0, wrap 1, fillx", "[440:440:,grow,fill]", ""));
        JTextArea t = new JTextArea(text);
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
