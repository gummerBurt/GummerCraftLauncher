/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.support;

import com.gummer.launcher.util.LauncherUa;
import com.gummer.launcher.shared.Toolbox;
import com.gummer.launcher.util.Json;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.util.SharedLocale;

import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.AbstractMap;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.logging.Level;
import java.util.logging.Logger;
import java.util.regex.Pattern;

/**
 * 1.32: звернення в підтримку з лаунчера. Форма (нік, тема, текст, контакт, лог) створює розмову у вході Chatwoot
 * «Лаунчер», далі вікно працює як чат цієї розмови. Помічник Chatwoot ({@code Chatwoot/helper/helper.py}) призначає
 * адміна, пише ігрові дані за ніком і сповіщає службовий чат, як для інших входів.
 */
public class SupportService {

    private static final Logger log = Logger.getLogger(SupportService.class.getName());

    /** Ті самі теми, що у формі сайтів (атрибут розмови problem_with у Chatwoot, 01-web-inboxes.rb). */
    public static final List<String> TOPICS = Arrays.asList(
            "StalDayZ", "Main (GummerCraft)", "Інший сервер GummerCraft", "Лаунчер", "Сайт", "Донат", "Інше");
    /** Ніки адмінів: гравець не може ними назватись (як у формі сайтів і боті). */
    private static final List<String> ADMIN_NICKS = Arrays.asList("gummer", "astrynx");
    private static final Pattern NICK = Pattern.compile("[A-Za-z0-9_]{3,16}");
    /** Обмеження частоти нових звернень: не частіше раз на 2 хв і не більше 3 за годину. */
    private static final long MIN_GAP_MS = 2 * 60 * 1000L, HOUR_MS = 60 * 60 * 1000L;
    private static final int MAX_PER_HOUR = 3;
    /** Скільки останніх байтів кожного лога відправляти. */
    private static final int LOG_TAIL_BYTES = 1024 * 1024;
    private static final int HS_ERR_HEAD_BYTES = 256 * 1024;

    private final Launcher launcher;
    private final SupportClient client;
    private SupportState state;

    /** Щоразу наново: новачок міг обрати інший диск, коли вікна підтримки вже готові (01.01.2027). */
    private File stateFile() {
        return new File(launcher.getBaseDir(), "support.json");
    }

    private SupportService(Launcher launcher, SupportClient client) {
        this.launcher = launcher;
        this.client = client;
        follow(launcher.getBaseDir());
        this.state = load();
        com.gummer.launcher.account.Push.setSupport(state.sourceId);
    }

    // ------------------------------------------------------------------ чиї це звернення

    /** Скільки разів за цей запуск змінився акаунт, а з ним і розмова: відповідь, що прийшла зі старим числом, уже чужа. */
    private static volatile int generation;
    /** Число, з яким прочитано {@link #state}. */
    private int seenGeneration = generation;
    private static boolean following;
    private static final List<Runnable> switchListeners = new java.util.concurrent.CopyOnWriteArrayList<Runnable>();

    public static int generation() {
        return generation;
    }

    /** Розмова тепер інша (ввійшли в інший акаунт); у потоці, що ввійшов. */
    public static void addSwitchListener(Runnable r) {
        switchListeners.add(r);
    }

    public static void removeSwitchListener(Runnable r) {
        switchListeners.remove(r);
    }

    private static synchronized void follow(final File dir) {
        switchAccount(dir, com.gummer.launcher.account.ServerAccount.savedNick());
        if (following) return;
        following = true;
        com.gummer.launcher.account.ServerAccount.addAccountListener(() -> {
            if (!switchAccount(dir, com.gummer.launcher.account.ServerAccount.savedNick())) return;
            com.gummer.launcher.account.Push.setSupport(read(new File(dir, STATE)).sourceId);
            log.info("Support: another account, its own conversation");
            for (Runnable r : switchListeners) r.run();
        });
    }

    private static final String STATE = "support.json", PARKED = "support-accounts.json";

    /**
     * 19.12.2026: у кожного акаунта GummerCraft своя розмова з підтримкою. Стан попереднього акаунта лягає в
     * {@value #PARKED}, стан нового дістається звідти (або порожній: форма нового звернення). Вихід з акаунта нічого не
     * міняє: звернення лишається перед очима, поки не ввійде хтось інший. Стан без власника (звернення без акаунта чи зі
     * старого лаунчера) отримує акаунт, який ввійшов першим: інакше гравець після оновлення загубив би свою переписку.
     *
     * @return чи розмова тепер інша
     */
    static synchronized boolean switchAccount(File dir, String nick) {
        if (nick == null || nick.isEmpty()) return false;
        File main = new File(dir, STATE), other = new File(dir, PARKED);
        SupportState now = read(main);
        if (nick.equalsIgnoreCase(now.account)) return false;
        Map<String, SupportState> parked = readParked(other);
        SupportState mine = parked.remove(nick.toLowerCase(Locale.ROOT));
        if (now.account == null && mine == null) {
            if (now.sourceId == null) return false; // звернень не було: власника отримає перше
            now.account = nick;
            write(main, now);
            return false;
        }
        if (now.sourceId != null) parked.put(now.account == null ? "" : now.account.toLowerCase(Locale.ROOT), now);
        if (mine == null) {
            mine = new SupportState();
            if (NICK.matcher(nick).matches()) mine.nick = nick;
        }
        mine.account = nick;
        if (!write(other, parked) || !write(main, mine)) return false;
        generation++;
        return true;
    }

