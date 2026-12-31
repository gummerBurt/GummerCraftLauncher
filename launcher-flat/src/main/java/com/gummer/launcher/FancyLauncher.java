/*
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher;

import com.formdev.flatlaf.FlatLaf;
import com.formdev.flatlaf.themes.FlatMacDarkLaf;
import com.formdev.flatlaf.util.SystemInfo;
import com.google.common.base.Supplier;
import com.google.common.io.ByteStreams;
import com.gummer.launcher.swing.SwingExtras;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.dialog.ConsoleFrame;
import com.skcraft.launcher.swing.SwingHelper;
import lombok.SneakyThrows;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

@Log
public class FancyLauncher {

    public static void main(final String[] all) {
        // 26.12.2026: «Відкрити в ГК лаунчері» на сайті: лаунчер вже працює, то посилання бере він
        final String[] args = com.gummer.launcher.util.OpenLink.without(all);
        final String link = com.gummer.launcher.util.OpenLink.of(all);
        if (link != null && com.gummer.launcher.util.OpenLink.handOver(baseDirFromArgs(args), link)) System.exit(0);
        // ПЕРШИМ ділом, до будь-якого класу FlatLaf: на Windows FlatLaf вантажить свою DLL уже при першому зверненні до
        // com.formdev.flatlaf.util.SystemInfo, тож flatlaf.nativeLibraryPath має бути виставлений раніше (інакше DLL іде в %TEMP%).
        useNativesFromLauncherDir(args);
        UiScaleFit.applySaved(baseDirFromArgs(args)); // теж до AWT: збережений масштаб для малого екрана (1.32)
        com.gummer.launcher.util.JavaSecurity.applyScreens(baseDirFromArgs(args)); // теж до AWT: кілька моніторів (1.46)
        SwingExtras.enforceMacDefaults(); // tune and enforce macos defaults
        Launcher.setupLogger();
        // 23.12.2026 (тікет #615): перевірка захисту встановлювача стояла лише в Launcher.main, а лаунчер стартує звідси, тож
        // з 1.45.4 вона жодного разу не спрацювала, і Vanilla (Rust) далі падала з «os error 448» одразу після встановлення
        if (com.gummer.launcher.util.RedirectGuard.reopenIfNeeded()) System.exit(0);
        // 06.12.2026 (прохання гравця): «Закріпити на панелі завдань» на Windows, до першого вікна
        com.gummer.launcher.util.WinTaskbar.install();
        // 17.11.2026: картинки з потоків (іконки Modrinth і модів, скіни, новини) читати з пам'яті, а не через тимчасовий
        // файл на диску: розпаковувач WebP читав його дрібними шматками, 20 іконок їли 1.6 с процесора, у 6 потоках
        // на мить усі ядра (вікно підвисало, шумів вентилятор). З пам'яті 46 мс
        javax.imageio.ImageIO.setUseCache(false);
        if (!java.awt.GraphicsEnvironment.isHeadless() && !com.gummer.launcher.look.ScreenGuard.install()) {
            com.gummer.launcher.util.JavaSecurity.launcherD3dForScreens(
                    java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices().length, baseDirFromArgs(args));
        }
        if (!java.awt.GraphicsEnvironment.isHeadless()) com.gummer.launcher.look.MinTrack.watchAll();
        UiScaleFit.fitOrRelaunch(baseDirFromArgs(args)); // вікно не влазить у екран: інший масштаб і перезапуск
        // 08.12.2026 (гаммер: «ці 2-3 секунди виглядають як глюк»): заставка з рядком стану стає на місце картинки launch4j
        // (з новим exe вона вже показана завантажувачем, тоді це лише наступний етап)
        com.gummer.launcher.shared.StartSplash.show();
        com.gummer.launcher.shared.StartSplash.status(com.gummer.launcher.shared.StartSplash.bootText(baseDirFromArgs(args),
                "start", "Starting the launcher..."), 0.18);
        // 18.11.2026: сторож затупів потоку інтерфейсу, лише в тестовому лаунчері (тека даних «...-test»)
        com.gummer.launcher.perf.EdtWatch.installIfTest(baseDirFromArgs(args));
        com.gummer.launcher.perf.UiStalls.install(baseDirFromArgs(args)); // 28.12.2026: полегшений, у всіх
        // 18.11.2026: фони і логотипи збірок розпаковуються у фоні паралельно зі створенням вікна (раніше перше
        // звернення вигляду, а Бібліотека читала обкладинки сама в потоці інтерфейсу)
        com.gummer.launcher.look.FrameImages.warmUp();
        // 24.11.2026: перевірка і реєстрація шрифту Inter у фоні (у Java 8 це перебір усіх шрифтів системи), той самий
        // вибір, що й раніше; з -Dgummer.font=segoe не потрібна
        if (!"segoe".equalsIgnoreCase(System.getProperty("gummer.font"))) com.gummer.launcher.look.FontCheck.prepareEarly();
        // 24.11.2026 (власник: «лаунчер натурально ЛІТАВ»): класи Jackson (читання налаштувань і збірок) вантажаться
        // у фоні, поки потік інтерфейсу ставить оформлення і шрифти; раніше це ~60 мс у потоці інтерфейсу до показу вікна
        Thread classes = new Thread(() -> {
            try {
                com.gummer.launcher.util.Json.newMapper();
                Class.forName("com.skcraft.launcher.persistence.Persistence");
                // 28.11.2026: JNA (dwmapi, user32) для першого вікна теж у фоні
                com.gummer.launcher.look.WinAnim.warmUp();
                com.gummer.launcher.look.Still.warm();
            } catch (Throwable ignored) {
                // не біда: завантажаться там, де потрібні
            }
        }, "GummerCraft warm-up");
        classes.setDaemon(true);
        classes.start();

        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.currentThread().setContextClassLoader(FancyLauncher.class.getClassLoader());
                    UIManager.getLookAndFeelDefaults().put("ClassLoader", FancyLauncher.class.getClassLoader());

                    Launcher launcher = Launcher.createFromArguments(args);
                    startSplash(launcher);
                    // 29.11.2026: налаштування (там і збережений вхід на ГаммерКрафт) до служб акаунта; раніше їх читав
                    // лише конструктор вікна, і кеш акаунта та друзів на старті часто не бачив входу: профіль і друзі з
                    // диска не читались, вікно «Акаунт ГК» чекало мережу (власник: «на секунду немає ніякої інформації»)
                    com.gummer.launcher.prefs.LauncherPrefs.init(launcher.getBaseDir());
                    // 05.12.2026: після перенесення теки даних прибрати зі старої те, що тримав старий лаунчер (у фоні)
                    com.gummer.launcher.util.DataDirMove.finishPending(launcher.getBaseDir());
                    // 30.11.2026: голови скінів друзів для аватарок («Друзі», «Повідомлення»), у фоні з кешем на диску.
                    // 01.12.2026: перед Friends, бо перший же список друзів (з диска) одразу підтягує їхні голови
                    com.gummer.launcher.account.FriendHeads.start(launcher.getProperties(), launcher.getBaseDir());
                    // 29.11.2026: друзі (зелений кружечок у друзів, поки лаунчер відкритий), лише з акаунтом GummerCraft
                    com.gummer.launcher.account.Friends.start(launcher.getProperties(), launcher.getBaseDir());
                    // 18.12.2026: спільнота (онлайн у лаунчері, загальний чат), і без акаунта: анонімний сигнал раз на хвилину
                    com.gummer.launcher.account.Community.start(launcher.getProperties());
                    // 19.12.2026: постійне з'єднання з підказками «чат змінився», «щось нове в мене» замість частих опитувань
                    com.gummer.launcher.account.Push.start(launcher.getProperties());
                    // 29.11.2026: дані вікна «Акаунт ГК» (профіль, скіни, розмови) наперед у фоні, щоб воно відкривалось заповненим
                    com.gummer.launcher.account.AccountCache.start(launcher.getProperties(), launcher.getBaseDir());
                    // 29.11.2026: сповіщення про друзів (поверх гри, зі звуком) і відповіді підтримки під час гри
                    com.gummer.launcher.dialog.FriendNotices.start(launcher);
                    // 22.12.2026: хмара (налаштування і список збірок в акаунті ГК) і одноразове знайомство з розділами
                    com.gummer.launcher.dialog.FriendNotices.extras(launcher);
                    // 18.12.2026: згадки і відповіді в загальному чаті (картка або сповіщення Windows)
                    com.gummer.launcher.dialog.ChatNotices.start();
                    com.gummer.launcher.dialog.GameSupportWatch.start(launcher);
                    com.gummer.launcher.dialog.HostTalk.start(launcher); // 25.12.2026: розмова з підтримкою ГК хоста
                    // і класи вікна «Акаунт ГК» у фоні через 3 с після старту: перше відкриття на ~130 мс швидше (проба 29.11)
                    Thread warm = new Thread(() -> {
                        try {
                            Thread.sleep(3000);
                            for (String n : new String[]{"ServerAccountDialog", "MessagesPanel", "FriendsPanel", "AccountUi", "KidUi", "FunIcon", "SkinRender", "FriendInvite"})
                                Class.forName("com.gummer.launcher.dialog." + n);
                        } catch (Throwable ignored) {
                            // лише прискорення: без нього вікно відкриється як і раніше
                        }
                    }, "GummerCraft account warm-up");
                    warm.setDaemon(true);
                    warm.setPriority(Thread.MIN_PRIORITY);
                    warm.start();
                    // 28.11.2026: фон останньої збірки (скріншот чи панорама, AutoBackground) читається з кешу у фоні,
                    // поки будується вікно; раніше це було в потоці інтерфейсу на першому кадрі (~45 мс)
                    if (launcher.getConfig().isInstalledOnly())
                        com.gummer.launcher.manage.AutoBackground.preload(launcher.getAssets().getDir(), launcher.getConfig().getLastInstance());
                    SwingHelper.setSwingProperties(tr("launcher.appTitle", launcher.getVersion()));

                    try {
                        // 20.11.2026 (власник: «шрифти наче зжаті ... в очах мерехтить»): шрифт інтерфейсу Inter замість
                        // системного Segoe UI. Java малює Segoe UI власним растеризатором, і на масштабі 125% він виходить
                        // щільним і важким; Inter зроблений для екранів і в Java рівний. Повернути Segoe: -Dgummer.font=segoe
                        // 1.36.6: наш Inter у TrueType (look.FontCheck.installInter), лише якщо в системі немає свого «Inter» і розміри збігаються,
                        // інакше Segoe UI, як до 1.36.5 (після 1.36.5 у власника на двох машинах текст був удвічі більший)
                        String fontChoice;
                        if( "segoe".equalsIgnoreCase( System.getProperty( "gummer.font" ) ) ) { fontChoice = "Segoe UI (gummer.font=segoe)"; System.setProperty( "gummer.font.used", "segoe" ); }
                        else if( com.gummer.launcher.look.FontCheck.systemHasInter() ) { fontChoice = "Segoe UI (system has its own Inter)"; System.setProperty( "gummer.font.used", "sysinter" ); }
                        else if( !com.gummer.launcher.look.FontCheck.installInter() ) { fontChoice = "Segoe UI (Inter not registered)"; System.setProperty( "gummer.font.used", "noreg" ); }
                        else {
                            setInter( true );
                            fontChoice = "Inter";
                            System.setProperty( "gummer.font.used", "inter" );
                        }
                        // init and setup UI LaF
                        UIManager.setLookAndFeel( new FlatMacDarkLaf() );
                        if( "Inter".equals( fontChoice ) ) {
                            String bad = com.gummer.launcher.look.FontCheck.interMismatch();
                            if( bad != null ) {
                                setInter( false );
                                UIManager.setLookAndFeel( new FlatMacDarkLaf() );
                                fontChoice = "Segoe UI (Inter mismatch: " + bad + ")";
                                System.setProperty( "gummer.font.used", "mismatch" );
                                com.gummer.launcher.stats.LaunchStats.fontFallback( launcher, "mismatch" );
                            }
                        }
                        // 29.12.2026: Linux і Mac: той самий кегль, що на Windows, інакше текст більший за місце під нього
                        com.gummer.launcher.look.FontCheck.pinSize( SystemInfo.isWindows );
                        com.gummer.launcher.look.FontCheck.logChoice( fontChoice );
                    } catch( Exception ex ) {
                        System.err.println( "Failed to initialize UI LaF" );
                        //ex.printStackTrace();
                    }

                    enforcePlatformDefaults();
                    enforceUIManagerDefaults();
                    com.gummer.launcher.look.EscCloses.install(); // 20.11.2026: Esc закриває вікна-діалоги, як хрестик
                    com.gummer.launcher.look.FocusVisible.install(); // 20.11.2026: рамка фокусу лише після Tab і стрілок
                    com.gummer.launcher.look.PadNav.install(); // 21.11.2026: стрілки між кнопками, Enter натискає (геймпад Steam Deck)
                    com.gummer.launcher.look.PadNav.installZones(); // 18.12.2026: Tab між зонами головного вікна, Ctrl+Tab «Встановлені / Додати +»
                    // 18.12.2026 (тест 1.46 (9), 101): Enter після стрілок у боковому меню вмикає те саме в головному вікні
                    com.skcraft.launcher.swing.InstanceTable.keyboardEnter = com.gummer.launcher.look.PadNav::keyboard;
                    com.skcraft.launcher.swing.InstanceTable.keyboardTop = com.gummer.launcher.look.PadNav::above;
                    // 20.11.2026 (власник: «всюди "скасувати"»): стандартні кнопки вікон підтвердження Java теж з мови
                    // лаунчера (українського перекладу в самій Java немає, і там були англійські Cancel, Yes, No)
                    com.gummer.launcher.look.PasswordUi.install();
                    com.gummer.launcher.look.DialogSkin.install(); // 22.12.2026: спільний вигляд усіх стандартних вікон
                    UIManager.put("OptionPane.cancelButtonText", tr("button.cancel"));
                    UIManager.put("OptionPane.okButtonText", tr("button.ok"));
                    UIManager.put("OptionPane.yesButtonText", tr("dialogYes"));
                    UIManager.put("OptionPane.noButtonText", tr("dialogNo"));

                    com.gummer.launcher.shared.StartSplash.status(tr("startSplash.builds"), 0.38);
                    launcher.setMainWindowSupplier(new CustomWindowSupplier(launcher));
                    // 17.11.2026 (власник: «відкриваєш лаунчер в повноекранному - і він не відкривається повністю ...
                    // контент наче трохи "зсувається"»): вікно добудовується невидимим (розкладка, події розміру, лого
                    // Бібліотеки) і показується вже готовим, через два проходи черги подій (без помітної затримки)
                    Window first = launcher.getMainWindowSupplier().get();
                    first.validate();
                    // 06.12.2026: вікно показувалось лише після прогріву значків і описів модів (StartupWarm, до 8 с).
                    // 19.12.2026 (тікет #499, гаммер: «те, що не буде збільшувати запуск через більшу кількість збірок»):
                    // заставка прогріву більше не чекає. Значки першого кадру з минулого запуску (BadgeStore), прогрів і
                    // перерахунок ідуть у фоні після показу
                    com.gummer.launcher.manage.StartupWarm.start(launcher);
                    Thread show = new Thread(() -> {
                        // 15.12.2026: старі копії «попередня версія» після переходу на іншу версію Minecraft
                        Thread old = new Thread(() -> com.gummer.launcher.manage.GamePrevious.purge(launcher), "GummerCraft previous versions");
                        old.setDaemon(true);
                        old.start();
                        com.gummer.launcher.shared.StartSplash.status(tr("startSplash.open"), 1.0);
                        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> {
                            // 08.12.2026 (гаммер: «вікно загрузки закрилось --> лаунчер відкрився»): заставка закривається до показу вікна.
                            // Раніше її закривала подія WINDOW_OPENED, тобто вже після появи лаунчера, і мить вона стояла поверх нього.
                            // У потоці інтерфейсу close() прибирає вікно заставки одразу; подія лишилась запасною для інших вікон
                            com.gummer.launcher.dialog.XmasGift.prepare(first); // 30.12.2026: гірлянди, сніг і ялинка вже в першому кадрі
                            prepaint(first);
                            warmUnderSplash(launcher, first);
                            com.gummer.launcher.shared.StartSplash.close();
                            first.setVisible(true);
                            SwingUtilities.invokeLater(() -> log.info("Main window shown at " + ((RootPaneContainer) first).getRootPane().getWidth() + "x"
                                    + ((RootPaneContainer) first).getRootPane().getHeight() + ", " + (System.currentTimeMillis()
                                    - com.gummer.launcher.util.Jvm.startedAt()) + " ms after JVM start"));
                            // 09.12.2026 (гаммер: «якщо відкрите вікно, скажімо телеграм, і запустити лаунчер, він лишається під
                            // телеграмом»): Windows не дає вікну, що з'явилось через кілька секунд після запуску, стати поверх
                            // активної програми (захист від крадіжки фокусу), а заставка до того вже закрилась. На мить робимо
                            // вікно «завжди поверх» (це Windows дозволяє), піднімаємо і знімаємо прапорець: далі звичайне вікно
                            bringToFront(first);
                            com.gummer.launcher.perf.UiStalls.shown(launcher);
                            // 09.12.2026: тека даних без запису («Контрольований доступ до папок», OneDrive, антивірус): одразу
                            // вікно з причиною і перенесенням за згодою. Виклик з 04.12 (#214) стояв лише в Launcher.main, а
                            // лаунчер стартує тут, тож на старті він не спрацьовував ніколи
                            com.gummer.launcher.util.DataDirCheck.warnIfNotWritable(first, launcher);
                            // 13.12.2026 (гаммер: «Після апдейту він відкриється автоматично»): зміни нової версії один раз
                            SwingUtilities.invokeLater(() -> com.gummer.launcher.dialog.WhatsNew.showIfUpdated(first, launcher));
                        }));
                    }, "GummerCraft show window");
                    show.setDaemon(true);
                    show.start();
                    prewarmOptions(launcher, first);
                    // 06.12.2026: і вікно «Збірка» з «Моди» (перше відкриття за сеанс без ~0,3 с затупу)
                    com.gummer.launcher.dialog.InstanceManageDialog.prewarm(first, launcher);
                    // 24.11.2026 (1.36.16): оновлення Java лаунчера і заміна непідписаного exe (installer.json). Виклик
                    // стояв лише в Launcher.main, а лаунчер стартує тут, тож з 1.36.2 автоматично це не запускалось ніколи
                    // (працювала лише кнопка «Оновити» в плитці «Оновлення Java»)
                    com.gummer.launcher.util.LauncherJreUpdate.start(launcher, first);
                    // 24.11.2026 (1.40.0): вікно для модів збірки CurseForge, які автор дозволяє качати лише з сайту
                    com.gummer.launcher.dialog.CurseBlockedDialog.install();
                    // 21.11.2026: статус у Discord (тихо нічого не робить, якщо Discord не запущено)
                    com.gummer.launcher.discord.DiscordPresence.start(launcher);

                    // show launcher console if config option enabled
                    if (launcher.getConfig().isShowLauncherConsole()) {
                        ConsoleFrame.showMessagesColor(launcher.getConfig().isConsoleUseColors());
                    }
                } catch (Throwable t) {
                    log.log(Level.WARNING, "Load failure", t);
                    com.gummer.launcher.shared.StartSplash.close();
                    SwingHelper.showStartupError(t);
                }
            }
        });
    }

    /** Підняти щойно показане вікно над іншими програмами (див. виклик). */
    static void bringToFront(final Window w) {
        try {
            if (w instanceof Frame && (((Frame) w).getExtendedState() & Frame.ICONIFIED) != 0) ((Frame) w).setExtendedState(Frame.NORMAL);
            w.toFront();
            if (!w.isAlwaysOnTop()) {
                w.setAlwaysOnTop(true);
                w.toFront();
                w.requestFocus();
                javax.swing.Timer off = new javax.swing.Timer(400, e -> w.setAlwaysOnTop(false));
                off.setRepeats(false);
                off.start();
            }
        } catch (Throwable t) {
            log.log(Level.FINE, "bringToFront", t);
        }
    }

    /**
     * 08.12.2026: вікно один раз малюється в пам'ять ще під заставкою. Перше малювання довге (фон і логотип під розмір
     * вікна, розмите скло, шрифти), і без цього лаунчер після заставки ~0,3 с стояв порожнім темним вікном.
     */
    private static void prepaint(Window w) {
        if (!(w instanceof RootPaneContainer)) return;
        try {
            long t0 = System.nanoTime();
            JRootPane root = ((RootPaneContainer) w).getRootPane();
            if (root.getWidth() <= 0 || root.getHeight() <= 0) return;
            GraphicsConfiguration gc = w.getGraphicsConfiguration();
            java.awt.geom.AffineTransform at = gc.getDefaultTransform();
            int pw = (int) Math.ceil(root.getWidth() * at.getScaleX()), ph = (int) Math.ceil(root.getHeight() * at.getScaleY());
            /*
             * 19.12.2026 (гаммер: «завантаження на початку, коли ми бачимо зелене "з України з любов'ю"»): малюється у
             * прискорену картинку, як екран, і двічі. У звичайну картинку малювання йшло програмно, і великий фон потрапляв у
             * відеопам'ять лише на першому малюванні вже на екрані (сторож EdtWatch: 190-220 мс завмирання одразу після
             * заставки, FlatBackgroundPanel3.paintScene). Картинка копіюється у відеопам'ять після кількох малювань туди.
             */
            java.awt.image.VolatileImage v = null;
            try {
                // 19.12.2026: логічний розмір, масштаб екрана така картинка має сама (раніше він множився двічі, і під
                // заставкою готувались фон і літери розміром 156% замість 125%)
                v = gc.createCompatibleVolatileImage(root.getWidth(), root.getHeight(), Transparency.OPAQUE);
            } catch (RuntimeException e) {
                v = null;
            }
            for (int pass = 0; pass < 2; pass++) {
                Image img = v != null ? v : new java.awt.image.BufferedImage(pw, ph, java.awt.image.BufferedImage.TYPE_INT_RGB);
                if (v != null) v.validate(gc);
                Graphics2D g = (Graphics2D) img.getGraphics();
                try {
                    if (v == null) g.scale(at.getScaleX(), at.getScaleY());
                    root.paint(g);
                } finally {
                    g.dispose();
                }
                if (v == null) img.flush();
                if (pass == 0) com.gummer.launcher.look.DevicePixels.finish(700); // другий прохід і перший кадр уже з чітким фоном
            }
            if (v != null) v.flush();
            log.info("Main window prepainted in " + (System.nanoTime() - t0) / 1000000 + " ms at " + root.getWidth() + "x" + root.getHeight()
                    + (v != null ? " (accelerated)" : ""));
            com.gummer.launcher.dialog.CommunityDock.prepare(w);
        } catch (Throwable e) {
            log.fine("Main window not prepainted: " + e); // лише прискорення: вікно намалюється саме, як раніше
        }
    }

    /** Заставка старту: версія, етап «Читаю налаштування» і тексти етапів завантажувача мовою гравця на наступний старт. */
    private static void startSplash(Launcher launcher) {
        try {
            com.gummer.launcher.shared.StartSplash.version(launcher.getVersion());
            com.gummer.launcher.shared.StartSplash.status(tr("startSplash.settings"), 0.26);
            java.util.Map<String, String> texts = new java.util.LinkedHashMap<String, String>();
            texts.put("check", tr("startSplash.check"));
            texts.put("start", tr("startSplash.start"));
            File base = launcher.getBaseDir();
            Thread t = new Thread(() -> com.gummer.launcher.shared.StartSplash.saveBootTexts(base, texts), "GummerCraft splash texts");
            t.setDaemon(true);
            t.start();
        } catch (Throwable e) {
            // заставка лише для краси: без неї старт той самий
            log.fine("Start splash stage failed: " + e);
        }
    }

    private static class CustomWindowSupplier implements Supplier<Window> {

        private final Launcher launcher;

        private CustomWindowSupplier(Launcher launcher) {
            this.launcher = launcher;
        }

        @SneakyThrows
        @Override
        public Window get() {
            // 16.11.2026: вигляд головного вікна з налаштувань (Liquid Glass, Класика, Бібліотека). Вікно і так
            // створюється наново після кожної гри, тож перемикач у налаштуваннях просто перевідкриває його.
            String look = launcher.getConfig().getLauncherLook();
            // 16.11.2026: свій стиль вікон і сповіщень для кожного вигляду (look.LookTheme, look.Toast)
            com.gummer.launcher.look.LookTheme.apply(look);
            com.gummer.launcher.ui.UiHooks.toast = com.gummer.launcher.look.Toast::show;
            JFrame frame = LOOK_CLASSIC.equals(look) ? new FlatLauncherFrame2(launcher)
                    : LOOK_LIBRARY.equals(look) ? new FlatLauncherFrame3(launcher) : new FlatLauncherFrame(launcher);
            // 18.12.2026: колонка «Спільнота» (чат і онлайн) справа, однаково в усіх трьох виглядах
            com.gummer.launcher.dialog.CommunityDock.install(frame, launcher);
            return frame;
        }
    }

    /** Значення {@code Configuration.launcherLook}. */
    public static final String LOOK_GLASS = "glass", LOOK_CLASSIC = "classic", LOOK_LIBRARY = "library";

    /** Закрити поточне головне вікно і відкрити нове (після зміни вигляду в налаштуваннях). */
    public static void reopenLauncherWindow(Launcher launcher, Window current) {
        reopenLauncherWindow(launcher, current, null);
    }

    /** {@code after} отримує нове вікно, коли воно вже на екрані, а старе закрито. */
    public static void reopenLauncherWindow(Launcher launcher, Window current, java.util.function.Consumer<Window> after) {
        SwingUtilities.invokeLater(() -> {
            quickReopen = true; // нове вікно візьме вже завантажений список збірок (див. takeQuickReopen)
            reopenFrom = current;
            Window next;
            try {
                next = launcher.getMainWindowSupplier().get();
            } finally {
                quickReopen = false;
                reopenFrom = null;
            }
            // 17.11.2026 (власник: «воно наче "підгружає" ще щось через що все з'їзджає коли перемикаєш дизайни»):
            // кадри вікна показали, що нове вікно з'являлось недоробленим (без виділеної збірки, панелі версії, лого) і
            // за 70-130 мс добудовувалось. Тепер воно добудовується невидимим, а старе тим часом лишається на екрані.
            next.validate();
            Timer show = new Timer(REOPEN_SETTLE_MS, e -> {
                com.gummer.launcher.dialog.XmasGift.prepare(next);
                next.setVisible(true);
                if (current != null) current.dispose(); // старе закриваємо після показу нового: без миготіння
                next.toFront();
                next.requestFocus();
                if (after != null) after.accept(next);
            });
            show.setRepeats(false);
            show.start();
        });
    }

    /**
     * 16.11.2026: перше відкриття налаштувань чекало ~0.3 с (завантаження класів Swing/FlatLaf, пошук Java), далі
     * ~0.03 с. Через 2.5 с після старту один раз будуємо діалог невидимим і викидаємо, тож і перше відкриття швидке.
     */
    private static void prewarmOptions(Launcher launcher, Window owner) {
        if (!(owner instanceof JFrame)) return;
        // 18.11.2026: сторож EdtWatch показав, що це ~0,28 с у потоці інтерфейсу через 2,5 с після старту, якраз коли
        // гравець уже клацає. Тепер чекає тиші: 1,5 с без руху миші і клавіш (перевірка раз на 0,5 с, до 60 с).
        final long started = System.currentTimeMillis();
        // 19.11.2026: список Java для налаштувань рахується у фоні (раніше ~0,24 с з цих ~0,28 с у потоці інтерфейсу)
        com.skcraft.launcher.launch.runtime.JavaRuntimeFinder.prefetch();
        // 19.11.2026: список відеокарт (картка «Відеокарта» у вікні «Збірка» і запуск гри), PowerShell ~1 с
        // 24.11.2026: і порада пресета ФПС (пам'ять і відеокарти з реєстру), щоб розділ «Продуктивність (ФПС)» одразу
        // показував «Красиво» чи інший пресет, а не перемикав його за мить після відкриття
        Thread gpus = new Thread(() -> {
            // 06.12.2026 (аудит мікрозатримок): bootstrap.yml для поля «Тека даних» читається тут, у фоні: перше читання вантажить
            // класи YAML (~10-15 мс) і питає Windows про «Документи», раніше все це йшло в потоці інтерфейсу під час прогріву
            // налаштувань (найдовше блокування перших секунд, 220-265 мс)
            try {
                com.gummer.launcher.util.BootCfg.get();
            } catch (Throwable ignored) {
                // прочитає вже саме вікно налаштувань
            }
            com.gummer.launcher.manage.FpsPresets.advise();
            // 07.12.2026 (#289, #296, #298): на NVIDIA вікно лаунчера без Direct3D з наступного запуску
            com.gummer.launcher.util.JavaSecurity.launcherD3dForGpus(com.gummer.launcher.util.Gpu.adapters());
        }, "GPU list");
        gpus.setDaemon(true);
        gpus.start();
        Timer t = new Timer(500, null);
        t.setInitialDelay(2500);
        t.addActionListener(e -> {
            if (com.gummer.launcher.look.PackPrewarm.idleMs() < 1500 && System.currentTimeMillis() - started < 60_000) return;
            t.stop();
            if (owner.isShowing()) buildOptions(launcher, owner);
        });
        t.start();
    }

    private static boolean optionsWarm;
    /** Вікно «Акаунт ГК» наперед; ставить головне вікно, коли збудоване. */
    public static Runnable accountWarm;

    private static void buildOptions(Launcher launcher, Window owner) {
        if (optionsWarm) return;
        optionsWarm = true;
        long t0 = System.nanoTime();
        try {
            com.gummer.launcher.dialog.ConfigurationDialogFlat d =
                    new com.gummer.launcher.dialog.ConfigurationDialogFlat(owner, launcher, (JFrame) owner);
            d.prewarmSheets();
            d.dispose();
            log.info("Options window warmed up in " + (System.nanoTime() - t0) / 1000000L + " ms");
        } catch (Throwable ex) {
            log.log(Level.FINE, "Options prewarm failed", ex);
        }
    }

    /*
     * 29.12.2026 (гаммер: «як пофіксити затупи першого відкриття Головної»): заміряно, що сама «Головна» перший раз
     * коштує ~20 мс, а завмирали в ті самі секунди підготовки вікна акаунта (80-230 мс) і налаштувань (150-240 мс), бо
     * чекали паузи миші вже після показу лаунчера. Тепер обидві під заставкою; таймери лишились запасними.
     */
    private static void warmUnderSplash(Launcher launcher, Window w) {
        if (!(w instanceof JFrame)) return;
        try {
            if (accountWarm != null) accountWarm.run();
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Account prewarm failed", e);
        }
        accountWarm = null;
        buildOptions(launcher, w);
    }

    private static volatile boolean quickReopen;
    /** Скільки нове вікно добудовується невидимим під час перемикання вигляду (картинки, вибір збірки). */
    private static final int REOPEN_SETTLE_MS = 300;
    private static volatile Window reopenFrom;

    /** Вікно, яке зараз замінюється новим (перемикання вигляду), інакше null. */
    public static Window reopeningFrom() {
        return reopenFrom;
    }

    /** true один раз, якщо вікно створюється перемиканням вигляду (список збірок уже є, перезавантажувати не треба). */
    public static boolean takeQuickReopen() {
        boolean q = quickReopen;
        quickReopen = false;
        return q;
    }

    /**
     * FlatLaf розпаковує свою невелику службову DLL (рамка вікна) у %TEMP% при кожному запуску, якщо {@code flatlaf.nativeLibraryPath} не вказує на папку,
     * де вона вже лежить. Тримаємо її в папці лаунчера (&lt;--dir&gt;/launcher/natives), як звичайна програма, - нічого виконуваного в тимчасову папку.
     * Викликається першим рядком main і НЕ чіпає класів FlatLaf (SystemInfo сам вантажить DLL): ОС і архітектура - з os.name/os.arch, сама DLL -
     * ресурсом із jar. Будь-яка помилка - FlatLaf просто працює як раніше.
     */
    private static void useNativesFromLauncherDir(String[] args) {
        if (!System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).startsWith("windows")) {
            return;
        }
        File baseDir = baseDirFromArgs(args);
        if (baseDir == null) return;

        String arch = System.getProperty("os.arch", "").toLowerCase(java.util.Locale.ROOT);
        String classifier = arch.contains("aarch64") || arch.contains("arm64") ? "windows-arm64"
                : (arch.contains("64") ? "windows-x86_64" : "windows-x86");
        String name = "flatlaf-" + classifier + ".dll";
        File dir = new File(baseDir, "launcher/natives");
        File target = new File(dir, name);
        try (InputStream in = FancyLauncher.class.getClassLoader().getResourceAsStream("com/formdev/flatlaf/natives/" + name)) {
            if (in == null) {
                return;
            }
            byte[] bundled = ByteStreams.toByteArray(in);
            if (!target.isFile() || !Arrays.equals(bundled, Files.readAllBytes(target.toPath()))) {
                dir.mkdirs();
                File tmp = new File(dir, name + ".tmp");
                Files.write(tmp.toPath(), bundled);
                Files.move(tmp.toPath(), target.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
            System.setProperty("flatlaf.nativeLibraryPath", dir.getAbsolutePath());
        } catch (IOException | RuntimeException e) {
            System.err.println("Could not place FlatLaf native library in " + dir + ": " + e);
        }
    }

    /** Тека даних з аргументу --dir (його передає бутстрапер), або null. */
    private static File baseDirFromArgs(String[] args) {
        File baseDir = null;
        for (int i = 0; i + 1 < args.length; i++) {
            if ("--dir".equals(args[i])) baseDir = new File(args[i + 1]);
        }
        return baseDir;
    }

    /** Шрифт Inter для FlatLaf увімкнути чи вимкнути (до setLookAndFeel). 1.36.6 */
    private static void setInter( boolean on ) {
        if( on ) System.setProperty( "gummer.font.inter", "true" ); // для розмірів у HTML (InstanceTableModel.fs)
        else System.clearProperty( "gummer.font.inter" );
        com.formdev.flatlaf.FlatLaf.setPreferredFontFamily( on ? "Inter" : null );
        com.formdev.flatlaf.FlatLaf.setPreferredLightFontFamily( on ? "Inter Light" : null );
        com.formdev.flatlaf.FlatLaf.setPreferredSemiboldFontFamily( on ? "Inter SemiBold" : null );
    }

    public static void enforcePlatformDefaults() {
        if( SystemInfo.isWindows ) {
            System.setProperty( "flatlaf.useWindowDecorations", "true" );
            System.setProperty( "JRootPane.useWindowDecorations", "true" );
            System.setProperty( "flatlaf.menuBarEmbedded", "true" );
            System.setProperty( "JRootPane.menuBarEmbedded", "true" );
        }
        // 19.11.2026: у спрощеному режимі (look.LookTheme.LITE) рамка вікна на Linux системна: намальована лаунчером
        // перемальовує все вікно при перетягуванні і на частині Wayland/XWayland та Steam Deck поводиться дивно
        if( SystemInfo.isLinux && !com.gummer.launcher.look.LookTheme.LITE ) {
            JFrame.setDefaultLookAndFeelDecorated( true );
            JDialog.setDefaultLookAndFeelDecorated( true );
        } else if( SystemInfo.isLinux && !com.gummer.launcher.look.PadNav.wanted() ) {
            // 16.12.2026 (тестер на Linux: «у кожному вікні є кнопки згорнути, розгорнути, закрити, але функціонує тільки
            // одна»): системна рамка малює всі три й діалогам, де працює лише «закрити». Діалогам рамка FlatLaf: у неї
            // там лише «закрити». Головне вікно лишається з системною (його перемальовувати при перетягуванні дорого),
            // у Steam (gamescope) все як було
            JDialog.setDefaultLookAndFeelDecorated( true );
        }
        // 20.11.2026: на Windows згладжування як у системі (ClearType). Примусове сіре ("on") разом з масштабом 125%
        // стискало Segoe UI 12.5-13 px і робило нерівні відступи між літерами. На Linux без цього тексту згладжування
        // може не бути зовсім, тож там лишаємо; гравець, що задав своє значення, теж не чіпаємо.
        if( !SystemInfo.isWindows && System.getProperty("awt.useSystemAAFontSettings") == null )
            System.setProperty("awt.useSystemAAFontSettings", "on");
        System.setProperty("swing.aatext", "true");
    }

    public static void enforceUIManagerDefaults() {
        com.gummer.launcher.look.TextAA.install(); // 22.12.2026: Mac: без LCD, яке Java малює зламаним
        UIManager.getDefaults().put("SplitPane.border", BorderFactory.createEmptyBorder());
        final java.awt.Font words = UIManager.getFont("Label.font");
        Thread letters = new Thread(() -> com.gummer.launcher.look.TextFit.warm(words), "GummerCraft letters");
        letters.setDaemon(true);
        letters.setPriority(Thread.MIN_PRIORITY);
        letters.start();
        com.gummer.launcher.look.TextFit.install(); // 22.11.2026: написи не обрізаються з масштабом Windows 125-150%
        // 29.12.2026: підказки показує Tips, а не Swing: як у Windows, і коли лаунчер позаду іншого вікна (19.12.2026, тест 61)
        com.gummer.launcher.look.Tips.install();
        com.gummer.launcher.look.BarPopups.install(); // 31.12.2026: меню й підказки не ховаються під нижню смугу

        // 01.12.2026 (власник, знімок «Керування збіркою»: список «За назвою / Спершу нові / Є оновлення» інколи
        // відкривається зліва вгорі поза вікном): FlatLaf 3.5.4 на Linux заради тіні робить УСІ спливні вікна (списки,
        // меню, підказки) окремими вікнами системи (FlatPopupFactory.getPopup: isLinux -> forceHeavyWeight), і їх ставить
        // віконний менеджер за абсолютними координатами, які на GNOME, XWayland і Steam Deck бувають застарілі. Без тіні
        // Swing малює спливне, що влазить у вікно, всередині самого вікна, від поля, тож воно не може опинитись деінде
        if( SystemInfo.isLinux )
            UIManager.put( "Popup.dropShadowPainted", false );
        UIManager.put( "ProgressBar.arc", 0 );
        UIManager.put( "TextComponent.arc", 5 );
        UIManager.put( "Component.arc", 5 );
        UIManager.put( "Button.arc", 5 );

        UIManager.put( "Button.innerFocusWidth", 0 );

        UIManager.put( "ComboBox.buttonStyle", "button" );
        //UIManager.put( "ComboBox.foreground", SwingExtras.hexToColor("#282828"));
        UIManager.put( "ComboBox.background", SwingExtras.hexToColor("#282828"));
        //UIManager.put( "ComboBox.selectionInsets", "0,0,0,0" );
        //UIManager.put( "ComboBox.popupInsets", "0,0,0,0" );
        //UIManager.put( "ComboBox.selectionInsets", new Insets( 0, 0, 0, 0 ));
        //UIManager.put( "ComboBox.popupInsets", "0,0,0,0" );

        //UIManager.put( "PopupMenu.borderInsets", new Insets( 0, 0, 0, 0 ));

        UIManager.put( "Component.arrowType", "chevron" );
        UIManager.put( "Component.focusWidth", 0 );
        UIManager.put( "Component.innerFocusWidth", 0 );

        UIManager.put( "ScrollBar.showButtons", false );
        UIManager.put( "ScrollBar.thumbInsets", new Insets( 2, 2, 2, 2 ));
        UIManager.put( "ScrollBar.width", 6 );

        UIManager.put("ToolBar.background", SwingExtras.hexToColor("#262626"));
        UIManager.put("ToolBar.hoverButtonGroupBackground", SwingExtras.hexToColor("#262626"));
        UIManager.put( "Button.toolbar.selectedForeground", SwingExtras.hexToColor("#FFFFFF"));
        UIManager.put( "Button.toolbar.pressedForeground", SwingExtras.hexToColor("#FFFFFF"));
        //UIManager.put( "Button.toolbar.pressedBackground", "" );
        //UIManager.put( "Button.toolbar.hoverBackground", "" );

        //UIManager.put( "Button.toolbar.margin", "5,5,5,5" );
        //UIManager.put( "ToolBar.borderMargins", "10,10,10,10" );
        //UIManager.put( "ToolBar.focusableButtons", false );
    }

}
