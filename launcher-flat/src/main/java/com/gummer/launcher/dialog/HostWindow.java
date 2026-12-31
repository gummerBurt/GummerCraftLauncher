/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.gummer.launcher.account.FriendJoin;
import com.gummer.launcher.vanilla.VanillaDefaults;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.look.Toast;
import com.gummer.launcher.manage.HostApi;
import com.gummer.launcher.manage.InstanceCopies;
import com.gummer.launcher.manage.ServerMaker;
import com.gummer.launcher.popup.Notification;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.ui.UiHooks;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import lombok.extern.java.Log;

import javax.swing.*;
import javax.swing.text.JTextComponent;
import java.awt.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.logging.Level;
import java.util.regex.Pattern;

/**
 * 25.12.2026 (гаммер: «Вставляй в лаунчер сторінку гк хоста, але поки лише з доступом за ключем»): «Мій сервер» у лаунчері.
 * Ті самі розділи і ті самі запити, що на host.gummercraft.fun ({@link HostApi}); назви розділів, налаштувань і дій дає сервіс
 * ({@code /api/ui}), тож нове на сайті з'являється і тут. Вміст розділів: {@link HostPages}, «Головна»: {@link HostHome}.
 * Вигляд і значки ті самі, що на сайті: {@link HostSkin}.
 *
 * <p>Кому показувати, вирішує сервіс ({@link ServerMaker#open()}): підтримка і ті, хто ввів ключ тестера.</p>
 *
 * <p>Зміни приходять подіями сервера ({@link HostApi.Live}), таймера немає. Сервер працює і без цього вікна.</p>
 */
@Log
final class HostWindow {

    static final String HOME = "home", CHAT = "chat";
    private static final String LAST = "myServer.last";
    private static HostWindow now;

    final JDialog d;
    private final JPanel root = new JPanel(new BorderLayout());
    private final JPanel left = new JPanel(new BorderLayout());
    private final JPanel head = new JPanel(Mig.of("insets 0, gap 10 0, fillx, hidemode 3", "[0:0:,grow,fill][][][]", "[36!]"));
    /** Хід роботи або нагадування про перезапуск: картка під меню, як на сайті. */
    private final JPanel tray = new HostSkin.Fill(Mig.of("insets 12, wrap 1, gap 0 6, fillx, hidemode 3", "[0:0:,grow,fill]", ""), HostSkin.CARD, HostSkin.LINE, false);
    private final JPanel menu = new JPanel(new BorderLayout());
    private final JPanel body = new ProfileWindow.Body();
    private final JScrollPane scroll = DockView.quickScroll(body);

    {
        scroll.setName("my server"); // Glide пише в журнал, як вона насправді їхала
    }

    private final JPanel center = new JPanel(new BorderLayout());
    /** Під сторінкою: «Зберегти» в налаштуваннях, рядок команди в консолі. */
    private final JPanel foot = new JPanel(new BorderLayout());
    private final HostPages pages = new HostPages(this);
    private HostChat chat;

    JsonNode me, ui;
    ObjectNode st;
    String sid, page = HOME;
    final Map<String, JsonNode> data = new HashMap<String, JsonNode>();
    private final Map<String, String> bad = new HashMap<String, String>();
    private final Set<String> loading = new HashSet<String>();
    /** Змінилось, доки відповідь була в дорозі. */
    private final Set<String> stale = new HashSet<String>();
    final Map<Long, JsonNode> jobs = new LinkedHashMap<Long, JsonNode>();
    /** Введене в поля: перемальовування сторінки його не стирає. */
    final Map<String, String> typed = new HashMap<String, String>();
    /** Незбережені налаштування. */
    final Map<String, String> draft = new LinkedHashMap<String, String>();
    private HostApi.Live live;
    /** Зв'язок з сервісом обірвався, відновлюється. */
    private boolean lost;
    /** Нагадування про перезапуск сховали: до наступного перезапуску не показуємо. */
    private boolean hushed;
    /** Чому списку серверів немає. */
    private String refused;
    /** Збірка, з якою зайти, щойно сервер запуститься. */
    private Instance playNext;
    /** Порівнюємо збірку з сервером або чекаємо на відповідь гравця. */
    private boolean comparing;
    private String wanted;

    static String tr(String key, Object... args) {
        return args.length == 0 ? SharedLocale.tr("host." + key) : SharedLocale.tr("host." + key, args);
    }

    private static final Pattern CYRILLIC = Pattern.compile("[а-яіїєґА-ЯІЇЄҐ]");

    static boolean ukrainian() {
        return "uk".equals(SharedLocale.getLocale().getLanguage());
    }

    /**
     * Текст з опису сервісу: він приходить мовою лаунчера. Свій переклад {@code host.<key>} лишився на випадок,
     * коли в англійському лаунчері сервіс все ж відповів українською або не відповів зовсім.
     */
    static String named(String key, String service, Object... args) {
        if (service != null && !service.isEmpty() && (ukrainian() || !CYRILLIC.matcher(service).find())) return service;
        String own = tr(key, args);
        return own == null || own.isEmpty() || own.startsWith("${") || own.equals("host." + key) ? service == null ? "" : service : own;
    }

    /** {@code server} null: останній відкритий; {@code page} null: «Головна». */
    static void open(Window owner, String server, String page) {
        if (!CommunityDock.needLogin()) return;
        if (now != null && now.d.isDisplayable() && DockUi.away(now.d, owner)) {
            if (!now.leave(null)) return;
            if (server == null || server.isEmpty()) server = now.sid; // той самий сервер і та сама сторінка, лише поверх гри
            if (page == null) page = now.page;
            now.d.dispose();
        }
        if (now != null && now.d.isDisplayable()) {
            now.d.setVisible(true);
            now.d.toFront();
            if (server != null && !server.isEmpty() && !server.equals(now.sid)) now.reload(server);
            if (page != null) now.go(page);
            return;
        }
        now = new HostWindow(owner, server, page);
        now.reload(server);
        now.d.setVisible(true);
    }

    /** Розмова з підтримкою перед очима. */
    static boolean chatOn() {
        return now != null && now.d.isShowing() && now.d.isActive() && CHAT.equals(now.page);
    }

