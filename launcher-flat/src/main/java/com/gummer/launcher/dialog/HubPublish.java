/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.google.common.util.concurrent.ListenableFuture;
import com.gummer.launcher.account.Feed;
import com.gummer.launcher.account.FriendTransfer;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.account.PlayingNow;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.UiPlace;
import com.gummer.launcher.manage.InstanceArt;
import com.gummer.launcher.manage.ModrinthBrowse;
import com.gummer.launcher.modrinth.MrpackExport;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.util.SwingExecutor;

import javax.imageio.IIOImage;
import javax.imageio.ImageIO;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.stream.MemoryCacheImageOutputStream;
import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 20.12.2026: публікація у спільноту (збірка чи інтерфейс), зміна опису і скрінів, оновлення файлу і встановлення
 * інтерфейсу. Моди збірки йдуть лише посиланнями ({@link MrpackExport#linksOnly}); чого немає на Modrinth і CurseForge,
 * автор бачить до публікації, а решта на сторінці збірки.
 */
final class HubPublish {

    private HubPublish() {
    }

    /** Що вийшло у файл. */
    private static final class Packed {
        private File file;
        private String mc = "", loader = "", loaderVersion = "", look = "";
        private int mods;
        private List<String> skipped = new ArrayList<String>();

        private String missing() {
            StringBuilder b = new StringBuilder();
            for (String s : skipped) {
                if (b.length() + s.length() > 1400) return b + "…";
                b.append(b.length() > 0 ? ", " : "").append(s);
            }
            return b.toString();
        }
    }

    // ------------------------------------------------------------------ роботи з вікном прогресу

    abstract static class Job<T> implements Callable<T>, ProgressObservable {
        volatile String status = tr("friends.stepPrepare");
        volatile double progress = -1;
        volatile ProgressObservable inner;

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

        void upload(String id, String kind, File f) throws IOException, InterruptedException {
            final long total = f.length();
            Hub.upload(id, kind, f, have -> {
                status = tr("friends.stepUpload", FriendInvite.mb(have), FriendInvite.mb(total));
                progress = total > 0 ? (double) have / total : -1;
            });
        }
    }

    /** 22.12.2026: рухомий інтерфейс показує себе на своїй сторінці. Не вдалось зняти: лишаються позначка і скріншот. */
    private static void clip(Job<?> job, Window owner, Instance in, String id, File file) throws InterruptedException {
        if (!LookPack.moves(file)) return;
        job.status = tr("community.pub.stepClip");
        job.progress = -1;
        try {
            byte[] gif = LookClip.record(owner, in);
            if (gif != null) Hub.shot(id, Hub.CLIP, gif);
        } catch (IOException | RuntimeException | java.lang.reflect.InvocationTargetException e) {
            java.util.logging.Logger.getLogger(HubPublish.class.getName()).log(java.util.logging.Level.WARNING, "Look animation not published", e);
        }
    }

    static <T> void run(final Window owner, Job<T> job, String title, String text, final Consumer<T> ok) {
        Launcher l = BuildShare.launcher;
        if (l == null || ProgressDialog.refuseWhileBusy(owner)) return;
        final ListenableFuture<T> task = l.getExecutor().submit(job);
        ObservableFuture<T> future = new ObservableFuture<T>(task, job);
        ProgressDialog.showProgress(owner, future, title, text);
        future.addListener(() -> {
            T r;
            try {
                r = task.get();
            } catch (Exception e) {
                Throwable t = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
                if (t instanceof CancellationException || t instanceof InterruptedException) return;
                say(owner, t instanceof TooBig ? t.getMessage() : CommunityDock.errorText(t), title, JOptionPane.WARNING_MESSAGE);
                return;
            }
            ok.accept(r);
        }, SwingExecutor.INSTANCE);
    }

    private static void say(Component owner, String text, String title, int type) {
        JOptionPane.showMessageDialog(owner, KidUi.dialogText(text, 400), title, type);
    }

    /** 24.12.2026 (тікет #639): «Файл занадто великий» не казав, скільки важить збірка і що саме прибрати. */
    static final class TooBig extends IOException {
        TooBig(File zip) throws IOException {
            super(tr("community.pub.tooBigBuild", com.gummer.launcher.crash.DiskCheck.human(zip.length()),
                    com.gummer.launcher.crash.DiskCheck.human(Hub.BUILD_MAX), heaviest(zip)));
        }
    }

    /** До трьох найважчих тек (чи файлів) у файлі збірки: «• config/fancymenu - 62 МБ». */
    static String heaviest(File zip) throws IOException {
        java.util.Map<String, Long> size = new java.util.HashMap<String, Long>();
        try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(zip)) {
            java.util.Enumeration<? extends java.util.zip.ZipEntry> all = z.entries();
            while (all.hasMoreElements()) {
                java.util.zip.ZipEntry e = all.nextElement();
                if (!e.getName().startsWith("overrides/")) continue;
                String[] part = e.getName().substring("overrides/".length()).split("/");
                size.merge(part.length > 1 ? part[0] + "/" + part[1] : part[0], Math.max(0, e.getCompressedSize()), Long::sum);
            }
        }
        List<java.util.Map.Entry<String, Long>> top = new ArrayList<java.util.Map.Entry<String, Long>>(size.entrySet());
        top.sort((a, b) -> Long.compare(b.getValue(), a.getValue()));
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < top.size() && i < 3; i++) {
            b.append("• ").append(top.get(i).getKey()).append(" - ").append(com.gummer.launcher.crash.DiskCheck.human(top.get(i).getValue())).append((char) 10);
        }
        return b.toString();
    }

    /** Файл збірки чи інтерфейсу. */
    private static final class PackJob extends Job<Packed> {
        private final Launcher launcher;
        private final Instance in;
        private final UiPlace place;
        private final String title;

        PackJob(Launcher launcher, Instance in, UiPlace place, String title) {
            this.title = title;
            this.launcher = launcher;
            this.in = in;
            this.place = place;
        }

        @Override
        public Packed call() throws Exception {
            Packed p = new Packed();
            p.file = new File(launcher.getTemporaryDir(), "hub-" + System.currentTimeMillis() + ".zip");
            p.file.getParentFile().mkdirs();
            boolean ok = false;
            try {
                if (place != null) {
                    LookPack.write(place, in, p.file);
                    p.look = place.madeIn();
                    if (p.file.length() > Hub.LOOK_MAX) throw FriendTransfer.error("pub_too_big");
                } else {
                    export(p, true);
                    if (p.file.length() > Hub.BUILD_MAX) export(p, false);
                    if (p.file.length() > Hub.BUILD_MAX) throw new TooBig(p.file);
                    String[] ld = ModrinthBrowse.loadersOf(ModrinthBrowse.Kind.MOD, in);
                    String mc = ModrinthBrowse.gameVersionOf(in);
                    p.mc = mc == null ? "" : mc;
                    p.loader = ld == null || ld.length == 0 ? "" : ld[0];
                    String[] v = MrpackExport.loaderOf(in);
                    p.loaderVersion = v == null || v.length < 2 || v[1] == null ? "" : v[1];
                }
                ok = true;
                return p;
            } finally {
                if (!ok) p.file.delete();
            }
        }

        private void export(Packed p, boolean packs) throws Exception {
            MrpackExport ex = new MrpackExport(in, p.file, packs, false);
            ex.launcher = launcher;
            ex.writeBuildId = false;
            ex.linksOnly = true;
            ex.title = title;
            inner = ex;
            ex.call();
            inner = null;
            p.mods = ex.modrinthLinks + ex.curseLinks;
            p.skipped = new ArrayList<String>(ex.skipped);
        }
    }

    /** Моди, яких немає на сайтах: автор вирішує, чи публікувати без них. */
    private static boolean agree(Window owner, Packed p, String title) {
        if (p.skipped.isEmpty()) return true;
        StringBuilder b = new StringBuilder();
        for (int i = 0; i < p.skipped.size() && i < 12; i++) b.append("• ").append(p.skipped.get(i)).append((char) 10);
        if (p.skipped.size() > 12) b.append("…").append((char) 10);
        Object[] o = {tr("community.pub.goOn"), tr("friends.cancel")};
        return JOptionPane.showOptionDialog(owner, KidUi.dialogText(tr("community.pub.skipped", b.toString()), 420), title, JOptionPane.DEFAULT_OPTION,
                JOptionPane.WARNING_MESSAGE, null, o, o[0]) == 0;
    }

    // ------------------------------------------------------------------ оновити файл опублікованого

    static void update(final Window owner, final Hub.Item i, final Runnable done) {
        update(owner, i, null, done);
    }

    /** {@code from}: збірка, яку пропонувати першою (null: встановлена з цієї публікації). */
    private static void update(final Window owner, final Hub.Item i, final Instance from, final Runnable done) {
        final Launcher l = BuildShare.launcher;
        if (l == null) return;
        if (i.isSchem()) {
            updateSchem(owner, l, i, done);
            return;
        }
        final UiPlace place = i.isLook() ? UiPlace.current() : null;
        final JTextArea news = i.isLook() ? null : Emoji.area("", 1, 20);
        final Instance in = pick(owner, i.isLook(), i.title, tr(i.isLook() ? "community.hub.updateLook" : "community.hub.update"), from != null ? from : source(l, i.id), news);
        if (in == null) return;
        final String title = tr("community.pub.updateTitle"), lookKey = place == null ? null : LookShots.key(place, in);
        run(owner, new PackJob(l, in, place, i.title), title, tr("share.sendText", in.getTitle()), p -> {
            if (!agree(owner, p, title)) {
                p.file.delete();
                return;
            }
            run(owner, new Job<Void>() {
                @Override
                public Void call() throws Exception {
                    try {
                        // 21.12.2026: «Що змінилось» іде перед файлом: його побачать ті, хто вже встановив збірку
                        if (news != null) Hub.next(i.id, news.getText().trim());
                        upload(i.id, i.kind, p.file);
                        if (i.isLook()) {
                            // знімок теж новий, якщо його колись зробив лаунчер, а не дібрав автор
                            BufferedImage img = lookKey == null || i.shots.length > 1 ? null : LookShots.full(lookKey);
                            if (img != null) Hub.shot(i.id, 0, jpeg(fit(img)));
                            clip(this, owner, in, i.id, p.file);
                        }
                        Hub.refreshMeta(i, p.mc, p.loader, p.mods, p.look, p.missing(), p.loaderVersion);
                        return null;
                    } finally {
                        p.file.delete();
                    }
                }
            }, title, tr("share.sendText", in.getTitle()), x -> {
                Toasts.done(FunIcon.Kind.ROCKET, title, tr(i.isLook() ? "community.pub.updated" : "community.pub.updatedBuild", i.title));
                done.run();
            });
        });
    }

    /** Новий файл опублікованої схематики. */
    private static void updateSchem(final Window owner, final Launcher l, final Hub.Item i, final Runnable done) {
        final String title = tr("community.schem.update");
        final int w = 440;
        final JDialog d = DockUi.dialog(owner, title, true);
        final JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.BLUEPRINT, title, tr("community.schem.updateFrom", i.title), w));
        final JButton go = LookUi.primary(new JButton(tr("community.pub.updateGo")));
        go.setEnabled(false);
        final SchemUi.Pick pick = new SchemUi.Pick(w, null, (f, s, img) -> go.setEnabled(true), () -> DockUi.refit(d));
        c.add(pick);
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        go.addActionListener(e -> {
            final com.gummer.launcher.schem.Schem s = pick.schem;
            if (s == null) return;
            final File f = pick.found.file;
            final String mc = SchemUi.game(s, pick.found.in);
            d.dispose();
            run(owner, new Job<Void>() {
                @Override
                public Void call() throws Exception {
                    File up = SchemUi.packed(f, l.getTemporaryDir());
                    try {
                        upload(i.id, i.kind, up);
                        Hub.refreshSchem(i, mc, s);
                        return null;
                    } finally {
                        if (up != f) up.delete();
                    }
                }
            }, title, i.title, x -> {
                Toasts.done(FunIcon.Kind.ROCKET, title, tr("community.pub.updated", i.title));
                done.run();
            });
        });
        c.add(DockUi.buttons(cancel, go));
        DockUi.show(d, c, owner);
    }

    /** 23.12.2026: збірка, з якої автор публікував, інакше встановлена з цієї публікації. */
    private static Instance source(Launcher l, String pub) {
        for (int i = 0; i < l.getInstances().size(); i++) {
            Instance in = l.getInstances().get(i);
            if (in.isLocal() && pub.equals(com.gummer.launcher.prefs.LauncherPrefs.getString(MINE + in.getName(), ""))) return in;
        }
        return HubView.installed(l, pub);
    }

    /** Збірки, з яких можна публікувати (look: чий інтерфейс можна змінювати). */
    private static List<Instance> choices(boolean look) {
        List<Instance> out = new ArrayList<Instance>();
        Launcher l = BuildShare.launcher;
        if (l != null) for (int i = 0; i < l.getInstances().size(); i++) {
            Instance in = l.getInstances().get(i);
            if (look ? InstanceArt.supported(in) : MrpackExport.canExport(in)) out.add(in);
        }
        return out;
    }

    /** Лише збірки зі своїм інтерфейсом: звичайний викласти не можна. Немає жодної: усі, як були. */
    private static List<Instance> withLook(List<Instance> from) {
        UiPlace place = UiPlace.current();
        List<Instance> own = new ArrayList<Instance>();
        if (place != null) for (Instance in : from) if (LookPack.any(place, in)) own.add(in);
        return own.isEmpty() ? from : own;
    }

    private static JComboBox<Instance> box(List<Instance> from, Instance first) {
        JComboBox<Instance> b = new JComboBox<Instance>(from.toArray(new Instance[0]));
        b.setRenderer(new DefaultListCellRenderer() {
            @Override
            public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean focus) {
                JLabel c = (JLabel) super.getListCellRendererComponent(l, "", i, sel, focus);
                c.putClientProperty("html.disable", Boolean.TRUE);
                c.setText(v == null ? "" : ((Instance) v).getTitle());
                return c;
            }
        });
        if (first != null && from.contains(first)) b.setSelectedItem(first);
        return b;
    }

    /** {@code news}: поле «Що змінилось» під збіркою (null: немає). */
    private static Instance pick(Window owner, boolean look, String name, String title, Instance first, JTextArea news) {
        if (look && !lookReady(owner)) return null;
        List<Instance> from = choices(look);
        if (from.isEmpty()) {
            say(owner, tr("share.none"), title, JOptionPane.INFORMATION_MESSAGE);
            return null;
        }
        if (look && first == null) first = UiPlace.current().ownBuild();
        if (look) from = withLook(from);
        JComboBox<Instance> b = box(from, first);
        // 23.12.2026: не знаємо, з якої збірки публікували: вибір порожній. Стояла перша в списку, і викласти не той файл було б легко
        if (!look && from.size() > 1 && (first == null || !from.contains(first))) b.setSelectedIndex(-1);
        // 22.12.2026 (гаммер): інтерфейс вибирається з мініатюр, а не за назвою збірки
        LookPick looks = look ? new LookPick(b, 400, 2) : null;
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, fillx", "[grow,fill]", ""));
        p.add(KidUi.dialogText(tr(look ? "community.pub.updateFromLook" : "community.pub.updateFrom", name), 400));
        p.add(looks != null ? looks : b, "gaptop 8");
        if (news != null) {
            ((AbstractDocument) news.getDocument()).setDocumentFilter(new CommunityDock.Limit(Hub.NEWS));
            news.setLineWrap(true);
            news.setWrapStyleWord(true);
            news.setFont(b.getFont());
            news.setMargin(new Insets(8, 10, 8, 10));
            news.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
            news.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
            p.add(DockUi.plain(tr("community.pub.news"), 12.5f, true, LookTheme.palette().text2), "gaptop 10");
            p.add(new JScrollPane(news), "h 96!, gaptop 4");
            p.add(KidUi.dialogText(tr("community.pub.newsHint"), 400), "gaptop 4");
        }
        LookUi.freeze(p);
        Object[] o = {tr("community.pub.updateGo"), tr("friends.cancel")};
        while (JOptionPane.showOptionDialog(owner, p, title, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]) == 0) {
            if (b.getSelectedItem() != null) return (Instance) b.getSelectedItem();
            Toolkit.getDefaultToolkit().beep(); // збірку ще не обрано: вікно лишається
        }
        return null;
    }

    /** Під час редагування вигляд ще не збережено. */
    private static boolean lookReady(Window owner) {
        UiPlace p = UiPlace.current();
        if (p == null) return false; // головного вікна вже немає
        if (!p.isEditing()) return true;
        say(owner, tr("community.look.editing"), tr("community.hub.looks"), JOptionPane.INFORMATION_MESSAGE);
        return false;
    }

    // ------------------------------------------------------------------ вікно публікації

    /** {@code old}: змінити назву, опис і скріни цієї публікації; {@code done} отримує номер публікації. */
    static void open(final Window owner, String kind, final Hub.Item old, final Consumer<String> done) {
        open(owner, kind, old, null, done);
    }

    private static final String MINE = "hubMine:";

    /**
     * 22.12.2026 (гаммер: «має вести і на "Поділитися зі спільнотою"»): публікація саме цієї збірки з її меню чи налаштувань.
     * Уже опубліковану можна оновити, а не викладати вдруге.
     */
    static void share(final Window owner, final Instance in) {
        if (!CommunityDock.needLogin()) return;
        final String id = com.gummer.launcher.prefs.LauncherPrefs.getString(MINE + in.getName(), "");
        final Runnable fresh = () -> open(owner, Hub.BUILD, null, in, CommunityDock::openPub);
        if (id.isEmpty()) {
            fresh.run();
            return;
        }
        CommunityDock.background(() -> Hub.info(id).item, i -> {
            if (!i.by.mine()) { // інший акаунт
                fresh.run();
                return;
            }
            Object[] o = {tr("community.hub.update"), tr("community.pub.another"), tr("friends.cancel")};
            int r = JOptionPane.showOptionDialog(owner, KidUi.dialogText(tr("community.pub.already", in.getTitle(), i.title), 400), tr("community.pub.toCommunity"),
                    JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, o, o[0]);
            if (r == 0) update(owner, i, in, () -> CommunityDock.openPub(id));
            else if (r == 1) fresh.run();
        }, ex -> {
            boolean gone = ex instanceof com.gummer.launcher.account.ServerAccount.AccountException
                    && "pub_gone".equals(((com.gummer.launcher.account.ServerAccount.AccountException) ex).code);
            if (gone) fresh.run(); // публікацію видалено
            else CommunityDock.toastError(ex);
        });
    }

    /** Вигляд збірки, відкритої у вікні лаунчера. */
    static void shareLook(Window owner) {
        if (!CommunityDock.needLogin()) return;
        UiPlace p = UiPlace.current();
        open(owner, Hub.LOOK, null, p == null ? null : p.ownBuild(), CommunityDock::openPub);
    }

    /** Меню збірки: «Поділитися зі спільнотою», а у встановленої зі спільноти чи вже опублікованої ще її сторінка. Одне на всі вигляди. */
    static void menu(final Window owner, JPopupMenu m, final Instance in, Icon icon) {
        if (in == null || !in.isLocal() || com.skcraft.launcher.swing.InstanceTableModel.isBrowser(in)) return;
        if (MrpackExport.canExport(in)) {
            JMenuItem it = new JMenuItem(tr("community.pub.toCommunity"), icon);
            it.addActionListener(e -> share(owner, in));
            m.add(it);
        }
        String from = com.gummer.launcher.modrinth.HubPack.idOf(in);
        final String id = from.isEmpty() ? com.gummer.launcher.prefs.LauncherPrefs.getString(MINE + in.getName(), "") : from;
        if (id.isEmpty()) return;
        JMenuItem it = new JMenuItem(tr("community.pub.page"), icon);
        it.addActionListener(e -> CommunityDock.openPub(id));
        m.add(it);
    }

    /** Меню збірки: «Створити лоббі» з нею. */
    static void lobbyMenu(final Window owner, JPopupMenu m, final Instance in, Icon icon) {
        if (!in.isInstalled()) return;
        JMenuItem it = new JMenuItem(tr("myWorld.menu"), icon);
        it.addActionListener(e -> WorldWho.privacyDialog(owner, in));
        m.add(it);
    }

    /** {@code given}: збірка, з якої відкрито форму, або null. */
    private static void open(final Window owner, String kind, final Hub.Item old, Instance given, final Consumer<String> done) {
        if (Hub.SKIN.equals(kind)) {
            SkinPublish.open(owner, null, false, old, done);
            return;
        }
        boolean look = Hub.LOOK.equals(kind);
        if (old == null && !Hub.SCHEM.equals(kind)) {
            if (look && !lookReady(owner)) return;
            if (choices(look).isEmpty()) {
                say(owner, tr(look ? "community.look.noBuilds" : "share.none"), tr("community.hub.publish"), JOptionPane.INFORMATION_MESSAGE);
                return;
            }
        }
        new Form(owner, kind, old, given, done).show();
    }

    private static final class Form {
        private static final int W = 460;
        private final Window owner;
        private final String kind;
        private final boolean look, schem;
        private final Hub.Item old;
        private final Consumer<String> done;
        private final JDialog d;
        private final JTextField title = AccountUi.field(Emoji.field(""), tr("community.pub.titleHint"));
        private final JTextArea about = Emoji.area("", 1, 20); // висоту задає розкладка: з 6 рядками у порожньому полі висіла смуга прокрутки
        private final JTextArea note = KidUi.text(" ", 12.5f, false); // довга помилка переноситься, а не обрізається
        private final JComboBox<Instance> build;
        /** 22.12.2026: мініатюри інтерфейсів замість списку {@link #build}; null: публікується не інтерфейс. */
        private final LookPick looks;
        /** 22.12.2026: схематика замість збірки; null: публікується інше чи змінюється лише опис. */
        private final SchemUi.Pick pick;
        /** Категорії: у збірок і схематик. */
        private final HubFilters.TagPick tags;
        /** 21.12.2026: теги, які пише сам автор (і в збірок, і в інтерфейсів). */
        private final JTextField utags;
        /** В інтерфейсу одне місце: знімок робить лаунчер (22.12.2026, гаммер: «там достатньо автоматичного скріншота, нашо там 6»). */
        private final ShotTile[] shots;
        private final JLabel moving = new JLabel(" ");
        private final JButton go;
        /** 21.12.2026: незавершена публікація ({@link HubDraft}); скріншоти з диска ще читаються; форму вже надіслано. */
        private final HubDraft draft;
        private boolean restoring, sent;

        /** Назва, яку підставив лаунчер (назва збірки): сама по собі не чернетка. */
        private String named = "";

        Form(Window owner, String kind, Hub.Item old, Instance given, Consumer<String> done) {
            this.owner = owner;
            this.kind = kind;
            look = Hub.LOOK.equals(kind);
            schem = Hub.SCHEM.equals(kind);
            shots = new ShotTile[look ? 1 : Hub.SHOTS];
            this.old = old;
            this.done = done;
            String name = tr(old != null ? "community.hub.edit" : schem ? "community.schem.head" : look ? "community.pub.headLook" : "community.pub.headBuild");
            // 29.12.2026: нова публікація пишеться довго, лаунчер поруч працює; опис своєї збірки правиться швидко
            d = old == null ? DockUi.beside(owner, name) : DockUi.dialog(owner, name, true);
            LookTheme.Palette p = LookTheme.palette();
            // 22.12.2026: інтерфейс вибирають з мініатюр, тож вікно у дві колонки (ліворуч вони, праворуч решта форми): в одну
            // воно не вмістилось би за висотою вже на Full HD з масштабом 125%
            // 24.12.2026 (тікети #620 і #621): ноутбук 1920x1080 зі 125% це 816 точок заввишки, а формі треба до 970: у нього
            // зникали категорії і весь нижній ряд з «Опублікувати». На невисокому екрані решта форм теж у дві колонки
            final int height = LookUi.workHeight(owner != null ? owner : d);
            final boolean twin = !look && height < 980;
            final int wide = twin || look && old == null ? W * 2 + 24 : W;
            final JPanel all = DockUi.column(wide);
            JPanel c = all;
            c.add(DockUi.head(schem ? FunIcon.Kind.BLUEPRINT : look ? FunIcon.Kind.PALETTE : FunIcon.Kind.BOX, name, old != null ? null : tr(schem ? "community.schem.sub" : look ? "community.pub.subLook" : "community.pub.subBuild"), wide));
            draft = new HubDraft(old != null ? "edit-" + old.id : schem ? "new-schem" : look ? "new-look" : given == null ? "new-build" : "new-build-" + Integer.toHexString(given.getName().hashCode()));
            final HubDraft.Kept kept = draft.read();
            if (kept != null) c.add(draftRow(c));
            UiPlace place = UiPlace.current();
            List<Instance> from = schem ? new ArrayList<Instance>() : choices(look);
            if (look) from = withLook(from);
            // вікно без прокрутки має влізти і на ноутбук 1366x768
            boolean low = height < (twin ? 720 : 800);
            Instance first = place != null ? place.ownBuild() : null;
            if (kept != null) for (Instance in : from) if (in.getName().equals(kept.build)) first = in;
            if (given != null) first = given;
            build = old != null || schem ? null : box(from, first);
            looks = build == null || !look ? null : new LookPick(build, W, low ? 3 : 4);
            pick = old != null || !schem ? null : new SchemUi.Pick(W, kept == null ? null : kept.build, this::picked, () -> SwingUtilities.invokeLater(() -> DockUi.refit(d)));
            JPanel side = null; // права колонка: категорії та скріншоти
            if (twin) {
                c = half();
                side = half();
                all.add(halves(c, side));
            }
            if (pick != null) {
                c.add(label("community.schem.one"));
                c.add(pick);
            }
            if (looks != null) {
                JPanel left = half();
                left.add(label("community.pub.build"));
                left.add(looks);
                c = half();
                all.add(halves(left, c));
            } else if (build != null) {
                c.add(label("community.pub.build"));
                c.add(build, "h 36!");
            }
            if (build != null) {
                build.addActionListener(e -> {
                    note.setText(" "); // помилка була про попередню збірку
                    autoShots();
                });
            }
            c.add(label("community.pub.title"));
            ((AbstractDocument) title.getDocument()).setDocumentFilter(new CommunityDock.Limit(Hub.TITLE));
            c.add(title, "h 36!");
            c.add(label("community.pub.about"));
            ((AbstractDocument) about.getDocument()).setDocumentFilter(new CommunityDock.Limit(Hub.ABOUT));
            about.setLineWrap(true);
            about.setWrapStyleWord(true);
            about.setFont(title.getFont());
            about.setMargin(new Insets(8, 10, 8, 10));
            about.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
            about.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
            c.add(new JScrollPane(about), "h " + (low ? 62 : 110) + "!");
            tags = look ? null : new HubFilters.TagPick(W, kind, old == null ? java.util.Collections.<String>emptyList() : old.tags);
            if (side == null) side = c;
            if (tags != null) {
                side.add(label("community.pub.tags"));
                side.add(tags);
            }
            utags = HubFilters.tagField(old == null ? java.util.Collections.<String>emptyList() : old.utags, schem);
            c.add(label("community.utag.label"));
            c.add(utags, "h 36!");
            if (!look) side.add(label("community.pub.shots"));
            JPanel grid = new JPanel(look ? new GridLayout(1, 1) : new GridLayout(2, 3, 8, 8));
            grid.setOpaque(false);
            ShotTile.Host host = new ShotTile.Host() {
                @Override
                public Window window() {
                    return d;
                }

                @Override
                public Window launcher() {
                    Window m = CommunityDock.mainWindow(); // форму могли відкрити з «Керування збіркою»
                    return m != null ? m : Form.this.owner;
                }

                @Override
                public Instance build() {
                    if (pick != null) return pick.found == null ? null : pick.found.in;
                    return build == null ? null : (Instance) build.getSelectedItem();
                }

                @Override
                public ShotTile[] tiles() {
                    return shots;
                }

                @Override
                public BufferedImage saved(int n, Component who) {
                    return HubView.Pics.get(Form.this.old, n, true, who);
                }

                @Override
                public void note(String text) {
                    note.setText(text == null ? " " : text);
                }
            };
            for (int i = 0; i < shots.length; i++) grid.add(shots[i] = look ? new ShotTile(host, i, tr("community.pub.lookWait")).fixed() : new ShotTile(host, i, "+"));
            if (!look) side.add(grid, "h 176!");
            else if (old == null) { // у зміні назви й опису знімок не потрібен: його оновлює «Оновити»
                c.add(label("community.pub.lookShot"));
                // 1920x1080 з масштабом 125% це лише 816 точок заввишки
                int ph = low ? 176 : height < 900 ? 220 : W * 9 / 16;
                c.add(grid, "w " + Math.min(W, ph * 16 / 9) + "!, h " + ph + "!");
                moving.setFont(moving.getFont().deriveFont(12f));
                moving.setForeground(LookTheme.palette().text2);
                c.add(moving);
            }
            if (old != null) {
                title.setText(old.title);
                about.setText(old.about);
                for (int n : old.shots) if (n < shots.length) shots[n].was = true;
            }
            if (kept != null) {
                title.setText(kept.title);
                about.setText(kept.about);
                if (tags != null) tags.set(java.util.Arrays.asList(kept.tags.split(",")));
                utags.setText(kept.utags.replace(",", ", "));
            }
            if (old == null && !look && given != null) named = given.getTitle();
            if (kept == null && !named.isEmpty()) title.setText(named);
            if (old == null) {
                if (kept != null && kept.pictures()) restore(kept);
                else SwingUtilities.invokeLater(this::autoShots);
            }
            all.add(DockUi.fixed(KidUi.text(tr("community.pub.rules"), 12f, true), wide));
            note.setForeground(LookTheme.palette().danger);
            note.setSize(wide, Short.MAX_VALUE);
            note.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    SwingUtilities.invokeLater(() -> {
                        DockUi.refit(d);
                    });
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                }
            });
            all.add(note, "w " + wide + "!");
            JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
            cancel.addActionListener(e -> d.dispose());
            go = LookUi.primary(new JButton(tr(old != null ? "community.pub.save" : "community.hub.publish")));
            go.addActionListener(e -> go());
            all.add(DockUi.buttons(cancel, go));
            content = all;
        }

        private final JPanel content;

        /** Колонка форми завширшки W. */
        private static JPanel half() {
            JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 10", "[" + W + "!,fill]", ""));
            p.setOpaque(false);
            return p;
        }

        private static JPanel halves(JPanel left, JPanel right) {
            JPanel two = new JPanel(Mig.of("insets 0, gap 24 0", "[" + W + "!,fill][" + W + "!,fill]", "[top]"));
            two.setOpaque(false);
            two.add(left);
            two.add(right);
            return two;
        }

        /** Обрано схематику: її назва і малюнок одразу у формі, своє гравець не втрачає. */
        private void picked(com.gummer.launcher.schem.SchemFiles.Found f, com.gummer.launcher.schem.Schem s, BufferedImage img) {
            note.setText(" ");
            String t = title.getText().trim();
            if (t.isEmpty() || t.equals(named)) {
                named = SchemUi.Pick.title(f, s);
                title.setText(named);
            }
            if (shots[0].image == null || shots[0].auto) {
                if (img == null) shots[0].clear();
                else shots[0].auto(img);
            }
        }

        /** Скріншоти чернетки. Знімок інтерфейсу робиться заново: вигляд міг змінитись. */
        private void restore(final HubDraft.Kept kept) {
            restoring = true;
            CommunityDock.background(() -> {
                kept.load();
                return null;
            }, r -> {
                restoring = false;
                if (!d.isDisplayable()) return;
                boolean any = false;
                for (int i = 0; i < shots.length && i < kept.shots.length; i++) {
                    if (kept.shots[i] == null || look || schem && kept.auto[i] || shots[i].image != null && !shots[i].auto) continue;
                    if (kept.auto[i]) shots[i].auto(kept.shots[i]);
                    else shots[i].set(kept.shots[i]);
                    any = true;
                }
                if (look || !any) autoShots();
            }, ex -> {
                restoring = false;
                autoShots();
            });
        }

        /** «Форму заповнено з того, що ти не опублікував» і «Почати заново». */
        private JComponent draftRow(final JPanel column) {
            final JPanel row = new JPanel(new BorderLayout(8, 0));
            row.setOpaque(false);
            row.add(DockUi.plain(tr("community.pub.draft"), 12.5f, false, LookTheme.palette().text2), BorderLayout.CENTER);
            JButton again = LookUi.secondary(new JButton(tr("community.pub.draftDrop")));
            // перший фокус інакше на «Почати заново», і Enter одразу стер би чернетку
            d.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowOpened(java.awt.event.WindowEvent e) {
                    title.requestFocusInWindow();
                }
            });
            again.addActionListener(e -> {
                draft.drop();
                title.setText(old == null ? "" : old.title);
                about.setText(old == null ? "" : old.about);
                if (tags != null) tags.set(old == null ? java.util.Collections.<String>emptyList() : old.tags);
                utags.setText(old == null ? "" : String.join(", ", old.utags));
                if (old == null) {
                    for (ShotTile s : shots) s.clear();
                    autoShots();
                }
                column.remove(row);
                DockUi.refit(d);
            });
            row.add(again, BorderLayout.EAST);
            return row;
        }

        /** Форму закрито без публікації: зберегти, якщо гравець щось у ній зробив. */
        private void keep() {
            if (sent || restoring) return;
            HubDraft.Kept k = new HubDraft.Kept();
            k.title = title.getText();
            k.about = about.getText();
            k.tags = tags == null ? "" : tags.value();
            k.utags = HubFilters.tagValue(utags);
            boolean own = false;
            if (old == null) {
                Instance in = build == null ? null : (Instance) build.getSelectedItem();
                k.build = pick != null ? pick.found == null ? "" : pick.found.file.getPath() : in == null ? "" : in.getName();
                k.shots = new BufferedImage[shots.length];
                k.auto = new boolean[shots.length];
                for (int i = 0; i < shots.length; i++) {
                    k.shots[i] = shots[i].image;
                    k.auto[i] = shots[i].auto;
                    own |= shots[i].image != null && !shots[i].auto;
                }
            }
            boolean touched = old == null ? own || !k.title.trim().isEmpty() && !k.title.trim().equals(named.trim()) || !k.about.trim().isEmpty() || !k.tags.isEmpty() || !k.utags.isEmpty()
                    : !k.title.equals(old.title) || !k.about.equals(old.about) || !k.utags.equals(String.join(",", old.utags))
                    || tags != null && !new java.util.HashSet<String>(java.util.Arrays.asList(k.tags.split(","))).equals(new java.util.HashSet<String>(old.tags.isEmpty() ? java.util.Collections.singletonList("") : old.tags));
            if (touched) draft.write(k);
            else draft.drop();
        }

        void show() {
            d.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosed(java.awt.event.WindowEvent e) {
                    keep(); // форму закрито: чернетка
                }
            });
            DockUi.show(d, content, owner);
        }

        /*
         * 20.12.2026, гаммер: «збірки спільноти - опублікувати - нехай підтягне скріншоти зі скріншотів гравця, якщо такі
         * вже є» і «інтерфейси спільноти - скріншоти - нехай там автоматично з'являється скріншот інтерфейса який я оберу в
         * "збірка", а не той, який в мене зараз обраний». Скріни, які гравець обрав сам, не міняються.
         */
        private void autoShots() {
            final Instance in = build == null ? null : (Instance) build.getSelectedItem();
            if (in == null) return;
            if (look) {
                UiPlace place = UiPlace.current();
                if (place == null || !d.isDisplayable()) return;
                moving.setText(LookPack.moves(place, in) ? tr("community.pub.lookMoves") : " ");
                final String key = LookShots.key(place, in);
                // інтерфейс тримає власний знімок; немає його, лише коли збірку ще не відкривали
                CommunityDock.background(() -> LookShots.full(key), img -> {
                    if (!d.isDisplayable() || in != build.getSelectedItem()) return;
                    if (img != null) lookShot(img);
                    else if (!LookShots.busy()) LookShots.take(owner, in, made -> {
                        if (made != null) looks.show(in, made);
                        if (!d.isDisplayable()) return;
                        if (in == build.getSelectedItem()) lookShot(made);
                        else autoShots(); // поки знімали, вибрано іншу
                    });
                }, ex -> {
                });
                return;
            }
            final File dir = new File(in.getContentDir(), "screenshots");
            CommunityDock.background(() -> {
                List<BufferedImage> out = new ArrayList<BufferedImage>();
                File[] fs = dir.listFiles(f -> f.isFile() && f.getName().toLowerCase(java.util.Locale.ROOT).matches(".*[.](png|jpe?g)") && f.length() < 40L << 20);
                if (fs == null) return out;
                java.util.Arrays.sort(fs, (a, b) -> Long.compare(b.lastModified(), a.lastModified())); // нові першими
                for (File f : fs) {
                    if (out.size() >= Hub.SHOTS) break;
                    try {
                        BufferedImage img = LookPack.picture(Files.readAllBytes(f.toPath()));
                        if (img != null && img.getWidth() >= 160 && img.getHeight() >= 90) out.add(fit(img));
                    } catch (IOException e) {
                        // файл зайнятий грою чи битий: наступний
                    }
                }
                return out;
            }, out -> {
                if (!d.isDisplayable() || in != build.getSelectedItem()) return;
                for (ShotTile s : shots) if (s.auto) s.clear();
                for (ShotTile s : shots) if (s.image == null && !s.was && !out.isEmpty()) s.auto(out.remove(0));
            }, ex -> {
            });
        }

        private void lookShot(BufferedImage img) {
            if (shots[0].image != null && !shots[0].auto) return;
            if (img != null) shots[0].auto(img);
            else shots[0].clear(); // знімок попередньої збірки тут був би неправдою
        }

        private JLabel label(String key) {
            return DockUi.plain(tr(key), 12.5f, true, LookTheme.palette().text2);
        }

        private void go() {
            final String t = title.getText().trim(), a = about.getText().trim();
            int have = 0;
            for (ShotTile s : shots) if (s.image != null || s.was) have++;
            if (t.length() < 3) {
                note.setText(tr("community.pub.needTitle"));
                title.requestFocusInWindow();
                return;
            }
            if (pick != null && pick.schem == null) {
                note.setText(tr("community.schem.need"));
                return;
            }
            if (have == 0 && !(look && old != null)) {
                note.setText(tr(look ? "community.pub.lookNeed" : "community.pub.needShot"));
                return;
            }
            note.setText(" ");
            if (old != null) {
                save(t, a);
                return;
            }
            if (pick != null) {
                sendSchem(t, a);
                return;
            }
            final Instance in = (Instance) build.getSelectedItem();
            if (in == null) return;
            UiPlace place = look ? UiPlace.current() : null;
            if (look && (place == null || !LookPack.any(place, in))) {
                note.setText(tr("community.look.nothing"));
                return;
            }
            final String head = tr("community.hub.publish");
            run(d, new PackJob(BuildShare.launcher, in, place, t), head, tr("share.sendText", in.getTitle()), p -> {
                if (!agree(d, p, head)) {
                    p.file.delete();
                    return;
                }
                run(d, new Job<String>() {
                    @Override
                    public String call() throws Exception {
                        String id = null;
                        boolean ok = false;
                        try {
                            id = Hub.create(look ? Hub.LOOK : Hub.BUILD, t, a, p.mc, p.loader, p.mods, p.look, p.missing(), p.loaderVersion, tags == null ? "" : tags.value(),
                                    HubFilters.tagValue(utags));
                            if (id.isEmpty()) throw FriendTransfer.error("server_error");
                            status = tr("community.pub.stepShots");
                            sendShots(id);
                            upload(id, kind, p.file);
                            if (look) clip(this, owner, in, id, p.file);
                            Hub.done(id);
                            ok = true;
                            return id;
                        } finally {
                            p.file.delete();
                            if (!ok && id != null && !id.isEmpty()) {
                                try {
                                    Hub.delete(id); // чернетка без файлу нікому не потрібна
                                } catch (Exception ignored) {
                                    // сервер прибере покинуту чернетку сам за добу
                                }
                            }
                        }
                    }
                }, head, tr("share.sendText", in.getTitle()), id -> {
                    sent = true;
                    draft.drop();
                    if (!look) com.gummer.launcher.prefs.LauncherPrefs.set(MINE + in.getName(), id);
                    d.dispose();
                    Toasts.done(FunIcon.Kind.ROCKET, tr("community.pub.doneTitle"), tr("community.pub.done", t));
                    done.accept(id);
                });
            });
        }

        private void sendSchem(final String t, final String a) {
            final com.gummer.launcher.schem.Schem s = pick.schem;
            final File f = pick.found.file;
            final String mc = SchemUi.game(s, pick.found.in);
            run(d, new Job<String>() {
                @Override
                public String call() throws Exception {
                    String id = null;
                    boolean ok = false;
                    File up = SchemUi.packed(f, BuildShare.launcher.getTemporaryDir());
                    try {
                        id = Hub.createSchem(t, a, mc, s, tags.value(), HubFilters.tagValue(utags));
                        if (id.isEmpty()) throw FriendTransfer.error("server_error");
                        status = tr("community.pub.stepShots");
                        sendShots(id);
                        upload(id, kind, up);
                        Hub.done(id);
                        ok = true;
                        return id;
                    } finally {
                        if (up != f) up.delete();
                        if (!ok && id != null && !id.isEmpty()) {
                            try {
                                Hub.delete(id); // чернетка без файлу нікому не потрібна
                            } catch (Exception ignored) {
                                // сервер прибере покинуту чернетку за добу
                            }
                        }
                    }
                }
            }, tr("community.hub.publish"), t, id -> {
                sent = true;
                draft.drop();
                d.dispose();
                Toasts.done(FunIcon.Kind.ROCKET, tr("community.pub.doneTitle"), tr("community.pub.done", t));
                done.accept(id);
            });
        }

        private void sendShots(String id) throws IOException {
            for (int i = 0; i < shots.length; i++) if (shots[i].image != null) Hub.shot(id, i, jpeg(shots[i].image));
        }

        private void save(final String t, final String a) {
            go.setEnabled(false);
            CommunityDock.background(() -> {
                Hub.edit(old.id, t, a, tags == null ? "" : tags.value(), HubFilters.tagValue(utags));
                sendShots(old.id);
                for (int i = 0; i < shots.length; i++) {
                    boolean had = false;
                    for (int n : old.shots) had |= n == i;
                    if (had && !shots[i].was && shots[i].image == null) Hub.shotDelete(old.id, i);
                }
                return null;
            }, r -> {
                sent = true;
                draft.drop();
                d.dispose();
                done.accept(old.id);
            }, ex -> {
                go.setEnabled(true);
                note.setText(CommunityDock.errorText(ex));
            });
        }
    }

    /** До 1600x1000, без прозорості. */
    static BufferedImage fit(BufferedImage src) {
        double k = Math.min(1, Math.min(1600.0 / src.getWidth(), 1000.0 / src.getHeight()));
        int w = Math.max(1, (int) Math.round(src.getWidth() * k)), h = Math.max(1, (int) Math.round(src.getHeight() * k));
        BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = out.createGraphics();
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
        g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
        g.drawImage(src, 0, 0, w, h, null);
        g.dispose();
        return out;
    }

    static byte[] jpeg(BufferedImage img) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        ImageWriter w = ImageIO.getImageWritersByFormatName("jpeg").next();
        try (MemoryCacheImageOutputStream out = new MemoryCacheImageOutputStream(bo)) {
            ImageWriteParam p = w.getDefaultWriteParam();
            p.setCompressionMode(ImageWriteParam.MODE_EXPLICIT);
            p.setCompressionQuality(0.9f);
            w.setOutput(out);
            w.write(null, new IIOImage(img, null, null), p);
        } finally {
            w.dispose();
        }
        return bo.toByteArray();
    }

    // ------------------------------------------------------------------ встановити інтерфейс

    /** «Встановити» на інтерфейсі: вибрати збірку, скачати, поставити; на картці «Повернути як було». */
    static void installLook(final Window owner, final Hub.Item i) {
        final Launcher l = BuildShare.launcher;
        if (l == null || !CommunityDock.needLogin()) return;
        UiPlace now = UiPlace.current();
        if (now != null && now.isEditing()) {
            lookReady(owner);
            return;
        }
        final String title = tr("community.hub.installLook");
        List<Instance> from = choices(true);
        if (from.isEmpty()) {
            say(owner, tr("community.look.noBuilds"), title, JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        // 22.12.2026 (гаммер: «пресет віндовс на класиці не працює»): у той вигляд, який відкрито; з нього інтерфейс видно і в інших
        final String made = i.look.isEmpty() ? com.gummer.launcher.FancyLauncher.LOOK_GLASS : i.look, lookId = now == null ? made : now.lookId();
        JComboBox<Instance> b = box(from, now == null ? null : now.ownBuild());
        LookPick looks = now == null ? null : new LookPick(b, 400, 2); // видно, чий інтерфейс зміниться
        final JCheckBox art = new JCheckBox(tr("community.look.art"), true);
        art.setOpaque(false);
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, fillx", "[grow,fill]", ""));
        p.add(KidUi.dialogText(tr("community.look.which", i.title), 400));
        p.add(looks != null ? looks : b, "gaptop 8");
        p.add(art, "gaptop 6");
        final JCheckBox every = new JCheckBox(tr("uiedit.all.check"), false);
        every.setOpaque(false);
        if (from.size() > 1) p.add(every);
        LookUi.freeze(p);
        Object[] o = {tr("share.install"), tr("friends.cancel")};
        if (JOptionPane.showOptionDialog(owner, p, title, JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]) != 0) return;
        final Instance in = (Instance) b.getSelectedItem();
        if (in == null) return;
        run(owner, new Job<LookPack.Read>() {
            @Override
            public LookPack.Read call() throws Exception {
                File f = new File(l.getTemporaryDir(), "look-" + System.currentTimeMillis() + ".zip");
                f.getParentFile().mkdirs();
                try {
                    Hub.download(i, f, got -> {
                        status = tr("friends.stepDownload", FriendInvite.mb(got), FriendInvite.mb(i.size));
                        progress = i.size > 0 ? (double) got / i.size : -1;
                    });
                    return LookPack.read(f);
                } finally {
                    f.delete();
                }
            }
        }, title, tr("friends.installText", i.by.nick, i.title), r -> {
            final Runnable undo;
            try {
                undo = r == null ? null : LookPack.apply(r, lookId, made, in, art.isSelected(), i.title);
            } catch (IOException e) {
                CommunityDock.toastError(e);
                return;
            }
            if (undo == null) {
                say(owner, tr("uiedit.share.badFile"), title, JOptionPane.WARNING_MESSAGE);
                return;
            }
            Consumer<String> show = UiHooks.showInstance;
            if (show != null) show.accept(in.getName());
            if (every.isSelected() && LookSpread.possible(in)) {
                LookSpread.run(in, art.isSelected() && r.hasBack(), undo);
                return;
            }
            Toasts.done(FunIcon.Kind.PALETTE, tr("community.look.doneTitle"), tr("community.look.done", i.title, in.getTitle()), 20000,
                    new String[]{tr("community.look.keep"), tr("community.look.undo")}, k -> {
                        if (k == 1) undo.run();
                    });
        });
    }
}