    private static Map<String, SupportState> readParked(File f) {
        Map<String, SupportState> out = new java.util.TreeMap<String, SupportState>();
        if (!f.isFile()) return out;
        try {
            Map<String, SupportState> got = Json.newMapper().readValue(f, new com.fasterxml.jackson.core.type.TypeReference<Map<String, SupportState>>() {
            });
            if (got != null) out.putAll(got);
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Support: could not read " + f, e);
        }
        return out;
    }

    /** Акаунт змінився, поки цей екземпляр тримав стан попереднього: взяти чинний. */
    private void sync() {
        if (seenGeneration == generation) return;
        seenGeneration = generation;
        state = load();
    }

    /**
     * 19.12.2026: стан з файлу наново. Стеження під час гри ({@code GameSupportWatch}) має свій екземпляр, і звернення чи
     * «прочитано» з вікна підтримки до нього інакше не доходили б до перезапуску лаунчера.
     */
    public synchronized void reload() {
        seenGeneration = generation;
        if (stateFile().isFile()) state = load();
    }

    /**
     * 25.12.2026: докуди прочитано, з файлу: відповіді могли прочитати в оверлеї, а там свій екземпляр. Сам стан не
     * підміняється ({@link #reload}): цей екземпляр може саме зараз надсилати звернення, і {@link #save(SupportState)}
     * поклав би його до чужих акаунтів.
     */
    public synchronized void rereadSeen() {
        sync();
        seenFrom(state);
    }

    /** «Прочитано» лише зростає: інший екземпляр міг прочитати більше. */
    private void seenFrom(SupportState st) {
        if (st.sourceId == null || !stateFile().isFile()) return;
        SupportState disk = read(stateFile());
        if (st.sourceId.equals(disk.sourceId)) st.lastSeenMessageId = Math.max(st.lastSeenMessageId, disk.lastSeenMessageId);
    }

    /** null, якщо в launcher.properties не задано supportUrl або supportInboxId (кнопки підтримки тоді немає). */
    public static SupportService create(Launcher launcher) {
        String url = launcher.getProperties().getProperty("supportUrl", "").trim();
        String inbox = launcher.getProperties().getProperty("supportInboxId", "").trim();
        if (url.isEmpty() || inbox.isEmpty()) return null;
        return new SupportService(launcher, new SupportClient(url, inbox));
    }

    public synchronized SupportState getState() {
        sync();
        return state;
    }

    public synchronized boolean hasConversation() {
        sync();
        return state.sourceId != null && state.conversationId > 0;
    }

    /** Нік за замовчуванням: збережений, акаунта GummerCraft або останнього акаунта лаунчера. */
    public synchronized String defaultNick() {
        sync();
        if (state.nick != null && !state.nick.isEmpty()) return state.nick;
        String gc = com.gummer.launcher.account.ServerAccount.savedNick();
        if (NICK.matcher(gc).matches()) return gc;
        try {
            if (launcher.getAccounts().getSize() > 0) {
                String u = launcher.getAccounts().getElementAt(0).getUsername();
                if (u != null && NICK.matcher(u).matches()) return u;
            }
        } catch (RuntimeException ignored) {
        }
        return "";
    }

    /** 11.12.2026: скільки повторне «Забув пароль?» дописується в попереднє звернення, а не створює нове (7 днів). */
    static final long PASSWORD_REUSE_MS = 7L * 24 * 60 * 60 * 1000;

    /** Тема за замовчуванням за вибраним модпаком. */
    public static String defaultTopic(Instance selected) {
        String n = selected != null && selected.getName() != null ? selected.getName().toLowerCase(Locale.ROOT) : "";
        if (n.contains("staldayz")) return "StalDayZ";
        if (n.startsWith("main")) return "Main (GummerCraft)";
        return "Лаунчер";
    }

    /** Перевірка форми: ключ тексту помилки з lang (support.error*) або null. */
    public static String validate(String nick, String topic, String text) {
        if (nick == null || !NICK.matcher(nick.trim()).matches()) return "support.errorNick";
        // 19.12.2026: сам адмін, що ввійшов у свій акаунт, назватись ним може
        if (ADMIN_NICKS.contains(nick.trim().toLowerCase(Locale.ROOT))
                && !nick.trim().equalsIgnoreCase(com.gummer.launcher.account.ServerAccount.savedNick())) return "support.errorAdminNick";
        if (topic == null || !TOPICS.contains(topic)) return "support.errorTopic";
        if (text == null || text.trim().length() < 10) return "support.errorText";
        return null;
    }

    /** 06.12.2026: властивості лаунчера (адреса сервера акаунтів для перевірки «Забув пароль?» у формі). */
    public java.util.Properties launcherProperties() {
        return launcher.getProperties();
    }