    HostWindow(Window owner, String server, String page) {
        d = DockUi.dialog(owner, tr("title"), false);
        wanted = server;
        if (page != null) this.page = page;
        root.setOpaque(false);
        left.setOpaque(false);
        left.setPreferredSize(new Dimension(230, 10));
        left.setBorder(BorderFactory.createEmptyBorder(16, 14, 14, 0));
        for (JPanel x : new JPanel[]{head, menu, center, foot}) x.setOpaque(false);
        body.setLayout(Mig.of("insets 12 0 16 8, wrap 1, gap 0 0, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
        JPanel right = new JPanel(Mig.of("insets 16 20 14 16, wrap 1, gap 0 0, fill, hidemode 3", "[0:0:,grow,fill]", ""));
        right.setOpaque(false);
        right.add(head);
        right.add(center, "hmin 0, push, grow"); // не рядком у розкладці: схований foot рядка не займає
        right.add(foot);
        tray.setVisible(false);
        foot.setVisible(false);
        left.add(menu);
        JPanel low = new JPanel(new BorderLayout());
        low.setOpaque(false);
        low.setBorder(BorderFactory.createEmptyBorder(10, 0, 0, 0));
        low.add(tray);
        left.add(low, BorderLayout.SOUTH);
        root.add(left, BorderLayout.WEST);
        root.add(right);
        wait(tr("loading"));
        d.setContentPane(root);
        LookUi.decorate(d, owner);
        Rectangle work = LookUi.work(owner != null ? owner.getGraphicsConfiguration() : d.getGraphicsConfiguration());
        d.setMinimumSize(new Dimension(Math.min(800, work.width), Math.min(500, work.height)));
        d.setSize(Math.min(1120, work.width - 20), Math.min(780, work.height - 20));
        LookUi.center(d, owner);
        d.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        d.getRootPane().registerKeyboardAction(e -> {
            if (MenuSelectionManager.defaultManager().getSelectedPath().length > 0) MenuSelectionManager.defaultManager().clearSelectedPath();
            else closing();
        }, KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
        d.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosing(java.awt.event.WindowEvent e) {
                closing();
            }

            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                shut();
                if (now == HostWindow.this) now = null;
            }

            @Override
            public void windowActivated(java.awt.event.WindowEvent e) {
                if (CHAT.equals(HostWindow.this.page) && HostTalk.unread() > 0 && HostTalk.loaded()) HostTalk.seen();
            }
        });
        rest.setRepeats(false);
        first.setRepeats(false);
        HostTalk.listen(unread);
    }

    private final Runnable unread = this::nav;

    private void shut() {
        rest.stop();
        first.stop();
        HostTalk.quiet(unread);
        if (live != null) live.close();
        live = null;
        if (chat != null) chat.closed();
        chat = null;
        sid = null;
    }

    // ------------------------------------------------------------------ сервери

    /** Список серверів наново; {@code open}: який відкрити (null: той самий чи останній). */
    void reload(final String open) {
        CommunityDock.background(() -> new JsonNode[]{HostApi.get("/api/me"), ui == null ? HostApi.get("/api/ui") : ui}, r -> {
            if (!d.isDisplayable()) return;
            me = r[0];
            refused = null;
            if (ui == null) ui = r[1].deepCopy();
            HostSkin.icons(ui.path("icons"));
            choose(open != null && !open.isEmpty() ? open : sid != null ? sid : wanted != null ? wanted : LauncherPrefs.getString(LAST, ""));
            again();
        }, e -> {
            if (!d.isDisplayable()) return;
            log.log(Level.INFO, "My server: not loaded: " + e);
            if (me != null) {
                say(failText(e), true);
                return;
            }
            refused = failText(e);
            draw(); // розмова відкривається і без списку серверів
        });
    }

    private boolean reading;

    /** Тексти сервісу наново: він знає те, чого вікно ще не вміє назвати. Одна спроба на вікно. */
    void words() {
        if (reading) return;
        reading = true;
        CommunityDock.background(() -> HostApi.get("/api/ui"), n -> {
            if (!d.isDisplayable()) return;
            ui = n.deepCopy();
            HostSkin.icons(ui.path("icons"));
            draw();
        }, e -> log.log(Level.INFO, "My server: texts not loaded: " + e));
    }

    /** Список серверів не прийшов: чому, і кнопка спитати ще раз. */
    private void refused() {
        body.removeAll();
        put(null);
        body.add(HostPages.words(refused, false), "wmin 0, gaptop 12");
        body.add(button(tr("again"), true, () -> {
            refused = null;
            draw();
            reload(null);
        }), "growx 0, gaptop 10");
        done();
    }

    /** Замовлені сервери цього гравця, яких ще немає: створюються або не вдалось. Підтримці сервіс віддає і чужі, вони не сюди. */
    static List<JsonNode> making(JsonNode me) {
        List<JsonNode> l = new ArrayList<JsonNode>();
        for (JsonNode m : me.path("making")) if (!m.has("owner") || m.path("owner").asText().equalsIgnoreCase(me.path("nick").asText())) l.add(m);
        return l;
    }

    /**
     * 30.12.2026 (гаммер: «Коли сервер видаляється, гравець має бачити "презентаційну сторінку"»): чи є що показати
     * в цьому вікні. Немає: замість нього {@link HostShow}.
     */
    static boolean any(JsonNode me) {
        return me != null && (me.path("servers").size() > 0 || !making(me).isEmpty() || !blanks(me).isEmpty());
    }

    /** 31.12.2026: чисті сервери, які цьому гравцю видали: що на них буде, він ще не обрав ({@link HostSetup}). */
    static List<JsonNode> blanks(JsonNode me) {
        List<JsonNode> l = new ArrayList<JsonNode>();
        for (JsonNode b : me.path("blank")) l.add(b);
        return l;
    }

    // ------------------------------------------------------------------ щось змінилось

    /**
     * 31.12.2026 (гаммер: «чому коли вже все готово, сервер не шле в лаунчер "пінг"»): сервіс каже подією {@code host}, що сервер
     * видали, створили, видалили або він не вдався. Лише тоді і читаємо список, за таймером нічого не питаємо.
     */
    static void news() {
        if (now != null && now.d.isDisplayable()) now.fresh();
    }

    private boolean checking, missed;

    void fresh() {
        if (me == null) { // перший список ще в дорозі або не прийшов
            if (refused != null) reload(null);
            else missed = true;
            return;
        }
        if (checking) {
            missed = true;
            return;
        }
        checking = true;
        CommunityDock.background(() -> HostApi.get("/api/me"), n -> {
            checking = false;
            if (!d.isDisplayable()) return;
            took(n);
            again();
        }, e -> {
            checking = false;
            log.log(Level.INFO, "My server: list not refreshed: " + e);
            if (d.isDisplayable()) again();
        });
    }

    /** Подія прийшла, доки відповідь була в дорозі. */
    private void again() {
        if (!missed) return;
        missed = false;
        fresh();
    }

    private void took(JsonNode n) {
        JsonNode was = me;
        me = n;
        String ready = ready(was, n);
        if (ready != null) say(ui.path("make").path("ready").asText().replace("%s", ready), false);
        if (what(was).equals(what(n))) {
            head();
            return;
        }
        if (server() == null) choose(sid == null ? "" : sid);
        else draw();
    }

