/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.ui;

import com.skcraft.launcher.Instance;

import java.awt.Window;

/**
 * Дії головного вікна, потрібні вікнам помилок і вильотів з модуля launcher (1.32). Вікно звернення,
 * налаштування паку і перевстановлення живуть у launcher-flat, тож головне вікно реєструє їх тут при старті.
 * Не зареєстровано (старі вікна, тести): відповідних кнопок просто немає.
 */
public final class UiHooks {

    /** Відкрити звернення в підтримку з готовою темою і текстом. */
    public interface Support {
        /**
         * 11.12.2026 (тікет #333): {@code instance} збірка, про яку звернення (виліт саме її запуску): у формі її назва і
         * логи, а не збірки, вибраної в списку. null: вибрана в списку, як раніше.
         */
        void open(Window owner, String topic, String text, com.skcraft.launcher.Instance instance);

        default void open(Window owner, String topic, String text) {
            open(owner, topic, text, null);
        }
    }

    /** Дія над паком. */
    public interface InstanceAction {
        void run(Window owner, Instance instance);
    }

    /**
     * 16.11.2026: сповіщення в стилі вигляду лаунчера, всередині вікна (launcher-flat, {@code look.Toast}).
     * Повертає false, якщо показати не вийшло (вікно сховане): тоді старе {@code popup.Notification}.
     */
    public interface Toast {
        boolean show(java.awt.Frame frame, com.gummer.launcher.popup.Notification.Type type, String message, String title);
    }

    public static volatile Toast toast;
    /** 22.12.2026: тло діалогу за поточним виглядом (скло чи колір), для вікон цього модуля; null: без нього. */
    public static volatile java.util.function.Consumer<javax.swing.JDialog> dialogSkin;

    /** Викликати в кінці побудови вікна, перед {@code pack()}. */
    public static void skin(javax.swing.JDialog d) {
        java.util.function.Consumer<javax.swing.JDialog> s = dialogSkin;
        if (s != null) s.accept(d);
    }
    /** 22.12.2026: рамка рівно по фізичних пікселях ({@code look.Edge}), якої цей модуль сам не бачить. */
    public interface Ring {
        void draw(java.awt.Graphics2D g, int w, int h, double arc, java.awt.Color line, double width);
    }

    public static volatile Ring ring;

    /**
     * 28.12.2026 (гаммер: «без альттабу це не побачити ... Треба щоб увімкнувся оверлей і вже там писалось в підтримку»):
     * запитання лаунчера під час гри показуються в оверлеї. Реєструє оверлей (launcher-flat). Потік Swing.
     */
    public interface GameWindows {
        /** Гравець зараз у грі: відкрити оверлей і повернути його вікно. null: гра не попереду або оверлей вимкнено. */
        Window over();

        /** Запитання закрито: оверлей, відкритий лише заради нього, більше не потрібен. */
        void done();
    }

    public static volatile GameWindows gameWindows;
    public static volatile Support support;
    public static volatile InstanceAction instanceSettings;
    public static volatile InstanceAction reinstall;
    /** 18.11.2026: вікно «Збірка» на вкладці модів (помічник при вильоті: вимкнути, оновити). */
    public static volatile InstanceAction openMods;
    /** 22.12.2026: «Керування збіркою» на першій сторінці (клік по збірці на «Головній»). */
    public static volatile InstanceAction openManage;
    /** 18.11.2026: «Повернути версію» модпака Modrinth з резервної копії останнього оновлення. */
    public static volatile InstanceAction rollback;
    /** 19.11.2026: вікно «Збірка» на вкладці «Світи» (помічник при вильоті у світі: бекапи). */
    public static volatile InstanceAction openWorlds;
    /** 14.12.2026 (тестер Vem): вікно «Збірка» на вкладці «Продуктивність (ФПС)», де картка «Графічний API». */
    public static volatile InstanceAction openPerf;
    /** 14.12.2026 (тікет #413): галочку «Одразу на сервер» змінено не з головного вікна: оновити її там. */
    public static volatile Runnable quickJoinChanged;

    /** 26.11.2026: помічник «Гра з другом» (галочка у вікні вибору акаунта перед запуском), модальний. */
    public static volatile InstanceAction friendPlay;

    /** 01.12.2026: «Помічник» збірки (скан і «Лагодити збірку»), launcher-flat. */
    public static volatile InstanceAction openHelper;

    /**
     * 01.12.2026 (власник: «якщо в збірці є помилки ... і гравець тисне "запуск", нехай запуск теж відкриє помічника»):
     * «Помічник» перед запуском, модальний, з потоку інтерфейсу. true: запускати далі («Не треба, грати» чи «Грати»
     * після лагодження), false: вікно закрито хрестиком, запуск скасовано.
     */
    public interface LaunchHelper {
        boolean ask(Window owner, com.skcraft.launcher.Instance instance);
    }

    public static volatile LaunchHelper launchHelper;

    /**
     * 27.12.2026: «Відкрити світ для друзів?» після звичайної «Грати» у збірці, налаштованій для гри з другом, модальне.
     * true: запускати далі (з друзями чи без), false: вікно закрито хрестиком, запуск скасовано.
     */
    public static volatile LaunchHelper askFriends;

    /**
     * 26.12.2026: у збірки сервера ГК хоста є новіша версія. Модальне вікно з потоку інтерфейсу. true: запускати гру далі, false:
     * вікно закрито або збірка оновлюється, і гра запуститься після цього.
     */
    public interface ServerNews {
        boolean ask(Window owner, com.skcraft.launcher.Instance instance, com.gummer.launcher.modrinth.HostPack.News news);
    }

    public static volatile ServerNews serverNews;

