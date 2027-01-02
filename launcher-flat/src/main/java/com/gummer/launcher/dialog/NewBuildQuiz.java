/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.manage.FpsPresets;
import com.gummer.launcher.manage.ModSets;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.ui.UiHooks;
import com.gummer.launcher.manage.InstanceCopies;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;

import javax.swing.*;
import java.awt.*;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.logging.Level;
import java.util.logging.Logger;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 28.11.2026 (власник: «під час встановлення збірки версії чи лоадера запитати, чи хоче ... встановити якийсь набір
 * модів на фпс, зручність, мапу, шейдери. Короче зробити зі встановлення збірки "опитувальник", де ... сам всьо
 * наклацає. Ну і там запропонувати йому все те що в "набори модів" з чекбоксами»).
 *
 * <p>Перед першим встановленням збірки Fabric, Quilt, Forge чи NeoForge з «Додати» (там, де працюють «Набори модів»,
 * {@link ModSets#available}): плитки-галочки «Більше ФПС», «Зручність», «Мапа», «Шейдери», «Атмосфера і звук», «Гра з
 * другом». Після встановлення гри вибране ставиться тими самими {@link ModSets} і {@link FpsPresets} (що не підходить
 * під цю гру, пропускається), сторінка «Усе готово!» каже, що поставлено, і «Граємо!» запускає гру (з «Грою з другом»
 * спершу помічник). Ваніль, модпаки, збірки GummerCraft і StalDayZ не питаються.</p>
 */
final class NewBuildQuiz {

    private static final Logger log = Logger.getLogger(NewBuildQuiz.class.getName());
    static final String FPS = "fps", FRIEND = "friend";
    /** Відповіді останньої сторінки майстра ({@link BuildWizard}): грати чи додати ще моди. */
    static final String PLAY = "play", MODS = "mods";
    private static final int TILE_W = 170;

    private NewBuildQuiz() {
    }

    private static String[] steps() {
        return new String[]{tr("quiz.step1"), tr("quiz.step2"), tr("quiz.step3"), tr("quiz.step4")};
    }

    /** Вибір з опитувальника ванілі для збірки з завантажувачем, куди перемкнулось встановлення (назва збірки -> набори). */
    private static final Map<String, Pending> PENDING = new java.util.concurrent.ConcurrentHashMap<String, Pending>();

    private static final class Pending {
        final Set<String> sets;
        /** ванільна копія-заготовка, з якої прийшли: прибрати, коли нова збірка встановлена і вибрана */
        final Instance drop;

        Pending(Set<String> sets, Instance drop) {
            this.sets = sets;
            this.drop = drop;
        }
    }

    /**
     * Опитувальник (модальний). null: питати не треба чи «Просто гра»; {@link UiHooks#CANCEL}: вікно закрито;
     * {@link UiHooks.Redirect}: ваніль з модами, ставити ту саму версію з завантажувачем.
     */
    static UiHooks.AfterInstall ask(Window owner, Launcher launcher, Instance instance) {
        if (instance == null) return null;
        Object decided = DECIDED.remove(instance.getName());
        if (decided != null) return decided == PLAIN ? null : (UiHooks.AfterInstall) decided;
        if (instance.isInstalled()) return null;
        // 17.12.2026 (тест 1.46, гаммер: після зміни версії «Встановити», а далі вікно наборів): копія і переведена на іншу
        // версію збірка вже мають свої моди, гра в них лише доставляється. Копія з «Додати» сюди не доходить: її
        // відповідь записано вище ({@link #decided}) ще до створення копії
        // 25.12.2026: перенесена з іншого лаунчера теж (інакше ваніль ставала іншою збіркою, без перенесених світів)
        com.fasterxml.jackson.databind.JsonNode info = com.gummer.launcher.modrinth.MrpackPacks.info(instance);
        if (instance.isCopy() || hasMods(instance) || info != null && info.hasNonNull("importedPath")) return null;
        return askFresh(owner, launcher, instance, true);
    }

    /** 22.12.2026: збірка з файла чи зі «Спільноти» вже має свої моди, хоч гру ще не встановлено: «Просто гра, без модів» тут неправда. */
    static boolean hasMods(Instance instance) {
        String[] jars = new java.io.File(instance.getContentDir(), "mods").list((dir, n) -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".jar"));
        return jars != null && jars.length > 0;
    }

    /**
     * Відповідь, дана ще до того, як збірку створено (копія з «Додати»), для збірки з назвою name: {@link #ask} поверне
     * її без вікна. 28.11.2026 (власник закрив опитувальник хрестиком, і лишилась порожня «Minecraft 26.3 (2) (не
     * встановлено до кінця)»): «Додати» на вже встановлену версію спершу робило копію, а вже потім питало.
     */
    private static final Map<String, Object> DECIDED = new java.util.concurrent.ConcurrentHashMap<String, Object>();
    private static final Object PLAIN = new Object();

    static void decided(String name, UiHooks.AfterInstall a) {
        DECIDED.put(name, a == null ? PLAIN : a);
    }

    /**
     * 25.12.2026 (гаммер: «в фінальному вікні "якщо хочеш додатково встановити моди, піди туди то"»): збірку перенесено з
     * іншого лаунчера. Після її встановлення та сама остання сторінка, що в майстрі: грати, додати моди чи просто
     * «Готово».
     *
     * @param others скільки збірок перенесено разом з нею (вони встановляться, коли їх запустять)
     * @param world  перенесено лише світ, а збірку для нього створено
     */
    static void moved(Launcher launcher, String name, int others, boolean world) {
        if (name == null || launcher.getInstances().isOffline()) return;
        Chosen c = new Chosen(new LinkedHashSet<String>());
        c.wizard = true;
        c.from = launcher;
        c.others = others;
        c.world = world;
        decided(name, c);
    }

    /** Як додати моди: три кроки (ваніль: що для модів потрібна інша збірка). */
    static void howMods(JPanel p, boolean mods, boolean world) {
        if (!mods) {
            p.add(KidUi.tipRow(FunIcon.Kind.PICKAXE, tr(world ? "final.vanillaWorld" : "final.vanilla")));
            return;
        }
        p.add(LookUi.title(tr("final.mods"), 15f), "gaptop 4");
        p.add(KidUi.stepRow(1, FunIcon.Kind.WRENCH, tr("final.mods.1")));
        p.add(KidUi.stepRow(2, FunIcon.Kind.PICKAXE, tr("final.mods.2")));
        p.add(KidUi.stepRow(3, FunIcon.Kind.CHECK, tr("final.mods.3")));
    }

    /**
     * Опитувальник для нової збірки на основі base, ще до її створення (base може бути вже встановлена: це «Додати» ще
     * одну таку саму). Значення як у {@link #ask}. Не питає офлайн і там, де наборів немає.
     */
    static UiHooks.AfterInstall askBeforeCopy(Window owner, Launcher launcher, Instance base) {
        if (base == null || launcher.getInstances().isOffline()) return null;
        return askFresh(owner, launcher, base, false);
    }

    /** @param pick чи можна тут вибрати версію модлоадера (збірка ставиться сама, а не копія з неї) */
    private static UiHooks.AfterInstall askFresh(Window owner, Launcher launcher, Instance instance, boolean pick) {
        Pending pending = PENDING.remove(instance.getName());
        if (pending != null) {
            Chosen c = new Chosen(pending.sets);
            c.select = true;
            c.drop = pending.drop;
            return c;
        }
        UiHooks.AfterInstall a;
        if (instance.isVanilla()) {
            // 28.11.2026 (власник: «те саме в ванілу, але з кнопкою "Ні, я хочу повністю ванільну версію"»): моди
            // працюють лише з завантажувачем, тож вибрані набори ставляться в ту саму версію з Fabric (або NeoForge,
            // Forge, як у «Грі з другом»); ваніль лишається як є
            String mc = InstanceCopies.minecraftVersionOf(instance);
            Instance base = FriendPlayDialog.loaderFor(launcher, mc);
            if (base == null) return null;
            a = show(owner, launcher, null, true, instance.getTitle(), mc, InstanceCopies.kindTitleOf(base));
            if (a instanceof Chosen) {
                Instance target = base;
                if (base.isInstalled()) {
                    // ця версія з завантажувачем у гравця вже є (зі своїми модами): набори в окрему нову збірку
                    try {
                        target = copyOf(launcher, base, tr("quiz.vanillaCopyTitle", mc));
                    } catch (Exception ex) {
                        log.log(Level.WARNING, "Build quiz: copy of " + base.getName() + " failed", ex);
                        com.skcraft.launcher.swing.SwingHelper.showErrorDialog(owner, tr("quiz.vanillaFailed"), tr("errorTitle"), ex);
                        return UiHooks.CANCEL;
                    }
                }
                // 28.11.2026 (власник: «все одно ставиться і ваніль, і поряд фабрік з модами»): «Додати» на вже
                // встановлену версію спершу робить порожню ванільну копію, і вже на ній питає; гравець вибрав моди,
                // тож ця копія зайва. Прибирається лише після встановлення нової збірки (Chosen.run): поки тієї в
                // списку ще немає, список, не знайшовши вибраної збірки, падав на перший рядок, StalDayZ (власник,
                // 28.11: «лаунчер почав перестрибувати через сталдейз»)
                PENDING.put(target.getName(), new Pending(((Chosen) a).sets, instance));
                a = new Redirect(target);
                // вибір гравця тепер нова збірка: список, перечитуючись, тримається її, а не ванілі
                remember(launcher, target.getName());
            }
        } else {
            // 13.12.2026 (гаммер: «Перед "встановити" гравцю має запропонувати вибір лоадера ще перед встановленням ...
            // краще просто пропозицію перед встановленням - можна навіть ось в це вікно»): тут же версія модлоадера.
            // Наборів для цієї гри немає: вікно лише з версією
            boolean sets = ModSets.available(instance);
            Instance pinTo = pick && com.gummer.launcher.manage.LoaderVersion.beforeInstall(instance) != null ? instance : null;
            if (!sets && pinTo == null) return null;
            a = show(owner, launcher, pinTo, sets, instance.getTitle(), null, null);
        }
        log.info("Build quiz for " + instance.getName() + ": " + (a == UiHooks.CANCEL ? "closed" : a == null ? "plain"
                : a instanceof Redirect ? "sets in " + ((Redirect) a).target.getName() : "sets"));
        return a;
    }

    /**
     * Нова порожня збірка на основі base (як «Гра з другом» для ванілі): лише інший завантажувач, без файлів.
     * 28.11.2026 (власник: «"Необхідне оновлення" вічне, коли я під час встановлення модів на ванілу»): копія,
     * прочитана просто з instance.json, не має адреси маніфесту гри (її ставить лише перечитування списку збірок), і
     * Updater падав з «Необхідне оновлення», а кожна спроба робила ще одну копію. Адреса та сама, що в base.
     */
    /**
     * Прибрати невстановлену копію-«заготовку» (copy-*, без жодного файлу гри): лише метадані Copier і порожня тека
     * minecraft. Будь-що інше (світи, моди, налаштування) означає, що копія чиясь, і її не чіпаємо.
     */
    private static void dropEmptyCopy(Instance instance, java.io.File instancesDir) {
        try {
            if (instance.isInstalled() || instance.getName() == null
                    || !instance.getName().toLowerCase(java.util.Locale.ROOT).startsWith(InstanceCopies.PREFIX)) return;
            java.io.File dir = instance.getDir();
            if (dir == null || !dir.isDirectory() || !dir.getParentFile().equals(instancesDir)) return;
            java.util.Set<String> meta = new java.util.HashSet<String>(java.util.Arrays.asList(
                    "instance.json", "instance.json.bak", "copy-files.json", "minecraft", "fabric-loader.txt", "updates-check.json"));
            java.io.File[] top = dir.listFiles();
            if (top == null) return;
            for (java.io.File f : top) if (!meta.contains(f.getName())) return;
            java.io.File mc = new java.io.File(dir, "minecraft");
            if (mc.exists()) {
                try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.walk(mc.toPath())) {
                    if (s.anyMatch(java.nio.file.Files::isRegularFile)) return;
                }
            }
            try (java.util.stream.Stream<java.nio.file.Path> s = java.nio.file.Files.walk(dir.toPath())) {
                java.util.List<java.nio.file.Path> all = new java.util.ArrayList<java.nio.file.Path>();
                s.forEach(all::add);
                java.util.Collections.reverse(all);
                for (java.nio.file.Path p : all) java.nio.file.Files.deleteIfExists(p);
            }
            log.info("Build quiz: removed empty vanilla copy " + instance.getName());
        } catch (Exception ex) {
            log.log(Level.WARNING, "Build quiz: could not remove " + instance.getName(), ex);
        }
    }

    private static Instance copyOf(Launcher launcher, Instance base, String title) throws Exception {
        if (base.getManifestURL() == null) throw new java.io.IOException("No game manifest for " + base.getName());
        String name = new InstanceCopies.Copier(launcher, base, title, java.util.EnumSet.noneOf(InstanceCopies.Part.class)).call();
        java.io.File dir = new java.io.File(launcher.getInstancesDir(), name);
        Instance made = com.skcraft.launcher.persistence.Persistence.load(new java.io.File(dir, "instance.json"), Instance.class);
        made.setDir(dir);
        made.setName(name);
        made.setManifestURL(base.getManifestURL());
        return made;
    }

    /** Запам'ятати збірку як останній вибір гравця в обох режимах списку («Встановлені», «Усі»). */
    private static void remember(Launcher launcher, String name) {
        com.skcraft.launcher.Configuration c = launcher.getConfig();
        c.setLastInstance(name);
        c.setLastInstanceInstalled(name);
        c.setLastInstanceAll(name);
    }

    /** Вибрати збірку в списку головного вікна (після перечитування списку, щоб нова копія там уже була). */
    static void show(String name) {
        java.util.function.Consumer<String> s = UiHooks.showInstance;
        if (s != null) SwingUtilities.invokeLater(() -> s.accept(name));
    }

    /** Ваніль з модами: ставиться target. */
    static final class Redirect implements UiHooks.Redirect {
        final Instance target;

        Redirect(Instance target) {
            this.target = target;
        }

        @Override
        public Instance target() {
            return target;
        }

        @Override
        public void run(Window owner, Instance instance, Runnable then) {
            then.run();
        }
    }

    /** Плитки-галочки наборів; {@code on}: вже обрані. */
    static Map<String, KidUi.Tile> tiles(java.util.Collection<String> on) {
        Map<String, KidUi.Tile> tiles = new LinkedHashMap<String, KidUi.Tile>();
        tiles.put(FPS, new KidUi.Tile(FunIcon.Kind.ROCKET, titleOf(FPS), tr("sets.kid.fps"), TILE_W));
        tiles.put(ModSets.COMFORT, new KidUi.Tile(FunIcon.Kind.WRENCH, titleOf(ModSets.COMFORT), tr("sets.kid.comfort"), TILE_W));
        tiles.put(ModSets.MAP, new KidUi.Tile(FunIcon.Kind.MAP, titleOf(ModSets.MAP), tr("sets.kid.map"), TILE_W));
        tiles.put(ModSets.SHADERS, new KidUi.Tile(FunIcon.Kind.SUN, titleOf(ModSets.SHADERS), tr("sets.kid.shaders"), TILE_W));
        tiles.put(ModSets.AMBIENCE, new KidUi.Tile(FunIcon.Kind.MUSIC, titleOf(ModSets.AMBIENCE), tr("sets.kid.ambience"), TILE_W));
        if (UiHooks.friendPlay != null) tiles.put(FRIEND, new KidUi.Tile(FunIcon.Kind.FRIENDS, titleOf(FRIEND), tr("sets.kid.friend"), TILE_W));
        for (Map.Entry<String, KidUi.Tile> e : tiles.entrySet()) e.getValue().selectable(on.contains(e.getKey()));
        return tiles;
    }

    static String titleOf(String id) {
        return tr(FPS.equals(id) ? "sets.kid.fps.title" : FRIEND.equals(id) ? "friend.title" : "sets." + id + ".title");
    }

    /**
     * @param mc, loader для ванілі: версія гри і завантажувач, з яким підуть моди (інакше null)
     * @param pinTo нова збірка з модлоадером, якій тут вибирається версія модлоадера, або null
     * @param sets чи показувати набори (false: вікно лише з версією модлоадера)
     */
    private static UiHooks.AfterInstall show(Window owner, Launcher launcher, final Instance pinTo, final boolean sets,
                                             String buildTitle, String mc, String loader) {
        final boolean vanilla = loader != null;
        final JDialog d = new JDialog(owner, tr("quiz.window"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE); // 25.12.2026: хрестик лише ховав, і вікно лишалось у пам'яті
        final JPanel p = KidUi.column();
        if (!sets) {
            p.add(KidUi.header(FunIcon.Kind.BOX, tr("quiz.loaderOnlyTitle"), tr("quiz.loaderOnlySub", buildTitle)));
        } else {
            p.add(KidUi.header(vanilla ? FunIcon.Kind.GRASS : FunIcon.Kind.PARTY, tr(vanilla ? "quiz.vanillaTitle" : "quiz.title"), // 28.11.2026: ваніль і модова збірка питають по-різному
                    vanilla ? tr("quiz.vanillaSub", mc, loader) : tr("quiz.sub", buildTitle)));
        }
        p.add(new KidUi.Stepper(steps(), 0), "gaptop 4");

        final Map<String, KidUi.Tile> tiles = tiles(java.util.Collections.singleton(FPS));
        JPanel grid = new JPanel(Mig.of("insets 0, wrap 3, gap 10 10, fillx", "[grow,fill,sg t][grow,fill,sg t][grow,fill,sg t]", "[fill]"));
        grid.setOpaque(false);
        for (KidUi.Tile t : tiles.values()) grid.add(t, "wmin 0");
        if (sets) p.add(grid, "gaptop 2");
        else tiles.clear();
        final LoaderPick pick = pinTo != null ? new LoaderPick(launcher, pinTo) : null;
        if (pick != null) p.add(pick.row, "gaptop 6, growx");

        final UiHooks.AfterInstall[] answer = {UiHooks.CANCEL};
        final JButton go = KidUi.iconButton(LookUi.primary(new JButton(tr(vanilla ? "quiz.vanillaGo" : "quiz.go"))), FunIcon.Kind.PLAY);
        Runnable count = () -> {
            int n = 0;
            for (KidUi.Tile t : tiles.values()) if (t.isSelected()) n++;
            go.setText(n == 0 ? tr(vanilla ? "quiz.vanillaGoPlain" : "quiz.goPlain") : tr(vanilla ? "quiz.vanillaGo" : "quiz.go"));
        };
        for (KidUi.Tile t : tiles.values()) t.onChange(count);
        JButton plain = vanilla ? KidUi.iconButton(LookUi.secondary(new JButton(tr("quiz.vanillaPlain"))), FunIcon.Kind.GRASS)
                : LookUi.secondary(new JButton(tr("quiz.plain")));
        plain.addActionListener(e -> {
            answer[0] = null;
            d.dispose();
        });
        if (!sets) {
            plain.setVisible(false);
            go.setText(tr("quiz.loaderOnlyGo"));
        }
        plain.addActionListener(e -> {
            if (pick != null) pick.apply();
        });
        go.addActionListener(e -> {
            if (pick != null) pick.apply();
            final Set<String> chosen = new LinkedHashSet<String>();
            for (Map.Entry<String, KidUi.Tile> en : tiles.entrySet()) if (en.getValue().isSelected()) chosen.add(en.getKey());
            answer[0] = chosen.isEmpty() ? null : new Chosen(chosen);
            d.dispose();
        });
        JPanel row = new JPanel(Mig.of("insets 0, gap 8", "[]push[]", "[34!]"));
        row.setOpaque(false);
        row.add(plain, "h 34!");
        row.add(go, "h 34!");
        if (sets) p.add(KidUi.tipRow(FunIcon.Kind.BOX, tr("quiz.later")), "gaptop 2");
        p.add(row, "gaptop 6, gapbottom 4");

        d.setContentPane(p);
        LookUi.decorate(d, owner);
        d.getRootPane().setDefaultButton(go);
        KidUi.refit(d);
        // підписи плиток (html) і порада внизу знають свою висоту лише після першого показу: ще раз по місцю
        SwingUtilities.invokeLater(() -> KidUi.refit(d));
        d.setVisible(true);
        return answer[0];
    }

    /**
     * Рядок «Версія Fabric Loader: [список]» у вікні нової збірки (13.12.2026). Список вантажиться у фоні; вибрана
     * заздалегідь та версія, яку збірка й так поставила б (рекомендована), тож якщо гравець нічого не міняв, нічого не
     * закріплюється. Інша версія закріплюється до встановлення ({@code LoaderChoice.pinBeforeInstall}).
     */
    private static final class LoaderPick {
        final JPanel row = new JPanel(Mig.of("insets 0, gap 10", "[][grow,fill]", "[32!]"));
        final JComboBox<String> box = new JComboBox<String>();
        final List<String> raws = new ArrayList<String>();
        final Instance instance;
        String initial;

        LoaderPick(final Launcher launcher, Instance instance) {
            this.instance = instance;
            final com.gummer.launcher.manage.LoaderVersion lv = com.gummer.launcher.manage.LoaderVersion.beforeInstall(instance);
            row.setOpaque(false);
            row.add(new JLabel(tr("quiz.loaderLabel", lv.title())));
            box.addItem(tr("quiz.loaderLoading"));
            box.setEnabled(false);
            box.setToolTipText(tr("quiz.loaderTip"));
            row.add(box, "wmin 0, h 32!");
            new SwingWorker<List<String>, Void>() {
                @Override
                protected List<String> doInBackground() {
                    return com.gummer.launcher.manage.LoaderChoice.load(launcher, lv).all;
                }

                @Override
                protected void done() {
                    List<String> all;
                    try {
                        all = get();
                    } catch (Exception e) {
                        all = new ArrayList<String>();
                    }
                    box.removeAllItems();
                    if (all.isEmpty()) {
                        box.addItem(tr("quiz.loaderFailed"));
                        return;
                    }
                    String def = com.gummer.launcher.manage.LoaderChoice.defaultFor(launcher, lv, all);
                    int sel = 0;
                    for (String raw : all) {
                        String plain = com.gummer.launcher.manage.LoaderChoice.plain(lv, raw);
                        String label = plain;
                        if (raw.equals(def)) label += "  (" + tr("manage.loader.markRecommended") + ")";
                        else if (com.gummer.launcher.manage.LoaderChoice.isBeta(raw)) label += "  (" + tr("manage.loader.markBeta") + ")";
                        if (lv.version != null ? plain.equals(lv.version) : raw.equals(def)) sel = raws.size();
                        raws.add(raw);
                        box.addItem(label);
                    }
                    box.setSelectedIndex(sel);
                    initial = raws.get(sel);
                    box.setEnabled(true);
                }
            }.execute();
        }

        /** Гравець вибрав іншу версію: закріпити її до встановлення. */
        void apply() {
            int i = box.getSelectedIndex();
            if (!box.isEnabled() || i < 0 || i >= raws.size() || raws.get(i).equals(initial)) return;
            try {
                com.gummer.launcher.manage.LoaderChoice.pinBeforeInstall(instance, raws.get(i));
            } catch (java.io.IOException ex) {
                log.log(Level.WARNING, "Build quiz: loader version not pinned for " + instance.getName(), ex);
            }
        }
    }

    /**
     * Вибране в опитувальнику: що поставити після встановлення гри. 28.11.2026 (власник: «щойно з нуля поставив фордж
     * 26.3 і опитувальник не з'явився»): збірку ставлять і без запуску гри («Встановити» в «Додати», у меню, у вікні
     * збірки: {@link InstanceManageDialog#installOnly}), тоді в кінці «Готово» замість «Граємо!».
     */
    static final class Chosen implements UiHooks.AfterInstall {
        final Set<String> sets;
        /** 29.12.2026: гравець ще чекає на цю збірку чи вже пішов в інше місце */
        final Fetch.Mark mark = Fetch.mark();
        boolean play = true;
        /** збірка прийшла з опитувальника ванілі: після встановлення вибрати її в списку */
        boolean select;
        /** ванільна копія-заготовка, яку прибрати після встановлення (див. ask) */
        Instance drop;
        /** 25.12.2026: збірка з майстра: остання сторінка питає, що далі, і відповідь лягає в {@link #next} */
        boolean wizard;
        /** у збірку можна додати моди (не ваніль) */
        boolean mods;
        /** {@link NewBuildQuiz#PLAY}, {@link NewBuildQuiz#MODS} або null: просто «Готово» */
        String next;
        /** 25.12.2026: збірку чи світ перенесено з іншого лаунчера ({@link NewBuildQuiz#moved}). */
        Launcher from;
        boolean world;
        int others;

        Chosen(Set<String> sets) {
            this.sets = sets;
        }

        @Override
        public void run(Window owner, Instance instance, Runnable then) {
            Fetch.then(mark, () -> {
                if (Fetch.quiet()) silently(instance, this, then);
                else ask(owner, instance, then);
            });
        }

        private void ask(Window owner, Instance instance, Runnable then) {
            if (from != null) {
                if (play) { // встановлюється перед самим запуском: гравець уже натиснув «Грати»
                    then.run();
                    return;
                }
                mods = !instance.isVanillaLike();
                apply(owner, instance, sets, () -> {
                    then.run();
                    BuildWizard.next(from, instance.getName(), next, instance);
                }, this);
                return;
            }
            apply(owner, instance, sets, select ? () -> {
                then.run();
                if (drop != null) dropEmptyCopy(drop, instance.getDir().getParentFile());
                show(instance.getName());
            } : then, this);
        }
    }

    /** Гравець зайнятий іншим: вибрані набори ставляться в тій самій черзі, без вікна. */
    private static void silently(Instance instance, Chosen by, Runnable then) {
        final Set<String> sets = new LinkedHashSet<String>(by.sets);
        sets.remove(FRIEND);
        final Runnable end = () -> {
            then.run();
            if (by.drop != null) dropEmptyCopy(by.drop, instance.getDir().getParentFile());
        };
        if (sets.isEmpty() || BuildShare.launcher == null) {
            end.run();
            return;
        }
        com.gummer.launcher.install.Downloads.nextStep(instance.getName());
        com.google.common.util.concurrent.ListenableFuture<Boolean> f = com.gummer.launcher.install.Downloads.start(BuildShare.launcher,
                instance.getTitle(), instance, false, false, () -> {
                    installSets(instance, sets, s -> {
                    });
                    return true;
                }, new com.skcraft.concurrency.DefaultProgress(-1, tr("quiz.working")));
        f.addListener(() -> Fetch.then(by.mark, end), com.skcraft.launcher.util.SwingExecutor.INSTANCE);
    }

    /** Поставити набори; рядок результату: {іконка ok|none|fail, текст}. */
    private static List<String[]> installSets(Instance instance, Set<String> chosen, java.util.function.Consumer<String> say) {
        List<String[]> out = new ArrayList<String[]>();
        for (String id : chosen) {
            if (FRIEND.equals(id)) continue;
            String title = FPS.equals(id) ? tr("sets.kid.fps.title") : tr("sets." + id + ".title");
            say.accept(title);
            try {
                List<String> got = new ArrayList<String>();
                if (FPS.equals(id)) {
                    FpsPresets.Result fr = FpsPresets.installMods(instance, say::accept);
                    if (!fr.installed.isEmpty()) got.add(fr.shown());
                } else {
                    ModSets.Plan plan = ModSets.plan(instance, id);
                    Set<String> groups = new LinkedHashSet<String>();
                    for (ModSets.Group g : plan.groups) if (g.state == ModSets.State.READY) groups.add(g.id);
                    if (!groups.isEmpty() || plan.pack != null) {
                        ModSets.Result r = ModSets.install(instance, plan, groups, plan.pack != null, say::accept);
                        if (!r.installed.isEmpty()) got.add(r.shown());
                    }
                }
                out.add(got.isEmpty() ? new String[]{"none", tr("quiz.nothing", title)}
                        : new String[]{"ok", tr("quiz.ok", title, String.join(", ", got))});
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                break;
            } catch (Exception ex) {
                log.log(Level.WARNING, "Build quiz: set " + id + " failed for " + instance.getName(), ex);
                out.add(new String[]{"fail", tr("quiz.failed", title)});
            }
        }
        return out;
    }

    /** Після встановлення гри: поставити вибране, показати результат, «Граємо!» (чи «Готово» без гри). */
    private static void apply(Window owner, Instance instance, Set<String> chosen, Runnable then, final Chosen by) {
        final boolean playAfter = by.play;
        final JDialog d = new com.gummer.launcher.look.SizedDialog(owner, tr("quiz.window"), Dialog.ModalityType.DOCUMENT_MODAL);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        final JPanel root = new JPanel(new BorderLayout());
        root.setOpaque(false);
        JPanel work = KidUi.column();
        work.add(KidUi.header(FunIcon.Kind.BOX, tr("quiz.working"), tr("quiz.workingSub")));
        work.add(new KidUi.Stepper(steps(), 2), "gaptop 4");
        JProgressBar bar = new JProgressBar();
        bar.setIndeterminate(true);
        work.add(bar, "h 8!, gaptop 6");
        final JLabel hint = com.gummer.launcher.look.Loading.autoDots(new JLabel(" ")); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
        hint.setForeground(com.gummer.launcher.look.LookTheme.palette().text2);
        hint.setFont(hint.getFont().deriveFont(13f));
        work.add(hint, "gapbottom 8");
        root.add(work);
        d.setContentPane(root);
        LookUi.decorate(d, owner);
        d.setMinimumSize(new Dimension(560, 10));
        KidUi.refit(d);

        final boolean[] launched = {false};
        final Runnable go = () -> {
            if (launched[0]) return;
            launched[0] = true;
            d.dispose();
            if (chosen.contains(FRIEND) && UiHooks.friendPlay != null && (!by.wizard || PLAY.equals(by.next))) {
                // 07.12.2026 (тікет #300): гру запускає then, тож «Граємо!» лише позначає збірку (як у LaunchSupervisor),
                // інакше гра стартувала двічі
                com.gummer.launcher.lan.LanAgent.launchFollows = playAfter || PLAY.equals(by.next);
                try {
                    UiHooks.friendPlay.run(owner, instance);
                } finally {
                    com.gummer.launcher.lan.LanAgent.launchFollows = false;
                }
            }
            then.run();
        };

        final java.util.function.Consumer<List<String[]>> result = res -> {
            if (!playAfter && FirstReady.waits()) { // 01.01.2027: найперша збірка: замість цієї сторінки велике «Готово! Грати»
                FirstReady.note(instance, new FirstReady.Notes(res, by.others, chosen.contains(FRIEND)));
                launched[0] = true;
                d.dispose();
                then.run();
                return;
            }
            JPanel p = KidUi.column();
            p.add(KidUi.header(FunIcon.Kind.PARTY, tr("quiz.done"), by.from != null ? tr(by.world ? "final.world" : "final.build", instance.getTitle())
                    : tr(res.isEmpty() ? "wizard.doneSub" : "quiz.doneSub")));
            if (by.others > 0) p.add(KidUi.tipRow(FunIcon.Kind.BOX, tr("final.others", by.others)));
            if (by.world) p.add(KidUi.tipRow(FunIcon.Kind.GRASS, tr("final.moreWorlds")));
            if (!res.isEmpty() || !by.wizard) p.add(new KidUi.Stepper(steps(), 3), "gaptop 4");
            for (String[] r : res) {
                FunIcon.Kind icon = "ok".equals(r[0]) ? FunIcon.Kind.CHECK : "fail".equals(r[0]) ? FunIcon.Kind.CONFUSED : FunIcon.Kind.HAND;
                p.add(KidUi.tipRow(icon, r[1]));
            }
            if (chosen.contains(FRIEND)) p.add(KidUi.tipRow(FunIcon.Kind.FRIENDS, tr(playAfter || by.wizard ? "quiz.friendNext" : "quiz.friendNextClose")));
            howMods(p, !by.wizard || by.mods, by.from != null);
            JButton play = playAfter || by.wizard ? KidUi.iconButton(LookUi.primary(new JButton(tr("quiz.play"))), FunIcon.Kind.PLAY)
                    : KidUi.iconButton(LookUi.primary(new JButton(tr("quiz.close"))), FunIcon.Kind.CHECK);
            play.addActionListener(e -> {
                by.next = PLAY;
                go.run();
            });
            JPanel row = new JPanel(Mig.of("insets 0, gap 8", by.wizard && by.mods ? "[]push[][]" : "push[][]", "[34!]"));
            row.setOpaque(false);
            if (by.wizard) {
                if (by.mods) {
                    JButton more = KidUi.iconButton(LookUi.secondary(new JButton(tr("wizard.more"))), FunIcon.Kind.PICKAXE);
                    more.addActionListener(e -> {
                        by.next = MODS;
                        go.run();
                    });
                    row.add(more, "h 34!");
                }
                JButton close = LookUi.secondary(new JButton(tr("quiz.close")));
                close.addActionListener(e -> go.run());
                row.add(close, "h 34!");
            }
            row.add(play, "h 34!");
            p.add(row, "gaptop 6, gapbottom 4");
            root.removeAll();
            root.add(p);
            d.getRootPane().setDefaultButton(play);
            SwingUtilities.invokeLater(play::requestFocusInWindow);
            d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);
            d.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowClosed(java.awt.event.WindowEvent e) {
                    go.run();
                }
            });
            KidUi.refit(d);
        };

        if (by.wizard && chosen.isEmpty()) { // без наборів ставити нічого: одразу остання сторінка
            result.accept(new ArrayList<String[]>());
            if (!launched[0]) d.setVisible(true);
            return;
        }
        new SwingWorker<List<String[]>, String>() {
            @Override
            protected List<String[]> doInBackground() {
                return installSets(instance, chosen, s -> publish(s));
            }

            @Override
            protected void process(List<String> chunks) {
                hint.setText(tr("quiz.doing", chunks.get(chunks.size() - 1)));
            }

            @Override
            protected void done() {
                List<String[]> res;
                try {
                    res = get();
                } catch (Exception ex) {
                    log.log(Level.WARNING, "Build quiz failed", ex);
                    res = new ArrayList<String[]>();
                }
                result.accept(res);
            }
        }.execute();
        d.setVisible(true);
    }
}