    /** Те, від чого залежить сторінка: які сервери є, які створюються і які чекають на вибір. */
    static String what(JsonNode me) {
        StringBuilder b = new StringBuilder();
        for (JsonNode s : me.path("servers")) b.append(s.path("id").asText()).append(s.path("name").asText()).append(',');
        return b.append(me.path("making")).append(me.path("blank")).toString();
    }

    /** Назва сервера, який щойно був «створюється», а тепер є, або null. */
    static String ready(JsonNode was, JsonNode now) {
        List<String> old = new ArrayList<String>();
        for (JsonNode s : was.path("servers")) old.add(s.path("id").asText());
        for (JsonNode s : now.path("servers")) if (!old.contains(s.path("id").asText())) {
            for (JsonNode m : making(was)) if (m.path("name").asText().equals(s.path("name").asText())) return s.path("name").asText();
        }
        return null;
    }

    /** Сервера в гравця більше немає: на місці цього вікна сторінка ГК хосту. */
    private void nothing() {
        final Window owner = d.getOwner();
        d.dispose();
        HostShow.open(owner);
    }

    /** «Такого сервера не існує»: його видалили або забрали. Що показати далі, вирішить свіжий список. */
    private void maybeGone(Throwable e) {
        if (sid != null && e instanceof ServerMaker.Refused && ((ServerMaker.Refused) e).code == 404) reload(null);
    }

    void choose(String id) {
        wanted = null;
        JsonNode first = null, is = null;
        for (JsonNode s : me.path("servers")) {
            if (first == null) first = s;
            if (s.path("id").asText().equals(id)) is = s;
        }
        if (is == null) is = first;
        if (is == null) {
            if (live != null) live.close();
            live = null;
            sid = null;
            st = null;
            if (!CHAT.equals(page)) page = HOME;
            draw();
            return;
        }
        openServer(is.path("id").asText());
    }

    private void openServer(final String id) {
        if (id.equals(sid)) {
            nav();
            return;
        }
        if (live != null) live.close();
        sid = id;
        st = null;
        data.clear();
        bad.clear();
        loading.clear();
        stale.clear();
        jobs.clear();
        typed.clear();
        draft.clear();
        pages.conf.close();
        playNext = null;
        lost = hushed = false;
        pages.home.forget();
        LauncherPrefs.set(LAST, id);
        if (!CHAT.equals(page)) wait(tr("loading"));
        final HostApi.Live[] mine = new HostApi.Live[1];
        mine[0] = live = new HostApi.Live(id, (event, n) -> SwingUtilities.invokeLater(() -> {
            if (live == mine[0] && id.equals(sid)) event(event, n);
        }));
        nav();
        if (CHAT.equals(page)) draw();
    }

    JsonNode server() {
        if (me != null) for (JsonNode s : me.path("servers")) if (s.path("id").asText().equals(sid)) return s;
        return null;
    }

    // ------------------------------------------------------------------ події

    void event(String event, JsonNode n) {
        switch (event) {
            case "acts": // дії залежать від версії гри
                if (ui instanceof ObjectNode && n.isObject()) ((ObjectNode) ui).setAll((ObjectNode) n);
                break;
            case "state":
                state((ObjectNode) n);
                break;
            case "stats":
                if (st == null) return;
                st.set("stats", n);
                pages.stats();
                break;
            case "job":
                if (st != null) job(n);
                break;
            case "console":
                if (data.get("console") instanceof ArrayNode) {
                    ArrayNode a = (ArrayNode) data.get("console");
                    a.add(n.path("line").asText());
                    if (a.size() > 500) a.remove(0);
                    pages.line(n.path("line").asText());
                }
                break;
            case "changed":
                refresh(n.path("section").asText());
                break;
            case "words":
                refresh("addons");
                // результати пошуку і поради теж чекали на переклад, решта каталогу від цього не змінюється
                for (String key : new ArrayList<String>(data.keySet()))
                    if ((key.startsWith("search:") || key.startsWith("picks:")) && data.get(key).path("later").asBoolean() && pages.uses(key)) read(key);
                break;
            case "history":
                refresh("history");
                break;
            case "talk":
                HostTalk.load();
                break;
            case "gone":
                reload(null);
                break;
            case "lost":
                if (lost) return;
                lost = true;
                head();
                break;
            case "back":
                lost = false;
                head();
                refresh("");
                break;
            default:
                break;
        }
    }

    private static final java.util.regex.Pattern GETS = java.util.regex.Pattern.compile("(modrinth|hangar|curseforge|pack):.*");

    private void state(ObjectNode s) {
        ObjectNode was = st;
        String had = queue();
        st = s;
        lost = false;
        jobs.clear();
        for (JsonNode j : s.path("jobs")) jobs.put(j.path("id").asLong(), j);
        if (was == null) {
            data("helper"); // лічильник знайденого в меню
            boolean known = CHAT.equals(page);
            for (JsonNode p : tabs()) known |= p.path("id").asText().equals(page);
            if (!known) page = HOME;
            first.restart();
            draw();
            return;
        }
        String before = was.path("state").asText(), is = s.path("state").asText();
        if (!s.path("needsRestart").asBoolean()) hushed = false;
        if (!was.path("core").equals(s.path("core")) || !was.path("mc").equals(s.path("mc"))) data.clear();
        if (before.equals("starting") && is.equals("running")) {
            if (playNext == null) say(tr("up"), false);
            // увімкнений сервер знає більше: правила гри і хто онлайн
            data.remove("settings");
            data.remove("players");
        }
        if (playNext != null && is.equals("running")) {
            Instance in = playNext;
            playNext = null;
            launch(in);
            return;
        }
        if (playNext != null && is.equals("offline") && !before.equals("offline")) {
            playNext = null;
            say(tr("playFailed"), true);
        }
        if (!same(was, s) || !had.equals(queue())) draw();
        else head();
    }

    private static boolean same(ObjectNode a, ObjectNode b) {
        ObjectNode x = a.deepCopy(), y = b.deepCopy();
        for (ObjectNode o : new ObjectNode[]{x, y}) {
            o.remove("stats");
            o.remove("jobs");
        }
        return x.equals(y);
    }

    private String queue() {
        StringBuilder b = new StringBuilder();
        for (JsonNode j : jobs.values()) b.append(j.path("id").asText()).append(j.path("state").asText()).append(',');
        return b.toString();
    }

    private void job(JsonNode j) {
        long id = j.path("id").asLong();
        String had = queue(), state = j.path("state").asText();
        if (state.equals("done") || state.equals("fail")) {
            boolean known = jobs.remove(id) != null;
            if (state.equals("fail")) {
                playNext = null;
                say(j.path("title").asText() + ". " + j.path("error").asText(), true);
            } else if (known && jobs.isEmpty()) say(tr("jobDone", j.path("title").asText()), false);
        } else jobs.put(id, j);
        if (had.equals(queue())) tray();
        else draw();
    }