    /**
     * 28.11.2026 (власник: «під час встановлення збірки версії чи лоадера запитати, чи хоче ... встановити якийсь набір
     * модів»): опитувальник перед першим встановленням збірки. Повертає, що зробити після встановлення (null: нічого,
     * {@link #CANCEL}: гравець закрив вікно, не встановлювати).
     */
    public interface BuildQuiz {
        AfterInstall ask(Window owner, Instance instance);
    }

    /** Дія після успішного встановлення, у потоці інтерфейсу; {@code then} запускає гру (рівно один раз). */
    public interface AfterInstall {
        void run(Window owner, Instance instance, Runnable then);
    }

    /**
     * 28.11.2026: опитувальник ванілі з вибраними модами: ставити не ваніль, а {@link #target()} (та сама версія з
     * завантажувачем), з тим самим вибором. Запуск перемикається на неї.
     */
    public interface Redirect extends AfterInstall {
        Instance target();
    }

    /** Відповідь опитувальника «закрив вікно»: збірку не встановлювати. */
    public static final AfterInstall CANCEL = (owner, instance, then) -> {
    };

    public static volatile BuildQuiz buildQuiz;

    /** 28.11.2026: перечитати список збірок і вибрати збірку на ім'я (після опитувальника ванілі з модами). */
    public static volatile java.util.function.Consumer<String> showInstance;

    /**
     * 27.12.2026: показати модпак, мод, шейдер, ресурспак чи мапу в «Додати +» (Modrinth чи CurseForge). false: такої сторінки в
     * цьому вікні немає.
     */
    public interface OpenProject {
        boolean open(com.gummer.launcher.manage.ModrinthBrowse.Hit hit, com.gummer.launcher.manage.ModrinthBrowse.Kind kind, boolean curse);
    }

    public static volatile OpenProject openProject;

    /** 29.11.2026: запустити збірку як кнопкою «Грати» (вибір акаунта, встановлення): «Приєднатись до друга». */
    public static volatile java.util.function.Consumer<com.skcraft.launcher.Instance> launchInstance;

    /** 22.12.2026: показати збірку в головному вікні (клік по збірці на «Головній»), як клік по її рядку в списку. */
    public static volatile java.util.function.Consumer<com.skcraft.launcher.Instance> selectInstance;

    /**
     * 25.12.2026 («Додати у гру» на «Головній» і Ctrl+K): «Додати +» одразу на цій вкладці каталогу. Мапи відкриваються на
     * сторінці CurseForge, решта на Modrinth.
     */
    public static volatile java.util.function.Consumer<com.gummer.launcher.manage.ModrinthBrowse.Kind> openCatalog;

    /** 25.12.2026: вікно скінів, як кнопка «Скіни» головного вікна. */
    public static volatile Runnable openSkins;

    /** 29.12.2026: «Керування збіркою» на потрібній вкладці (номери з InstanceManageDialog). */
    public interface ManagePage {
        void open(com.skcraft.launcher.Instance instance, int page);
    }

    public static volatile ManagePage managePage;

    /** 29.12.2026: імпорт збірки з файлу, який перетягнули у вікно (вже перевіреного). */
    public static volatile java.util.function.Consumer<java.io.File> importPack;

    /** 29.12.2026: налаштування лаунчера на потрібному розділі. */
    public static volatile java.util.function.IntConsumer openSettings;

    /** 29.12.2026: сторінка «Завантаження» у головному вікні. */
    public static volatile Runnable openDownloads;

    /** 29.12.2026: збірку встановлено, але гравець саме грає в іншу: сказати, що вона готова. */
    public static volatile java.util.function.Consumer<com.skcraft.launcher.Instance> downloaded;

    /** 25.12.2026: імпорт збірок з інших лаунчерів. */
    public static volatile Runnable importBuilds;

    /**
     * 25.12.2026 (майстер «Нова збірка»): щойно створену збірку (назва теки) показати, встановити в ній гру і викликати
     * друге, коли все готово.
     */
    public static volatile java.util.function.BiConsumer<String, Runnable> installNew;

    /** 25.12.2026: «Керування збіркою» одразу на пошуку модів. */
    public static volatile InstanceAction findMods;

    /** 29.11.2026: відкрити вікно «Акаунт ГК» (клік по сповіщенню про друзів). */
    public static volatile Runnable openAccount;

    /**
     * 21.12.2026 (тікет #550, гаммер: «так, звісно. Нам треба бустити аккаунт ГК»): гравець щойно ввійшов через
     * Microsoft у «Вибір акаунта» перед запуском. Головне вікно пропонує цією ж ліцензією ввійти в Акаунт ГК (вхід у
     * «Запуск» акаунт ГК не створює). Викликається на потоці інтерфейсу після закриття вибору акаунта.
     */
    public static volatile java.util.function.Consumer<com.skcraft.launcher.auth.Session> afterMicrosoft;

    /** 21.12.2026: «Спитати спільноту» у вікні вильоту: нова тема в «Допомозі» з назвою, текстом і логом (лог можна null). */
    public interface AskCommunity {
        void ask(java.awt.Window owner, String title, String text, java.io.File log);
    }

    public static volatile AskCommunity askCommunity;

    /**
     * 30.11.2026: «Забув пароль?» з гри (запит {@code kind=password}, вікно «Час очікування авторизації минув»). Якщо в
     * лаунчері ввійдено в акаунт з цим ніком (порожній нік: будь-який), відкриває вікно нового пароля і повертає true;
     * інакше false, і викликач відкриває звернення в підтримку, як раніше.
     */
    public interface NewPassword {
        boolean open(Window owner, String nick);
    }

    public static volatile NewPassword newPassword;

    private UiHooks() {
    }
}