    /**
     * 06.12.2026: текст форми це звернення «Я забув пароль» (шаблон {@code support.passwordText} з вікна акаунта чи з гри):
     * початок шаблону до ніка.
     */
    public static boolean isPasswordText(String text) {
        String t = SharedLocale.tr("support.passwordText", "\u0001", "\u0001");
        int at = t.indexOf('\u0001');
        String prefix = at > 0 ? t.substring(0, at) : t;
        return text != null && prefix.length() > 5 && text.trim().startsWith(prefix.trim());
    }

    /** Нік із тексту «Я забув пароль від акаунта X на сервері ...» або null (текст змінено чи нік не схожий на нік). */
    public static String passwordNick(String text) {
        String t = SharedLocale.tr("support.passwordText", "\u0001", "\u0002");
        int a = t.indexOf('\u0001'), b = t.indexOf('\u0002');
        if (text == null || a <= 0 || b <= a) return null;
        String head = t.substring(0, a).trim(), mid = t.substring(a + 1, b);
        String x = text.trim();
        if (!x.startsWith(head)) return null;
        int end = x.indexOf(mid.trim(), head.length());
        if (end < 0) return null;
        String nick = x.substring(head.length(), end).trim();
        return ACCOUNT_NICK.matcher(nick).matches() ? nick : null;
    }

    /** Нік акаунта сервера (AuthMe дозволяє і кирилицю, як у вікні акаунта лаунчера). */
    private static final Pattern ACCOUNT_NICK = Pattern.compile("[a-zA-Z0-9_а-яА-ЯіїєґІЇЄҐёЁ]{3,16}");

    /**
     * Чи гравець дописав щось після питання шаблону «Що знаю про акаунт ... :» (06.12.2026: з 23 звернень до цього дня
     * поле не заповнив жоден). Немає двокрапки шаблону: текст переписано, вважаємо дописаним.
     */
    public static boolean passwordInfoAdded(String text) {
        int at = text == null ? -1 : text.lastIndexOf("):");
        if (at < 0) return true;
        return text.substring(at + 2).trim().length() >= 8;
    }

    /** Ключ тексту помилки, якщо нове звернення зараз не можна (частота), інакше null. */
    public synchronized String rateLimitError() {
        sync();
        long now = System.currentTimeMillis();
        for (Iterator<Long> it = state.createdAt.iterator(); it.hasNext(); ) {
            if (now - it.next() > HOUR_MS) it.remove();
        }
        if (!state.createdAt.isEmpty() && now - state.createdAt.get(state.createdAt.size() - 1) < MIN_GAP_MS) {
            return "support.errorTooFast";
        }
        if (state.createdAt.size() >= MAX_PER_HOUR) return "support.errorTooMany";
        return null;
    }

    /**
     * Нове звернення (у фоні, не з EDT). Повертає номер розмови.
     *
     * @param withLogs додати лог лаунчера, лог гри і дані системи вкладенням
     */
    public int submit(String nick, String topic, String text, String contact, boolean withLogs, Instance selected) throws IOException {
        return submit(nick, topic, text, contact, withLogs, selected, null);
    }

    /** @param extraAttrs додаткові атрибути розмови (06.12.2026: {@code forgot_proof} для «Забув пароль?»), може бути null */
    public int submit(String nick, String topic, String text, String contact, boolean withLogs, Instance selected,
                      Map<String, Object> extraAttrs) throws IOException {
        return submit(nick, topic, text, contact, withLogs, selected, extraAttrs, null, null);
    }