    /** Робота в черзі з цією позначкою: повторне натискання не поставить її вдруге. */
    JsonNode queued(String ref) {
        for (JsonNode j : jobs.values()) if (ref.equals(j.path("ref").asText())) return j;
        return null;
    }

    /** Іде щось, крім завантажень: запуск і зупинка зачекають. */
    boolean busy() {
        for (JsonNode j : jobs.values()) if (!GETS.matcher(j.path("ref").asText()).matches()) return true;
        return false;
    }

    boolean waiting() {
        return playNext != null;
    }

    // ------------------------------------------------------------------ дані сторінок

    /** Дані {@code key} або null, доки вони в дорозі (тоді сторінка намалюється ще раз, коли дійдуть). */
    JsonNode data(String key) {
        JsonNode n = data.get(key);
        if (n == null && !bad.containsKey(key)) read(key);
        return n;
    }

    String bad(String key) {
        return bad.get(key);
    }

    void read(final String key) {
        if (sid == null) return;
        if (!loading.add(key)) {
            // відповідь, яка вже в дорозі, могла бути зібрана до зміни: після неї питаємо ще раз
            stale.add(key);
            return;
        }
        final String id = sid;
        CommunityDock.background(() -> HostApi.get(url(id, key)), n -> {
            if (!id.equals(sid)) return;
            loading.remove(key);
            bad.remove(key);
            JsonNode was = data.put(key, n);
            if (stale.remove(key)) read(key);
            if (n.equals(was)) return;
            if (pages.uses(key)) arrived();
            else nav();
        }, e -> {
            if (!id.equals(sid)) return;
            loading.remove(key);
            stale.remove(key);
            log.log(Level.INFO, "My server: " + key + " not loaded: " + e);
            maybeGone(e);
            if (data.containsKey(key)) return; // показане раніше ще годиться
            bad.put(key, failText(e));
            if (pages.uses(key)) arrived();
        });
    }

    /** Сторінка питає одразу кілька розділів: чекаємо решту до 80 мс і будуємо її один раз, а не на кожну відповідь. */
    private final Timer rest = new Timer(80, e -> draw());

    /**
     * Розділ щойно відкрили: малюємо його один раз, коли прийшло все, з чого він складається, а не добудовуємо на очах.
     * Без частини відповідей він теж працює, а сайти ядер можуть мовчати, тому довше за дві секунди не чекаємо.
     */
    private final Timer first = new Timer(2000, e -> enough());

    private void enough() {
        first.stop();
        draw();
    }

    /** Чогось із показаного ще немає. Каталог сюди не входить: пошуком користуються і до його відповіді. Список конфігів теж: він обходить усі теки сервера. */
    private boolean missing() {
        for (String key : loading) if (!data.containsKey(key) && pages.uses(key) && !key.startsWith("search:") && !key.startsWith("picks:") && !key.startsWith("configs:")) return true;
        return false;
    }

    private void arrived() {
        boolean more = false;
        for (String key : loading) more |= pages.uses(key);
        if (first.isRunning() && missing()) return; // на сторінці ще крапки
        if (!more) draw();
        else if (!rest.isRunning()) rest.restart();
    }

    /** «addons:mod» -> {@code /addons?type=mod}, решта як є. */
    static String url(String id, String key) {
        String at = "/api/servers/" + id + "/";
        int i = key.indexOf(':');
        if (i < 0) return at + key;
        String what = key.substring(0, i), rest = key.substring(i + 1);
        if (what.equals("addons")) return at + "addons?type=" + rest;
        if (what.equals("picks")) return at + "addons/picks?type=" + rest;
        if (what.equals("configs")) return at + "configs?type=" + rest;
        if (what.equals("config")) return at + "config?file=" + HostPages.enc(rest);
        return at + "addons/search?" + rest;
    }

    /** Розділ {@code section} на сервері змінився (порожній: могло змінитись усе): показане перечитати, решту забути. */
    private void refresh(String section) {
        bad.clear();
        for (String key : new ArrayList<String>(data.keySet())) {
            String what = key.contains(":") ? key.substring(0, key.indexOf(':')) : key;
            boolean hit = section.isEmpty() ? !what.equals("search") && !what.equals("picks") : what.equals(section) || section.equals("core") && what.equals("addons") || section.equals("configs") && what.equals("config");
            if (!hit) continue;
            if (pages.uses(key) || key.equals("helper")) read(key);
            else data.remove(key);
        }
    }

    // ------------------------------------------------------------------ вигляд

    /** Розділи цього сервера: «Плагіни» і «Моди» лише там, де ядро їх уміє. */
    List<JsonNode> tabs() {
        List<JsonNode> out = new ArrayList<JsonNode>();
        if (ui == null || st == null) return out;
        for (JsonNode p : ui.path("pages")) {
            boolean ok = !p.has("needs");
            for (JsonNode t : st.path("types")) ok |= t.asText().equals(p.path("needs").asText());
            if (ok) out.add(p);
        }
        return out;
    }

    private String navIs = "";

    /** Меню, як на сайті: розділи зі значками, під «Командами» плагіни, нижче «Для досвідчених». */
    void nav() {
        List<JsonNode> all = tabs(), subs = page.equals("admin") && st != null ? pages.plugins() : new ArrayList<JsonNode>();
        JsonNode h = data.get("helper");
        int found = 0;
        boolean stop = false;
        if (h != null) for (JsonNode i : h.path("items")) {
            if (i.path("level").asText().equals("tip")) continue;
            found++;
            stop |= i.path("level").asText().equals("stop");
        }
        List<JsonNode> low = pages.home.described("nav");
        String is = all + "|" + subs + "|" + pages.adminTab() + "|" + low + "|" + found + stop + "|" + page + "|" + sid + "|" + HostTalk.unread() + "|" + (me == null ? 0 : me.path("servers").size());
        if (is.equals(navIs)) return;
        navIs = is;
        menu.removeAll();
        JPanel n = new ProfileWindow.Body();
        n.setLayout(Mig.of("insets 0 0 8 0, wrap 1, gap 0 2, fillx", "[0:0:,grow,fill]", ""));
        if (all.isEmpty()) n.add(item("home", tr("page.home"), HOME, 0, false));
        boolean pro = false;
        for (JsonNode p : all) {
            final String id = p.path("id").asText();
            if (p.path("pro").asBoolean() && !pro) {
                pro = true;
                n.add(HostSkin.label(named("pro", ui.path("pro").asText()), 12f, true, HostSkin.SOFT), "gapleft 10, gaptop 10, gapbottom 4");
            }
            n.add(item(p.path("icon").asText(), named("page." + id, p.path("name").asText()), id, id.equals("helper") ? found : 0, stop));
            if (id.equals("admin")) for (JsonNode t : subs) {
                final String tab = t.path("id").asText();
                JButton b = new HostSkin.Item(null, t.path("name").asText(), tab.equals(pages.adminTab()), true, 0, false);
                b.addActionListener(e -> {
                    pages.tab("admin", tab);
                    draw();
                });
                n.add(b, "gapleft 34");
            }
        }
        n.add(item("chat", tr("page.chat"), CHAT, HostTalk.unread(), false), pro ? "" : "gaptop 10");
        for (final JsonNode b : low) {
            if (b.path("do").asText().equals("support")) continue; // розмова з підтримкою в лаунчері своя, вище
            final JButton x = new HostSkin.Item(b.path("icon").asText(), pages.home.name(b), false, false, 0, false);
            x.addActionListener(e -> pages.home.does(b, x));
            n.add(x);
        }
        n.add(HostSkin.line(1), "h 1!, gaptop 8, gapbottom 6");
        final JButton make = new HostSkin.Item("plus", tr("make"), false, false, 0, false);
        make.addActionListener(e -> makeMenu(make));
        if (ServerMaker.mayMake()) n.add(make);
        if (sid != null) {
            final JButton x = new HostSkin.Item("link", tr("site"), false, false, 0, false);
            x.addActionListener(e -> site(x, page));
            n.add(x);
        }
        menu.add(DockView.scroll(n));
        menu.revalidate();
        menu.repaint();
    }

    private JButton item(String icon, String name, final String to, int count, boolean stop) {
        JButton b = new HostSkin.Item(icon, name, to.equals(page), false, count, stop);
        b.addActionListener(e -> go(to));
        return b;
    }

    /** Рідкісне (версія гри, ролі) лише на сайті: вхід туди вже готовий. */
    JButton site(final String place) {
        final JButton b = button(tr("site"), false, null);
        b.addActionListener(e -> site(b, place));
        return b;
    }

    /** Відкрити {@code place} («players/roles») цього сервера на сайті. {@code at}: кнопка, яка чекає на адресу. */
    void site(final JComponent at, String place) {
        final String id = sid == null ? "" : sid, to = CHAT.equals(place) ? HOME : place;
        browse(at, () -> ServerMaker.panelUrl(id, to));
    }

    /** Pterodactyl: сервіс дає одноразове посилання, яке одразу відкриває цей сервер, як і на сайті. */
    void classic(JComponent at) {
        final String id = sid;
        browse(at, () -> classicUrl(HostApi.post("/api/servers/" + id + "/classic", null)));
    }

    static String classicUrl(JsonNode n) throws java.io.IOException {
        String u = n.path("url").asText();
        if (!u.startsWith("https://")) throw new java.io.IOException("no panel address");
        return u;
    }

    private void browse(final JComponent at, Callable<String> url) {
        if (at != null) at.setEnabled(false);
        CommunityDock.background(url, u -> {
            if (at != null) at.setEnabled(true);
            SwingHelper.openURL(u, d);
        }, x -> {
            if (at != null) at.setEnabled(true);
            log.log(Level.INFO, "My server: page not opened: " + x);
            if (d.isDisplayable()) say(failText(x), true);
        });
    }

    /** Незбережені налаштування чи конфіг не зникають мовчки: ні з переходом, ні з іншим сервером, ні з вікном. */
    private boolean leave(String to) {
        return pages.conf.leave() && (draft.isEmpty() || "settings".equals(to) || ask(tr("unsaved"), null, false, tr("unsavedGo")) == 0);
    }

    private void closing() {
        if (leave(null)) d.dispose();
    }

    void go(String to) {
        if (to.equals(page) && body.getComponentCount() > 0) {
            if (CHAT.equals(to)) return;
        }
        if (!leave(to)) return;
        if (!"settings".equals(to)) draft.clear();
        page = to;
        pages.left();
        first.restart();
        draw();
        top();
    }

    /** Відкрите щойно читають з початку. */
    void top() {
        SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
    }

    private void wait(String what) {
        body.removeAll();
        put(null);
        body.add(new DockUi.Dots(what), "h 200!");
        done();
    }

    /** Що стоїть у центрі: прокрутка зі сторінкою або {@code own} на весь центр (чат, консоль). */
    void put(JComponent own) {
        Component want = own == null ? scroll : own;
        if (center.getComponentCount() == 1 && center.getComponent(0) == want) return;
        center.removeAll();
        center.add(want);
    }

    private void done() {
        root.revalidate();
        root.repaint();
    }

    void foot(JComponent c) {
        foot.removeAll();
        foot.setVisible(c != null);
        if (c != null) foot.add(c);
        root.revalidate();
    }

    void draw() {
        rest.stop();
        if (me != null && sid == null && !CHAT.equals(page) && !any(me)) {
            nothing();
            return;
        }
        nav();
        head();
        tray();
        if (CHAT.equals(page)) {
            foot(null);
            if (chat == null) {
                chat = new HostChat(() -> sid);
                put(chat);
                chat.opened();
            } else put(chat);
            done();
            return;
        }
        if (chat != null) chat.closed();
        chat = null;
        int y = scroll.getVerticalScrollBar().getValue();
        // поле, в якому пишуть, лишається під курсором і після перемальовування
        Component f = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        String key = f instanceof JComponent && SwingUtilities.isDescendingFrom(f, body) ? (String) ((JComponent) f).getClientProperty(HostPages.FIELD) : null;
        int caret = f instanceof JTextComponent ? ((JTextComponent) f).getCaretPosition() : 0;
        body.removeAll();
        JComponent foot = null;
        if (me == null && refused != null) {
            foot(null);
            refused();
            return;
        }
        if (me == null || st == null && sid != null) { // список серверів чи сам сервер ще в дорозі
            foot(null);
            wait(tr("loading"));
            return;
        }
        if (st == null) {
            put(null);
            pages.empty(body);
        } else if (HOME.equals(page) && pages.setup.on()) {
            first.stop();
            put(null);
            pages.setup.draw(body, null);
        } else {
            JComponent own = pages.build(page, body);
            if (first.isRunning() && missing()) {
                foot(null);
                wait(tr("loading"));
                return;
            }
            first.stop();
            put(own);
            foot = pages.foot(page);
            JComponent papers = own == null ? pages.home.papers() : null;
            if (papers != null) {
                body.add(HostSkin.line(1), "h 1!, gaptop 14");
                body.add(papers, "wmin 0");
            }
        }
        foot(foot);
        done();
        HostSkin.settle(root);
        scroll.getVerticalScrollBar().setValue(y);
        if (key != null) focus(body, key, caret);
    }