    /**
     * 24.12.2026 (тікет #620): зі скріншотами. Текст іде першим: картинки не дійшли, а звернення вже є, тож повторне
     * «Надіслати» створило б друге. {@code shotsFailed}: у цьому ж потоці, причина, чому скріншоти не надіслано.
     *
     * @param shots назва файлу і вміст, може бути null
     */
    public int submit(String nick, String topic, String text, String contact, boolean withLogs, Instance selected,
                      Map<String, Object> extraAttrs, List<Map.Entry<String, byte[]>> shots,
                      java.util.function.Consumer<IOException> shotsFailed) throws IOException {
        selected = real(selected);
        nick = nick.trim();
        contact = contact == null ? "" : contact.trim();
        final SupportState st = getState(); // акаунт змінять посеред надсилання: номер розмови ляже в його стан, а не в новий
        // 11.12.2026 (тікети #202, #207: той самий гравець двічі натиснув «Забув пароль?» і створив два звернення): повтор
        // для того самого ніка дописується в попереднє звернення про пароль (Chatwoot відкриває розмову знову)
        String forgot = isPasswordText(text) ? passwordNick(text) : null;
        if (forgot != null) {
            String s;
            int c;
            synchronized (this) {
                s = st.sourceId;
                c = forgot.equalsIgnoreCase(st.passwordNick) && System.currentTimeMillis() - st.passwordAt < PASSWORD_REUSE_MS
                        ? st.passwordConversation : 0;
            }
            if (s != null && c > 0) {
                try {
                    client.sendMessage(s, c, text.trim());
                    synchronized (this) {
                        st.conversationId = c;
                        st.topic = topic;
                        save(st);
                    }
                    sendShots(s, c, shots, shotsFailed);
                    log.info("Support: repeated password request for " + forgot + " added to conversation " + c);
                    return c;
                } catch (IOException e) {
                    log.log(Level.INFO, "Support: could not add to the previous password conversation, creating a new one", e);
                }
            }
        }
        Map<String, Object> contactBody = contactBody(nick, contact);

        String sourceId;
        synchronized (this) {
            sourceId = st.sourceId;
        }
        if (sourceId == null) {
            sourceId = client.createContact(contactBody);
            rememberContact(st, sourceId, nick, contact); // далі щось впаде: повторна спроба не створить ще один контакт
        } else {
            try {
                client.updateContact(sourceId, contactBody);
            } catch (SupportClient.SupportException e) {
                if (e.code == 404) {
                    sourceId = client.createContact(contactBody); // контакт видалили в Chatwoot: новий
                    rememberContact(st, sourceId, nick, contact);
                } else {
                    // наприклад, пошта вже в іншого контакту (422): нік і так піде в атрибутах розмови
                    log.log(Level.INFO, "Support: contact update failed, continuing", e);
                }
            }
        }

        Map<String, Object> attrs = new HashMap<String, Object>();
        attrs.put("game_nick", nick);
        attrs.put("problem_with", topic);
        attrs.put("source", "лаунчер");
        attrs.put("launcher_version", launcher.getVersion());
        attrs.put("launcher_os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        attrs.put("launcher_java", javaLine());
        if (selected != null) attrs.put("launcher_modpack", selected.getTitle() != null ? selected.getTitle() : selected.getName());
        if (extraAttrs != null) attrs.putAll(extraAttrs);
        int conv = client.createConversation(sourceId, attrs);

        synchronized (this) {
            st.sourceId = sourceId;
            st.nick = nick;
            st.contact = contact;
            st.conversationId = conv;
            st.topic = topic;
            // 20.11.2026: не скидаємо «прочитано»: чат спільний для всіх звернень, а id повідомлень наскрізні. Раніше
            // скидання тут разом з чатом лише останньої розмови губило непрочитані відповіді (тікет #88)
            st.createdAt.add(System.currentTimeMillis());
            if (forgot != null) {
                st.passwordNick = forgot;
                st.passwordConversation = conv;
                st.passwordAt = System.currentTimeMillis();
            }
            save(st);
        }

        client.sendMessage(sourceId, conv, text.trim());
        sendShots(sourceId, conv, shots, shotsFailed);
        if (withLogs) {
            try {
                client.sendFiles(sourceId, conv, "Лог і дані системи (додано автоматично)", logs(selected));
            } catch (IOException | RuntimeException e) {
                // 13.12.2026 (тікет #390, Windows 7): звернення прийшло без логів і без цього повідомлення. Причину з
                // тікета не видно, але RuntimeException у logs() (читання файлів гри) раніше обривав і запасний текст
                log.log(Level.WARNING, "Support: could not attach logs", e);
                String info;
                try {
                    info = systemInfo(selected);
                } catch (RuntimeException e2) {
                    info = String.valueOf(e2);
                }
                client.sendMessage(sourceId, conv, "Лог не вдалось додати до звернення (" + e + ").\n\n" + info);
            }
        }
        return conv;
    }

    private void sendShots(String sourceId, int conv, List<Map.Entry<String, byte[]>> shots,
                           java.util.function.Consumer<IOException> failed) {
        if (shots == null || shots.isEmpty()) return;
        try {
            client.sendFiles(sourceId, conv, "", shots);
        } catch (IOException e) {
            log.log(Level.WARNING, "Support: could not send the screenshots", e);
            if (failed != null) failed.accept(e);
        }
    }

    /**
     * 16.11.2026: фідбек по дизайну лаунчера (кнопка у кожному вигляді). Окрема розмова в тій самій скриньці Chatwoot
     * «Лаунчер», тема «Лаунчер»; поточну розмову гравця з підтримкою (state.conversationId) не підміняє. У фоні.
     *
     * @param nick  нік (може бути порожнім)
     * @param look  ключ вигляду (glass, classic, library), іде в атрибут launcher_design
     * @param title назва вигляду для людини (Liquid Glass, Класика...)
     */
    public int submitDesignFeedback(String nick, String look, String title, String text) throws IOException {
        final SupportState st = getState();
        nick = nick == null ? "" : nick.trim();
        String name = NICK.matcher(nick).matches() ? nick : "Гравець (фідбек по дизайну)";
        String sourceId;
        synchronized (this) {
            sourceId = st.sourceId;
        }
        if (sourceId == null) {
            sourceId = client.createContact(contactBody(name, ""));
            rememberContact(st, sourceId, nick, "");
        }
        Map<String, Object> attrs = new HashMap<String, Object>();
        if (NICK.matcher(nick).matches()) attrs.put("game_nick", nick);
        attrs.put("problem_with", "Лаунчер");
        attrs.put("source", "лаунчер: фідбек по дизайну");
        attrs.put("launcher_design", look);
        attrs.put("launcher_version", launcher.getVersion());
        attrs.put("launcher_os", System.getProperty("os.name") + " " + System.getProperty("os.version"));
        int conv;
        try {
            conv = client.createConversation(sourceId, attrs);
        } catch (SupportClient.SupportException e) {
            if (e.code != 404) throw e;
            sourceId = client.createContact(contactBody(name, "")); // контакт видалили в Chatwoot: новий
            rememberContact(st, sourceId, nick, "");
            conv = client.createConversation(sourceId, attrs);
        }
        client.sendMessage(sourceId, conv, "Фідбек по дизайну лаунчера («" + title + "»):\n\n" + text.trim());
        return conv;
    }

    /**
     * 20.11.2026 (власник: «Нехай гравець матиме в лаунчері "чат", зі всіма ЙОГО зверненнями та НАШИМИ відповідями»):
     * повідомлення всіх розмов гравця одним запитом, від старих до нових. Якщо список розмов не вдався (наприклад,
     * інший сервер підтримки без цього запиту), лише поточна розмова, як раніше.
     */
    public List<SupportMessage> messages() throws IOException {
        String s;
        int c;
        synchronized (this) {
            sync();
            s = state.sourceId;
            c = state.conversationId;
        }
        if (s == null || c <= 0) return new ArrayList<SupportMessage>();
        List<SupportMessage> all;
        try {
            all = client.allMessages(s);
        } catch (SupportClient.SupportException e) {
            if (e.code != 404) throw e;
            all = client.messages(s, c);
        }
        migrateSeen(all, c);
        return all;
    }

    /**
     * Один раз після оновлення зі старого лаунчера: там «прочитано» скидалось з кожним новим зверненням, тож старі
     * відповіді в попередніх розмовах інакше раптом стали б «новими». Вважаємо прочитаними відповіді, що прийшли
     * раніше за перше повідомлення поточної розмови; відповіді в поточній лишаються як є.
     */
    private synchronized void migrateSeen(List<SupportMessage> all, int current) {
        if (state.unifiedChat || state.conversationId != current) return;
        long firstOfCurrent = Long.MAX_VALUE;
        for (SupportMessage m : all) if (m.conversationId == current) firstOfCurrent = Math.min(firstOfCurrent, m.id);
        if (firstOfCurrent == Long.MAX_VALUE) return; // поточної розмови в списку немає: спробуємо наступного разу
        long seen = state.lastSeenMessageId;
        for (SupportMessage m : all) {
            if (!m.isFromPlayer() && m.id < firstOfCurrent) seen = Math.max(seen, m.id);
        }
        state.lastSeenMessageId = seen;
        state.unifiedChat = true;
        save();
    }

    public void send(String text) throws IOException {
        send(text, null);
    }

    /** Відповідь у розмову; зі скріншотами текст і картинки йдуть одним повідомленням, і текст може бути порожнім. */
    public void send(String text, List<Map.Entry<String, byte[]>> shots) throws IOException {
        String s;
        int c;
        synchronized (this) {
            sync();
            s = state.sourceId;
            c = state.conversationId;
        }
        if (s == null || c <= 0) throw new IOException("no conversation");
        if (shots == null || shots.isEmpty()) client.sendMessage(s, c, text.trim());
        else client.sendFiles(s, c, text.trim(), shots);
    }

    /** Скільки відповідей адміна гравець ще не бачив (для позначки на кнопці при старті). */
    public int unreadReplies() throws IOException {
        return unreadReplyMessages().size();
    }

    /** 20.11.2026: самі непрочитані відповіді адміна (для вікна з текстом відповіді), від старих до нових. */
    public List<SupportMessage> unreadReplyMessages() throws IOException {
        long seen;
        synchronized (this) {
            sync();
            seen = state.lastSeenMessageId;
        }
        List<SupportMessage> out = new ArrayList<SupportMessage>();
        for (SupportMessage m : messages()) {
            if (!m.isFromPlayer() && m.messageType == 1 && m.id > seen) out.add(m);
        }
        return out;
    }

    public synchronized void markSeen(long messageId) {
        if (messageId > state.lastSeenMessageId) {
            state.lastSeenMessageId = messageId;
            save();
        }
    }

    /** Дані системи для адмінів (текстом, у файлі вкладення). */
    public String systemInfo(Instance selected) {
        selected = real(selected);
        StringBuilder sb = new StringBuilder();
        sb.append("Лаунчер: ").append(launcher.getVersion()).append('\n');
        sb.append("User-Agent: ").append(LauncherUa.USER_AGENT).append('\n');
        sb.append("ОС: ").append(System.getProperty("os.name")).append(' ').append(System.getProperty("os.version"))
                .append(" (").append(System.getProperty("os.arch")).append(")\n");
        sb.append("Java лаунчера: ").append(javaLine()).append('\n');
        sb.append("Java home: ").append(System.getProperty("java.home")).append('\n');
        Runtime rt = Runtime.getRuntime();
        sb.append("Пам'ять лаунчера: ").append(rt.maxMemory() / (1024 * 1024)).append(" МБ max\n");
        long total = com.skcraft.launcher.util.Environment.getTotalSystemMemory();
        if (total > 0) sb.append("RAM системи: ").append(total / (1024 * 1024)).append(" МБ\n");
        // 22.12.2026 (тікет #592): «Intel(R) HD Graphics» без номера: яка це відеокарта, видно лише з процесора і драйвера
        sb.append(com.gummer.launcher.util.Gpu.hardware());
        // 26.12.2026 (тікет #689): під Wine решта рядків каже «Windows 10»
        String wine = com.gummer.launcher.util.Wine.version();
        if (!wine.isEmpty()) sb.append("Wine: ").append(wine).append(" (це не Windows, а Linux чи Mac)\n");
        sb.append("Тека даних: ").append(launcher.getBaseDir()).append('\n');
        // 29.11.2026 (тікети #164-#166): вільне місце, бо на повному диску моди мовчки лишають порожні конфіги
        sb.append("Вільно на диску теки даних: ").append(com.gummer.launcher.crash.DiskCheck.line(launcher.getBaseDir())).append('\n');
        // 27.11.2026 (тікети #134, #138): де Java гри (запасна тека поза «Документами», якщо Windows не дав доступу),
        // антивіруси і захист від програм-вимагачів
        String javaAlt = launcher.getConfig().getJavaRuntimeDir();
        sb.append("Тека Java: ").append(com.gummer.launcher.util.JavaPlace.root(launcher))
                .append(javaAlt != null && !javaAlt.trim().isEmpty() ? " (запасна, Windows не дав доступу до теки даних)" : "").append('\n');
        sb.append(com.gummer.launcher.util.WindowsSecurityInfo.lines());
        sb.append("Пам'ять для гри (налаштування): ").append(launcher.getConfig().getMaxMemory()).append(" МБ\n");
        if (selected != null) {
            sb.append("Модпак: ").append(selected.getTitle()).append(" (").append(selected.getName()).append(")")
                    .append(selected.isInstalled() ? ", встановлено" : ", не встановлено")
                    .append(selected.isUpdatePending() ? ", є оновлення" : "").append('\n');
            sb.append("Тека модпака: ").append(selected.getContentDir()).append('\n');
            if (!com.gummer.launcher.crash.DiskCheck.drive(selected.getContentDir()).equals(com.gummer.launcher.crash.DiskCheck.drive(launcher.getBaseDir()))) {
                sb.append("Вільно на диску модпака: ").append(com.gummer.launcher.crash.DiskCheck.line(selected.getContentDir())).append('\n');
            }
            java.util.List<String> blank = com.gummer.launcher.crash.ConfigRepair.find(selected);
            if (!blank.isEmpty()) sb.append("Порожні конфіги модів: ").append(String.join(", ", blank)).append('\n');
        }
        return sb.toString();
    }

    /**
     * 29.11.2026 (власник: «Не вдалося надіслати через помилку лаунчера (NullPointerException)»): вибраний рядок у
     * списку може бути не збіркою, а рядком «Modrinth», «Додати збірку» чи «Робочий стіл» (InstanceTableModel.BrowserRow,
     * теки на диску немає). Тоді звернення йде без збірки: раніше збір логів падав на {@code getDir()}, а
     * {@code getContentDir()} створював порожню теку {@code minecraft} у робочій теці лаунчера.
     */
    /** 13.12.2026 (тікет #394): моди збірки по рядку: «+» увімкнено, «-» вимкнено, файл, розмір, звідки. Порожньо, якщо модів немає. */
    static String modsList(Instance selected) {
        StringBuilder sb = new StringBuilder();
        try {
            java.util.List<com.gummer.launcher.manage.InstanceMods.Mod> mods = com.gummer.launcher.manage.InstanceMods.list(selected);
            for (com.gummer.launcher.manage.InstanceMods.Mod m : mods) {
                sb.append(m.enabled ? "+ " : "- ").append(m.file != null ? m.file.getName() : m.name)
                        .append("  ").append(m.size / 1024).append(" КБ  ").append(m.source).append(m.locked ? ", з модпака" : "").append('\n');
            }
            if (sb.length() > 0) sb.insert(0, "# Моди збірки: " + mods.size() + " (+ увімкнено, - вимкнено)\n");
        } catch (RuntimeException e) {
            return "# Список модів не вдалося прочитати: " + e + "\n";
        }
        return sb.toString();
    }

    private static Instance real(Instance selected) {
        return selected == null || selected.peekDir() == null ? null : selected;
    }

    private List<Map.Entry<String, byte[]>> logs(Instance selected) {
        List<Map.Entry<String, byte[]>> files = new ArrayList<Map.Entry<String, byte[]>>();
        files.add(entry("system.txt", systemInfo(selected).getBytes(StandardCharsets.UTF_8)));
        files.add(entry("launcher.log", tail(SupportLogBuffer.text().getBytes(StandardCharsets.UTF_8))));
        // 16.11.2026: лог попереднього запуску (гравець часто пише вже після перезапуску лаунчера)
        File previous = LauncherLogFile.previousLog(launcher.getBaseDir());
        if (previous != null) addFile(files, previous, "launcher-previous.log");
        File other = LauncherLogFile.otherLog(launcher.getBaseDir());
        if (other != null) addFile(files, other, "launcher-first.log");
        // 13.12.2026 (тікет #394): гра впала до свого лога (FindException), і в зверненні не було видно, які моди в збірці
        if (selected != null) {
            String mods = modsList(selected);
            if (!mods.isEmpty()) files.add(entry("mods.txt", mods.getBytes(StandardCharsets.UTF_8)));
        }
        if (selected != null) {
            File logs = new File(selected.getContentDir(), "logs");
            // 07.12.2026 (тікет #301): останній запуск не дійшов до свого лога, і latest.log тут від старої гри. Докладаємо (у
            // ньому список модів і версії), але прямо пишемо це на початку і в кінці: за ним шукали причину не того запуску
            File latest = new File(logs, "latest.log");
            long launched = com.skcraft.launcher.launch.LaunchProcessHandler.lastStarted(selected.getDir());
            int before = files.size();
            addFile(files, latest, "game-latest.log");
            if (files.size() > before && !fromLastRun(latest, launched)) {
                java.text.SimpleDateFormat at = new java.text.SimpleDateFormat("dd.MM HH:mm");
                String mark = "# УВАГА: цей лог від попередньої гри (" + at.format(new java.util.Date(latest.lastModified()))
                        + "). Останній запуск (" + at.format(new java.util.Date(launched)) + ") свого лога не створив: Java закрилась до"
                        + " старту гри, причина в game-console.log\n";
                files.set(before, entry("game-latest.log", (mark + new String(files.get(before).getValue(), StandardCharsets.UTF_8)
                        + "\n" + mark).getBytes(StandardCharsets.UTF_8)));
            }
            // 25.11.2026 (тікет #111): вивід гри останнього запуску (LaunchProcessHandler.saveConsole). Єдиний текст
            // помилки, коли гра падає до старту свого логу. Свіжий, за 3 дні, як і crash-report.
            File console = new File(selected.getDir(), com.skcraft.launcher.launch.LaunchProcessHandler.CONSOLE_FILE);
            if (console.isFile() && System.currentTimeMillis() - console.lastModified() < 3L * 24 * HOUR_MS) {
                addFile(files, console, "game-console.log");
            }
            // 25.11.2026 (тікет #121): звіт JVM про нативний виліт (hs_err_pid*.log у теці гри). Головне в ньому на
            // початку (бібліотека і зсув, «Problematic frame», стек), тож початок файлу, а не кінець. Токени ховає redact
            // 07.12.2026 (тікет #127): crash і hs_err лише з останнього запуску гри. Звіт старший за запуск це виліт з
            // попередньої гри: його не докладаємо (аналізатор і техпідтримка брали його за причину), лише дата в system.txt
            long started = com.skcraft.launcher.launch.LaunchProcessHandler.lastStarted(selected.getDir());
            StringBuilder stale = new StringBuilder();
            File[] hsErrs = selected.getContentDir().listFiles((d, n) -> n.startsWith("hs_err_pid") && n.endsWith(".log"));
            if (hsErrs != null && hsErrs.length > 0) {
                File newest = hsErrs[0];
                for (File f : hsErrs) if (f.lastModified() > newest.lastModified()) newest = f;
                if (System.currentTimeMillis() - newest.lastModified() < 3L * 24 * HOUR_MS) {
                    if (fromLastRun(newest, started)) addHead(files, newest, newest.getName());
                    else if (justBefore(newest, started)) addPrevious(files, newest, started, true);
                    else stale.append(staleLine(newest));
                }
            }
            File[] crashes = new File(selected.getContentDir(), "crash-reports").listFiles((d, n) -> n.endsWith(".txt"));
            if (crashes != null && crashes.length > 0) {
                File newest = crashes[0];
                for (File f : crashes) if (f.lastModified() > newest.lastModified()) newest = f;
                if (System.currentTimeMillis() - newest.lastModified() < 3L * 24 * HOUR_MS) { // свіжий, за 3 дні
                    if (fromLastRun(newest, started)) addFile(files, newest, "crash-" + newest.getName());
                    else if (justBefore(newest, started)) addPrevious(files, newest, started, false);
                    else stale.append(staleLine(newest));
                }
            }
            if (stale.length() > 0) {
                Map.Entry<String, byte[]> sys = files.get(0);
                files.set(0, entry(sys.getKey(), (new String(sys.getValue(), StandardCharsets.UTF_8)
                        + "Не докладено (з попередньої гри, старші за останній запуск " + new java.text.SimpleDateFormat("dd.MM HH:mm")
                        .format(new java.util.Date(started)) + "):\n" + stale).getBytes(StandardCharsets.UTF_8)));
            }
        }
        return files;
    }

    /** Файл з останнього запуску гри (новіший за його старт з запасом 5 с); старт невідомий: як раніше, докладаємо. */
    static boolean fromLastRun(File f, long started) {
        return started <= 0 || f.lastModified() >= started - 5000L;
    }

    /**
     * 22.12.2026 (тікет #591): гра впала, гравець запустив її ще раз (щоб перевірити) і лише тоді написав. Звіт про виліт
     * тут старший за останній запуск, але саме про нього і мова. Виліт не раніше ніж за годину до запуску докладається.
     */
    static boolean justBefore(File f, long started) {
        return !fromLastRun(f, started) && f.lastModified() >= started - HOUR_MS;
    }

    /** Під іменем previous-…: «crash-…» і «hs_err…» аналізатор і підтримка беруть за причину останнього запуску (#127). */
    private static void addPrevious(List<Map.Entry<String, byte[]>> files, File f, long started, boolean head) {
        int before = files.size();
        String name = "previous-" + f.getName();
        if (head) addHead(files, f, name);
        else addFile(files, f, name);
        if (files.size() == before) return;
        files.set(before, entry(name, (previousMark(f.lastModified(), started) + new String(files.get(before).getValue(), StandardCharsets.UTF_8))
                .getBytes(StandardCharsets.UTF_8)));
    }

    static String previousMark(long crashed, long started) {
        java.text.SimpleDateFormat at = new java.text.SimpleDateFormat("dd.MM HH:mm");
        return "# УВАГА: цей виліт (" + at.format(new java.util.Date(crashed)) + ") стався до останнього запуску гри ("
                + at.format(new java.util.Date(started)) + "). Логи game-latest.log і game-console.log вже про останній запуск\n";
    }

    private static String staleLine(File f) {
        return "- " + f.getName() + " (" + new java.text.SimpleDateFormat("dd.MM HH:mm").format(new java.util.Date(f.lastModified())) + ")\n";
    }

    private static void addFile(List<Map.Entry<String, byte[]>> files, File f, String name) {
        if (!f.isFile()) return;
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            long len = raf.length();
            int n = (int) Math.min(len, LOG_TAIL_BYTES);
            byte[] b = new byte[n];
            raf.seek(len - n);
            raf.readFully(b);
            files.add(entry(name, SupportLogBuffer.redact(new String(b, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            log.log(Level.INFO, "Support: could not read " + f, e);
        }
    }

    /** Початок файлу, до {@link #HS_ERR_HEAD_BYTES} (hs_err: найважливіше вгорі, далі сотні КБ карти пам'яті). */
    private static void addHead(List<Map.Entry<String, byte[]>> files, File f, String name) {
        try (RandomAccessFile raf = new RandomAccessFile(f, "r")) {
            byte[] b = new byte[(int) Math.min(raf.length(), HS_ERR_HEAD_BYTES)];
            raf.readFully(b);
            files.add(entry(name, SupportLogBuffer.redact(new String(b, StandardCharsets.UTF_8)).getBytes(StandardCharsets.UTF_8)));
        } catch (IOException e) {
            log.log(Level.INFO, "Support: could not read " + f, e);
        }
    }

    private static byte[] tail(byte[] b) {
        return b.length <= LOG_TAIL_BYTES ? b : Arrays.copyOfRange(b, b.length - LOG_TAIL_BYTES, b.length);
    }

    private static Map.Entry<String, byte[]> entry(String k, byte[] v) {
        return new AbstractMap.SimpleImmutableEntry<String, byte[]>(k, v);
    }

    private static String javaLine() {
        return System.getProperty("java.version") + " " + System.getProperty("java.vendor") + " "
                + System.getProperty("os.arch") + " " + com.gummer.launcher.util.JavaKind.get();
    }

    private static Map<String, Object> contactBody(String nick, String contact) {
        Map<String, Object> body = new HashMap<String, Object>();
        body.put("name", nick);
        Map<String, Object> custom = new HashMap<String, Object>();
        custom.put("game_nick", nick);
        if (contact.contains("@") && contact.indexOf('@') > 0 && contact.contains(".")) {
            body.put("email", contact);
        } else if (!contact.isEmpty()) {
            custom.put("telegram", contact.startsWith("@") ? contact : "@" + contact);
        }
        body.put("custom_attributes", custom);
        return body;
    }

    private SupportState load() {
        return read(stateFile());
    }

    private static SupportState read(File f) {
        try {
            if (f.isFile()) {
                SupportState s = Json.newMapper().readValue(f, SupportState.class);
                if (s.createdAt == null) s.createdAt = new ArrayList<Long>();
                return s;
            }
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Support: could not read " + f, e);
        }
        return new SupportState();
    }

    /**
     * Контакт створено, розмови ще немає: зберегти source_id одразу. 13.11.2026 у гравця зі старим exe все падало після створення
     * контакту, і кожна повторна спроба плодила новий порожній контакт у Chatwoot (чотири за хвилину).
     */
    private synchronized void rememberContact(SupportState st, String sourceId, String nick, String contact) {
        st.sourceId = sourceId;
        st.nick = nick;
        st.contact = contact;
        st.conversationId = 0;
        save(st);
    }

    private void save() {
        save(state);
    }

    private void save(SupportState st) {
        synchronized (SupportService.class) {
            if (st != state || seenGeneration != generation) { // поки надсилалось, ввійшли в інший акаунт
                File f = new File(stateFile().getParentFile(), PARKED);
                Map<String, SupportState> parked = readParked(f);
                parked.put(st.account == null ? "" : st.account.toLowerCase(Locale.ROOT), st);
                write(f, parked);
                return;
            }
            if (st.account == null) {
                String gc = com.gummer.launcher.account.ServerAccount.savedNick();
                if (!gc.isEmpty()) st.account = gc;
            }
            seenFrom(st);
            if (write(stateFile(), st)) com.gummer.launcher.account.Push.setSupport(st.sourceId);
        }
    }

    private static boolean write(File f, Object o) {
        try {
            File tmp = new File(f.getPath() + ".tmp");
            Json.newMapper().writerWithDefaultPrettyPrinter().writeValue(tmp, o);
            Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
            return true;
        } catch (IOException | RuntimeException e) {
            log.log(Level.WARNING, "Support: could not save " + f, e);
            return false;
        }
    }
}