    private static boolean focus(Container c, String key, int caret) {
        for (Component k : c.getComponents()) {
            if (k instanceof JTextComponent && key.equals(((JTextComponent) k).getClientProperty(HostPages.FIELD))) {
                k.requestFocusInWindow();
                ((JTextComponent) k).setCaretPosition(Math.min(caret, ((JTextComponent) k).getDocument().getLength()));
                return true;
            }
            if (k instanceof Container && focus((Container) k, key, caret)) return true;
        }
        return false;
    }

    private String headIs = "";

    private void head() {
        final JsonNode s = server();
        String is = s + "|" + (st == null ? "" : st.path("state").asText() + st.path("asleep").asText()) + lost + page.equals(CHAT);
        if (is.equals(headIs)) return;
        headIs = is;
        head.removeAll();
        // кілька серверів: назва обраного на кнопці зі списком (27.12.2026: сталий напис «Інший сервер» читався як назва)
        boolean many = !page.equals(CHAT) && me != null && me.path("servers").size() > 1;
        String name = page.equals(CHAT) ? tr("chatTitle") : s == null || many ? tr("title") : s.path("name").asText();
        JLabel t = HostSkin.label(name, 17f, true, HostSkin.INK);
        head.add(t, "wmin 0");
        if (!page.equals(CHAT) && st != null) head.add(new Chip(lost ? tr("lost") : stateName(), lost ? HostSkin.SUN : stateColor()));
        if (many) {
            final JButton b = button(s == null ? tr("other") : s.path("name").asText(), false, null);
            b.setIcon(new HostSkin.Down());
            b.setHorizontalTextPosition(SwingConstants.LEFT);
            b.setToolTipText(tr("other"));
            b.addActionListener(e -> {
                JPopupMenu m = DockUi.menu();
                for (final JsonNode x : me.path("servers")) {
                    String who = x.path("owner").asText("");
                    boolean now = x.path("id").asText().equals(sid);
                    DockUi.item(m, now ? new FunIcon(FunIcon.Kind.CHECK, 18) : new javax.swing.plaf.IconUIResource(new ImageIcon(new java.awt.image.BufferedImage(18, 18, java.awt.image.BufferedImage.TYPE_INT_ARGB))), x.path("name").asText() + (who.isEmpty() ? "" : " (" + who + ")"), () -> {
                        if (now || leave(null)) choose(x.path("id").asText());
                    });
                }
                DockUi.showInside(m, b, 0, b.getHeight() + 2);
            });
            head.add(b, "wmin 0, wmax 280");
        }
        head.revalidate();
        head.repaint();
    }

    String stateName() {
        if (st.path("asleep").asBoolean()) return tr("state.asleep");
        return tr("state." + st.path("state").asText("offline"));
    }

    private Color stateColor() {
        String s = st.path("state").asText();
        return s.equals("running") ? HostSkin.GREEN_INK : s.equals("offline") ? HostSkin.SOFT : HostSkin.SUN;
    }

    private String trayIs = "";
    private HostSkin.Bar trayBar;

    /** Хід роботи або нагадування про перезапуск. Відсотки міняються без перебудови картки. */
    private void tray() {
        JsonNode j = null;
        for (JsonNode x : jobs.values()) if (j == null || x.path("state").asText().equals("run") && !j.path("state").asText().equals("run")) j = x;
        boolean note = j == null && !hushed && st != null && st.path("needsRestart").asBoolean() && "running".equals(st.path("state").asText());
        boolean later = note && st.path("restartWhenEmpty").asBoolean(), busy = note && st.path("online").size() > 0;
        java.util.Collection<String> soft = note ? HostConfigs.reloads(ui, st) : java.util.Collections.<String>emptyList();
        String is = j != null ? j.path("id") + "|" + j.path("title") + j.path("step") + jobs.size() : note + "|" + later + busy + soft;
        if (is.equals(trayIs)) {
            if (j != null) trayBar.part(j.path("pct").asInt() / 100d);
            return;
        }
        trayIs = is;
        tray.removeAll();
        tray.setVisible(j != null || note);
        if (j != null) {
            String step = j.path("step").isNull() ? "" : j.path("step").asText("");
            tray.add(HostSkin.bold(j.path("title").asText(), 12.5f), "wmin 0");
            if (!step.isEmpty()) tray.add(HostPages.words(step, true), "wmin 0");
            tray.add(trayBar = new HostSkin.Bar(6, j.path("pct").asInt() / 100d), "h 6!"); // смуга, що бігає, перемальовувала б вікно весь час
            if (jobs.size() > 1) tray.add(HostPages.words(tr("queue", jobs.size() - 1), true), "wmin 0");
        } else if (note) {
            if (!soft.isEmpty()) {
                tray.add(HostPages.words(tr("reloadNote"), false), "wmin 0");
                for (String p : soft) tray.add(pages.conf.reload(p, ui.path("actions").path("reload").asText(tr("confReload")) + " " + p), "wmin 0");
            } else tray.add(HostPages.words(tr(later ? "restartEmpty" : "restartNote"), false), "wmin 0");
            if (soft.isEmpty()) tray.add(button(tr("restart"), true, () -> boot("restart", "now")));
            if (soft.isEmpty() && !later && busy) tray.add(button(tr("whenEmpty"), false, () -> boot("restart", "empty")));
            JButton hide = new HostSkin.Block(tr("hide"), HostSkin.Kind.LINK, false);
            hide.addActionListener(e -> {
                hushed = true;
                tray();
            });
            tray.add(hide, "growx 0");
        }
        left.validate();
        left.repaint();
    }

    // ------------------------------------------------------------------ дії

    void say(String text, boolean wrong) {
        if (d.isShowing()) Toast.showIn(d.getRootPane(), wrong ? Notification.Type.WARNING : Notification.Type.SUCCESS, text, null);
    }

    /** Відмова сервісу вже з поясненням для гравця. */
    static String failText(Throwable e) {
        if (e instanceof ServerMaker.Refused) {
            ServerMaker.Refused r = (ServerMaker.Refused) e;
            if (!r.network && r.getMessage() != null && !r.getMessage().isEmpty()) return r.getMessage();
            return tr(r.network ? "noNet" : "failed");
        }
        return tr("failed");
    }

    /** Запит до цього сервера; відмову видно сповіщенням у вікні. */
    void send(final String path, final JsonNode q, final Consumer<JsonNode> ok) {
        final String id = sid;
        run(() -> HostApi.post("/api/servers/" + id + path, q), n -> {
            if (id != null && id.equals(sid) && ok != null) ok.accept(n);
        });
    }

    <T> void run(Callable<T> work, Consumer<T> ok) {
        CommunityDock.background(work, r -> {
            if (d.isDisplayable()) ok.accept(r);
        }, e -> {
            log.log(Level.INFO, "My server: refused: " + e);
            if (!d.isDisplayable()) return;
            say(failText(e), true);
            maybeGone(e);
        });
    }

    static ObjectNode q() {
        return HostApi.obj();
    }

    JButton button(String text, boolean main, final Runnable run) {
        final JButton b = new HostSkin.Block(text, main ? HostSkin.Kind.MAIN : HostSkin.Kind.FACE, false);
        if (run != null) b.addActionListener(e -> run.run());
        return b;
    }

    /** Назви з сервера чи каталогу показуємо як є, а не як розмітку. */
    static <T extends JComponent> T plain(T c) {
        c.putClientProperty("html.disable", Boolean.TRUE);
        return c;
    }

    /** Запитання; номер натиснутої відповіді або -1. */
    int ask(String title, JComponent more, boolean danger, String... answers) {
        final JDialog q = DockUi.dialog(d, tr("title"), true);
        final int[] got = {-1};
        JButton[] bs = new JButton[answers.length + 1];
        bs[0] = button(tr("cancel"), false, q::dispose);
        for (int i = 0; i < answers.length; i++) {
            final int n = answers.length - 1 - i;
            JButton b = new HostSkin.Block(answers[n], n > 0 ? HostSkin.Kind.FACE : danger ? HostSkin.Kind.RED : HostSkin.Kind.MAIN, false);
            b.addActionListener(e -> {
                got[0] = n;
                q.dispose();
            });
            bs[i + 1] = b;
        }
        // три відповіді з довгими підписами ширші за звичайне вікно, і остання обрізалась
        JPanel row = DockUi.buttons(bs);
        int w = Math.max(430, row.getPreferredSize().width);
        JPanel c = DockUi.column(w);
        c.add(DockUi.fixed(HostPages.words(title, false), w));
        if (more != null) c.add(more, more instanceof JButton ? "growx 0, alignx left" : "wmin 0");
        c.add(row);
        if (!danger) q.getRootPane().setDefaultButton(bs[bs.length - 1]);
        DockUi.show(q, c, d);
        return got[0];
    }

    /** Запуск чи перезапуск: спершу Помічник дивиться, чи сервер з цим запуститься, як і на сайті. */
    void boot(final String action, final String when) {
        final String id = sid;
        // щойно виданий сервер: про правила Minecraft питаємо одразу, а не після невдалого запуску
        if (action.equals("start") && st != null && st.has("agreed") && !st.path("agreed").asBoolean()) {
            if (!pages.eula()) {
                playNext = null;
                draw();
            }
            return;
        }
        CommunityDock.background(() -> {
            try {
                return HostApi.get("/api/servers/" + id + "/helper?wait=1");
            } catch (ServerMaker.Refused e) {
                return q(); // Помічник не відповів: запуску це не заважає
            }
        }, h -> {
            if (!d.isDisplayable() || !id.equals(sid)) return;
            List<String> found = new ArrayList<String>();
            boolean stop = false, fix = false;
            for (JsonNode i : h.path("items")) {
                String kind = i.path("kind").asText(), level = i.path("level").asText();
                if (kind.equals("crash") || kind.equals("lost") || !(level.equals("stop") || i.path("fresh").asBoolean() && level.equals("warn"))) continue;
                stop |= level.equals("stop");
                fix |= i.path("auto").asBoolean();
                found.add(pages.finding(i)[0]);
            }
            if (found.isEmpty()) {
                power(action, when);
                return;
            }
            StringBuilder b = new StringBuilder();
            for (int i = 0; i < Math.min(5, found.size()); i++) b.append(i == 0 ? "" : "\n").append("• ").append(found.get(i));
            if (found.size() > 5) b.append("\n").append(tr("askMore", found.size() - 5));
            JComponent list = DockUi.fixed(HostPages.lines(b.toString()), 430);
            boolean again = action.equals("restart");
            int a = ask(tr(stop ? "askStop" : "askWarn"), list, false, fix ? tr(again ? "fixRestart" : "fixStart") : tr("look"), tr(again ? "asRestart" : "asStart"));
            if (a == 1) power(action, when);
            else if (a == 0 && !fix) {
                playNext = null;
                go("helper");
            } else if (a == 0) {
                final boolean empty = "empty".equals(when);
                send("/helper", q().put("action", "all").put("then", empty ? "" : action), n -> {
                    if (empty) power(action, when); // перезапуск стане в чергу після виправлень
                });
            } else {
                playNext = null;
                draw();
            }
        }, e -> {
        });
    }

    void power(String action, String when) {
        final String id = sid;
        CommunityDock.background(() -> HostApi.post("/api/servers/" + id + "/power", q().put("action", action).put("when", when)), n -> {
        }, e -> {
            playNext = null;
            if (!d.isDisplayable()) return;
            say(failText(e), true);
            draw();
            maybeGone(e);
        });
    }

    // ------------------------------------------------------------------ грати

    private static List<Instance> installed() {
        List<Instance> out = new ArrayList<Instance>();
        Launcher l = HostTalk.launcher();
        if (l == null) return out;
        synchronized (l.getInstances()) {
            for (Instance i : l.getInstances().getInstances()) if (i.isInstalled()) out.add(i);
        }
        return out;
    }

    /**
     * Збірка, з якою грають на цьому сервері: та, з якої його зроблено, або обрана раніше. Лише якщо вона і зараз йому підходить:
     * бекап міг повернути серверу інше ядро, тоді беремо ту, з якою грали на ньому.
     */
    Instance build() {
        String here = sid + "|" + st.path("core").asText() + " " + st.path("mc").asText();
        for (String key : ServerMaker.buildKeys(sid, pack(), here)) {
            String name = ServerMaker.build(key);
            if (!name.isEmpty()) for (Instance i : installed()) if (i.getName().equals(name) && fits(i)) {
                ServerMaker.build(here, name);
                return i;
            }
        }
        return null;
    }

    /** Номер збірки, яка зараз на сервері; зібрано на сайті: порожньо. */
    private String pack() {
        return st.path("pack").isNull() ? "" : st.path("pack").asText("");
    }

    /** Збірки, які підходять серверу: та сама версія гри і той самий модлоадер, якщо на ньому є моди. */
    List<Instance> fitting() {
        List<Instance> out = new ArrayList<Instance>();
        for (Instance i : installed()) if (fits(i)) out.add(i);
        return out;
    }

    private boolean fits(Instance i) {
        return st.path("mc").asText().equals(InstanceCopies.minecraftVersionOf(i)) && fits(st.path("core").asText(), i.isVanillaLike(), InstanceCopies.sectionOf(i));
    }

    /** На сервер з модами потрібен його модлоадер; на решту можна з будь-якою збіркою цієї версії. */
    static boolean fits(String core, boolean vanilla, String loader) {
        for (String l : new String[]{"neoforge", "forge", "fabric", "quilt"}) {
            boolean need = core.equals(l) || core.equals("arclight-" + l) || l.equals("forge") && core.equals("mohist") || l.equals("neoforge") && core.equals("youer");
            if (need) return !vanilla && l.equalsIgnoreCase(loader);
        }
        return true;
    }

    void play(JComponent at) {
        Instance in = build();
        if (in == null) buildMenu(at, true);
        else play(in);
    }

    void buildMenu(JComponent at, final boolean thenPlay) {
        List<Instance> l = fitting();
        if (l.isEmpty()) {
            say(tr("noBuild", pages.version()), true);
            return;
        }
        JPopupMenu m = DockUi.menu();
        for (final Instance i : l) {
            DockUi.item(m, (Icon) null, i.getTitle(), () -> {
                ServerMaker.builds(sid, pack(), i.getName());
                if (thenPlay) play(i);
                else draw();
            });
        }
        DockUi.showInside(m, at, 0, at.getHeight() + 2);
    }

    /** Спершу порівнюємо збірку з сервером: з різними модами на нього не зайти. */
    private void play(final Instance in) {
        if (comparing) return;
        if (busyGame() != null && ask(tr("switch"), null, false, SharedLocale.tr("overlay.switch.go")) != 0) return;
        comparing = true;
        final String id = sid;
        say(tr("comparing"), false);
        HostChanges.owner(d, HostTalk.launcher(), in, id, () -> {
            comparing = false;
            if (id.equals(sid)) go(in);
        }, () -> comparing = false);
    }

    private void go(Instance in) {
        String s = st.path("state").asText();
        if (s.equals("running")) {
            launch(in);
            return;
        }
        playNext = in;
        draw();
        if (s.equals("offline")) boot("start", "now");
    }

    /** 31.12.2026: «Грати» натиснули в оверлеї: гра, поверх якої він відкритий. Другий Minecraft поруч не потрібен, цю спершу закриваємо. */
    private com.gummer.launcher.util.RunningGame busyGame() {
        if (!DockUi.over(d.getOwner())) return null;
        List<com.gummer.launcher.util.RunningGame> all = com.gummer.launcher.util.RunningGame.list();
        com.gummer.launcher.util.RunningGame g = GameOverlay.game();
        return g != null ? g : all.isEmpty() ? null : all.get(all.size() - 1);
    }

    /** Сервер працює: гра запускається і заходить на нього. */
    private void launch(Instance in) {
        com.gummer.launcher.util.RunningGame g = busyGame();
        FriendJoin.joinOnNextLaunch(in.getName(), st.path("address").asText());
        VanillaDefaults.addServer(in.getContentDir(), st.path("name").asText(), st.path("address").asText());
        Consumer<Instance> go = UiHooks.launchInstance;
        d.dispose();
        if (go == null) return;
        if (g != null) GameOverlay.leave(g, () -> go.accept(in));
        else go.accept(in);
    }

    // ------------------------------------------------------------------ новий сервер

    /** «Перезібрати сервер»: зі своєї збірки тут або інше ядро чи версія гри на сайті. */
    void rebuildMenu(final JComponent at) {
        JPopupMenu m = DockUi.menu();
        final String id = sid;
        DockUi.item(m, FunIcon.Kind.BOX, tr("rebuildPack"), () -> makeMenu(at, id));
        DockUi.item(m, FunIcon.Kind.PENCIL, tr("rebuildCore"), () -> site(at, HOME));
        DockUi.showInside(m, at, 0, at.getHeight() + 2);
    }

    /** «Створити сервер»: з якої збірки. */
    void makeMenu(JComponent at) {
        makeMenu(at, "");
    }

    /** @param server перезібрати цей сервер, або порожньо: створити новий */
    private void makeMenu(JComponent at, final String server) {
        List<Instance> l = makeable();
        if (l.isEmpty()) {
            say(tr("makeNone"), true);
            return;
        }
        JPopupMenu m = DockUi.menu();
        JPanel rows = new ProfileWindow.Body();
        rows.setLayout(Mig.of("insets 2, wrap 1, gap 0 0, fillx", "[grow,fill]", ""));
        for (final Instance i : l) {
            JButton b = CommunityDock.flat(plain(new JButton()));
            b.getAccessibleContext().setAccessibleName(i.getTitle());
            // довга назва скорочується, а не лягає на версію; однакові назви не рідкість («Останній реліз 26.4» двічі), тому поряд версія
            b.setLayout(new java.awt.BorderLayout(14, 0));
            b.add(HostSkin.label(i.getTitle(), 12.5f, false, HostSkin.INK), java.awt.BorderLayout.CENTER);
            b.add(plain(HostSkin.label(packVersion(i), 12.5f, false, HostSkin.SOFT)), java.awt.BorderLayout.EAST);
            b.addActionListener(e -> {
                m.setVisible(false);
                make(i, server);
            });
            rows.add(b, "h 30!, w 0:0, growx");
        }
        JScrollPane sp = DockView.scroll(rows);
        sp.setPreferredSize(new Dimension(380, Math.min(340, 30 * l.size() + 8)));
        m.add(sp);
        DockUi.showInside(m, at, 0, at.getHeight() + 2);
    }

    /** Збірки, з яких можна зробити сервер. */
    List<Instance> makeable() {
        List<Instance> l = new ArrayList<Instance>();
        for (Instance i : installed()) if (ServerMaker.available(i)) l.add(i);
        return l;
    }

    static String packVersion(Instance i) {
        String loader = com.gummer.launcher.manage.InstanceCopies.sectionTitle(com.gummer.launcher.manage.InstanceCopies.sectionOf(i));
        String mc = com.gummer.launcher.manage.InstanceCopies.minecraftVersionOf(i);
        return ((loader == null ? "" : loader) + " " + (mc == null ? "" : mc)).trim();
    }

    private void make(Instance in, String server) {
        ServerMakeDialog.open(d, HostTalk.launcher(), in, server);
        ServerMaker.Job j = ServerMaker.current();
        reload(j == null ? null : j.server); // вікно модальне: сервер вже може бути готовий
    }

    /** Підпис стану: крапка і слово. */
    static final class Chip extends JLabel {
        private final Color dot;

        Chip(String text, Color dot) {
            super(text);
            this.dot = dot;
            plain(this);
            setForeground(HostSkin.INK);
            setFont(HostSkin.font(13f, true));
            setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 2));
        }

        @Override
        protected void paintComponent(Graphics g0) {
            super.paintComponent(g0);
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(dot);
            g.fillRect(1, (getHeight() - 9) / 2, 9, 9); // квадратик, як на сайті
            g.dispose();
        }
    }
}
