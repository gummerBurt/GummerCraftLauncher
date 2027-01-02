/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Community;
import com.gummer.launcher.account.Forum;
import com.gummer.launcher.account.FriendHeads;
import com.gummer.launcher.account.Friends;
import com.gummer.launcher.account.ServerAccount;
import com.gummer.launcher.look.Backdrop;
import com.gummer.launcher.look.DevicePixels;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.prefs.LauncherPrefs;
import com.gummer.launcher.ui.UiHooks;
import lombok.extern.java.Log;

import javax.swing.*;
import javax.swing.border.EmptyBorder;
import javax.swing.text.AbstractDocument;
import javax.swing.text.AttributeSet;
import javax.swing.text.BadLocationException;
import javax.swing.text.DocumentFilter;
import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.function.Consumer;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 18.12.2026: спільнота в головному вікні (гаммер: «придумай куди все це розмістити. Воно не має заважати, але гравці не
 * мають все це шукати надто довго. Чат і "соц мережа" має бути видна одразу»).
 *
 * <p>Де: смуга {@link #STRIP_W} px справа від усього вікна, однаково в Liquid Glass, Класиці і Бібліотеці (ставиться в
 * {@code BorderLayout.EAST} головного вікна), з числом онлайн. 20.12.2026 (гаммер: «сіра зона - там мають бути кнопки, і
 * саме ці кнопки перемикатимуть вікна»): на смузі кнопки розділів {@link Section}, клік відкриває розділ, ще один клік
 * згортає. Розгорнута (типово) панель лягає поверх правого краю вікна; вміст не сувається, лише плашки акаунта і скінів
 * відходять ліворуч від панелі. Ширину панелі гравець тягне за лівий край до середини вікна ({@link Grip}). Розділ,
 * ширина і чи відкрита пам'ятаються.</p>
 */
@Log
public final class CommunityDock extends JPanel {

    static final String PREF_OPEN = "community.open";
    static final String PREF_SECTION = "community.section", PREF_WIDTH = "community.width";
    static final int STRIP_W = 86; // 22.12.2026: було 70, і підписи стискались до ~8,5 px
    /** Найвужча ширина панелі і вузька, до якої її згортає подвійний клік. */
    static final int PANEL_MIN = 330, PANEL_DEF = 360;
    /** «На пів вікна», хоч яке воно завширшки. З 31.12.2026 так панель відкривається у всіх, хто сам її не звужував. */
    private static final int WIDE = 4000;

    /** Розділи спільноти: кнопки на смузі. */
    enum Section {
        /** 22.12.2026 (гаммер вибрав: «Оверлей як домашній екран гри»): лише в оверлеї ({@link GameHome}). */
        GAME(FunIcon.Kind.GAMEPAD),
        /** 22.12.2026 (гаммер: «головну - спробуй додати, гляну»): лише в лаунчері, в оверлеї замість неї GAME ({@link HomeView}). */
        HOME(FunIcon.Kind.HOUSE),
        CHAT(FunIcon.Kind.CHAT),
        /** 22.12.2026 (гаммер вибрав: «Повідомлення як у Telegram»): розмови ({@link MessagesPanel}); поверх розділу, тож не запам'ятовується. */
        MAIL(FunIcon.Kind.MAIL),
        /** 22.12.2026 («Усі люди в одному місці»): друзі, заявки, пошук, «Активність друзів» ({@link PeopleView}). */
        PEOPLE(FunIcon.Kind.FRIENDS),
        /** «Приватне лоббі» і «Публічні лоббі» ({@link LobbyView}). */
        PARTY(FunIcon.Kind.PARTY), LOBBY(FunIcon.Kind.DOOR), HUB(FunIcon.Kind.GLOBE),
        /** 21.12.2026 (гаммер: «прямо під спільнотою кнопку "Моя колекція"»): збережені збірки та інтерфейси. */
        COLL(FunIcon.Kind.FOLDER),
        /** 21.12.2026: форум «Обговорення» і «Новини ГаммерКрафту» ({@link ForumView}). */
        FORUM(FunIcon.Kind.FORUM), NEWS(FunIcon.Kind.STAR),
        /** 23.12.2026 (гаммер: «Кнопку крамничка виведи в бокову панель»): остання на смузі, відкриває вікно {@link Shop}, а не розділ; в оверлеї її немає. */
        SHOP(FunIcon.Kind.SHOP),
        /** 25.12.2026: «Мій сервер» на ГК хост ({@link HostWindow}, а без сервера {@link HostShow}): вікно, а не розділ. З 31.12.2026 і в оверлеї. */
        SERVER(FunIcon.Kind.COMPUTER),
        /** 25.12.2026 (гаммер: «Додати в оверлей окремо вкладку "Підтримка"»): лише в оверлеї ({@link SupportView}). */
        SUPPORT(FunIcon.Kind.BUOY);

        final FunIcon.Kind icon;

        Section(FunIcon.Kind icon) {
            this.icon = icon;
        }

        String key(String what) {
            return "community.sec." + name().toLowerCase(Locale.ROOT) + "." + what;
        }

        static Section saved() {
            String s = LauncherPrefs.getString(PREF_SECTION, "");
            for (Section x : values()) if (x != MAIL && x != GAME && x != SHOP && x != SERVER && x != SUPPORT && x.name().equals(s)) return x;
            return HOME;
        }
    }

    private Section section = Section.saved();
    /** Ширина, яку обрав гравець; справжня {@link #pw()} ще й не більша за половину вікна. */
    private int panelW = savedWidth();

    private static int savedWidth() {
        try {
            return Integer.parseInt(LauncherPrefs.getString(PREF_WIDTH, String.valueOf(WIDE)));
        } catch (NumberFormatException e) {
            return WIDE;
        }
    }

    /** Найширша панель: її лівий край посередині вікна. */
    private int maxW() {
        int c = frame == null ? 0 : frame.getContentPane().getWidth() > 0 ? frame.getContentPane().getWidth() : frame.getWidth();
        if (game) return Math.max(PANEL_MIN, c - STRIP_W);
        return Math.max(PANEL_MIN, c / 2 - STRIP_W);
    }

    /** Ширина панелі зараз. */
    int pw() {
        return game ? maxW() : Math.max(PANEL_MIN, Math.min(panelW, maxW()));
    }

    /** Відкрито саме чат: повідомлення прочитані, місце в чаті запам'ятовується. */
    private boolean chatOn() {
        return open && section == Section.CHAT && panel.sectionShown();
    }

    private final JFrame frame;
    /**
     * 21.12.2026: ця сама спільнота у вікні поверх гри ({@link GameOverlay}): панель на все вікно, не згортається, без
     * руху і без ширини, яку тягнуть; «Вийти» на смузі повертає в гру.
     */
    private final boolean game;
    /** Створює конструктор після {@link #frame} і {@link #game}: від них залежить, що є в панелі. */
    private final Strip strip;
    private final Panel panel;
    private final Grip grip;
    private boolean open;
    private boolean overlay;
    private Dimension baseMin;
    /** Панель саме виїжджає чи заїжджає. */
    private boolean moving, refreshAfter;
    /** Фон вікна саме перетікає, і панель разом з ним: картинки зі старим і новим склом (look.Stills.Guest). */
    private boolean mingling;
    /*
     * 19.12.2026 (гаммер: «роби всі»). Заміряно в Liquid Glass з відкритою панеллю: перехід фону при зміні збірки мав 6-12
     * кадрів замість ~40, бо кожен кадр наново малював увесь чат і язичок, а посеред переходу ще й знімалось скло. Тепер
     * панель і язичок знімаються двічі (старе і нове скло) і перетікають разом з фоном.
     */
    private final com.gummer.launcher.look.Stills.Guest guest = new com.gummer.launcher.look.Stills.Guest() {
        @Override
        public void take(boolean after) {
            if (!open || !overlay || moving) {
                mingling = false;
                return;
            }
            if (!after) {
                panel.takeShot();
                strip.mingle(false);
            } else {
                if (LookTheme.palette().glass()) {
                    panel.glassTimer.stop();
                    panel.makeGlass();
                    panel.take(panel.shotNew);
                    RepaintManager.currentManager(panel).markCompletelyClean(panel); // нове скло вже в картинці
                }
                strip.mingle(true);
            }
            mingling = true;
        }

        @Override
        public void end() {
            strip.mingleEnd();
            if (!mingling) return;
            mingling = false;
            if (!moving) panel.dropShot();
            panel.repaint();
        }
    };
    /** Розігрів малює кадр руху в невидиму картинку. */
    private boolean rehearsing;
    /** Оновлення вже стоїть у черзі Swing: кілька змін поспіль (чат, друзі, голови скінів) дають одне. */
    private final java.util.concurrent.atomic.AtomicBoolean changeQueued = new java.util.concurrent.atomic.AtomicBoolean();
    private final Runnable onChange = () -> {
        if (gameHidden()) return; // оверлей сховано: оновиться, коли його відкриють
        if (!changeQueued.compareAndSet(false, true)) return;
        SwingUtilities.invokeLater(() -> {
            changeQueued.set(false);
            if (moving) refreshAfter = true; // під час руху панелі нічого не перебудовувати
            else refresh();
        });
    };
    /** Фон вікна змінився: скло під панеллю зняти заново (закритій, коли знадобиться). */
    private final Runnable onGlass = () -> {
        panel().glassOld = true;
        if (Backdrop.instant() && overlay && !moving) {
            panel().glassTimer.stop();
            panel().makeGlass();
        } else {
            panel().glassLater();
        }
    };

    private Panel panel() {
        return panel;
    }

    private boolean gameHidden() {
        return game && !open;
    }

    private CommunityDock(JFrame frame, boolean game) {
        super(new BorderLayout());
        this.frame = frame;
        this.game = game;
        if (game) section = Section.GAME; // збережений розділ може бути «Головна», а її в оверлеї немає: панель падала б, не відкрившись
        strip = new Strip();
        panel = new Panel();
        grip = new Grip();
        warmed = game; // розігрів готує рух панелі, а в оверлеї вона не рухається
        setOpaque(false);
        addHierarchyListener(e -> {
            if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing()) {
                SwingUtilities.invokeLater(() -> {
                    placeOverlay();
                    if (open && !strip.letGo) strip.placeLift(); // відкрита на старті: язичок висунутий, як після кліку
                });
                if (!this.game && later != null) { // 28.12.2026: клацнули по сповіщенню під час гри
                    Timer back = new Timer(500, x -> arrived());
                    back.setRepeats(false);
                    back.start();
                }
                if (!warmed) {
                    warmed = true;
                    // 18.12.2026 (гаммер: «нехай ці мілісекунди затупу будуть ще на відкритті»): розігрів одразу після
                    // показу вікна і без пауз між кроками, а не через 0.6 с і по 60 мс (тоді він ішов ~3 с і міг
                    // збігтися з першим клацом)
                    warmStart = System.nanoTime();
                    Timer t = new Timer(150, x -> warm(0));
                    t.setRepeats(false);
                    t.start();
                    prewarm();
                    probeEarly();
                }
            }
        });
        stripMouse = new MouseAdapter() {
            @Override
            public void mousePressed(MouseEvent e) {
                pressed = SwingUtilities.isLeftMouseButton(e) ? strip.at(e.getY()) : -2;
                // 21.12.2026: меню дзвіночка закривається самим натисканням (ще до цього слухача), тож запам'ятати тут, що
                // воно було відкрите, інакше відпускання відкриває його знову
                bellSkip = pressed == Strip.BELL && (bellPop != null && bellPop.isVisible() || System.currentTimeMillis() - bellClosed < 300);
            }

            // 20.12.2026: натиснули і відпустили на тій самій кнопці (mouseClicked губиться, якщо миша трохи зрушила)
            @Override
            public void mouseReleased(MouseEvent e) {
                int was = pressed;
                pressed = -2;
                if (was == -2 || !SwingUtilities.isLeftMouseButton(e) || strip.at(e.getY()) != was) return;
                if (was >= Strip.DM) { // оверлей: нік з непрочитаними, чат з ним
                    List<Friends.Friend> l = strip.dms();
                    if (was - Strip.DM < l.size()) panel.openDm(l.get(was - Strip.DM).nick);
                }
                else if (was == Strip.POWER) frame.dispatchEvent(new WindowEvent(frame, WindowEvent.WINDOW_CLOSING)); // як хрестик вікна
                else if (was == Strip.BELL) {
                    if (bellPop != null && bellPop.isVisible()) bellPop.setVisible(false);
                    else if (!bellSkip) bellMenu(e.getY());
                    bellSkip = false;
                }
                else if (was == Strip.ONLINE) pickOnline();
                else if (was < 0) {
                    if (!game) setOpen(!open, true);
                }
                else pick(shownSections()[was]);
            }

            @Override
            public void mouseMoved(MouseEvent e) {
                int i = strip.at(e.getY());
                strip.hover(i != Strip.BELL);
                strip.point(i);
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                // миша над смугою, отже клік близько: скло під нинішній фон зняти зараз, а не посеред руху
                if (!open && !moving && panel.glassOld && panel.getParent() != null) panel.makeGlass();
                // 21.12.2026 (гаммер: «кнопка сповіщення не має трігерити випадаюче праве меню (заважає)»): дзвіночок
                // не стосується панелі, тож над ним вона не визирає
                int i = strip.at(e.getY());
                strip.hover(i != Strip.BELL);
                strip.point(i);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                // 19.12.2026 (тест 149, вдруге: «Я знову перемкнув мову в бібліотеці»): миша зі смуги на висунуту частину
                // не ховає язичок, інакше він їде додому, і клік дістається перемикачу мови під ним
                Lift l = strip.lift;
                if (l != null && l.isVisible() && e.getComponent() != l) {
                    Point p = SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), l);
                    if (l.contains(p.x, p.y)) return;
                }
                if (edge.has(e)) { // миша на панелі, що визирнула: хай визирає далі
                    strip.point(-1);
                    return;
                }
                strip.point(-1);
                strip.hover(false);
            }
        };
        strip.addMouseListener(stripMouse);
        strip.addMouseMotionListener(stripMouse);
    }

    /** Кнопка смуги, на якій натиснуто мишу (-1: порожнє місце, -2: ніде). */
    private int pressed = -2;

    /** Клік по кнопці розділу: відкрити його, відкритий згорнути. */
    private void pick(Section s) {
        if (s == Section.SHOP) {
            Shop.open(frame);
            return;
        }
        if (s == Section.SERVER) {
            HostShow.openAny(frame);
            return;
        }
        if (s == Section.MAIL) {
            if (panel.dmOpen && open) { // ще раз: назад у розділ, як і з рештою кнопок
                if (game) panel.closeDm();
                else setOpen(false, true);
            } else mail();
            return;
        }
        // з повідомлень, що закрили собою розділ, назад у нього
        boolean back = panel.covered();
        if (back || s != section) panel.clear();
        if (back && open && s == section) return;
        boolean toChat = s == Section.CHAT && panel.tabs.selected() != 0;
        if (open && s == section && !toChat) {
            if (!game) setOpen(false, true);
            return;
        }
        if (toChat) panel.tabs.select(0); // були гравці онлайн (їх відкриває число вгорі смуги)
        setSection(s);
        if (!open) setOpen(true, true);
        else if (s == Section.CHAT && ServerAccount.saved() != null) SwingUtilities.invokeLater(panel.chat::focusInput);
    }

    /** 21.12.2026 (гаммер: «клац на кнопку онлайну має показати гравців онлайн»): число вгорі смуги; ще раз: згорнути. */
    private void pickOnline() {
        if (panel.wideChat()) { // список стоїть поруч з чатом
            pick(Section.CHAT);
            return;
        }
        if (panel.covered()) {
            panel.clear();
            if (open && section == Section.CHAT && panel.tabs.selected() == 1) return; // з повідомлень назад до списку
        }
        if (open && section == Section.CHAT && panel.tabs.selected() == 1) {
            if (game) panel.tabs.select(0);
            else setOpen(false, true);
            return;
        }
        setSection(Section.CHAT);
        panel.tabs.select(1);
        if (!open) setOpen(true, true);
    }

    /** Кнопки смуги: «Гра» лише в оверлеї. */
    private Section[] shownSections() {
        Section[] all = Section.values();
        List<Section> out = new ArrayList<Section>(java.util.Arrays.asList(all));
        out.remove(game ? Section.HOME : Section.GAME);
        out.remove(game ? Section.SHOP : Section.SUPPORT);
        return out.toArray(new Section[0]);
    }

    /** Розділи зі своїм {@link DockView} (чат і повідомлення окремі). */
    private List<Section> views() {
        List<Section> out = new ArrayList<Section>();
        for (Section x : shownSections()) if (x != Section.CHAT && x != Section.MAIL && x != Section.SHOP && x != Section.SERVER) out.add(x);
        return out;
    }

    /** Показати розділ (панель може бути і закрита). */
    private void setSection(Section s) {
        if (game && s == Section.HOME) s = Section.GAME; // в оверлеї домашній екран свій
        if (s == section || s == Section.MAIL || s == Section.SHOP || s == Section.SERVER) return;
        if (open) {
            if (section == Section.CHAT) panel.chat.leave();
            else panel.view(section).closed();
        }
        section = s;
        if (s != Section.GAME && s != Section.SUPPORT) LauncherPrefs.set(PREF_SECTION, s.name());
        panel.showSection();
        if (open) {
            panel.validate();
            panel.sectionOn();
            if (s != Section.CHAT) {
                settleLayout(panel);
                DockFlow.recheckAll(panel.view(s));
            }
        }
        Community.setChatOpen(chatOn());
        refresh();
        NoteAct.look();
    }

    /** Миша смуги; та сама і на висунутій частині язичка ({@link Lift}). */
    private MouseAdapter stripMouse;

    /*
     * 18.12.2026 (гаммер: «перше відкривання чату дуже глючне, аж прям дуже сильно»). Заміряно: перше відкриття стояло
     * ~100 мс (розкладка, знімок для скла, перше малювання усіх рядків), а годинник анімації вже йшов, тож панель
     * перестрибувала дві третини шляху одним кадром, і посеред руху скло знімалось ще раз. Тепер закриту панель
     * готуємо за секунду після показу вікна, короткими кроками; під час руху годинник
     * рахує лише намальовані кадри, а нові повідомлення і скло чекають на кінець руху.
     */
    private boolean warmed;
    private long warmStart;

    /*
     * 23.12.2026 (гаммер: «НІДЕ немає НІЧОГО з'являтись на очах ... а де можна, має бути холодний прогрів»): за дві секунди
     * після показу вікна розділи по одному читають своє у фоні, тож перше відкриття вже з готовим вмістом і картинками.
     * Відкритий розділ прочитав себе сам.
     */
    private void prewarm() {
        final List<Section> l = new ArrayList<Section>(views());
        if (open && section != Section.CHAT) l.remove(section);
        final Timer t = new Timer(300, null);
        t.setInitialDelay(900); // 29.12.2026: з 2000, «Головну» відкривають одразу після входу
        t.addActionListener(e -> {
            if (moving) return; // панель їде: не заважати
            if (l.isEmpty() || !frame.isDisplayable()) {
                t.stop();
                if (frame.isDisplayable()) Emoji.warm(frame.getGraphicsConfiguration().getDefaultTransform().getScaleX()); // 29.12.2026
                return;
            }
            Section s = l.remove(0);
            if (open && section == s) return;
            try {
                attach();
                panel.view(s).prewarm();
            } catch (RuntimeException x) {
                log.log(Level.FINE, "Section not warmed up", x); // лише прискорення
            }
        });
        t.start();
    }

    /*
     * 19.12.2026 (гаммер: «ганяй лаунчер і перевіряй плавність»): службова проба лише з -Dgc.probeDock=N. Через 4 с
     * після розігріву N разів відкриває і закриває панель з паузою 1.5 с і пише в лог час кожного руху (мс від епохи),
     * щоб зовнішній знімач екрана рахував кадри, які справді з'явились на екрані, а не лише намальовані.
     */
    private void probeEarly() {
        // 19.12.2026 (гаммер: «особливо якщо відкрити одразу після запуску»): -Dgc.probeEarly=мс, клац через стільки
        // після показу вікна, не чекаючи розігріву, і ще чотири рази по колу для порівняння
        final int ms = Integer.getInteger("gc.probeEarly", -1);
        if (ms < 0) return;
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(ms);
                for (int i = 0; i < 10; i++) {
                    SwingUtilities.invokeLater(() -> setOpen(!open, false));
                    Thread.sleep(900);
                }
                if (Boolean.getBoolean("gc.probeShot")) {
                    SwingUtilities.invokeLater(() -> setOpen(true, false));
                    Thread.sleep(900);
                    SwingUtilities.invokeLater(panel::compareShot);
                }
            } catch (InterruptedException ignored) {
            }
        }, "community-dock-probe");
        t.setDaemon(true);
        t.start();
    }

    private void probe() {
        final String reveal = System.getProperty("gc.probeReveal");
        if (reveal != null) {
            // 19.12.2026: «Відкрити встановлену» на збірці в згорнутому розділі (гравець: перекидало на StalDayZ)
            Timer t = new Timer(2500, e -> {
                try {
                    java.lang.reflect.Method after = null, sel = null;
                    for (Class<?> c = frame.getClass(); c != null; c = c.getSuperclass()) {
                        for (java.lang.reflect.Method m : c.getDeclaredMethods()) {
                            if (after == null && m.getName().equals("afterCatalogInstall")) after = m;
                            if (sel == null && m.getName().equals("getSelectedInstance") && m.getParameterCount() == 0) sel = m;
                        }
                    }
                    after.setAccessible(true);
                    sel.setAccessible(true);
                    log.info("Reveal probe: before " + ((com.skcraft.launcher.Instance) sel.invoke(frame)).getName());
                    after.invoke(frame, reveal);
                    log.info("Reveal probe: after " + ((com.skcraft.launcher.Instance) sel.invoke(frame)).getName());
                } catch (Exception x) {
                    log.info("Reveal probe failed: " + x);
                }
            });
            t.setRepeats(false);
            t.start();
            return;
        }
        if (Boolean.getBoolean("gc.probeMenu")) {
            // меню повідомлення біля правого краю вікна (тест гаммера 19.12: меню обрізало справа)
            setOpen(true, false);
            Timer t = new Timer(1500, e -> {
                MsgRow last = null;
                for (Component c : panel.chat.list.getComponents()) if (c instanceof MsgRow) last = (MsgRow) c;
                if (last == null) return;
                Component at = SwingUtilities.getDeepestComponentAt(last, last.getWidth() - 12, last.getHeight() / 2);
                if (at == null) at = last;
                Point p = SwingUtilities.convertPoint(last, last.getWidth() - 12, last.getHeight() / 2, at);
                log.info("Menu probe at " + System.currentTimeMillis() + " on " + at.getClass().getSimpleName());
                at.dispatchEvent(new MouseEvent(at, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, p.x, p.y, 1, true, MouseEvent.BUTTON3));
                Timer close = new Timer(4000, x -> MenuSelectionManager.defaultManager().clearSelectedPath());
                close.setRepeats(false);
                close.start();
            });
            t.setRepeats(false);
            t.start();
            return;
        }
        final int u = Integer.getInteger("gc.probeUi", 0);
        if (u > 0) {
            probeUi(u);
            return;
        }
        final int m = Integer.getInteger("gc.probeMouse", 0);
        if (m > 0) {
            probeMouse(m);
            return;
        }
        // 21.12.2026 (гаммер: «коли переходиш між розділами бокової панелі, контент "скаче"»): -Dgc.probeSections=N,
        // панель відкрита, N разів по колу всі розділи з паузою 1.5 с, час кожного перемикання в лог для знімача кадрів
        final int sn = Integer.getInteger("gc.probeSections", 0);
        if (sn > 0) {
            Thread t = new Thread(() -> {
                try {
                    Thread.sleep(4000);
                    SwingUtilities.invokeLater(() -> setOpen(true, false));
                    Thread.sleep(1500);
                    for (int i = 0; i < sn; i++) {
                        for (final Section s : views()) {
                            log.info("Community dock probe section " + s + " at " + System.currentTimeMillis());
                            final java.util.Map<Component, Rectangle> was = new java.util.IdentityHashMap<>();
                            SwingUtilities.invokeAndWait(() -> {
                                setSection(s);
                                probeBounds(panel, was);
                            });
                            Thread.sleep(300);
                            SwingUtilities.invokeAndWait(() -> {
                                java.util.Map<Component, Rectangle> now = new java.util.IdentityHashMap<>();
                                probeBounds(panel, now);
                                int n = 0;
                                for (java.util.Map.Entry<Component, Rectangle> e : now.entrySet()) {
                                    Rectangle r = was.get(e.getKey());
                                    if (!e.getValue().equals(r) && e.getKey().isShowing() && n++ < 12)
                                        log.info("  moved " + e.getKey().getClass().getName() + " " + r + " -> " + e.getValue());
                                }
                                log.info("  moved total " + n);
                            });
                            Thread.sleep(1200);
                        }
                    }
                } catch (Exception ignored) {
                }
            }, "community-dock-probe");
            t.setDaemon(true);
            t.start();
            return;
        }
        final int n = Integer.getInteger("gc.probeDock", 0);
        if (n <= 0) return;
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(4000);
                for (int i = 0; i < n; i++) {
                    for (final boolean want : new boolean[]{true, false}) {
                        log.info("Community dock probe " + (want ? "open" : "close") + " at " + System.currentTimeMillis());
                        SwingUtilities.invokeLater(() -> setOpen(want, false));
                        Thread.sleep(1500);
                    }
                }
            } catch (InterruptedException ignored) {
            }
        }, "community-dock-probe");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Те саме, але як людина: події миші в чергу Swing (справжній курсор не рухається): підвести мишу до смуги,
     * клацнути, під час руху тремтіння курсора над смугою, потім клац по тлу вікна (має згорнути панель).
     */
    private void probeMouse(final int n) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(4000);
                for (int i = 0; i < n; i++) {
                    Point s = SwingUtilities.convertPoint(strip, strip.getWidth() / 2, Strip.TOP + 30, frame);
                    for (int k = 10; k >= 0; k--) {
                        post(MouseEvent.MOUSE_MOVED, s.x - k * 12, s.y, 0);
                        Thread.sleep(16);
                    }
                    Thread.sleep(300);
                    log.info("Community dock probe open at " + System.currentTimeMillis());
                    post(MouseEvent.MOUSE_PRESSED, s.x, s.y, MouseEvent.BUTTON1_DOWN_MASK);
                    post(MouseEvent.MOUSE_RELEASED, s.x, s.y, 0);
                    post(MouseEvent.MOUSE_CLICKED, s.x, s.y, 0);
                    for (int k = 0; k < 60; k++) {
                        post(MouseEvent.MOUSE_MOVED, s.x + (k % 3) - 1, s.y + (k % 2), 0);
                        Thread.sleep(8);
                    }
                    Thread.sleep(900);
                    Point bg = new Point(frame.getWidth() * 45 / 100, frame.getHeight() * 35 / 100);
                    for (int k = 10; k >= 0; k--) {
                        post(MouseEvent.MOUSE_MOVED, bg.x + k * 20, bg.y, 0);
                        Thread.sleep(16);
                    }
                    log.info("Community dock probe close at " + System.currentTimeMillis());
                    post(MouseEvent.MOUSE_PRESSED, bg.x, bg.y, MouseEvent.BUTTON1_DOWN_MASK);
                    post(MouseEvent.MOUSE_RELEASED, bg.x, bg.y, 0);
                    for (int k = 0; k < 60; k++) {
                        post(MouseEvent.MOUSE_MOVED, bg.x + (k % 3) - 1, bg.y, 0);
                        Thread.sleep(8);
                    }
                    Thread.sleep(900);
                    log.info("Community dock probe state open=" + open);
                }
            } catch (InterruptedException ignored) {
            }
        }, "community-dock-probe");
        t.setDaemon(true);
        t.start();
    }

    /**
     * Звичайні дії гравця: перемкнути збірку N разів (зміна тла), прокрутити список коліщатком, відкрити і закрити
     * чат кліком. Разом з -Dgc.edtWatch=true лог показує кожен затуп і де він.
     */
    private void probeUi(final int n) {
        Thread t = new Thread(() -> {
            try {
                Thread.sleep(4000);
                final JTable[] table = {null};
                SwingUtilities.invokeAndWait(() -> table[0] = findTable(frame.getContentPane()));
                if (Boolean.getBoolean("gc.probeGlass") && com.gummer.launcher.ui.UiHooks.openAccount != null) {
                    // скло вікна акаунта при зміні збірки (тест гаммера 19.12): відкрити вікно, далі перемикати збірки
                    SwingUtilities.invokeLater(com.gummer.launcher.ui.UiHooks.openAccount);
                    Thread.sleep(2500);
                }
                if (table[0] != null) {
                    final int rows = table[0].getRowCount();
                    for (int i = 0; i < n && rows > 1; i++) {
                        final int r = (i * 3 + 1) % rows;
                        log.info("UI probe select row " + r + " at " + System.currentTimeMillis());
                        SwingUtilities.invokeLater(() -> {
                            table[0].setRowSelectionInterval(r, r);
                            table[0].scrollRectToVisible(table[0].getCellRect(r, 0, true));
                        });
                        Thread.sleep(Boolean.getBoolean("gc.probeGlass") ? 6000 : 1500);
                    }
                    Point c = SwingUtilities.convertPoint(table[0], table[0].getVisibleRect().x + 40, table[0].getVisibleRect().y + 40, frame);
                    log.info("UI probe wheel at " + System.currentTimeMillis());
                    for (int k = 0; k < 40; k++) {
                        int rot = k < 20 ? 1 : -1;
                        Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new MouseWheelEvent(frame, MouseEvent.MOUSE_WHEEL,
                                System.currentTimeMillis(), 0, c.x, c.y, 0, false, MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, rot));
                        Thread.sleep(40);
                    }
                } else {
                    final JComponent[] shelf = {null};
                    SwingUtilities.invokeAndWait(() -> shelf[0] = findShelf(frame.getContentPane()));
                    if (shelf[0] == null) {
                        log.info("UI probe: no build list");
                    } else {
                        // Бібліотека: полиця плиток. Провести мишею вздовж (наведення), потім клацати по плитках
                        Rectangle v = shelf[0].getVisibleRect();
                        int y = v.y + v.height / 2;
                        log.info("UI probe shelf hover at " + System.currentTimeMillis());
                        for (int x = v.x + 10; x < v.x + v.width - 10; x += 14) {
                            Point p = SwingUtilities.convertPoint(shelf[0], x, y, frame);
                            post(MouseEvent.MOUSE_MOVED, p.x, p.y, 0);
                            Thread.sleep(16);
                        }
                        int step = com.gummer.launcher.ui3.PackShelf.TILE_MIN_W + 30;
                        for (int i = 0; i < n; i++) {
                            int x = v.x + 60 + ((i * 2 + 1) * step) % Math.max(step, v.width - 120);
                            Point p = SwingUtilities.convertPoint(shelf[0], x, y, frame);
                            post(MouseEvent.MOUSE_MOVED, p.x, p.y, 0);
                            Thread.sleep(200);
                            log.info("UI probe select tile at " + System.currentTimeMillis());
                            post(MouseEvent.MOUSE_PRESSED, p.x, p.y, MouseEvent.BUTTON1_DOWN_MASK);
                            post(MouseEvent.MOUSE_RELEASED, p.x, p.y, 0);
                            Thread.sleep(1500);
                        }
                    }
                }
                Thread.sleep(1000);
            } catch (Exception e) {
                log.log(Level.INFO, "UI probe failed", e);
            }
            probeMouse(2);
        }, "community-ui-probe");
        t.setDaemon(true);
        t.start();
    }

    private static JComponent findShelf(Component c) {
        if (c instanceof com.gummer.launcher.ui3.PackShelf && c.isShowing()) return (JComponent) c;
        if (c instanceof Container) for (Component k : ((Container) c).getComponents()) {
            JComponent t = findShelf(k);
            if (t != null) return t;
        }
        return null;
    }

    private static JTable findTable(Component c) {
        if (c instanceof JTable && c.isShowing() && ((JTable) c).getRowCount() > 0) return (JTable) c;
        if (c instanceof Container) for (Component k : ((Container) c).getComponents()) {
            JTable t = findTable(k);
            if (t != null) return t;
        }
        return null;
    }

    /*
     * 21.12.2026 (гаммер: «коли переходиш між розділами бокової панелі, контент "скаче" трохи»). Заміряно пробою
     * -Dgc.probeSections: розділ будує вміст у opened(), і текст з переносом (LookUi#body) на першій розкладці ще не має
     * своєї ширини, тож висоту бере не ту і просить ще одну розкладку через invokeLater, тобто вже після першого кадру.
     * Кадр з хибною висотою встигав на екран, і за ~7 мс кнопки під текстом перескакували на 22 px. Тепер розкладка
     * доводиться до кінця одразу, до першого кадру: тексти з переносом, у яких висота не та, що для їхньої ширини,
     * знову недійсні разом з предками, і ще прохід (не більше трьох).
     */
    static void settleLayout(Container root) {
        root.validate();
        for (int i = 0; i < 3 && staleWrap(root, root); i++) root.validate();
    }

    private static boolean staleWrap(Container c, Container root) {
        boolean any = false;
        for (Component k : c.getComponents()) {
            if (!k.isVisible()) continue;
            if (k instanceof JTextArea && ((JTextArea) k).getLineWrap()) {
                if (k.getWidth() > 0 && k.getPreferredSize().height != k.getHeight()) {
                    for (Component p = k; p != null && p != root.getParent(); p = p.getParent()) p.invalidate();
                    any = true;
                }
            } else if (k instanceof Container) {
                any |= staleWrap((Container) k, root);
            }
        }
        return any;
    }

    /** Проба розділів: межі всіх видимих компонентів панелі відносно неї. */
    private static void probeBounds(Container root, java.util.Map<Component, Rectangle> to) {
        for (Component k : root.getComponents()) {
            if (!k.isVisible()) continue;
            to.put(k, new Rectangle(k.getX(), k.getY(), k.getWidth(), k.getHeight()));
            if (k instanceof Container) probeBounds((Container) k, to);
        }
    }

    private void post(int id, int x, int y, int mods) {
        Toolkit.getDefaultToolkit().getSystemEventQueue().postEvent(new MouseEvent(frame, id, System.currentTimeMillis(), mods, x, y,
                id == MouseEvent.MOUSE_CLICKED || id == MouseEvent.MOUSE_PRESSED || id == MouseEvent.MOUSE_RELEASED ? 1 : 0,
                false, id == MouseEvent.MOUSE_MOVED ? MouseEvent.NOBUTTON : MouseEvent.BUTTON1));
    }

    /*
     * 19.12.2026, тест гаммера (3): «виїзд "чат і онлайн" знову став у 3 фпс». Панель за замовчуванням відкрита на
     * старті, і тоді розігрів не робився зовсім (умова «відкрита: усе готове»): перше закриття і відкриття після кожного
     * запуску йшли на холодну (JIT, відеопам'ять, кеші рядків). Тепер розігрів однаковий для відкритої і закритої.
     */
    private boolean movedOnce;
    /** 19.12.2026: з 41, бо панель у русі вже не малюється наново (Panel.takeShot), розігрівати лишилось вікно під нею. */
    private static final int WARM_LAST = 11;

    /**
     * 19.12.2026 (гаммер: «особливо якщо відкрити бокову панель чатів одразу після запуску лаунчера»): розкладка панелі,
     * скло і перше малювання її вмісту ще під заставкою, а не за клацом (там це ~90 мс чекання і перші повільні кадри).
     * Кличе FancyLauncher.prepaint, потік Swing, вікно ще не показане.
     */
    public static void prepare(Window w) {
        CommunityDock d = current == null ? null : current.get();
        if (d == null || d.frame != w) return;
        try {
            long t0 = System.nanoTime();
            if (!d.open) d.attach();
            d.fit();
            // 23.12.2026: широкий чат одразу з колонкою онлайну, а не за мить після показу вікна
            if (d.panel.widthOld()) {
                d.panel.widthNow();
                settleLayout(d.panel);
                d.fit();
            }
            d.preparing = true;
            if (d.panel.glassOld) d.panel.makeGlass();
            long t1 = System.nanoTime();
            d.panel.takeShot();
            for (int i = 1; i <= 4; i++) d.rehearseMotion(i / 4.0);
            d.dropMotion();
            d.panel.dropShot();
            log.info("Community dock prepared under the splash in " + (System.nanoTime() - t0) / 1000000L + " ms (layout and glass "
                    + (t1 - t0) / 1000000L + ")");
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Community dock not prepared", e); // лише прискорення
        } finally {
            d.preparing = false;
        }
    }

    /** Йде prepare: скло можна знімати, хоч вікно ще не на екрані. */
    private boolean preparing;

    private void warm(final int stage) {
        if (movedOnce || moving || !isShowing()) return; // уже рухалась: усе готове
        try {
            if (stage == 0) {
                if (!open) attach();
                fit();
            } else if (stage == 1) {
                if (panel.glassOld) panel.makeGlass();
            } else {
                if (stage == 2) panel.takeShot();
                rehearseMotion(((stage - 1) % 8 + 1) / 8.0);
                if (stage >= WARM_LAST) {
                    dropMotion();
                    panel.dropShot();
                    log.info("Community dock warmed up in " + (System.nanoTime() - warmStart) / 1000000L + " ms after the window was shown");
                    probe();
                    return;
                }
            }
        } catch (RuntimeException e) {
            log.log(Level.WARNING, "Community dock warm-up failed", e);
            return;
        }
        // між кроками коротка пауза, щоб вікно встигало малюватись і відповідати на мишу
        Timer t = new Timer(stage < 2 ? 30 : 4, x -> warm(stage + 1));
        t.setRepeats(false);
        t.start();
    }

    /*
     * 18.12.2026 вечір (гаммер: «продовжуй» з першим відкриттям). Заміри: на першому русі кадр малюється на ~2 мс довше,
     * ніж на наступних, і не лише панель, а вся смуга вікна під нею: фон,
     * кнопки. Розігрів самої панелі цього не покривав. Тепер розігрів проганяє той самий шлях, що і кадр руху: панель на
     * позиції {@code a}, малювання смуги вікна, але в невидиму прискорену картинку, і за один крок EDT
     * повертає все як було. Екран між цим нічого не бачить: Swing малює на екран лише з черги, а не посеред кроку.
     * Заміри (два перезапуски кожен): 8 повторів нічого не дали (19-22 кадри першого руху проти 24-27 далі), 40 повторів
     * дали 23 проти 26, середній кадр 5.9 мс проти 5.4 (до розігріву рухом 6.6-7.1 проти 5.2-5.6).
     */
    private java.awt.image.VolatileImage motion;

    private void rehearseMotion(double a) {
        if (moving || open != overlay || panel.getParent() == null) return;
        final boolean was = overlay;
        JLayeredPane lp = frame.getLayeredPane();
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        if (gc == null || lp.getWidth() <= 0 || lp.getHeight() <= 0) return;
        double keep = anim;
        overlay = true;
        panel.setVisible(true);
        try {
            anim = a;
            placeOverlay();
            int x = Math.max(0, overlayLeft() - 2);
            Rectangle r = new Rectangle(x, 0, lp.getWidth() - x, lp.getHeight());
            // 19.12.2026: розмір логічний, бо така картинка вже має масштаб екрана (125%); раніше масштаб множився двічі, і
            // розігрів готував літери й картинки не того розміру, який потім потрібен на екрані
            int w = r.width, h = r.height;
            java.awt.image.VolatileImage v = motion;
            if (v == null || v.getWidth() < w || v.getHeight() < h || v.validate(gc) == java.awt.image.VolatileImage.IMAGE_INCOMPATIBLE) {
                if (v != null) v.flush();
                v = motion = gc.createCompatibleVolatileImage(w, h, Transparency.OPAQUE);
            }
            Graphics2D g = v.createGraphics();
            try {
                g.translate(-r.x, -r.y);
                g.setClip(r);
                rehearsing = true;
                lp.paint(g);
            } finally {
                rehearsing = false;
                g.dispose();
            }
        } catch (RuntimeException e) {
            log.log(Level.FINE, "Community dock motion rehearsal failed", e);
        } finally {
            anim = keep;
            overlay = was;
            panel.setVisible(was);
            placeOverlay();
        }
    }

    private void dropMotion() {
        if (motion != null) {
            motion.flush();
            motion = null;
        }
    }

    /** Панель у вікні, але невидима: має розкладку і шрифти ще до першого відкриття. */
    private void attach() {
        if (panel.getParent() != null) return;
        panel.setVisible(false);
        frame.getLayeredPane().add(panel, Integer.valueOf(JLayeredPane.PALETTE_LAYER));
    }

    /** Розмір за висотою вікна і повна розкладка, чат унизу. */
    private void fit() {
        Container c = frame.getContentPane();
        if (panel.getWidth() != pw() || panel.getHeight() != c.getHeight()) panel.setSize(pw(), c.getHeight());
        panel.validate();
        if (section == Section.CHAT) {
            panel.online.early();
            panel.chat.settle();
            if (panel.chatSide.isVisible()) panel.chatSide.gate.settle();
        }
    }

    /**
     * Поставити в головне вікно (до показу, після {@code pack()}). У колонці справа лише смуга 46 px, вікно на неї
     * ширше. 18.12.2026 (гаммер: «вікно чату має прямо таки "накривати" кнопку запуск та інші кнопки, а аккаунт та скіни
     * мають їхати за кнопкою чату. І відкриття/закриття чату має бути з плавною анімацією»): розгорнута панель
     * виїжджає справа поверх вікна на всю висоту (і поверх «Запуску»), вміст вікна лишається на місці. 21.12.2026 (гаммер:
     * «я передумав. аккаунт гк і скіни не мають їздити за шторкою»): плашки акаунта і скінів теж, панель їх накриває, а в
     * ній самій є аватарка, що веде в акаунт.
     */
    public static void install(JFrame frame, com.skcraft.launcher.Launcher launcher) {
        BuildShare.launcher = launcher;
        // 21.12.2026: «Спитати спільноту» у вікні вильоту (ядро лаунчера не бачить вікон спільноти): тема в «Допомозі» з логом
        com.gummer.launcher.ui.UiHooks.askCommunity = (owner, title, text, log) -> ForumCompose.open(owner, Forum.HELP, title, text, log, CommunityDock::openTopic);
        com.gummer.launcher.look.EdtWatch.startIfAsked();
        GameOverlay.install();
        try {
            Container cp = frame.getContentPane();
            if (!(cp.getLayout() instanceof BorderLayout)) return;
            CommunityDock d = new CommunityDock(frame, false);
            current = new java.lang.ref.WeakReference<CommunityDock>(d);
            d.baseMin = frame.getMinimumSize();
            cp.add(d, BorderLayout.EAST);
            // 20.12.2026: поки йде встановлення чи оновлення (вікно прогресу), бокова панель і смуга працюють, решта вікна ні
            final java.lang.ref.WeakReference<CommunityDock> ref = new java.lang.ref.WeakReference<CommunityDock>(d);
            frame.getRootPane().putClientProperty(com.skcraft.launcher.dialog.ProgressDialog.ALLOW_DURING,
                    (java.util.function.Supplier<Component[]>) () -> {
                        CommunityDock k = ref.get();
                        return k == null ? null : new Component[]{k, k.panel, k.grip};
                    });
            int w = frame.getWidth();
            int grow = Math.min(STRIP_W, Math.max(0, d.screen().width - w));
            // 22.12.2026: зміна вигляду бере розмір старого вікна, а в ньому смуга вже врахована: вікно ширшало на 86 px щоразу
            Window old = com.gummer.launcher.FancyLauncher.reopeningFrom();
            if (old != null && w >= old.getWidth()) grow = 0;
            d.add(d.strip, BorderLayout.CENTER);
            d.ground = LookTheme.palette().glass() ? ground(cp) : null;
            if (d.ground != null) d.ground.setEdge(d.strip);
            d.setPreferredSize(new Dimension(STRIP_W, 10));
            frame.setMinimumSize(new Dimension(Math.max(d.baseMin.width, Math.min(w + grow, d.baseMin.width + STRIP_W)), d.baseMin.height));
            if (grow > 0) {
                frame.setSize(w + grow, frame.getHeight());
                frame.setLocationRelativeTo(null);
                LookUi.intoWork(frame);
            }
            // 02.01.2027 (гаммер: «гравець бачить і в боковій панелі "нова збірка" і в "Привіт! З чого почнемо?"»): новачку до
            // першої гри панель закрита, доки він не відкриє її; далі, як і було, відкрита
            if (LauncherPrefs.getBoolean(PREF_OPEN, !AfterGame.newcomer(launcher))) {
                d.open = true;
                d.anim = 1; // на старті вже відкрита, без анімації
                d.showOverlay();
                d.strip.hold(); // язичок над панеллю, як після кліку: закриття однакове
                if (d.section == Section.CHAT) Community.markSeen();
                else d.panel.view(d.section).opened();
            }
            Community.setChatOpen(d.chatOn());
            frame.addWindowListener(new java.awt.event.WindowAdapter() {
                @Override
                public void windowActivated(java.awt.event.WindowEvent e) {
                    NoteAct.look(); // розділ міг бути відкритий, а сповіщення прийшло під час гри
                }
            });
            LookShots.watch(frame); // 22.12.2026: знімки інтерфейсів для «Опублікувати інтерфейс»
        } catch (RuntimeException e) {
            // спільнота лише доповнення: без неї вікно те саме
            log.log(Level.WARNING, "Community dock failed", e);
        }
    }

    /** Фон головного вікна Liquid Glass: з нього скло смуги (null: інший вигляд). */
    private com.gummer.launcher.FlatBackgroundPanel ground;

    private static com.gummer.launcher.FlatBackgroundPanel ground(Component c) {
        if (c instanceof com.gummer.launcher.FlatBackgroundPanel) return (com.gummer.launcher.FlatBackgroundPanel) c;
        if (c instanceof Container) {
            for (Component k : ((Container) c).getComponents()) {
                com.gummer.launcher.FlatBackgroundPanel g = ground(k);
                if (g != null) return g;
            }
        }
        return null;
    }

    /** Панель у поточному головному вікні (вікно створюється наново після гри). */
    private static java.lang.ref.WeakReference<CommunityDock> current;

    /** Поточне головне вікно лаунчера або null. */
    /** 22.12.2026: панель головного вікна (не оверлея), або null. */
    static CommunityDock main() {
        return current == null ? null : current.get();
    }

    /**
     * 23.12.2026: лівий край панелі, що виїхала (чи саме їде) поверх сторінки, у координатах c; Integer.MAX_VALUE, коли
     * її немає. Питає напис біля логотипа (FlatBackgroundPanel): край панелі розрізав його навпіл. Потік Swing.
     */
    public static int coverLeft(Component c) {
        CommunityDock d = main();
        if (d == null || d.game || !(d.open || d.moving) || d.frame == null || SwingUtilities.getWindowAncestor(c) != d.frame) return Integer.MAX_VALUE;
        Container page = d.frame.getContentPane();
        // панель, що лише визирнула з-під смуги чи вже ховається, закриває стільки, скільки її видно: інакше напис
        // блимав від кожного наведення миші на смугу
        return com.gummer.launcher.look.Within.point(page, page.getWidth() - STRIP_W - (int) Math.round(d.pw() * (d.open ? 1 : d.anim)), 0, c).x;
    }

    /** Лівий край відкритої панелі там, де вона стоятиме після руху; MAX_VALUE: закрита чи закривається. Потік Swing. */
    static int restLeft(Component c) {
        CommunityDock d = main();
        if (d == null || d.game || !d.open || d.frame == null || SwingUtilities.getWindowAncestor(c) != d.frame) return Integer.MAX_VALUE;
        Container page = d.frame.getContentPane();
        return com.gummer.launcher.look.Within.point(page, page.getWidth() - STRIP_W - d.pw(), 0, c).x;
    }

    JComponent strip() {
        return strip;
    }

    /** Розділи смуги за порядком. */
    List<Section> sections() {
        return java.util.Arrays.asList(shownSections());
    }

    /** Місце кнопки розділу на смузі. */
    Rectangle sectionCell(int i) {
        int[] y = strip.tops();
        return new Rectangle(0, y[i], strip.getWidth(), y[i + 1] - y[i]);
    }

    static Window mainWindow() {
        CommunityDock d = current == null ? null : current.get();
        return d == null ? null : d.frame;
    }

    /**
     * Панель, яку гравець зараз бачить, для запитань («чи відкрита ця розмова»): нічого не відкриває. 23.12.2026: запитання ішли
     * через {@link #seen}, і кожне нове особисте повідомлення під час гри відкривало оверлей поверх неї.
     */
    private static CommunityDock shown() {
        CommunityDock over = GameOverlay.showing() ? GameOverlay.dock() : null;
        return over != null ? over : current == null ? null : current.get();
    }

    /** Те саме для кліку, який веде в панель: поки йде гра, це оверлей (схований спершу відкривається). */
    private static CommunityDock seen() {
        CommunityDock d = current == null ? null : current.get();
        // лаунчер відкритий на екрані (гравець вийшов з гри в нього): панель у ньому, оверлей не потрібен
        if (d != null && d.frame != null && d.frame.isShowing() && (d.frame.getExtendedState() & Frame.ICONIFIED) == 0 && !GameOverlay.showing()) return d;
        CommunityDock over = GameOverlay.forClick();
        return over != null ? over : d;
    }

    // ------------------------------------------------------------------ оверлей поверх гри (GameOverlay)

    /** Спільнота на все вікно оверлею. Потік Swing, вікно ще не показане. */
    static CommunityDock forGame(JFrame frame) {
        CommunityDock d = new CommunityDock(frame, true);
        frame.getContentPane().add(d, BorderLayout.EAST);
        d.add(d.strip, BorderLayout.CENTER);
        d.setPreferredSize(new Dimension(STRIP_W, 10));
        d.anim = 1;
        return d;
    }

    /** Оверлей на екрані: вміст свіжий, чат на місці, курсор у полі вводу. */
    void gameShown() {
        panel.clear();
        open = true;
        anim = 1;
        section = Section.GAME; // 22.12.2026: оверлей завжди починається з домашнього екрана гри
        panel.showSection();
        showOverlay();
        strip.hold();
        placeOverlay();
        fit();
        if (section == Section.CHAT) {
            Community.markSeen();
            if (panel.tabs.selected() == 1) panel.online.start();
        } else {
            panel.view(section).opened();
            settleLayout(panel);
        }
        Community.setChatOpen(chatOn());
        refresh();
        if (section == Section.CHAT && ServerAccount.saved() != null) SwingUtilities.invokeLater(panel.chat::focusInput);
    }

    /** Оверлей сховали: чернетка і місце в чаті збережені, нічого не опитується. */
    void gameHide() {
        if (!open) return;
        panel.sectionOff();
        panel.online.stop();
        open = false;
        Community.setChatOpen(false);
    }

    /*
     * 28.12.2026 (гаммер: «Коли приходить сповіщення з лаунчера, ти інтуітивно хочеш на нього клацнути щоб як в телеграмі
     * опинитись там, про що це сповіщення ... Зараз клац по сповіщенню лише його прибирає»). Місце відкривалось і
     * раніше, але вікно лаунчера лишалось згорнутим чи за іншими вікнами, а під час гри за самою грою: видно було лише, що
     * картка зникла. Тепер спершу вибирається, де показати: гравець у грі: оверлей; інакше вікно лаунчера, розгорнуте і
     * наперед усіх. Показати ніде (гра йде, оверлею немає): місце відкриється, коли лаунчер повернеться.
     */
    /** Клік по сповіщенню. false: показати зараз ніде, {@code act} чекає на вікно лаунчера. Потік Swing. */
    static boolean follow(String act, Runnable go) {
        String kind = NoteAct.kind(act);
        CommunityDock d = current == null ? null : current.get();
        boolean home = d != null && d.frame.isShowing();
        boolean game = com.gummer.launcher.util.RunningGame.any();
        String where;
        if (game && "world".equals(kind)) where = "game"; // зайти до друга з гри не можна: про це скаже своя картка
        else if (!"host".equals(kind) && !"hosting".equals(kind) && (GameOverlay.inFront() || !home) && GameOverlay.forClick() != null) where = "overlay";
        else if (home) {
            where = "launcher";
            raise(d.frame);
        } else if (!kind.isEmpty()) {
            log.info("Notification click: " + kind + ", waiting for the launcher window");
            later = act;
            return false;
        } else where = "none";
        log.info("Notification click: " + kind + ", " + where);
        go.run();
        return true;
    }

    /** Куди веде сповіщення, по якому клацнули, коли показати було ніде. */
    private static String later;

    /** Вікно лаунчера знову на екрані. */
    private static void arrived() {
        final String act = later;
        if (act == null || mainWindow() == null || !mainWindow().isShowing()) return;
        later = null;
        NoteAct.open(act);
        Toasts.seen(x -> act.equals(x.act));
    }

    /** Розгорнути вікно і поставити наперед інших. */
    static void raise(Window w) {
        if (w instanceof Frame && (((Frame) w).getExtendedState() & Frame.ICONIFIED) != 0) {
            ((Frame) w).setExtendedState(((Frame) w).getExtendedState() & ~Frame.ICONIFIED);
        }
        w.toFront();
        w.requestFocus();
        GameOverlay.raise(w);
    }

    /** Вікно, у якому гравець бачить спільноту: оверлей, коли він відкритий, інакше лаунчер. */
    static Window front() {
        return GameOverlay.showing() && GameOverlay.window() != null ? GameOverlay.window() : mainWindow();
    }

    /** 28.12.2026: відкрити розділ і дати саме його вигляд: у лаунчера і в оверлею вони різні. */
    static DockView openView(Section s) {
        CommunityDock d = seen();
        if (d == null) return null;
        openSection(s);
        return d.panel.view(s);
    }

    /** 28.12.2026: чат на цьому повідомленні (клік по згадці чи відповіді); старіше спершу довантажується. Потік Swing. */
    static void openChat(final long id) {
        openChat();
        final CommunityDock d = seen();
        if (d == null || id <= 0) return;
        SwingUtilities.invokeLater(() -> {
            d.refresh();
            d.panel.validate();
            d.panel.chat.jump(id, 0);
        });
    }

    /** 18.12.2026: розгорнути панель на вкладці «Чат» і прокрутити вниз (клік по сповіщенню про згадку). Потік Swing. */
    static void openChat() {
        CommunityDock d = seen();
        if (d == null) return;
        d.panel.clear();
        d.setSection(Section.CHAT);
        d.setOpen(true, true);
        d.panel.tabs.select(0);
        d.panel.chat.holdId = 0;
        JScrollBar bar = d.panel.chat.scroll.getVerticalScrollBar();
        SwingUtilities.invokeLater(() -> bar.setValue(bar.getMaximum()));
    }

    /** 20.12.2026: розгорнути панель на цьому розділі (клік по сповіщенню, перехід зі стрічки). Потік Swing. */
    static void openSection(Section s) {
        CommunityDock d = seen();
        if (d == null) return;
        d.panel.clear();
        d.setSection(s);
        d.setOpen(true, true);
    }

    /** 29.12.2026: «Друзі та чат» у нижній смузі: відкрити друзів, а коли вони вже на екрані, згорнути панель. */
    static void togglePeople() {
        CommunityDock d = current == null ? null : current.get();
        if (d == null) return;
        if (d.open && d.section == Section.PEOPLE) d.setOpen(false, true);
        else openSection(Section.PEOPLE);
    }

    /**
     * 25.12.2026: клік по «Підтримка відповіла», що прийшло під час гри: оверлей на розмові з підтримкою. Лаунчер уже на
     * екрані (клік на дзвіночку після гри): звичайне вікно підтримки.
     */
    static void openSupport() {
        if (!GameOverlay.showing() && SupportUnread.openChat()) return;
        CommunityDock d = GameOverlay.forClick();
        if (d == null) return;
        d.panel.clear();
        d.setSection(Section.SUPPORT);
    }

    /** 28.12.2026: звернення написано просто в оверлеї: далі розмова у вкладці «Підтримка». */
    static void supportWritten() {
        CommunityDock d = GameOverlay.dock();
        if (d == null) return;
        d.panel.clear();
        if (d.section == Section.SUPPORT) d.panel.view(Section.SUPPORT).opened();
        else d.setSection(Section.SUPPORT);
    }

    /** 25.12.2026: «Мій сервер» з'явився чи зник, або число непрочитаних від підтримки ГК хоста інше. */
    static void hostChanged() {
        CommunityDock d = main(), over = GameOverlay.dock();
        if (d != null) d.strip.repaint();
        if (over != null) over.strip.repaint();
    }

    /** Число непрочитаних відповідей підтримки в оверлеї інше. */
    static void supportChanged() {
        CommunityDock d = GameOverlay.dock();
        if (d != null) d.strip.repaint();
    }

    /** Особисті повідомлення в панелі: список розмов ({@code nick} null) або розмова з другом. false: панелі чи входу немає. */
    static boolean openMail(String nick) {
        CommunityDock d = seen();
        if (d == null || !d.frame.isShowing() || ServerAccount.saved() == null) return false;
        d.panel.openDm(nick);
        d.setOpen(true, true);
        return true;
    }

    /** Де на екрані панель зі смугою, щоб вікно акаунта могло стати поруч (null: її немає). Потік Swing. */
    static Rectangle spot() {
        CommunityDock d = shown();
        if (d == null || !d.open || !d.frame.isShowing()) return null;
        Container c = d.frame.getContentPane();
        Point o = c.getLocationOnScreen();
        int w = Math.min(c.getWidth(), STRIP_W + d.pw());
        return new Rectangle(o.x + c.getWidth() - w, o.y, w, c.getHeight());
    }

    /** 22.12.2026: запрошення в гру і відкриті світи друзів у розділі «Друзі» (клік по сповіщенню). */
    static void openCalls() {
        openSection(Section.PEOPLE);
        CommunityDock d = seen();
        if (d != null && ServerAccount.saved() != null) d.panel.people.openCalls();
    }

    /**
     * 21.12.2026 (гаммер: «Кнопку "Сторінка модератора" винеси кудись де вона не заважатиме»): окремої кнопки немає.
     * Гравцю клік по своїй аватарці в шапці відкриває акаунт, як і раніше; модератору меню «Мій акаунт» і «Сторінка
     * модератора». Ще вона є на картці будь-якого гравця в розділі «Модератор».
     *
     * <p>29.12.2026 (гаммер: «нам дуже бракує прямої кнопки в публічний профіль гравця», «роби»): як і будь-яка аватарка, своя
     * відкриває сторінку гравця. Акаунт: плашка вгорі, «Мій акаунт» на цій сторінці та в меню модератора.</p>
     */
    static void meMenu(Component c, Runnable account) {
        final String nick = ServerAccount.savedNick();
        if (nick.isEmpty()) {
            account.run();
            return;
        }
        final Window w = SwingUtilities.getWindowAncestor(c);
        if (!PlayerCard.isMod()) {
            PlayerCard.open(w, nick);
            return;
        }
        JPopupMenu m = DockUi.menu();
        DockUi.item(m, FunIcon.Kind.STAR, tr("community.profile.title"), () -> PlayerCard.open(w, nick));
        DockUi.item(m, FunIcon.Kind.FRIENDS, tr("friends.tabAccount"), account);
        DockUi.item(m, FunIcon.Kind.SHIELD, tr("community.modpage.title"), () -> ModPage.open(c, null));
        DockUi.showInside(m, c, 0, c.getHeight() + 4);
    }

    private static void mail() {
        if (needLogin()) openMail(null);
    }

    /** Розмова з {@code nick} зараз на екрані: сповіщати про неї зайве. */
    static boolean reading(String nick) {
        CommunityDock d = shown();
        return d != null && d.open && d.panel.dmOpen && d.panel.dm != null && d.panel.dm.isShowing() && d.panel.dm.with(nick) && d.frame.isActive();
    }

    /** 24.12.2026: цей розділ зараз перед очима: сповіщення про нього переглянуто ({@link NoteAct#look}). Лише потік Swing. */
    static boolean looking(Section s) {
        if (!SwingUtilities.isEventDispatchThread()) return false;
        CommunityDock d = shown();
        return d != null && d.open && d.section == s && d.panel.sectionShown() && d.frame.isShowing() && d.frame.isActive()
                && (s != Section.CHAT || d.panel.tabs.selected() == 0 || d.panel.wideChat());
    }

    /** Список гравців онлайн з пошуком за ніком («Знайти друзів»). */
    static void openPlayers() {
        openSection(Section.CHAT);
        CommunityDock d = seen();
        if (d == null) return;
        if (d.panel.wideChat()) SwingUtilities.invokeLater(d.panel.online.search::requestFocusInWindow); // список уже поруч з чатом
        else d.panel.tabs.select(1);
    }

    /** 22.12.2026: «Поділитися зі спільнотою» з редактора інтерфейсу (вигляд уже збережено). */
    public static void shareLook() {
        HubPublish.shareLook(mainWindow());
    }

    /** Сторінка публікації спільноти. */
    static void openPub(String id) {
        openPub(id, null);
    }

    /** {@code kind}: категорія публікації, якщо вже відома: список ліворуч одразу її. */
    static void openPub(String id, String kind) {
        CommunityDock d = seen();
        if (d == null || id == null || id.isEmpty()) return;
        openSection(Section.HUB);
        d.panel.hub.openItem(id, kind);
    }

    /** 28.12.2026: публікація чи скріншот на останньому коментарі (клік по сповіщенню про нього). */
    static void openSaid(String id, boolean shot) {
        CommunityDock d = seen();
        if (d == null || id == null || id.isEmpty()) return;
        openSection(Section.HUB);
        d.panel.hub.openSaid(id, shot);
    }

    /** 22.12.2026: чужі інтерфейси у «Спільноті» (редактор інтерфейсу, меню «Пресети»). */
    public static void openLooks() {
        openHub(com.gummer.launcher.account.Hub.LOOK);
    }

    /** Редактор інтерфейсу згортає панель (true: була відкрита) і потім повертає її. Вибір гравця не запам'ятовується. */
    public static boolean aside(boolean away) {
        CommunityDock d = shown();
        if (d == null || d.open != away) return false;
        d.setOpen(!away, false);
        return true;
    }

    /** Чи є куди вести: панель «Спільноти» є в головному вікні. */
    public static boolean present() {
        return shown() != null;
    }

    /** 22.12.2026: «Спільнота» одразу на вкладці {@code kind} (збірки, інтерфейси, скріншоти). */
    static void openHub(String kind) {
        CommunityDock d = seen();
        if (d == null) return;
        openSection(Section.HUB);
        d.panel.hub.showKind(kind);
    }

    /** 22.12.2026: показати збірку в головному вікні (null: вибір нової): панель згортається, щоб її було видно. */
    static void openBuild(com.skcraft.launcher.Instance in) {
        final CommunityDock d = seen();
        if (com.gummer.launcher.ui.UiHooks.selectInstance == null) return;
        com.gummer.launcher.ui.UiHooks.selectInstance.accept(in);
        // 22.12.2026 (гаммер: «клац по "останній збірці" нічого не дає (мав відкрити сторінку збірки)»): ця збірка здебільшого
        // вже обрана, тож видно було лише, що панель закрилась. Тепер відкривається «Керування збіркою», панель залишається
        final com.gummer.launcher.ui.UiHooks.InstanceAction page = com.gummer.launcher.ui.UiHooks.openManage;
        if (in != null && page != null) SwingUtilities.invokeLater(() -> page.run(mainWindow(), in));
        else if (d != null) d.setOpen(false, true);
    }

    /** 21.12.2026: сторінка скріншота (сповіщення про коментар до нього). */
    static void openShotPage(String sid) {
        CommunityDock d = seen();
        if (d == null || sid == null || sid.isEmpty()) return;
        openSection(Section.HUB);
        d.panel.hub.openShot(sid);
    }

    /** 21.12.2026: тема форуму (сповіщення про відповідь, схожа тема з вікна тікета). Новини у своєму розділі. */
    static void openTopic(long tid) {
        openTopic(tid, false);
    }

    /** {@code end}: одразу на останній відповіді. */
    static void openTopic(final long tid, final boolean end) {
        CommunityDock d = seen();
        if (d == null || tid <= 0) return;
        // дошку теми знає лише сервер: новини відкриваються в «Новинах», решта в «Обговоренні»
        background(() -> Forum.topic(tid, 0).topic.board, b -> {
            boolean isNews = Forum.NEWS.equals(b);
            openSection(isNews ? Section.NEWS : Section.FORUM);
            (isNews ? d.panel.news : d.panel.forum).openTopic(tid, end);
        }, CommunityDock::toastError);
    }

    /** Головне вікно лаунчера. */
    static JFrame frameOf(Window owner) {
        CommunityDock d = current == null ? null : current.get();
        return d != null ? d.frame : owner instanceof JFrame ? (JFrame) owner : null;
    }

    /** Намалювати вміст вікна, як на екрані. {@code printAll} не годиться: для друку таблиця не малює вибраного рядка. */
    static void paintWindow(Container c, Graphics2D g) {
        RepaintManager rm = RepaintManager.currentManager(c);
        boolean buffered = rm.isDoubleBufferingEnabled();
        rm.setDoubleBufferingEnabled(false); // буфер екрана тут чужий: інший розмір і частка точки
        try {
            c.paint(g);
        } finally {
            rm.setDoubleBufferingEnabled(buffered);
        }
    }

    /** Знімок головного вікна без панелі і смуги спільноти: скрін для публікації. Потік Swing. */
    static BufferedImage windowShot(Window owner) {
        CommunityDock d = current == null ? null : current.get();
        JFrame f = frameOf(owner);
        if (f == null) return null;
        Container c = f.getContentPane();
        int w = c.getWidth() - (d != null ? STRIP_W : 0), h = c.getHeight();
        if (w < 160 || h < 90) return null;
        BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
        Graphics2D g = img.createGraphics();
        try {
            paintWindow(c, g);
        } catch (RuntimeException e) {
            log.log(Level.INFO, "Window picture for the hub failed", e);
            return null;
        } finally {
            g.dispose();
        }
        return img;
    }

    /** 21.12.2026: історія сповіщень і «Не турбувати» (дзвіночок на смузі). */
    private void bellMenu(int y) {
        JPopupMenu m = BellMenu.build(strip::repaint); // 22.12.2026: сповіщення з кнопками замість меню з рядків
        Toasts.historySeen();
        bellPop = m;
        m.addPopupMenuListener(new javax.swing.event.PopupMenuListener() {
            @Override
            public void popupMenuWillBecomeVisible(javax.swing.event.PopupMenuEvent e) {
            }

            @Override
            public void popupMenuWillBecomeInvisible(javax.swing.event.PopupMenuEvent e) {
                bellClosed = System.currentTimeMillis();
            }

            @Override
            public void popupMenuCanceled(javax.swing.event.PopupMenuEvent e) {
            }
        });
        // 21.12.2026 (гаммер: «сповіщення мають спавнитись трішки нижче кліку + повторний клік має їх закривати»): меню
        // ставало з x = 0 смуги, вікно зсувало його ліворуч, і воно накривало дзвіночок, тож другий клік влучав у пункт
        // меню. Тепер воно ліворуч від смуги, верх на 12 px нижче кліку (біля низу вікна піднімається, але смугу не накриває)
        DockUi.place(m, strip, -m.getPreferredSize().width - 6, y + 12); // повторний клік рахує bellSkip: смуга велика
    }

    /** Меню дзвіночка, коли його закрили і чи натискання на дзвіночок мало його лише закрити. */
    private JPopupMenu bellPop;
    private long bellClosed;
    private boolean bellSkip;

    static { // 21.12.2026: нове сповіщення чи «Не турбувати»: перемалювати дзвіночок
        Toasts.onHistory(CommunityDock::badgesChanged);
    }

    /** Лічильники на смузі змінились (переглянуто стрічку чи чат паті). */
    static void badgesChanged() {
        CommunityDock d = current == null ? null : current.get(), over = GameOverlay.dock();
        if (d != null) d.strip.repaint();
        if (over != null) over.strip.repaint();
    }

    /** Плашки (акаунт і скіни), клік по яких не згортає розгорнуту панель. */
    public static void keepOpen(JComponent... cs) {
        for (JComponent c : cs) if (c != null) c.putClientProperty(KEEP, Boolean.TRUE);
    }

    static final String KEEP = "gc.dockKeep";
    private static final int ANIM_MS = 300; // 19.12.2026: з 260, разом з м'якшою кривою (Pacer.ease)
    /** 0 згорнуто, 1 розгорнуто; між ними панель виїжджає. */
    private double anim;
    private double animFrom;
    private boolean animTo;
    /** Куди їде anim: 1 відкрито, 0 сховано, між ними визирає ({@link #peek}). */
    private double animGoal;
    /** Тривалість поточного руху, мс. */
    private double animMs = ANIM_MS;
    /*
     * 20.12.2026 (гаммер: «Тепер виїжджає сама сіра панель (а я казав шо З-ПІД неї має виїжджати панель спільноти з
     * чатами). А коли вона виїхала - в боковій панелі все зміщено вліво»): смуга більше не рухається і не має висунутої
     * копії. Наведення на неї висуває з-під неї саму панель спільноти на PEEK px, клік висуває її повністю з того ж місця.
     */
    static final int PEEK = 16;
    private static final int PEEK_MS = 170;
    /** Панель лише визирає з-під смуги (миша над смугою, панель не відкрита). */
    private boolean peeking;
    /** Скільки мс руху вже показано і коли був попередній крок. */
    private double animDone;
    private long animLast;

    private Rectangle screen() {
        GraphicsConfiguration gc = frame.getGraphicsConfiguration();
        if (gc == null) gc = GraphicsEnvironment.getLocalGraphicsEnvironment().getDefaultScreenDevice().getDefaultConfiguration();
        Rectangle b = gc.getBounds();
        Insets in = Toolkit.getDefaultToolkit().getScreenInsets(gc);
        return new Rectangle(b.x + in.left, b.y + in.top, b.width - in.left - in.right, b.height - in.top - in.bottom);
    }

    @Override
    public void addNotify() {
        super.addNotify();
        Community.addListener(onChange);
        Friends.addListener(onChange);
        FriendHeads.addListener(onChange);
        Backdrop.addOwnerListener(onGlass);
        if (!game) {
            Backdrop.watch(frame);
            com.gummer.launcher.look.Stills.setGuest(guest);
            Toolkit.getDefaultToolkit().addAWTEventListener(outside, AWTEvent.MOUSE_EVENT_MASK);
        }
        refresh();
        SwingUtilities.invokeLater(this::comeBack);
    }

    /**
     * 22.12.2026: після гри вікно лаунчера показується знову, {@link #removeNotify} до того вже прибрав відкриту панель, а
     * {@link #open} лишився: розділ підсвічено, панелі немає, і клік по розділу її не відкривав ({@link #setOpen}).
     */
    private void comeBack() {
        if (game || !open || overlay || moving || !isDisplayable()) return;
        anim = 1; // як на старті: одразу відкрита, без руху
        showOverlay();
        strip.hold();
        if (section == Section.CHAT) Community.markSeen();
        else panel.view(section).opened();
        Community.setChatOpen(chatOn());
    }

    /*
     * 18.12.2026 (гаммер: «клац будь де крім чату скінів та аккаунтів гк має закрити чат»). Натискання миші в цьому вікні
     * поза панеллю, смугою, плашками акаунта і скінів та поза випадними меню згортає панель. Інші
     * вікна (картка гравця, акаунт, діалоги) не рахуються.
     */
    private final AWTEventListener outside = this::onOutside;

    private void onOutside(AWTEvent ev) {
        if (ev.getID() == MouseEvent.MOUSE_RELEASED && closeOnRelease) {
            closeOnRelease = false;
            closeAfterPage();
            return;
        }
        if (ev.getID() != MouseEvent.MOUSE_PRESSED || !open || !overlay) return;
        Component c = ((MouseEvent) ev).getComponent();
        if (c == null) return;
        /*
         * 21.12.2026 (гаммер: «клацнув на рандомне місце опублікувати збірку - і бокове меню закрилось»): клік по порожньому
         * місцю діалогу Swing віддає самому діалогу, а getWindowAncestor(діалог) це його власник, тобто головне вікно.
         * Тому вікно береться від самого компонента: будь-яке інше вікно (діалог, випадне меню) панель не чіпає.
         */
        if ((c instanceof Window ? c : SwingUtilities.getWindowAncestor(c)) != frame) return;
        if (SwingUtilities.isDescendingFrom(c, panel) || SwingUtilities.isDescendingFrom(c, this)) return;
        /*
         * 19.12.2026, тест гаммера: (120) «якщо трішки не попасти по кнопці чат або онлайн, панель закривається»: Swing
         * віддає натискання найглибшому компоненту зі слухачами миші, і там, де в панелі слухачів немає (проміжки між
         * вкладками, поля), подія йшла кнопці під панеллю. Тому рахується місце на екрані, а не компонент.
         * (117) «хрестик перед закриттям чомусь закриває панель»: заголовок вікна FlatLaf (хрестик, згорнути) не в
         * contentPane, натискання там панель більше не згортає, і лаунчер пам'ятає її розгорнутою.
         */
        Point at = ((MouseEvent) ev).getLocationOnScreen();
        if (inside(panel, at) || inside(this, at)) return;
        /*
         * 19.12.2026, тест гаммера (3): «в класиці і бібліотеці чат не закривається клацанням поза чатом». Там під тлом
         * немає компонента зі слухачами миші, і Swing віддає натискання самому вікну (JFrame), а воно не в contentPane.
         * Тому рахується місце: усе, що на екрані в межах вмісту вікна (не заголовок FlatLaf), поза панеллю.
         */
        if (!inside(frame.getContentPane(), at)) return;
        if (SwingUtilities.getAncestorOfClass(JPopupMenu.class, c) != null) return;
        for (Component k = c; k != null; k = k.getParent()) if (k instanceof JComponent && ((JComponent) k).getClientProperty(KEEP) != null) return;
        closeOnRelease = true;
    }

    /** Натискання поза панеллю було: згорнути, коли кнопку миші відпустять (тоді ж список міняє сторінку). */
    private boolean closeOnRelease;

    /*
     * 20.12.2026 (гаммер: «якщо відкрити боковий чат, і перейти на робочий стіл, боковий чат закривається в 3 фпс по
     * відчуттях»). Лог з його ПК: таке згортання 18-20 кадрів за ~490 мс замість 48 за 300. Той самий клік міняв
     * сторінку (чи фон збірки), а список міняє її, коли кнопку миші відпускають: перехід знімав вікно в картинки
     * (25-60 мс, і на перших кадрах ще раз) вже посеред руху панелі. Тепер панель згортається на відпусканні і рушає,
     * коли картинки переходу встоялись (look.Stills.afterTaken); без переходу одразу. Найдовше чекання 350 мс.
     */
    private void closeAfterPage() {
        SwingUtilities.invokeLater(() -> {
            if (!open) return;
            com.gummer.launcher.look.Stills s = com.gummer.launcher.look.Stills.of(frame.getContentPane());
            if (s == null) {
                setOpen(false, true);
                return;
            }
            final boolean[] went = {false};
            final Runnable go = () -> {
                if (went[0]) return;
                went[0] = true;
                if (open) setOpen(false, true);
            };
            Timer late = new Timer(350, e -> go.run());
            late.setRepeats(false);
            late.start();
            s.afterTaken(() -> {
                late.stop();
                SwingUtilities.invokeLater(go); // не в кадрі переходу, а окремою подією одразу після нього
            });
        });
    }

    private static boolean inside(Component k, Point screen) {
        if (k == null || !k.isShowing()) return false;
        Point o = k.getLocationOnScreen();
        return new Rectangle(o.x, o.y, k.getWidth(), k.getHeight()).contains(screen);
    }

    @Override
    public void removeNotify() {
        Community.removeListener(onChange);
        Friends.removeListener(onChange);
        FriendHeads.removeListener(onChange);
        Backdrop.removeOwnerListener(onGlass);
        Toolkit.getDefaultToolkit().removeAWTEventListener(outside);
        panel.stop();
        dropOverlay();
        if (panel.getParent() != null) panel.getParent().remove(panel);
        super.removeNotify();
    }

    /** Розгорнути чи згорнути (remember: запам'ятати вибір). Вікно не змінює розміру. */
    void setOpen(boolean want, boolean remember) {
        if (game) { // у вікні поверх гри панель завжди розгорнута
            if (!want) GameOverlay.close();
            return;
        }
        if (remember) LauncherPrefs.set(PREF_OPEN, want);
        if (want == open) return;
        open = want;
        DownloadsPage.fit(); // ще до руху: далі сторінка під панеллю не міняється
        peeking = false; // клік по смузі: панель їде далі з того місця, куди визирнула
        edge.setVisible(false);
        final long clicked = System.nanoTime();
        movedOnce = true;
        boolean chat = section == Section.CHAT && panel.sectionShown();
        if (want) {
            strip.hold(); // язичок лишається висунутим зверху, панель їде з-під нього
            showOverlay();
            if (chat) Community.markSeen();
        } else if (chat) {
            panel.chat.leave();
        } else if (section != Section.CHAT) {
            panel.view(section).closed();
        }
        if (want && chat) panel.chat.settle();
        refresh();
        if (want) {
            fit();
            // 21.12.2026: розділ оновлює вміст до знімка для руху (Panel#takeShot), а не після нього: інакше панель
            // виїжджала зі старим вмістом і в кінці руху він перескакував на новий
            panel.reopened();
            if (!chat) {
                settleLayout(panel);
                if (panel.sectionShown()) DockFlow.recheckAll(panel.view(section));
            }
        }
        animate(want);
        animPrep = (System.nanoTime() - clicked) / 1e6;
        Community.setChatOpen(chatOn());
        if (want) NoteAct.look();
        if (want && chat && remember && ServerAccount.saved() != null) SwingUtilities.invokeLater(panel.chat::focusInput);
    }

    private final ComponentAdapter overlayFit = new ComponentAdapter() {
        @Override
        public void componentResized(ComponentEvent e) {
            placeOverlay();
        }

        @Override
        public void componentMoved(ComponentEvent e) {
            placeOverlay();
        }
    };

    private void showOverlay() {
        if (overlay) return;
        overlay = true;
        attach();
        panel.setVisible(true);
        frame.getLayeredPane().addComponentListener(overlayFit);
        if (panel.glassOld) panel.makeGlass();
        placeOverlay();
        strip.placeLift(); // смуга над панеллю: та виїжджає з-під неї
        SwingUtilities.invokeLater(this::placeOverlay); // після першої розкладки вікна
    }

    /*
     * 18.12.2026 (гаммер: «зроби плавнішим свайп вікна чату, воно зараз наче в 3 фпс йде»). Заміри в тестовому лаунчері:
     * кадр малюється за 4-20 мс, але Swing Timer на Windows тикає кроком ~15 мс і з пропусками до 46 мс, тож за 240 мс
     * було лише ~11 кроків, а кубічна крива проходила більшу частину шляху за перші 3-4 з них. Тепер окремий потік
     * будить крок кожні ~6 мс (короткий sleep на Windows точний), крок малюється відразу (paintImmediately), а не
     * колись потім, і кадрів за ту саму анімацію ~40.
     */
    private volatile int animGen;

    /** Плавно виїхати чи заїхати (кубічне сповільнення наприкінці). */
    private void animate(boolean to) {
        animate(to ? 1 : 0, to, ANIM_MS);
    }

    /**
     * 22.12.2026 (гаммер: «Коли права панель трішки виїздить, зроби щоб по частині котра виїхала теж можна було клацнути
     * і вона відкрилась»): невидима накладка над частиною панелі, що визирнула. Сама панель тут не годиться: під мишею
     * були б її кнопки і список. Клік відкриває панель на тому розділі, що й був.
     */
    private final class PeekEdge extends JComponent {
        PeekEdge() {
            setVisible(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            addMouseListener(new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (peeking && SwingUtilities.isLeftMouseButton(e) && contains(e.getPoint())) setOpen(true, true);
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    // назад на смугу: далі вирішує вона (mouseEntered)
                    if (!strip.contains(SwingUtilities.convertPoint(PeekEdge.this, e.getPoint(), strip))) strip.hover(false);
                }
            });
        }

        void place(boolean on) {
            if (on) {
                JLayeredPane lp = frame.getLayeredPane();
                if (getParent() != lp) lp.add(this, Integer.valueOf(JLayeredPane.PALETTE_LAYER + 2));
                Point at = SwingUtilities.convertPoint(strip, 0, 0, lp);
                setBounds(at.x - PEEK, at.y, PEEK, strip.getHeight());
            }
            setVisible(on);
        }

        boolean has(MouseEvent e) {
            return isVisible() && contains(SwingUtilities.convertPoint(e.getComponent(), e.getPoint(), this));
        }
    }

    private final PeekEdge edge = new PeekEdge();

    /** Миша над смугою чи пішла з неї: панель трохи визирає з-під смуги або ховається назад. */
    void peek(boolean on) {
        if (open || on == peeking || frame == null || !isShowing()) return;
        peeking = on;
        edge.place(on);
        if (on) {
            showOverlay();
            animate(Math.min(1, PEEK / (double) Math.max(PEEK, pw())), true, PEEK_MS);
        } else if (overlay) {
            animate(0, false, PEEK_MS);
        }
    }

    private void animate(double goal, boolean to, double ms) {
        animGoal = goal;
        animMs = ms;
        animTo = to;
        animFrom = anim;
        animDone = 0;
        animLast = System.nanoTime();
        animStart = animLast;
        animFrames = 0;
        animMax = 0;
        animFirst = -1;
        animSum = 0;
        animPlace = animPanel = 0;
        mingling = false;
        panel.takeShot();
        holdGround();
        moving = true;
        final int gen = ++animGen;
        final long stepNs = com.gummer.launcher.look.Pacer.frameNs(frame);
        Thread t = new Thread(() -> {
            final boolean[] done = {false};
            long next = System.nanoTime();
            while (!done[0] && gen == animGen) {
                try {
                    SwingUtilities.invokeAndWait(() -> {
                        if (gen == animGen) done[0] = step();
                        else done[0] = true;
                    });
                    // 19.12.2026: крок під кадр монітора з точним очікуванням (Pacer.waitUntil), а не sleep(6), що спав ~9,5 мс
                    next += stepNs;
                    if (next > System.nanoTime()) com.gummer.launcher.look.Pacer.waitUntil(next);
                    else next = System.nanoTime();
                } catch (InterruptedException e) {
                    return;
                } catch (java.lang.reflect.InvocationTargetException e) {
                    log.log(Level.WARNING, "Community dock animation failed", e.getCause());
                    return;
                }
            }
        }, "community-dock-anim");
        t.setDaemon(true);
        t.start();
    }

    /** Вікно під панеллю на час руху: теж картинкою (у Бібліотеці воно малювалось 3-7 мс на кадр). */
    private com.gummer.launcher.look.Stills beneath;
    private void holdGround() {
        com.gummer.launcher.look.Stills s = com.gummer.launcher.look.Stills.of(frame.getContentPane());
        if (s == null || s.on()) return; // фон саме перетікає: його картинки і так у ділі
        if (s.hold()) beneath = s;
    }

    /** Один кадр; true, коли анімація дійшла до кінця. */
    private boolean step() {
        // кадр, що забарився, не перестрибує шлях: рух просто триває трохи довше
        long tick = System.nanoTime();
        try {
            return stepTimed(tick);
        } finally {
            double ms = (System.nanoTime() - tick) / 1e6;
            animFrames++;
            animMax = Math.max(animMax, ms);
            animSum += ms;
            if (animFirst < 0) animFirst = ms;
        }
    }

    /*
     * 18.12.2026 (гаммер: «після увімкнення лаунчера перший клац по "чати і онлайн" все одно має трішки менше фпс»):
     * рядок у лозі на кожен рух панелі, щоб перше відкриття можна було порівняти з наступними цифрами, а не на око.
     */
    private long animStart;
    private int animFrames, animCount;
    private double animMax, animFirst, animSum;
    /** Куди йде кадр, нс: розстановка, сама панель (решта малювання це вікно під нею). */
    private long animPlace, animPanel;
    /** Скільки мс від клацу до початку руху. */
    private double animPrep;

    private void logAnim() {
        animCount++;
        log.info(String.format(java.util.Locale.ROOT, "Community dock %s #%d: %d frames in %d ms, paint avg %.1f ms, first %.1f ms, longest %.1f ms (prep %.0f, place %.1f, panel %.1f)",
                animTo ? "open" : "close", animCount, animFrames, (System.nanoTime() - animStart) / 1000000L, animFrames > 0 ? animSum / animFrames : 0, animFirst, animMax,
                animPrep, animPlace / 1e6 / Math.max(1, animFrames), animPanel / 1e6 / Math.max(1, animFrames)));
    }

    private boolean stepTimed(long tick) {
        animDone += Math.min(24, (tick - animLast) / 1e6);
        animLast = tick;
        double t = Math.min(1, animDone / animMs);
        double e = com.gummer.launcher.look.Pacer.ease(t); // 19.12.2026: м'якша крива замість кубічної
        int was = overlayLeft();
        anim = animFrom + (animGoal - animFrom) * e;
        // 19.12.2026: останні ~80 мс панель зсувається менше ніж на піксель (хвіст кривої), і язичок чекав на місці:
        // видима пауза. Тепер він рушає додому, коли панелі лишилось кілька пікселів, рухи зливаються в один
        if (!animTo && e >= 0.975 && !strip.letGo) strip.release(); // 19.12.2026: за положенням, а не за часом (інша крива)
        long placing = System.nanoTime();
        placeOverlay();
        animPlace += System.nanoTime() - placing;
        if (beneath != null && beneath.holding()) { // 19.12.2026: під панеллю міг початись перехід сторінки, він сам
            beneath.alpha(0f);
        }
        int now = overlayLeft();
        // перемалювати одразу смугу від лівішого краю панелі до правого краю вікна
        JLayeredPane lp = frame.getLayeredPane();
        int x = Math.max(0, Math.min(was, now) - 2);
        Rectangle drawn = new Rectangle(x, 0, lp.getWidth() - x, lp.getHeight());
        com.gummer.launcher.look.Stills.frame(() -> lp.paintImmediately(drawn));
        cleanDrawn(lp, drawn);
        if (t >= 1) {
            if (animGoal <= 0) dropOverlay();
            else settled();
            logAnim();
            return true;
        }
        return false;
    }

    /*
     * 18.12.2026 (гаммер: перший клац по «Чат і онлайн» з меншим FPS). Заміряно: setBounds панелі і repaint копій плашок
     * на кожному кроці замовляли Swing ще одне малювання тієї самої смуги, яку крок щойно намалював сам
     * (paintImmediately), і між кроками EDT малював її вдруге (RepaintManager.paintDirtyRegions): 19-21 кадр на
     * першому русі проти 25-28 далі. Замовлення, що повністю лежать у вже намальованому, знімаються; ширші (інша частина
     * вікна) лишаються, Swing їх намалює як завжди.
     */
    private void cleanDrawn(JLayeredPane lp, Rectangle drawn) {
        RepaintManager rm = RepaintManager.currentManager(lp);
        cleanIfInside(rm, lp, drawn, lp);
        cleanIfInside(rm, panel, drawn, lp);
    }

    private static void cleanIfInside(RepaintManager rm, JComponent c, Rectangle drawn, JLayeredPane lp) {
        Rectangle d = rm.getDirtyRegion(c);
        if (d == null || d.isEmpty()) return;
        // 19.12.2026: панель заходить за правий край вікна, а там малювати нема чого: без перетину замовлення не знімалось,
        // і Swing малював ту саму смугу ще раз між кадрами
        if (drawn.contains(com.gummer.launcher.look.Within.rect(c, d, lp).intersection(new Rectangle(0, 0, lp.getWidth(), lp.getHeight())))) rm.markCompletelyClean(c);
    }

    /** Рух скінчився: усе, що чекало. */
    private void settled() {
        moving = false;
        // 23.12.2026 (знімок гравця: шматок старого ніка між «Онлайн» і аватаркою): число онлайн прийшло посеред руху,
        // шапка переставилась, а на екрані лишилась картинка зі старою розкладкою. Після руху панель малюється вся
        if (!peeking) panel.repaint();
        if (!peeking) panel.dropShot(); // поки панель лише визирає, картинка та сама, що в русі: без стрибка на піксель
        if (beneath != null) {
            com.gummer.launcher.look.Stills s = beneath;
            beneath = null;
            if (s.holding()) s.end();
            s.component().repaint();
        }
        if (refreshAfter) {
            refreshAfter = false;
            refresh();
        }
        if (overlay && panel.glassOld) panel.glassLater();
        placeGrip();
        if (panel.widthOld()) panel.widthLater();
    }

    private int overlayLeft() {
        JLayeredPane lp = frame.getLayeredPane();
        Container content = frame.getContentPane();
        Rectangle cp = SwingUtilities.convertRectangle(content.getParent(), content.getBounds(), lp);
        return cp.x + cp.width - STRIP_W - (int) Math.round(pw() * anim);
    }

    private void placeOverlay() {
        JLayeredPane lp = frame.getLayeredPane();
        Container content = frame.getContentPane();
        Rectangle cp = SwingUtilities.convertRectangle(content.getParent(), content.getBounds(), lp);
        /*
         * 19.12.2026, тест гаммера (3): «коли чат і спільнота заїжджають назад, видно, що вони не частина язичка, вони
         * їдуть над язичком». Тепер як шухляда: правий край панелі біля лівого краю язичка, язичок (висунута копія Lift)
         * зверху, панель виїжджає з-під нього і туди ж заїжджає. Скло під панеллю знімалось саме з цього місця
         * (без смуги), тож тепер воно ще й точно збігається з тлом.
         */
        int w = pw();
        int px = cp.x + cp.width - STRIP_W - (int) Math.round(w * anim);
        if (overlay) {
            Rectangle want = new Rectangle(px, cp.y, w, cp.height);
            if (want.height != panel.glassH || w > panel.glassW) {
                panel.glassOld = true;
                panel.glassLater();
            }
            if (!want.equals(panel.getBounds())) {
                panel.setBounds(want);
                panel.validate();
            }
            if (!moving && panel.widthOld()) panel.widthLater();
        }
        placeGrip();
    }

    private void dropOverlay() {
        animGen++; // зупинити анімацію, якщо йде
        anim = 0;
        if (!overlay) return;
        overlay = false;
        JLayeredPane lp = frame.getLayeredPane();
        lp.removeComponentListener(overlayFit);
        Rectangle was = panel.getBounds();
        panel.setVisible(false); // лишається в вікні готовою до наступного разу
        settled();
        placeGrip();
        strip.release();
        strip.placeLift(); // панелі немає: копія смуги ховається
        // 19.12.2026 (плавність): лише місце панелі, а не все вікно 2560x1440 (~60 мс, видимий пропуск у кінці руху)
        lp.repaint(was);
    }

    private void refresh() {
        strip.repaint();
        strip.placeLift(); // висунута копія теж з новим числом
        panel.refresh();
    }

    // ------------------------------------------------------------------ ширина

    private void placeGrip() {
        JLayeredPane lp = frame.getLayeredPane();
        if (!game && !moving) DownloadsPage.fit();
        boolean on = !game && overlay && open && !moving && panel.getParent() == lp;
        if (on) {
            if (grip.getParent() != lp) lp.add(grip, Integer.valueOf(JLayeredPane.PALETTE_LAYER + 2));
            grip.setBounds(panel.getX(), panel.getY(), Grip.W, panel.getHeight());
        }
        if (grip.isVisible() != on) grip.setVisible(on);
    }

    /**
     * 20.12.2026 (гаммер: «це вікно гравець має могти розширити аж до середини екрану, і воно має під це добре
     * адаптовуватись»): лівий край панелі, за який її тягнуть. Подвійний клік: найширша і назад типова.
     */
    private final class Grip extends JComponent {
        static final int W = 7;
        private boolean hot, drag, queued;
        private int fromX, fromW, want;

        Grip() {
            setCursor(Cursor.getPredefinedCursor(Cursor.W_RESIZE_CURSOR));
            setToolTipText(tr("community.widthTip"));
            setVisible(false);
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    hot = true;
                    repaint();
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    hot = false;
                    repaint();
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    drag = true;
                    fromX = e.getXOnScreen();
                    fromW = pw();
                }

                @Override
                public void mouseDragged(MouseEvent e) {
                    if (!drag) return;
                    set(fromW + fromX - e.getXOnScreen());
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!drag) return;
                    drag = false;
                    repaint();
                    if (pw() != fromW) saveWidth();
                }

                @Override
                public void mouseClicked(MouseEvent e) {
                    if (e.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(e)) return;
                    set(pw() >= maxW() - 4 ? PANEL_DEF : maxW());
                    SwingUtilities.invokeLater(Grip.this::saveWidth);
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
        }

        private void saveWidth() {
            LauncherPrefs.set(PREF_WIDTH, String.valueOf(pw() >= maxW() ? WIDE : pw())); // найширша лишається найширшою і в іншому вікні
            panel.widthNow();
        }

        /** Кілька рухів миші, поки панель розкладається, дають одне розкладання. */
        private void set(int w) {
            want = Math.max(PANEL_MIN, Math.min(maxW(), w));
            if (queued) return;
            queued = true;
            SwingUtilities.invokeLater(() -> {
                queued = false;
                if (want == pw() || moving) return;
                int was = panel.getX();
                panelW = want;
                if (panel.glassW < want) panel.makeGlass(maxW()); // скло одразу на весь можливий розмір, далі панель лише росте по ньому
                placeOverlay();
                panel.repaint();
                JLayeredPane lp = frame.getLayeredPane();
                int x = Math.min(was, panel.getX());
                lp.repaint(x, 0, Math.abs(was - panel.getX()) + 2, lp.getHeight());
            });
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = DockUi.smooth(g0);
            LookTheme.Palette p = LookTheme.palette();
            int h = hot || drag ? 64 : 36, y = (getHeight() - h) / 2;
            g.setColor(hot || drag ? p.accentText : DockUi.alpha(p.text2, 110));
            g.fillRoundRect(2, y, 3, h, 3, 3);
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ смуга (згорнуто)

    /*
     * 19.12.2026 (гаммер: «наводиш курсор на "чат і онлайн", і він трішки виїздить (ПЛАВНО), відводиш - заїздить назад»):
     * язичок під мишею плавно виїздить ліворуч на SLIDE пікселів і трохи світлішає, за 160 мс туди і назад.
     * 19.12.2026 ~02:27 (гаммер: «їде тільки текст, сама полоска нікуди не їде»): їде вся смуга. Своє місце в колонці
     * вона не міняє (вміст вікна не стрибає), а над вікном у шарі PALETTE_LAYER з'являється її копія {@link Lift},
     * зсунута ліворуч, з тінню зліва; кліків вона не ловить, їх отримує смуга під нею.
     */
    private final class Strip extends JComponent {
        @Override
        public void paint(Graphics g) {
            super.paint(Emoji.graphics(g)); // 21.12.2026: емодзі в ніках під «Новинами»
        }

        private static final int SLIDE = 8;
        private static final long SLIDE_NS = 160_000_000L;
        private float shown; // 0 сховано, 1 виїхав
        private float from;
        private boolean want;
        /** Панель заїжджає, язичок уже їде додому (див. stepTimed). */
        boolean letGo = true;
        private long since;
        private Lift lift;

        @Override
        public void repaint(long tm, int x, int y, int w, int h) {
            super.repaint(tm, x, y, w, h);
            img = null;
            if (lift != null) lift.repaint();
        }

        /*
         * 21.12.2026 (гаммер: «текст стрибає коли я навожусь на панель і вивожусь з неї. Наче міні-клацання»): на
         * наведенні над смугою з'являється її копія {@link Lift}, і вона малювалась готовою картинкою по цілому пікселю,
         * а сама смуга малювала текст напряму, з дробовим зсувом при 125-150% і іншим змішуванням згладжених літер. На
         * межі цих двох способів текст смикався на піксель (поява копії при наведенні і її зникнення після відведення).
         * Тепер і смуга, і копія малюють одну й ту саму картинку {@link #img} з одного й того самого місця на екрані.
         */
        private java.awt.image.BufferedImage img;
        private String imgKey;

        /** Смуга шириною w у фізичних пікселях, та сама для себе і для копії; null: малювати напряму. */
        java.awt.image.BufferedImage image(int w, double sc) {
            if (w <= 0 || getHeight() <= 0) return null;
            String key = w + "x" + getHeight() + "@" + sc + "|" + (ground == null ? "" : ground.edgeStamp());
            if (img == null || !key.equals(imgKey)) {
                java.awt.image.BufferedImage b = new java.awt.image.BufferedImage(com.gummer.launcher.look.DevicePixels.px(w, sc),
                        com.gummer.launcher.look.DevicePixels.px(getHeight(), sc), java.awt.image.BufferedImage.TYPE_INT_ARGB);
                Graphics2D ig = b.createGraphics();
                try {
                    ig.scale(sc, sc);
                    ig.setFont(getFont());
                    paintBody(ig, 0f, w);
                } finally {
                    ig.dispose();
                }
                img = b;
                imgKey = key;
            }
            return img;
        }

        Strip() {
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            setToolTipText(tr("community.stripTip"));
            // 22.12.2026 (автоперевірка: дві смуги поруч після зменшення вікна): своє місце в колонці смуга тоді не міняє,
            // рухається колонка, тож слухати треба і предків
            addHierarchyBoundsListener(new HierarchyBoundsAdapter() {
                @Override
                public void ancestorMoved(HierarchyEvent e) {
                    follow();
                }

                @Override
                public void ancestorResized(HierarchyEvent e) {
                    follow();
                }

                private void follow() {
                    if (!overlay || moving || lift == null || !isShowing()) return;
                    placeLift();
                    placeOverlay();
                }
            });
            addComponentListener(new ComponentAdapter() { // вікно змінило розмір: висунута копія одразу за смугою
                @Override
                public void componentResized(ComponentEvent e) {
                    placeLift();
                }

                @Override
                public void componentMoved(ComponentEvent e) {
                    placeLift();
                }
            });
        }

        /** Кнопки розділів: верх першої і найбільша висота однієї. */
        static final int TOP = 48, CELL = 78;
        private int hot = -1;
        private final Icon[] icons = new Icon[Section.values().length];

        /*
         * 20.12.2026 (гаммер: «з самого низу зроби "кнопку вимкнення", котра повністю закриває лаунчер (на стім деку
         * жалілись шо такої бракує)»): у Steam Deck в ігровому режимі немає рамки вікна з хрестиком.
         */
        static final int POWER_H = LaunchBar.H; // 22.12.2026: риска над «Вийти» на висоті риски над «ЗАПУСК»
        /** Номер «кнопки» вимкнення в {@link #at}. */
        static final int POWER = 100;
        /** Номер «кнопки» з числом гравців онлайн угорі. */
        static final int ONLINE = 101;
        /** 21.12.2026: дзвіночок (історія сповіщень і «Не турбувати») над кнопкою вимкнення, поза оверлеєм. */
        static final int BELL = 102;
        private static final int BELL_H = POWER_H; // як POWER_H: значок і підпис на тій самій висоті
        private static final int ONLINE_H = 40;

        /*
         * 21.12.2026 (гаммер про оверлей: «під новинами зʼявляються усі хто пишуть гравцю в пп - ставиться роздільник (як
         * під вийти з лаунчера) і там зʼявляються ніки всіх від кого є непрочитане»; «Кнопку вийти з лаунчера з оверлею
         * прибери»): в оверлеї кнопки вимкнення немає, а під розділами ті, від кого є непрочитані особисті.
         */
        /** Номер першого ніку з непрочитаними в {@link #at}: DM + k. */
        static final int DM = 200;
        private static final int DM_H = 52, DM_FACE = 26;

        /** Висота кнопки вимкнення: в оверлеї її немає (місце під непрочитані, двоє вміщаються завжди). */
        private int bottomH() {
            return game ? 2 * DM_H + 8 : POWER_H + BELL_H;
        }

        /*
         * 21.12.2026 (гаммер: «В віконному режимі оверлей дико шакалить»): над грою у вікні оверлей невисокий, а місце під
         * непрочитані стискало кнопки розділів до 48 px, і підписи в два рядки налазили на наступну іконку. Тепер кнопки
         * мають перевагу: непрочитаним дістається лише те, що залишилось, а підпис малюється, лише якщо він вміщається.
         */
        private int cell() {
            int n = shownSections().length, avail = getHeight() - TOP - 8;
            if (game) return Math.max(36, Math.min(CELL, avail / n)); // лише для зовсім низького вікна, див. tops()
            return Math.max(48, Math.min(CELL, (avail - bottomH()) / n));
        }

        /** У невисокому вікні іконки менші, зате підписані всі розділи. */
        private boolean tight() {
            if (game) return need(false) > getHeight() - TOP - 8;
            return cell() < 28 + 5 + 2 * 14 + 6;
        }

        /** Скільки займають значок і підпис однієї кнопки. */
        private int need(Section s, boolean small) {
            int l = lines(tr(s.key("name"))).size();
            return small ? 20 + 2 + 12 * l + 2 : 28 + 5 + 14 * l + 6;
        }

        /** Скільки займають усі кнопки впритул. */
        private int need(boolean small) {
            int sum = 0;
            for (Section s : shownSections()) sum += need(s, small);
            return sum;
        }

        /**
         * 25.12.2026: з «Підтримкою» в оверлеї одинадцять кнопок, і однаково високі не лишали місця для ніків з
         * непрочитаними. Тепер в оверлеї, як і в тісному вікні лаунчера, кнопка займає стільки, скільки її підпис.
         *
         * Верх кожної кнопки і (останнє число) низ останньої. 23.12.2026: з «Крамничкою» кнопок одинадцять, і в найнижчому
         * вікні однакові кнопки не вміщались над дзвіночком. Коли тісно, підпис в один рядок займає менше за підпис у два,
         * а проміжки між кнопками однакові.
         */
        int[] tops() {
            Section[] all = shownSections();
            int n = all.length, h = cell();
            int[] y = new int[n + 1], need = new int[n];
            boolean small = tight(), own = game ? need(small) <= getHeight() - TOP - 8 : small;
            int left = getHeight() - TOP - 8 - bottomH();
            if (own) for (int i = 0; i < n; i++) left -= need[i] = need(all[i], small);
            int gap = Math.max(0, Math.min(12, left / n));
            y[0] = TOP;
            for (int i = 0; i < n; i++) y[i + 1] = y[i] + (own ? need[i] + gap : h);
            return y;
        }

        /** Верх першого ніку з непрочитаними (під роздільником). */
        private int dmTop() {
            return tops()[shownSections().length] + 10;
        }

        /** В оверлеї: друзі з непрочитаними особистими, скільки влазить. Поза оверлеєм порожньо. */
        List<Friends.Friend> dms() {
            List<Friends.Friend> out = new ArrayList<Friends.Friend>();
            Friends.State st = Friends.state();
            if (!game || st == null || ServerAccount.saved() == null) return out;
            for (Friends.Friend f : st.talks()) if (f.unread > 0) out.add(f);
            int fit = Math.max(0, (getHeight() - dmTop() - 4) / DM_H);
            return out.size() > fit ? new ArrayList<Friends.Friend>(out.subList(0, fit)) : out;
        }

        /** Номер розділу під y, {@link #POWER}, {@link #ONLINE}, {@link #DM} + k або -1. */
        int at(int y) {
            if (!game && y >= getHeight() - POWER_H && y < getHeight()) return POWER;
            if (!game && y >= getHeight() - POWER_H - BELL_H && y < getHeight() - POWER_H) return BELL;
            if (y >= 0 && y < ONLINE_H) return ONLINE;
            if (game && y >= dmTop()) {
                int k = (y - dmTop()) / DM_H;
                return k < dms().size() ? DM + k : -1;
            }
            int[] t = tops();
            for (int i = 0; i + 1 < t.length; i++) if (y >= t[i] && y < t[i + 1]) return i;
            return -1;
        }

        /** Миша над цією кнопкою. */
        void point(int i) {
            if (hot == i) return;
            hot = i;
            repaint();
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            int i = at(e.getY());
            if (i == POWER) return tr("community.quitTip");
            if (i == BELL) return tr(Toasts.dnd() ? "notify.bellTipDnd" : "notify.bellTip");
            if (i == ONLINE) return tr("community.onlineTip");
            if (i >= DM) {
                List<Friends.Friend> l = dms();
                return i - DM < l.size() ? tr("overlay.dmTip", l.get(i - DM).nick, l.get(i - DM).unread) : null;
            }
            return i < 0 ? tr("community.stripTip") : tr(shownSections()[i].key("tip"));
        }

        /** Лічильник розділу: число, -1 крапка без числа, 0 нічого. */
        private int news(Section s) {
            switch (s) {
                case CHAT:
                    return Community.unread();
                case MAIL:
                    return newMail();
                case PEOPLE:
                    return newRequests() > 0 ? newRequests() : FeedView.news() ? -1 : 0;
                case LOBBY:
                    return LobbyView.news();
                case PARTY:
                    return PartyView.news();
                case FORUM: {
                    Friends.State st = Friends.state();
                    return st == null ? 0 : st.forumUnread;
                }
                case NEWS:
                    return ForumView.newsFresh() ? -1 : 0;
                case SUPPORT:
                    return GameSupportWatch.unread();
                case SERVER:
                    return HostTalk.unread();
                default:
                    return 0;
            }
        }

        /** 20.12.2026: смуга не їде, з-під неї визирає панель ({@link CommunityDock#peek}). */
        void hover(boolean on) {
            peek(on);
        }

        /** Панель виїжджає: язичок висунутий до кінця, без руху (якщо миша вже навела, він і так висунутий). */
        void hold() {
            letGo = false;
            want = true;
            shown = 1f;
            com.gummer.launcher.look.Pacer.stop(this);
            placeLift();
        }

        /** Панель заїхала: язичок плавно додому, якщо миша не над ним. */
        void release() {
            if (letGo) return;
            letGo = true;
            want = isShowing() && getMousePosition() != null;
            from = shown;
            since = System.nanoTime();
            slide();
        }

        /** Одразу на місце, без руху. */
        void settle() {
            want = false;
            shown = 0f;
            com.gummer.launcher.look.Pacer.stop(this);
            placeLift();
        }

        /** 19.12.2026 (гаммер: «роби всі»): кадри з кроком монітора (Pacer), а не таймером Swing раз на ~15,6 мс. */
        private void slide() {
            final JLayeredPane lp = frame.getLayeredPane();
            final Rectangle[] at = {null};
            com.gummer.launcher.look.Pacer.startOn("tongue", this, () -> {
                boolean more = slideStep();
                at[0] = lift == null || moving ? new Rectangle() : lift.getBounds(); // поки їде панель, малює вона
                if (lift != null) RepaintManager.currentManager(lift).markCompletelyClean(lift); // намалюється зараз же
                return more;
            }, lp, () -> at[0]);
        }

        private boolean slideStep() {
            float to = want ? 1f : 0f;
            float dur = SLIDE_NS * Math.abs(to - from); // з півдороги назад: пів часу
            float t = dur <= 0f ? 1f : Math.min(1f, (System.nanoTime() - since) / dur);
            float k = 1f - (1f - t) * (1f - t) * (1f - t); // 19.12.2026: назад теж швидкий старт, а не 90 мс на місці
            shown = from + (to - from) * k;
            if (t >= 1f) shown = to;
            placeLift();
            return t < 1f;
        }

        /** Перехід фону: картинка язичка зі старим і новим склом. */
        private java.awt.image.BufferedImage liftOld, liftNew;

        void mingle(boolean after) {
            if (lift == null || !lift.isVisible()) return;
            java.awt.image.BufferedImage img = image(getWidth(), getGraphicsConfiguration().getDefaultTransform().getScaleX());
            if (after) liftNew = img;
            else {
                liftOld = img;
                liftNew = null;
            }
        }

        void mingleEnd() {
            liftOld = liftNew = null;
        }

        /** Плавний вихід і м'яка зупинка. */
        float eased() {
            return overlay && !letGo ? 1f : shown;
        }

        /** Копію смуги поставити над її місцем (або сховати, коли смуга вдома). */
        private void placeLift() {
            JLayeredPane lp = frame.getLayeredPane();
            // 20.12.2026: копія більше не висувається, а стоїть точно над смугою, поки панель на екрані: панель
            // ховається під неї і виїжджає з-під неї (див. CommunityDock#peek)
            boolean on = overlay && isShowing();
            if (!on) {
                if (lift != null && lift.isVisible()) {
                    lift.setVisible(false);
                    lp.repaint(lift.getBounds());
                }
                return;
            }
            if (lift == null) {
                lift = new Lift();
                lp.add(lift, Integer.valueOf(JLayeredPane.PALETTE_LAYER + 1)); // над панеллю: вона їде з-під язичка
            }
            Point at = SwingUtilities.convertPoint(this, 0, 0, lp);
            Rectangle r = new Rectangle(at.x - SLIDE - Lift.SHADOW, at.y, getWidth() + SLIDE + Lift.SHADOW, getHeight());
            if (!r.equals(lift.getBounds())) lift.setBounds(r);
            if (!lift.isVisible()) lift.setVisible(true);
            lift.repaint();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                if (com.gummer.launcher.look.DevicePixels.plain(g.getTransform())) {
                    java.awt.image.BufferedImage b = image(getWidth(), com.gummer.launcher.look.DevicePixels.scale(g));
                    if (b != null) {
                        com.gummer.launcher.look.DevicePixels.draw(g, b, 0, 0, getWidth(), getHeight());
                        return;
                    }
                }
                paintBody(g, 0f, getWidth());
            } finally {
                g.dispose();
            }
        }

        /**
         * Смуга у g: тло шириною bodyW, вміст по центру getWidth(); e: наскільки виїхала (світліше тло). 19.12.2026 (гаммер:
         * «Частина, що виїжджає, має інший відтінок»): висунута копія ширша на свій зсув і тягнеться до правого краю, бо
         * інакше справа з-під неї визирав оригінал без підсвітки.
         */
        void paintBody(Graphics2D g, float e, int bodyW) {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
            g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
            LookTheme.Palette p = LookTheme.palette();
            if (ground == null || !ground.paintEdge(g, bodyW)) {
                g.setColor(p.surface);
                g.fillRect(0, 0, bodyW, getHeight());
                g.setColor(p.line);
                g.drawLine(0, 0, 0, getHeight());
            }
            if (e > 0f) {
                g.setColor(new Color(255, 255, 255, Math.round(14 * e)));
                g.fillRect(0, 0, bodyW, getHeight());
                g.setColor(new Color(255, 255, 255, Math.round(50 * e)));
                g.fillRect(0, 0, 1, getHeight());
            }
            // 20.12.2026 (гаммер: «центровка кнопок похєрилась через те шо в нас виїжджає панель ... нехай панель лишиться
            // як є, а от з-під неї виїздить ... трішки»): висунута копія ширша на свій зсув, а вміст малювався по центру
            // старої ширини і з'їжджав на пів зсуву вліво. Тепер кнопки стоять там само, де на смузі, а виїжджає лише
            // світла смужка зліва від них.
            int sw = getWidth(), off = Math.max(0, bodyW - sw), cx = off + sw / 2;
            // онлайн: зелена крапка і число одним рядком; це кнопка списку гравців
            boolean who = open && section == Section.CHAT && panel.tabs.selected() == 1 && !panel.dmOpen;
            if (who || hot == ONLINE) {
                g.setColor(who ? DockUi.alpha(p.accentText, 46) : DockUi.alpha(Color.WHITE, 24));
                g.fillRoundRect(off + 2, 4, sw - 4, ONLINE_H - 6, 16, 16);
            }
            Community.Counts c = Community.counts();
            g.setFont(Fonts.derive(getFont(), Font.BOLD, 13f));
            String n = c == null ? "…" : String.valueOf(c.launcher);
            FontMetrics fm = g.getFontMetrics();
            int nx = cx - (8 + 5 + fm.stringWidth(n)) / 2;
            g.setColor(AccountUi.ONLINE);
            g.fillOval(nx, 18, 8, 8);
            g.setColor(p.text);
            g.drawString(n, nx + 13, 22 + (fm.getAscent() - fm.getDescent()) / 2);
            g.setColor(DockUi.alpha(p.text2, 60));
            g.fillRect(off + 14, 40, sw - 28, 1);
            // кнопки розділів
            Section[] all = shownSections();
            int[] tops = tops();
            // 22.12.2026: у невисокому вікні іконки менші, зате підписані всі розділи (зникали ті, що з двох слів)
            boolean tight = tight();
            for (int i = 0; i < all.length; i++) {
                Section s = all[i];
                int y = tops[i], h = tops[i + 1] - y;
                boolean on = open && (panel.dmOpen ? s == Section.MAIL : section == s && !(who && s == Section.CHAT));
                if (on || hot == i) {
                    g.setColor(on ? DockUi.alpha(p.accentText, 46) : DockUi.alpha(Color.WHITE, 24));
                    g.fillRoundRect(off + 2, y + 2, sw - 4, h - 4, 16, 16);
                }
                int is = tight ? 20 : 28, sp = tight ? 2 : 5;
                int of = s.ordinal(); // не за місцем: «Мій сервер» з'являється і зникає
                if (icons[of] == null || icons[of].getIconWidth() != is) icons[of] = new FunIcon(s.icon, is);
                List<String> words = lines(tr(s.key("name")));
                int lh = tight ? 12 : 14;
                if (h < is + sp + words.size() * lh + 2) words = java.util.Collections.emptyList(); // не вміщається (вікно поверх гри): назва в підказці
                int ty = y + (h - is - (words.isEmpty() ? 0 : sp) - words.size() * lh) / 2;
                icons[of].paintIcon(this, g, cx - icons[of].getIconWidth() / 2, ty);
                g.setFont(labelFont());
                FontMetrics lm = g.getFontMetrics();
                g.setColor(on ? p.accentText : Color.WHITE);
                for (int k = 0; k < words.size(); k++) {
                    String w = words.get(k);
                    g.drawString(w, cx - lm.stringWidth(w) / 2, ty + is + sp + lm.getAscent() - 2 + k * lh);
                }
                int news = news(s);
                if (s == Section.SHOP && Sale.on()) { // 24.12.2026: різдвяні знижки
                    String less = Sale.percent(com.gummer.launcher.account.Cosmetics.mineNow());
                    Sale.tag(g, cx, ty - 9, less, 10f);
                }
                if (news > 0) {
                    DockUi.badge(g, news, cx + 24, ty - 4, getFont());
                } else if (news < 0) {
                    g.setColor(AccountUi.BADGE);
                    g.fillOval(cx + 11, ty - 2, 9, 9);
                }
            }
            if (game) paintDms(g, p, off, sw, cx);
            else {
                paintPower(g, p, off, sw, cx);
                paintBell(g, p, off, sw, cx);
            }
        }

        /** Дзвіночок: число нових сповіщень, перекреслений, коли «Не турбувати». */
        private void paintBell(Graphics2D g, LookTheme.Palette p, int off, int sw, int cx) {
            int y = getHeight() - POWER_H - BELL_H;
            boolean hover = hot == BELL, quiet = Toasts.dnd();
            g.setColor(DockUi.alpha(p.text2, 60));
            g.fillRect(off + 14, y, sw - 28, 1);
            if (hover) {
                g.setColor(DockUi.alpha(Color.WHITE, 24));
                g.fillRoundRect(off + 2, y + 4, sw - 4, BELL_H - 8, 16, 16);
            }
            Color c = hover ? p.text : p.text2;
            int top = y + 10;
            Stroke was = g.getStroke();
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            g.setColor(c);
            java.awt.geom.Path2D.Float b = new java.awt.geom.Path2D.Float();
            // 21.12.2026 (гаммер: «Сповіщення якісь наче приплюснуті по вертикалі»): був 16 на 14 px, тепер 16 на 21, як
            // значок «Вийти» під ним (16 на 19), і підпис на тій самій висоті від значка
            b.moveTo(cx - 8, top + 16);
            b.lineTo(cx - 6, top + 13);
            b.lineTo(cx - 6, top + 7);
            b.curveTo(cx - 6, top - 1, cx + 6, top - 1, cx + 6, top + 7);
            b.lineTo(cx + 6, top + 13);
            b.lineTo(cx + 8, top + 16);
            b.closePath();
            g.draw(b);
            g.drawLine(cx, top - 1, cx, top + 1); // вушко
            g.drawArc(cx - 3, top + 16, 6, 4, 180, 180); // язичок
            if (quiet) {
                g.setColor(new Color(255, 120, 120));
                g.drawLine(cx - 9, top, cx + 9, top + 20);
            }
            g.setStroke(was);
            int n = Toasts.unseen();
            if (n > 0) DockUi.badge(g, n, cx + 22, top - 4, getFont());
            g.setFont(labelFont());
            String t = tr("notify.bellLabel");
            FontMetrics fm = g.getFontMetrics();
            g.setColor(c);
            g.drawString(t, cx - fm.stringWidth(t) / 2, top + 33); // як у «Вийти»: top + 2 * r + 17
        }

        /** В оверлеї під розділами: роздільник і ті, від кого є непрочитані особисті (обличчя, число, нік). */
        private void paintDms(Graphics2D g, LookTheme.Palette p, int off, int sw, int cx) {
            List<Friends.Friend> list = dms();
            if (list.isEmpty()) return;
            int top = dmTop();
            g.setColor(DockUi.alpha(p.text2, 60));
            g.fillRect(off + 14, top - 6, sw - 28, 1);
            g.setFont(labelFont());
            FontMetrics fm = g.getFontMetrics();
            for (int k = 0; k < list.size(); k++) {
                Friends.Friend f = list.get(k);
                int y = top + k * DM_H;
                boolean hover = hot == DM + k;
                if (hover) {
                    g.setColor(DockUi.alpha(Color.WHITE, 24));
                    g.fillRoundRect(off + 2, y + 1, sw - 4, DM_H - 2, 16, 16);
                }
                new AccountUi.Avatar(f.nick, DM_FACE, null, false, f.uuid, f.avatar).paintIcon(this, g, cx - DM_FACE / 2, y + 5);
                DockUi.badge(g, f.unread, cx + 24, y + 1, getFont());
                String t = f.nick;
                while (t.length() > 2 && fm.stringWidth(t) > sw - 8) t = t.substring(0, t.endsWith("…") ? t.length() - 2 : t.length() - 1) + "…";
                g.setColor(hover ? p.text : p.text2);
                g.drawString(t, cx - fm.stringWidth(t) / 2, y + 5 + DM_FACE + 4 + fm.getAscent() - 2);
            }
        }

        /** Кнопка вимкнення внизу: кружечок з рискою і підпис. */
        private void paintPower(Graphics2D g, LookTheme.Palette p, int off, int sw, int cx) {
            int y = getHeight() - POWER_H;
            g.setColor(DockUi.alpha(p.text2, 60));
            g.fillRect(off + 14, y, sw - 28, 1);
            if (hot == POWER) {
                g.setColor(new Color(220, 60, 60, 70));
                g.fillRoundRect(off + 2, y + 4, sw - 4, POWER_H - 8, 16, 16);
            }
            Stroke was = g.getStroke();
            g.setStroke(new BasicStroke(2.2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            int r = 8, top = y + 10;
            // 21.12.2026 (гаммер: «виділи кнопку виходу - "Вийти" та іконку намалюй таким самим червоним, як коли на неї
            // навестись, а от заповнення червоне нехай буде вже коли на неї наведуться»): значок і підпис червоні завжди
            final Color red = new Color(255, 120, 120);
            g.setColor(red);
            g.drawArc(cx - r, top + 3, 2 * r, 2 * r, 120, 300);
            g.drawLine(cx, top, cx, top + r + 1);
            g.setStroke(was);
            g.setFont(labelFont());
            String t = powerText();
            FontMetrics fm = g.getFontMetrics();
            g.setColor(red);
            g.drawString(t, cx - fm.stringWidth(t) / 2, top + 2 * r + 17);
        }

        /*
         * 21.12.2026 (гаммер про скрін смуги: «шо з текстом бля?»): слово, що не влазило, стискалось само, тож
         * «Обговорення» і «ГаммерКрафту» були дрібніші за решту і ще й вилазили за підсвітку кнопки. Тепер один розмір на
         * всі підписи смуги: найбільший до 10,5, з яким найдовше слово стає в підсвітку (у ній по 2 px з боків). На смузі
         * «Новини» без «ГаммерКрафту» (повна назва в заголовку панелі).
         */
        /** 22.12.2026 (гаммер про кнопки смуги: «Чи то шрифт замаленький, чи невиразний»): найбільший розмір підпису. */
        private static final float LABEL = 12f;
        private Font labelFont;
        private int labelFor = -1;
        private Locale labelLocale;

        private String powerText() {
            return tr("community.quit");
        }

        private Font labelFont() {
            int sw = STRIP_W;
            Locale loc = com.skcraft.launcher.util.SharedLocale.getLocale();
            if (labelFont != null && labelFor == sw && loc == labelLocale && getFont().getFamily().equals(labelFont.getFamily())) return labelFont;
            Font base = Fonts.derive(getFont(), Font.BOLD, LABEL);
            FontMetrics fm = getFontMetrics(base);
            int widest = fm.stringWidth(powerText());
            for (Section s : Section.values()) for (String w : lines(tr(s.key("name")))) widest = Math.max(widest, fm.stringWidth(w));
            int room = sw - 12;
            labelFont = widest <= room ? base : base.deriveFont(LABEL * room / widest);
            labelFor = sw;
            labelLocale = loc;
            return labelFont;
        }

        /** Підпис кнопки в один чи два рядки: два, якщо є пробіл і в один рядок не стає. */
        private List<String> lines(String s) {
            List<String> out = new ArrayList<String>();
            int sp = s.lastIndexOf(' ');
            if (sp > 0 && getFontMetrics(Fonts.derive(getFont(), Font.BOLD, LABEL)).stringWidth(s) > STRIP_W - 8) {
                out.add(s.substring(0, sp));
                out.add(s.substring(sp + 1));
            } else {
                out.add(s);
            }
            return out;
        }
    }

    /**
     * Копія смуги, що виїхала ліворуч, над вікном. Над самою смугою миша проходить крізь неї до смуги. 19.12.2026, тест
     * гаммера (149, Бібліотека): «я зміг змінити мову клацнувши на "чат і онлайн" в місці, де під ним була зміна мови»:
     * висунута частина теж пропускала кліки, і їх отримувало те, що під нею. Тепер вона ловить мишу як сама смуга.
     */
    private final class Lift extends JComponent {
        static final int SHADOW = 10;
        /*
         * 19.12.2026 (гаммер: «плавність як в айфоні»): поки панель на екрані, язичок над нею не міняється, а малювався
         * наново на кожному кадрі руху (повернутий підпис, шрифти, скло краю): +3-5 мс на кадр. Тепер раз у фізичних
         * пікселях, кадр його лише копіює. Скидається, коли перемальовується сама смуга (числа, тло, тема).
         */
        Lift() {
            setOpaque(false);
            setCursor(strip.getCursor());
            setToolTipText(strip.getToolTipText());
            addMouseListener(stripMouse);
            addMouseMotionListener(stripMouse);
        }

        @Override
        public String getToolTipText(MouseEvent e) {
            return strip.getToolTipText(e); // та сама висота: копія стоїть над смугою
        }

        /**
         * Уся зона висунутої частини, поки язичок хоч трохи виїхав (без тіні і без місця над самою смугою). 19.12.2026
         * (тест 149, вдруге): межа йшла за рухом, і поки язичок виїжджав 160 мс, клік по намальованому краю міг
         * дістатись перемикачу мови під ним.
         */
        @Override
        public boolean contains(int x, int y) {
            return false; // 20.12.2026: копія стоїть точно над смугою, миша йде крізь неї до самої смуги
        }

        /*
         * 20.12.2026 (гаммер: «виїжджає сама сіра панель», «в боковій панелі все зміщено вліво»): копія не зсувається і не
         * світлішає, це та сама смуга на тому самому місці, лише над панеллю, тож панель видно лише ліворуч від смуги.
         */
        @Override
        protected void paintComponent(Graphics g0) {
            if (!overlay) return;
            Graphics2D g = (Graphics2D) g0.create();
            try {
                int x = SHADOW + Strip.SLIDE;
                int w = strip.getWidth();
                // м'яка тінь від смуги на панелі, що виїжджає з-під неї
                for (int i = 0; i < SHADOW; i++) {
                    g.setColor(new Color(0, 0, 0, Math.round(5f * (i + 1) / SHADOW)));
                    g.fillRect(x - SHADOW + i, 0, 1, getHeight());
                }
                if (com.gummer.launcher.look.DevicePixels.plain(g.getTransform())) {
                    double sc = com.gummer.launcher.look.DevicePixels.scale(g);
                    if (strip.liftOld != null && strip.liftNew != null) { // фон перетікає: язичок разом з ним
                        com.gummer.launcher.look.DevicePixels.draw(g, strip.liftOld, x, 0, w, getHeight());
                        g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, Math.max(0f, Math.min(1f, com.gummer.launcher.look.Stills.guestAlpha()))));
                        com.gummer.launcher.look.DevicePixels.draw(g, strip.liftNew, x, 0, w, getHeight());
                        return;
                    }
                    // 21.12.2026: та сама картинка, що малює сама смуга (Strip#image), з того самого місця: без стрибка
                    java.awt.image.BufferedImage b = strip.image(w, sc);
                    if (b != null) {
                        com.gummer.launcher.look.DevicePixels.draw(g, b, x, 0, w, getHeight());
                        return;
                    }
                }
                g.translate(x, 0);
                g.clipRect(0, 0, w, getHeight());
                strip.paintBody(g, 0f, w);
            } finally {
                g.dispose();
            }
        }
    }

    // ------------------------------------------------------------------ панель (розгорнуто)

    private final class Panel extends JPanel {
        private final JLabel countsLabel = new JLabel(), subLabel = new JLabel();
        private final TalkHead talkHead;
        private boolean signed;
        private final CardLayout cards = new CardLayout();
        private final JPanel body = new JPanel(cards);
        private final ChatView chat = new ChatView();
        private final OnlineView online = new OnlineView();
        // 20.12.2026: розділи, крім чату, окремими файлами
        private final GameHome home = game ? new GameHome() : null;
        private final HomeView start = game ? null : new HomeView();
        private final SupportView support = game ? new SupportView() : null;
        private final PeopleView people = new PeopleView();
        private final ChatSide chatSide = new ChatSide();
        /** Чат і, в широкій панелі, список онлайну на спільному рівному тлі. */
        private final JPanel talk = new JPanel(new BorderLayout()) {
            @Override
            protected void paintComponent(Graphics g) {
                DockView.paintSheet(this, g); // 22.12.2026: і у вузькій панелі, інакше чат світліший за решту розділів
            }
        };
        private final PartyView party = new PartyView();
        private final LobbyView lobby = new LobbyView();
        private final HubView hub = new HubView(), coll = new HubView(true);
        private final ForumView forum = new ForumView(false), news = new ForumView(true);
        private final CardLayout pages = new CardLayout();
        private final JPanel sections = new JPanel(pages);
        private final JLabel title = LookUi.title("", 17f);

        DockView view(Section s) {
            return s == Section.GAME ? home : s == Section.HOME ? start : s == Section.PEOPLE ? people : s == Section.PARTY ? party : s == Section.LOBBY ? lobby : s == Section.FORUM ? forum : s == Section.NEWS ? news : s == Section.COLL ? coll : s == Section.SUPPORT ? support : hub;
        }

        /** Звичайний заголовок (паті) і заголовок одним рядком (решта розділів); у чату свій ({@link TalkHead}). */
        private final JPanel head = new JPanel(new BorderLayout(6, 0)), heads = new JPanel(new BorderLayout());
        private final Head slim = new Head();

        /*
         * 21.12.2026 (гаммер схвалив: «Ctrl + F у пошук ... Esc назад»). Esc у полі з текстом нічого не закриває (коментар
         * не має зникнути), у вікні поверх гри Esc закриває саме вікно.
         */
        {
            key("ctrl F", slim::canFind, slim::openFind);
            key("ESCAPE", () -> {
                Component f = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
                if (f instanceof javax.swing.text.JTextComponent && !((javax.swing.text.JTextComponent) f).getText().isEmpty()) return false;
                com.gummer.launcher.look.UiPlace place = com.gummer.launcher.look.UiPlace.current();
                return !game && slim.isShowing() && slim.view != null && slim.view.canBack() && (place == null || !place.isEditing());
            }, slim::back);
        }

        private void key(String stroke, final java.util.function.BooleanSupplier can, final Runnable run) {
            getInputMap(WHEN_IN_FOCUSED_WINDOW).put(KeyStroke.getKeyStroke(stroke), stroke);
            getActionMap().put(stroke, new AbstractAction() {
                @Override
                public boolean isEnabled() {
                    return can.getAsBoolean();
                }

                @Override
                public void actionPerformed(java.awt.event.ActionEvent e) {
                    run.run();
                }
            });
        }

        /*
         * 21.12.2026 (гаммер: «В оверлеї коли мені хтось пише і я клацаю на нік того хто пише я не хочу аби мене
         * переводило у "Повідомлення" як в аккаунтах гк, я хочу аби мені вималювало саме чат з цим гравцем прямо у
         * інтерфейсі оверлея»): розмова з другом відкривається карткою в самій панелі, замість вікна акаунта. Це та сама
         * розмова, що у «Повідомленнях» (MessagesPanel без списку друзів), «Назад» чи будь-який розділ на смузі
         * повертають туди, де був гравець.
         */
        private MessagesPanel dm;
        private boolean dmOpen;
        private Bar dmBar;

        /*
         * 21.12.2026 (гаммер схвалив: «Список розмов і сам чат поруч, як у Telegram Desktop, коли панель широка»): та сама
         * картка тепер і в лаунчері (конвертик, «Написати» на сторінці гравця), зі списком розмов.
         */
        /** Повідомлення: розмова з {@code nick} або (null) список і та розмова, що була. */
        void openDm(String nick) {
            if (dm == null) {
                dm = new MessagesPanel(true);
                JPanel card = new JPanel(new BorderLayout());
                card.setOpaque(false);
                dmBar = new Bar(tr("friends.tabMessages"), () -> {
                    if (!dm.back()) closeDm(); // у вузькій панелі з розмови спершу до списку
                });
                DockUi.Round f = fold();
                f.setVisible(!game);
                dmBar.add(f, BorderLayout.EAST);
                card.add(dmBar, BorderLayout.NORTH);
                card.add(dm, BorderLayout.CENTER);
                sections.add(card, "DM");
            }
            if (!dmOpen) {
                if (open) sectionOff();
                dmOpen = true;
                heads.setVisible(false);
                pages.show(sections, "DM");
                Community.setChatOpen(chatOn());
            }
            dm.expect(mainW());
            revalidate();
            if (nick != null) dm.open(nick);
            else dm.back(); // вузька панель: список; широка: список і розмова, як були
            dm.fresh();
            if (open) settleLayout(this);
            strip.repaint();
        }

        /** Закрити повідомлення; true, якщо вони були відкриті. */
        boolean closeDm() {
            if (!dmOpen) return false;
            showSection();
            if (open) {
                sectionOn();
                settleLayout(this);
            }
            Community.setChatOpen(chatOn());
            NoteAct.look();
            return true;
        }

        private final JPanel main = new JPanel(new BorderLayout());

        /** Ширина розділу (чат переносить рядки під неї). */
        int mainW() {
            return pw();
        }

        /** 22.12.2026: праворуч від чату в широкій панелі колонка «Шукають компанію» і друзі ({@link ChatSide}). */
        private boolean wideChat() {
            return mainW() >= ChatSide.FROM;
        }

        /** Ширина самого чату, без колонки праворуч. */
        int chatW() {
            return wideChat() ? mainW() - ChatSide.W - 16 : mainW(); // 16: поля спільного тла
        }

        /** Сам розділ на екрані, його не закрили повідомлення. */
        boolean sectionShown() {
            return !dmOpen;
        }

        /** Розділ закрито собою повідомленнями. */
        boolean covered() {
            return dmOpen;
        }

        /** Прибрати повідомлення: на екрані сам розділ. */
        void clear() {
            closeDm();
        }

        /** Розділ знову на екрані (панель відкрита). */
        void sectionOn() {
            if (!sectionShown()) return;
            if (section == Section.CHAT) {
                Community.markSeen();
                chat.settle();
            } else {
                view(section).opened();
            }
        }

        private void sectionOff() {
            if (!sectionShown()) return;
            if (section == Section.CHAT) chat.leave();
            else view(section).closed();
        }

        private DockUi.Round fold() {
            return new DockUi.Round(new Chevron(), 32, null, tr("community.fold"), null, () -> setOpen(false, true));
        }

        /** Рядок над повідомленнями: «Назад», назва, «Згорнути». */
        private final class Bar extends JPanel {
            Bar(String title, Runnable back) {
                super(new BorderLayout(8, 0));
                setOpaque(false);
                setBorder(new EmptyBorder(14, 10, 12, 10)); // висота та сама, що в заголовка розділів
                add(new DockUi.Round(new FunIcon(FunIcon.Kind.BACK, 20), 32, null, tr("community.back"), null, back), BorderLayout.WEST);
                add(LookUi.title(title, 17f), BorderLayout.CENTER);
            }
        }

        /** Заголовок і вміст вибраного розділу. */
        void showSection() {
            if (dmOpen) {
                dmOpen = false;
                heads.setVisible(true);
                strip.repaint(); // 23.12.2026: після «Назад» на смузі лишались виділеними «Повідомлення»
            }
            title.setText(tr(section.key("title")));
            boolean one = section != Section.CHAT && view(section).compactHead();
            JPanel want = section == Section.CHAT ? talkHead : one ? slim : head;
            if (one) slim.show(view(section), tr(section.key("title")));
            if (heads.getComponentCount() == 0 || heads.getComponent(0) != want) {
                heads.removeAll();
                heads.add(want);
                heads.revalidate();
                // 23.12.2026 (знімки гравців: під «Спільнота» видно старі «Чат» і «Онлайн»): шапка поверталась з тим самим
                // розміром, тож Swing малював лише її написи, а між ними лишалась попередня. removeAll сам не перемальовує
                heads.repaint();
            }
            pages.show(sections, section.name());
            counts();
        }

        /** Своя аватарка: своя сторінка, модератору меню ({@link CommunityDock#meMenu}). */
        private void meClick() {
            meMenu(meBtn, () -> ServerAccountDialog.openMine());
        }

        private void counts() {
            Community.Counts c = Community.counts();
            if (section != Section.CHAT) {
                subLabel.setText(view(section).compactHead() ? "" : tr(section.key("sub")));
                return;
            }
            countsLabel.setIcon(dot(AccountUi.ONLINE, 8));
            countsLabel.setText(c == null ? tr("community.countsWait") : tr("community.counts", c.launcher, c.game));
            talkHead.revalidate();
        }

        /**
         * 22.12.2026 (гаммер: «А оце зверху? Стільки вільного місця? Аватарка собі самотньо стоїть»): заголовок чату одним
         * рядком замість трьох: «Чат» і «Онлайн» замість назви, далі, де є місце, скільки людей у лаунчері, своя аватарка з
         * ніком, «Згорнути».
         */
        private final class TalkHead extends JPanel {
            private final DockUi.Round fold;
            private final JLabel chatName = LookUi.title(tr("community.tabChat"), 17f);

            TalkHead(DockUi.Round fold) {
                super(null);
                this.fold = fold;
                setOpaque(false);
                add(tabs);
                add(chatName);
                add(countsLabel);
                add(meBtn);
                if (!game) add(fold);
            }

            @Override
            public Dimension getPreferredSize() {
                return new Dimension(200, 58);
            }

            @Override
            public void doLayout() {
                int x = 12, right = getWidth() - 10, y = 14, h = 32;
                boolean wide = chatSide.isVisible(); // список онлайну вже праворуч від чату: замість вкладок назва
                if (fold.getParent() == this && fold.isVisible()) {
                    fold.setBounds(right - h, y, h, h);
                    right -= h + 6;
                }
                if (chatName.isVisible() != wide) chatName.setVisible(wide);
                if (tabs.isVisible() == wide) tabs.setVisible(!wide);
                int tw = wide ? chatName.getPreferredSize().width + 2 : tabs.getPreferredSize().width, cw = countsLabel.getPreferredSize().width;
                boolean on = signed && right - x >= tw + 8 + meBtn.wide(false), counts = right - x >= tw + 14 + cw + 20 + (signed ? meBtn.wide(true) : 0);
                boolean named = on && right - x >= tw + 20 + meBtn.wide(true);
                meBtn.named(named);
                if (meBtn.isVisible() != on) meBtn.setVisible(on);
                if (on) {
                    meBtn.setBounds(right - meBtn.wide(named), y, meBtn.wide(named), h);
                    right -= meBtn.wide(named) + 8;
                }
                int w = Math.min(tw, right - x);
                if (wide) chatName.setBounds(x + 2, y, w, h);
                else tabs.setBounds(x, 11, w, 38);
                if (countsLabel.isVisible() != counts) countsLabel.setVisible(counts);
                if (counts) countsLabel.setBounds(x + w + 14, y, cw, h);
            }
        }

        /** 22.12.2026: чат і список онлайну поруч (широка панель) або вкладками (вузька). */
        private void spread(boolean wide) {
            if (chatSide.isVisible() == wide) return;
            chatSide.setVisible(wide);
            chat.lfg.setVisible(!wide);
            if (wide) {
                tabs.select(0);
                body.remove(online);
                online.setBorder(null);
                online.setVisible(true);
                chatSide.list(online);
            } else {
                chatSide.unlist(online);
                online.setBorder(new EmptyBorder(10, 0, 0, 0));
                body.add(online, "online");
                cards.show(body, "chat");
                online.stop();
            }
            talkHead.revalidate();
            talk.revalidate();
            talk.repaint();
        }

        /** Ширина змінилась: рядки під нову ширину, коли рух миші вщухне. */
        private final Runnable underOld = () -> widthNow();
        private final Timer widthTimer = new Timer(120, e -> widthNow());

        /** Чат побудовано під іншу ширину або колонка праворуч їй не відповідає (панель одразу відкрилась широкою). */
        boolean widthOld() {
            return chat.builtW != chatW() || chatSide.isVisible() != wideChat();
        }

        void widthLater() {
            if (!moving && com.gummer.launcher.look.MorphRootPane.underOldLook(this, underOld)) return; // вікно на весь екран чи назад
            widthTimer.setRepeats(false);
            widthTimer.restart();
        }

        void widthNow() {
            widthTimer.stop();
            if (moving) return; // settled() покличе ще раз
            if (dm != null) dm.expect(mainW());
            spread(wideChat());
            chat.rewidth();
            for (Section s : views()) view(s).rewidth();
        }
        /** 18.12.2026 (гаммер: «стиль "аккаунт на гк"»): ті самі «таблетки» розділів, що у вікні акаунта. */
        private final AccountUi.Pills tabs = new AccountUi.Pills(i -> show(i == 0 ? "chat" : "online"));
        // 22.12.2026: повідомлення і друзі тепер кнопками на смузі, тож у заголовку їх немає
        private final DockUi.Me meBtn;
        private String meKey;

        Panel() {
            super(new BorderLayout());
            // 19.12.2026 (тест 149, втретє: «Проклацаю кілька разів і міняю мову через шторку чату»): Swing віддає клік
            // найглибшому компоненту, який слухає мишу, а панель і її написи не слухали, тож клік по порожньому місцю чи
            // тексту панелі проходив крізь неї до перемикача мови (і будь-чого іншого) під нею. Порожній слухач робить
            // панель непрозорою для миші; кнопки і поля всередині ловлять своє, як і раніше
            MouseAdapter swallow = new MouseAdapter() {
            };
            addMouseListener(swallow);
            addMouseMotionListener(swallow);
            // далі contains(): частина панелі під смугою мишу не бере
            LookTheme.Palette p = LookTheme.palette();
            setOpaque(true);
            setBackground(p.surface);
            setBorder(BorderFactory.createMatteBorder(0, 1, 0, 0, p.glass() ? DockUi.alpha(Color.WHITE, 30) : p.line));
            countsLabel.setForeground(p.text2);
            countsLabel.setFont(countsLabel.getFont().deriveFont(12f));
            countsLabel.setIconTextGap(6);
            // 18.12.2026 (гаммер: «клац по своїй іконці ніку в чаті має відкривати "аккаунт на гаммеркрафті", вкладку "мій
            // аккаунт"»)
            meBtn = new DockUi.Me(tr("community.profile.title"), () -> meClick());
            DockUi.Round fold = fold(), chatFold = fold();
            head.setOpaque(false);
            heads.setOpaque(false);
            head.setBorder(new EmptyBorder(14, 14, 8, 10));
            head.add(title, BorderLayout.CENTER);
            JPanel btns = new JPanel(Mig.of("insets 0, gap 4 0, hidemode 3", "", ""));
            btns.setOpaque(false);
            if (!game) btns.add(fold);
            head.add(btns, BorderLayout.EAST);
            subLabel.setForeground(p.text2);
            subLabel.setFont(countsLabel.getFont());
            subLabel.setBorder(new EmptyBorder(8, 0, 0, 0));
            head.add(subLabel, BorderLayout.SOUTH);
            talkHead = new TalkHead(chatFold);
            tabs.add(FunIcon.Kind.CHAT, tr("community.tabChat"));
            tabs.add(FunIcon.Kind.GLOBE, tr("community.tabOnline"), true);
            tabs.setBorder(null);
            main.setOpaque(false);
            main.add(heads, BorderLayout.NORTH);
            body.setOpaque(false);
            body.add(chat, "chat");
            online.setBorder(new EmptyBorder(10, 0, 0, 0));
            body.add(online, "online");
            talk.setOpaque(false);
            talk.setBorder(DockView.sheet());
            talk.add(body, BorderLayout.CENTER);
            chatSide.gate.hold(() -> LfgPanel.ready() && online.ready());
            chatSide.setVisible(false); // колонку вмикає widthNow, коли є для неї місце
            talk.add(chatSide, BorderLayout.EAST);
            sections.setOpaque(false);
            sections.add(talk, Section.CHAT.name());
            for (Section s : views()) sections.add(view(s), s.name());
            main.add(sections, BorderLayout.CENTER);
            add(main, BorderLayout.CENTER);
            // 22.12.2026 (гаммер вибрав: «Кнопка ЗАПУСК завжди на екрані»): панель закривала собою кнопку «Запуск»
            if (!game) add(new LaunchBar(frame), BorderLayout.SOUTH);
            tabs.select(0);
            showSection();
        }

        // ---- скло: розмитий шматок самого вікна під панеллю, як під діалогами. Картинка одна на відкриття; під час
        // анімації вона стоїть на місці, а панель по ній їде, тож кадр лише копіює пікселі.
        private BufferedImage glass;
        private int glassH, glassW;
        /** Фон під склом змінився, відколи його знято. */
        private boolean glassOld = true;
        /** Панель знову відкрили: список онлайн, якщо він на екрані, освіжити одразу. */
        void reopened() {
            if (dmOpen) dm.fresh();
            if (!sectionShown()) return;
            if (section != Section.CHAT) view(section).opened();
            else if (online.timer != null) online.load();
        }

        private final Timer glassTimer = new Timer(60, e -> makeGlass());

        {
            glassTimer.setRepeats(false);
        }

        void glassLater() {
            // 23.12.2026: змінилась збірка, і перехід за мить зніме скло сам: зайві 40 мс у потоці вікна якраз перед ним
            com.gummer.launcher.look.Stills s = open && overlay && !moving ? com.gummer.launcher.look.Stills.of(frame.getContentPane()) : null;
            if (s != null && s.coming()) return;
            if (overlay && !moving) glassTimer.restart(); // посеред руху ні: settled() покличе сам
            // 23.12.2026: панель згорнута: скло під новий фон готується, поки вікно стоїть, а не під мишею на смузі чи в
            // першому кадрі руху (там воно коштувало 25-40 мс ривка)
            if (!overlay && !game) idleGlass.restart();
        }

        private final Timer idleGlass = new Timer(600, e -> glassAhead());
        private int glassGen;

        {
            idleGlass.setRepeats(false);
        }

        private void glassAhead() {
            Container c = frame.getContentPane();
            if (!glassOld || overlay || moving || getParent() == null || !frame.isShowing() || !LookTheme.palette().glass() || LookTheme.LITE
                    || !(c instanceof JComponent) || c.getWidth() <= pw()) return;
            com.gummer.launcher.look.Stills s = com.gummer.launcher.look.Stills.of(c);
            if (s != null && (s.on() || s.frozen() || s.coming())) {
                idleGlass.restart();
                return;
            }
            final int w = pw(), h = c.getHeight(), gen = ++glassGen;
            final double ds = frame.getGraphicsConfiguration().getDefaultTransform().getScaleX();
            final java.util.function.Supplier<BufferedImage> rest = Backdrop.glassParts((JComponent) c, new Rectangle(Math.max(0, c.getWidth() - STRIP_W - w), 0, w, h), ds);
            if (rest == null) return;
            background(rest::get, img -> {
                // поки складалось, фон міг змінитись чи панель відкрили: тоді готове вже не те
                if (gen != glassGen || !glassOld || overlay || c.getHeight() != h) return;
                glass = img;
                glassH = h;
                glassW = w;
                glassOld = false;
            }, x -> log.log(Level.FINE, "Dock glass not prepared", x));
        }

        /** Рівне тло розділу разом зі склом під ним, готовою картинкою; false: скла немає або воно не того розміру. */
        private BufferedImage sheet;
        private java.util.List<Object> sheetKey;

        private boolean sheet(JComponent c, Graphics2D g, Color fill) {
            Insets in = c.getInsets();
            int w = c.getWidth() - in.left - in.right, h = c.getHeight() - in.top - in.bottom;
            double ds = DevicePixels.scale(g);
            if (glass == null || glassW < getWidth() || w <= 0 || h <= 0 || ds < 1 || glass.getWidth() != DevicePixels.px(glassW, ds)
                    || glass.getHeight() != DevicePixels.px(getHeight(), ds)) return false;
            Point at = SwingUtilities.convertPoint(c, in.left, in.top, this);
            java.util.List<Object> key = java.util.Arrays.<Object>asList(glass, at, w, h, getWidth(), ds, fill);
            if (!key.equals(sheetKey)) {
                BufferedImage img = new BufferedImage(DevicePixels.px(w, ds), DevicePixels.px(h, ds), BufferedImage.TYPE_INT_RGB);
                Graphics2D m = img.createGraphics();
                m.drawImage(glass, -(int) Math.round((at.x + glassW - getWidth()) * ds), -(int) Math.round(at.y * ds), null);
                m.scale(ds, ds);
                com.gummer.launcher.look.RoundBg.paint(m, w, h, 18, fill, null, 0);
                m.dispose();
                sheet = img;
                sheetKey = key;
            }
            DevicePixels.draw(g, sheet, in.left, in.top, w, h);
            return true;
        }

        void makeGlass() {
            makeGlass(pw());
        }

        void makeGlass(int w) {
            glassGen++;
            idleGlass.stop();
            Container c = frame.getContentPane();
            if (game || !LookTheme.palette().glass() || LookTheme.LITE || !(c instanceof JComponent) || c.getWidth() <= w || !frame.isShowing() && !preparing) {
                if (overlay && !frame.isShowing()) return; // ще до показу вікна: placeOverlay покличе після розкладки
                glass = null;
                glassOld = false;
                glassH = getHeight();
                glassW = Math.max(w, pw());
                return;
            }
            try {
                double ds = frame.getGraphicsConfiguration().getDefaultTransform().getScaleX();
                glass = Backdrop.glass((JComponent) c, new Rectangle(Math.max(0, c.getWidth() - STRIP_W - w), 0, w, c.getHeight()), ds); // без темної смуги згорнутої спільноти
                glassH = c.getHeight();
                glassW = w;
                glassOld = false;
            } catch (RuntimeException e) {
                glass = null; // без скла: суцільне тло
            }
            if (peeking && !moving) dropShot(); // картинка зі старим склом
            repaint();
        }

        /*
         * 19.12.2026 (гаммер: «перше відкриття бокової панелі чатів після запуску не таке плавне, особливо якщо відкрити
         * одразу після запуску»). Заміряно клацом через 100 мс після показу вікна: 17 кадрів проти ~31 далі, і вся різниця
         * в малюванні самої панелі (9,9 мс проти 4,8): кожен кадр заново малював увесь чат, а код малювання ще не
         * розігнаний JIT. Розігрів не допомагав тому, хто клацнув раніше за нього. Тепер панель малюється один раз перед
         * рухом у прискорену картинку, а кадр лише зсуває її.
         * 18.12 так уже пробували, і текст у кінці стрибав шириною. Щоб пікселі були ті самі, що і наживо (проба
         * -Dgc.probeShot=true), картинка мусить бути: VolatileImage у логічних px (масштаб 125% вона має сама), з тим
         * самим дробовим зсувом і НЕПРОЗОРА: на прозорій Java вимикає ClearType, літери інші. Тому скло їде разом з панеллю.
         */
        private final com.gummer.launcher.look.Still shot = new com.gummer.launcher.look.Still(), shotNew = new com.gummer.launcher.look.Still();

        /*
         * 21.12.2026 (гаммер: «анімації "виїжджання" бокової панелі тепер взагалі немає»). З 20.12 панель виїжджає з-під
         * смуги, тож у русі і при визиранні її права частина лежить під смугою, а панель ловить мишу (слухач вище). Щойно
         * миша над смугою ворушилась, Swing віддавав її панелі (вона в шарі вище за смугу), смуга отримувала mouseExited, і
         * визирання одразу їхало назад: у лозі були лише «close» на 28 кадрів без жодного «open». Частина під смугою мишу
         * тепер не бере, вона дістається смузі, як і до 20.12.
         */
        @Override
        public boolean contains(int x, int y) {
            if (!super.contains(x, y)) return false;
            if (!strip.isShowing() || !isShowing()) return true;
            return x < com.gummer.launcher.look.Within.point(strip, 0, 0, this).x;
        }

        /** Зняти вміст для руху. Без картинки (відеопам'ять) кадри малюють панель наживо. */
        void takeShot() {
            take(shot);
            shotNew.drop();
        }

        private void take(com.gummer.launcher.look.Still to) {
            double keep = anim;
            anim = 1; // скло так, як воно лежить під відкритою панеллю
            try {
                to.take(this, home(), g -> super.paint(g));
            } finally {
                anim = keep;
            }
        }

        /** Де панель стоїть відкрита, відносно кореневої панелі вікна (логічні px). */
        private Point home() {
            Container c = frame.getContentPane();
            return com.gummer.launcher.look.Within.point(c, c.getWidth() - STRIP_W - pw(), 0, SwingUtilities.getRootPane(frame.getLayeredPane()));
        }

        /** Проба -Dgc.probeShot=true: панель наживо і з картинки, скільки пікселів різні. */
        void compareShot() {
            takeShot();
            log.info("Shot probe: " + com.gummer.launcher.look.Still.compare(this, home(), g -> super.paint(g), g -> shot.draw(g, this, 1f), java.util.Collections.<Rectangle>emptyList()));
            dropShot();
        }

        void dropShot() {
            shot.drop();
            shotNew.drop();
        }

        private boolean paintShot(Graphics g) {
            if (moving || rehearsing || peeking) return shot.draw(g, this, 1f);
            if (!mingling) return false;
            if (com.gummer.launcher.look.Stills.inFrame()) {
                float k = com.gummer.launcher.look.Stills.guestAlpha();
                return shot.drawWith(shotNew, g, this, k);
            }
            mingling = false; // панель змінилась посеред переходу фону: решта наживо
            dropShot();
            return false;
        }

        @Override
        public void paint(Graphics g) {
            long t = System.nanoTime();
            if (!paintShot(g)) super.paint(Emoji.graphics(g)); // 21.12.2026: кольорові емодзі в будь-якому тексті панелі
            animPanel += System.nanoTime() - t;
        }

        @Override
        protected boolean isPaintingOrigin() {
            return true; // перемальовування рядка, напису чи поля всередині теж іде через paint вище, з емодзі
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (glass == null) {
                super.paintComponent(g0);
                return;
            }
            Graphics2D g = (Graphics2D) g0.create();
            // скло стоїть від правого краю: знімок може бути ширший за панель (її щойно звузили) чи вужчий (росте вікно)
            if (glassW < getWidth()) super.paintComponent(g0);
            // 21.12.2026 (гаммер: «панель трішки виїжджає, на секунду мерехтить якийсь бекграунд»): у русі скло їде разом
            // з панеллю (картинка Still), а наживо стояло на місці відносно вікна, тож коли панель лише визирнула, у
            // кінці руху тло перескакувало на інший шматок скла. Тепер і наживо воно їде з панеллю (відкрита: те саме місце)
            DevicePixels.draw(g, glass, getWidth() - glassW, 0, glassW, getHeight());
            g.dispose();
        }

        void show(String which) {
            cards.show(body, which);
            strip.repaint(); // підсвітка: число онлайн чи «Чат»
            if (chatSide.isVisible()) return; // список поруч і живе своїм показом
            if ("online".equals(which)) online.start();
            else online.stop();
        }

        void stop() {
            glassTimer.stop();
            widthTimer.stop();
            online.stop();
            for (Section s : views()) view(s).closed();
        }

        void refresh() {
            Community.Counts c = Community.counts();
            counts();
            tabs.setBadge(1, c == null ? 0 : c.launcher, c == null ? null : tr("community.counts", c.launcher, c.game), AccountUi.ONLINE);
            ServerAccount.Login l = ServerAccount.saved();
            if (signed != (l != null)) {
                signed = l != null;
                talkHead.revalidate();
                if (chatSide.isVisible() && online.isShowing()) online.start(); // «Не показувати мене» лише після входу
            }
            slim.signed(l != null);
            if (l != null) {
                PlayerCard.isMod(); // відповідь сервера потрібна ще до першого меню чи картки
                Friends.State st = Friends.state();
                String av = st == null ? "" : st.avatar, key = l.nick + "|" + l.uuid + "|" + av;
                if (!key.equals(meKey)) {
                    meKey = key;
                    meBtn.who(new AccountUi.Avatar(l.nick, 30, null, false, l.uuid, av), l.nick);
                    slim.me.who(new AccountUi.Avatar(l.nick, 30, null, false, l.uuid, av), l.nick);
                }
            }
            chat.refreshSoon();
            if (section != Section.CHAT && open) view(section).refresh();
            if (chatOn() && isShowing()) Community.markSeen();
        }
    }

    /**
     * 21.12.2026 (гаммер: «Переробити за макетом»): заголовок «Спільноти», «Обговорень» і «Новин» одним рядком замість
     * чотирьох: «Назад» (сторінка на всю панель), назва, лупа, одна зелена кнопка розділу. Лупа міняє назву на поле пошуку.
     * Акаунт, листи і друзі тут лише тоді, коли для них є місце; у решті розділів вони на місці завжди.
     */
    private final class Head extends JPanel {
        private static final int H = 32, GAP = 6;
        private final JLabel name = LookUi.title("", 17f);
        private final DockUi.Round back = new DockUi.Round(new FunIcon(FunIcon.Kind.BACK, 20), H, null, tr("community.back"), null, this::back);
        private final DockUi.Round find = new DockUi.Round(new com.formdev.flatlaf.icons.FlatSearchIcon(), H, null, tr("community.find"), null, this::find);
        private final DockUi.Round fold = new DockUi.Round(new Chevron(), H, null, tr("community.fold"), null, () -> setOpen(false, true));
        final DockUi.Me me = new DockUi.Me(tr("community.profile.title"), () -> meMenu(this.me, () -> ServerAccountDialog.openMine()));
        private DockView view;
        private JTextField field;
        private boolean finding, signed;
        private final java.awt.event.FocusAdapter left = new java.awt.event.FocusAdapter() {
            @Override
            public void focusLost(java.awt.event.FocusEvent e) {
                if (!e.isTemporary() && field != null && field.getText().trim().isEmpty()) finding(false);
            }
        };

        Head() {
            super(null);
            setOpaque(false);
            for (JComponent c : new JComponent[]{back, name, find, me, fold}) add(c);
        }

        void show(DockView v, String title) {
            name.setText(title);
            if (v != view) {
                if (field != null) {
                    field.removeFocusListener(left);
                    remove(field);
                }
                if (view != null) {
                    view.headChanged = () -> {
                    };
                    if (view.headAction() != null) remove(view.headAction());
                }
                view = v;
                field = v.headSearch();
                if (field != null) {
                    add(field);
                    field.addFocusListener(left);
                    field.getActionMap().put("gc.findOff", new AbstractAction() {
                        @Override
                        public void actionPerformed(java.awt.event.ActionEvent e) {
                            field.setText("");
                            finding(false);
                        }
                    });
                    field.getInputMap().put(KeyStroke.getKeyStroke("ESCAPE"), "gc.findOff");
                }
                if (v.headAction() != null) add(v.headAction());
                v.headChanged = this::sync;
                v.openFind = this::openFind;
                finding = field != null && !field.getText().trim().isEmpty();
            }
            sync();
        }

        void signed(boolean on) {
            if (signed == on) return;
            signed = on;
            sync();
        }

        private void sync() {
            revalidate();
            repaint();
        }

        private void back() {
            if (view != null) view.goBack();
        }

        private void find() {
            if (finding && field.getText().trim().isEmpty()) {
                finding(false);
                return;
            }
            finding(true);
            doLayout(); // 21.12.2026: сховане поле фокуса не бере, а показує його лише розкладка
            field.requestFocusInWindow();
            field.selectAll();
        }

        /** Ctrl + F: поле, якщо в розділі зараз є що шукати. */
        private boolean canFind() {
            return view != null && field != null && isShowing() && view.listShown() && view.searchOn();
        }

        private void openFind() {
            if (finding && field.isFocusOwner()) return; // вже відкрито: повторний клік нічого не робить
            finding(true);
            doLayout();
            field.requestFocusInWindow();
            field.selectAll();
        }

        private void finding(boolean on) {
            if (finding == on) return;
            finding = on;
            sync();
        }

        @Override
        public Dimension getPreferredSize() {
            return new Dimension(200, 14 + H + 12);
        }

        private void put(JComponent c, boolean on, int x, int w) {
            if (c == null) return;
            if (c.isVisible() != on) c.setVisible(on);
            if (on) c.setBounds(x, 14, w, H);
        }

        @Override
        public void doLayout() {
            if (view == null) return;
            int right = getWidth() - 10, x = 14;
            boolean page = view.canBack(), shown = view.listShown();
            DockView.HeadButton act = view.headAction();
            boolean search = field != null && shown && view.searchOn(), look = search && finding, button = act != null && act.on() && shown;
            boolean folds = !game;
            put(fold, folds, right - H, H);
            if (folds) right -= H + GAP;
            put(back, page, x - 4, H);
            if (page) x += H + 2;
            int nameW = name.getPreferredSize().width, need = (look ? 200 : nameW) + 6 + (search && !look ? H + GAP : 0);
            int full = button ? act.wide(DockView.HeadButton.BOTH) + GAP : 0, mine = signed ? H + 10 : 0;
            boolean all = signed && right - x >= need + full + mine + 30;
            boolean named = all && right - x >= need + full + me.wide(true) + 10 + 80;
            me.named(named);
            put(me, all, right - me.wide(named), me.wide(named));
            if (all) right -= mine - H + me.wide(named);
            if (button) {
                int m = DockView.HeadButton.BOTH;
                while (m < DockView.HeadButton.ICON && right - x < need + act.wide(m) + GAP) m++;
                act.mode(m);
                int w = act.wide(m);
                put(act, true, right - w, w);
                right -= w + GAP;
            } else {
                put(act, false, 0, 0);
            }
            boolean glass = search && !look && view.findIcon();
            put(find, glass, right - H, H); // з відкритим полем лупи немає: клік поза порожнім полем і Esc його закривають
            if (glass) right -= H + GAP;
            put(field, look, x, Math.max(60, Math.min(right - x, 420)));
            put(name, !look, x, Math.max(20, Math.min(nameW, right - x)));
        }
    }

    /** Непрочитані особисті повідомлення (лічильник на конверті). */
    static int newMail() {
        Friends.State st = Friends.state();
        return st == null || ServerAccount.saved() == null ? 0 : st.unreadMessages();
    }

    /** Заявки в друзі, на які ще не відповів (лічильник на друзях). */
    static int newRequests() {
        Friends.State st = Friends.state();
        return st == null || ServerAccount.saved() == null ? 0 : st.incoming.size() + st.pendingInvites();
    }

    /** Стрілка «згорнути» вправо. */
    private static final class Chevron implements Icon {
        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(LookTheme.palette().text2);
            g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
            for (int i = 0; i < 2; i++) g.drawPolyline(new int[]{x + 1 + i * 6, x + 5 + i * 6, x + 1 + i * 6}, new int[]{y + 2, y + 6, y + 10}, 3);
            g.dispose();
        }

        @Override
        public int getIconWidth() {
            return 13;
        }

        @Override
        public int getIconHeight() {
            return 12;
        }
    }

    // ------------------------------------------------------------------ чат

    /** Символів у повідомленні загального чату і лобі, як {@code LS_CHAT_LEN} на сервері (до 29.12.2026 було 300). */
    static final int CHAT_LEN = 1000;

    private final class ChatView extends JPanel {
        private final ChatRows list = new ChatRows();
        private final JScrollPane scroll = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
        // 18.12.2026: емодзі і «Поділитись збіркою» в самому полі; 20.12.2026: кілька рядків (Shift+Enter)
        private final ChatInput box = new ChatInput(tr("community.placeholder"), CHAT_LEN, this::doSend, tag -> sendText(tag, false))
                .images(1, tag -> sendText(tag, false), null); // 25.12.2026: одна картинка на повідомлення: сервер приймає повідомлення раз на 3 с, а чотири скріни підряд це вже спам
        /** 22.12.2026: «Шукають компанію: N» над чатом, коли колонці праворуч немає місця. */
        final ChatSide.Bar lfg = new ChatSide.Bar();
        final JPanel north = new JPanel(new BorderLayout());
        /*
         * 23.12.2026 (гаммер: «чат та список онлайн довго прогружається, і це прям сильно видно. Додай туди по 3 крапки»):
         * закріплене, «Шукаю гравців» і самі повідомлення з'являлись кожне окремо і зсували одне одного. Тепер усе разом
         * за трьома крапками, доки не прийде чат, картки і голови скінів, які видно.
         */
        private final JPanel area = new JPanel(new BorderLayout());
        final DotsGate gate = new DotsGate(area);
        private final JTextArea input = box.area;

        { // 21.12.2026: чернетка загального чату живе і після закриття лаунчера
            ChatPics.keepDraft(input, "chat");
        }
        private final DockUi.Round send = new DockUi.Round(new FunIcon(FunIcon.Kind.SEND, 20), 38, LookTheme.palette().accent, tr("community.send"), null, this::doSend);
        private final JButton login = new JButton(tr("community.loginToWrite"));
        private final JLabel status = new JLabel(" ");
        private final JPanel bottom = new JPanel(new BorderLayout(6, 4));
        private long shownLast = -1, shownFirst = 0;
        /** Готові рядки за id: незмінене повідомлення не будується наново (19.12.2026, плавність). */
        private java.util.Map<Long, MsgRow> rowCache = new java.util.HashMap<Long, MsgRow>();
        private int shownCount = -1, shownVersion = -1;
        /** Під яку ширину панелі збудовано рядки. */
        private int builtW;

        /** Панель стала іншої ширини: бульбашки і закріплене під неї. */
        void rewidth() {
            if (builtW == panel.chatW()) return;
            shownVersion = -1;
            pinShown = null;
            refresh();
        }
        private Boolean wasLogged;
        // 18.12.2026: відповідь з цитатою (смужка над полем вводу), закріплене згори, історія при прокрутці вгору
        private Community.Message replyTo;
        private final JPanel replyBar = new DockUi.Box(new BorderLayout(6, 0), DockUi.alpha(Color.WHITE, 18), 14, LookTheme.palette().accentText);
        private final JPanel replyText = new JPanel(new BorderLayout());
        private final JPanel pinBar = new DockUi.Box(new BorderLayout(8, 0), DockUi.alpha(LookTheme.palette().accentText, 34), 14, LookTheme.palette().accentText);
        private final JPanel pinText = new JPanel(new BorderLayout());
        /** Закріплене розгорнуто на весь текст; що саме зараз показано. */
        private boolean pinFull;
        private String pinShown;
        private final JButton unpin = flat(new JButton("×"));
        private JPanel replyWrap;
        private boolean olderBusy;
        private final ChatScroll smart = new ChatScroll(scroll, this::newBelow);
        private final QuickReact quick = new QuickReact(list);
        private int quickAt;

        ChatView() {
            super(new BorderLayout());
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            scroll.setOpaque(false);
            scroll.getViewport().setOpaque(false);
            scroll.setBorder(new EmptyBorder(0, 0, 0, 0)); // 20.12.2026: язичка над панеллю більше немає, смуга прокрутки біля самого краю
            scroll.getVerticalScrollBar().addAdjustmentListener(e -> {
                // старіші повідомлення довантажуються за екран до краю, тож історія гортається без зупинок
                if (e.getValue() != quickAt) quick.off(); // подія приходить і без прокрутки (змінилась висота списку)
                boolean wasEnd = barMax > 0 && quickAt + barVis >= barMax - 40;
                quickAt = e.getValue();
                if (!e.getValueIsAdjusting() && e.getValue() <= 500 && shownLast > 0 && !restorePending && chatOn()) loadOlder();
                JScrollBar b = scroll.getVerticalScrollBar();
                boolean laid = b.getVisibleAmount() != barVis || b.getMaximum() != barMax;
                // 23.12.2026: над чатом розгорнули «Шукаю гравців»: останнє повідомлення, яке було видно, видно і далі
                if (wasEnd && b.getVisibleAmount() < barVis && b.getMaximum() == barMax && !restorePending && shownLast > 0) {
                    holdId = 0;
                    posLow = true;
                }
                barVis = b.getVisibleAmount();
                barMax = b.getMaximum();
                // 21.12.2026: змінилась розкладка (поруч відкрили сторінку гравця, повернулись з повідомлень), а не прокрутка:
                // чат, що стояв унизу, там і лишається
                if (laid && low()) SwingUtilities.invokeLater(this::keepLow);
                else if (!restoring) remember(false);
            });
            smart.onUser(this::userScrolled);
            smart.onDown(this::goDown);
            smart.days(this::topDay);
            smart.keys(input);
            // як у Telegram: Ctrl+стрілка вгору вибирає, на що відповісти, Ctrl+стрілка вниз повертає до новіших
            ChatScroll.bind(input, KeyStroke.getKeyStroke(KeyEvent.VK_UP, InputEvent.CTRL_DOWN_MASK), () -> pickReply(-1));
            ChatScroll.bind(input, KeyStroke.getKeyStroke(KeyEvent.VK_DOWN, InputEvent.CTRL_DOWN_MASK), () -> pickReply(1));
            loadPos();
            // рядки нижче виросли (картка збірки, реакції): тримати верх на місці, доки гравець не прокрутив
            list.addComponentListener(new ComponentAdapter() {
                @Override
                public void componentResized(ComponentEvent e) {
                    if (holdId != 0) SwingUtilities.invokeLater(ChatView.this::hold);
                }
            });
            area.setOpaque(false);
            area.add(smart, BorderLayout.CENTER);
            // закріплене: іконка-шпилька, текст до 3 рядків, у модератора хрестик «Відкріпити»
            pinBar.setBorder(new EmptyBorder(8, 12, 8, 6));
            JLabel pinIcon = FunIcon.label(FunIcon.Kind.PIN, 20);
            pinIcon.setVerticalAlignment(SwingConstants.TOP);
            pinBar.add(pinIcon, BorderLayout.WEST);
            pinText.setOpaque(false);
            pinBar.add(pinText, BorderLayout.CENTER);
            pinBar.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            unpin.setToolTipText(tr("community.pin.remove"));
            unpin.setForeground(p.text3);
            unpin.addActionListener(e -> background(() -> {
                Community.modUnpin();
                return null;
            }, r -> {
            }, CommunityDock::toastError));
            pinBar.add(unpin, BorderLayout.EAST);
            pinBar.setVisible(false);
            north.setOpaque(false);
            north.setBorder(new EmptyBorder(10, 12, 6, 12));
            north.add(pinBar, BorderLayout.CENTER);
            north.add(lfg, BorderLayout.SOUTH);
            area.add(north, BorderLayout.NORTH);
            add(gate, BorderLayout.CENTER);
            gate.hold(() -> (Community.chatLoaded() || Community.chatError() != null) && LfgPanel.ready());
            replyBar.setBorder(new EmptyBorder(5, 12, 5, 2));
            replyText.setOpaque(false);
            replyBar.add(replyText, BorderLayout.CENTER);
            JButton cancelReply = flat(new JButton("×"));
            cancelReply.setToolTipText(tr("community.reply.cancel"));
            cancelReply.addActionListener(e -> {
                if (editing != null) endEdit();
                else setReply(null);
            });
            replyBar.add(cancelReply, BorderLayout.EAST);
            // недописане повідомлення не губиться, навіть коли лаунчер закрито
            input.setText(LauncherPrefs.getString(PREF_DRAFT, ""));
            draftSave.setRepeats(false);
            input.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                @Override
                public void insertUpdate(javax.swing.event.DocumentEvent e) {
                    draftSave.restart();
                }

                @Override
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    draftSave.restart();
                }

                @Override
                public void changedUpdate(javax.swing.event.DocumentEvent e) {
                }
            });
            LookUi.primary(login);
            KidUi.iconButton(login, FunIcon.Kind.UNLOCK);
            login.addActionListener(e -> {
                Runnable r = UiHooks.openAccount;
                if (r != null) r.run();
            });
            status.setForeground(p.text3);
            status.setFont(status.getFont().deriveFont(11.5f));
            JButton rules = flat(new JButton(tr("community.rules")));
            rules.setFont(rules.getFont().deriveFont(11.5f));
            rules.setForeground(p.text2);
            rules.addActionListener(e -> showRules(this));
            JPanel south = new JPanel(new BorderLayout());
            south.setOpaque(false);
            south.setBorder(new EmptyBorder(6, 12, 8, 12));
            JPanel line = new JPanel(new BorderLayout());
            line.setOpaque(false);
            line.add(status, BorderLayout.CENTER);
            line.add(rules, BorderLayout.EAST);
            JPanel replyWrap = new JPanel(new BorderLayout());
            replyWrap.setOpaque(false);
            replyWrap.setBorder(new EmptyBorder(0, 0, 6, 0));
            replyWrap.add(replyBar, BorderLayout.CENTER);
            replyWrap.setVisible(false);
            this.replyWrap = replyWrap;
            south.add(replyWrap, BorderLayout.NORTH);
            south.add(bottom, BorderLayout.CENTER);
            south.add(line, BorderLayout.SOUTH);
            input.addKeyListener(new KeyAdapter() {
                @Override
                public void keyPressed(KeyEvent e) {
                    if (e.getKeyCode() == KeyEvent.VK_ESCAPE && (editing != null || replyTo != null)) {
                        if (editing != null) endEdit();
                        else setReply(null);
                        e.consume();
                    } else if (e.getKeyCode() == KeyEvent.VK_UP && e.getModifiersEx() == 0 && input.getDocument().getLength() == 0) {
                        editLast(); // як у Telegram: стрілка вгору в порожньому полі редагує останнє своє
                        e.consume();
                    }
                }
            });
            bottom.setOpaque(false);
            add(south, BorderLayout.SOUTH);
            relayoutBottom();
        }

        private void relayoutBottom() {
            boolean logged = ServerAccount.saved() != null;
            if (wasLogged != null && wasLogged == logged) return;
            wasLogged = logged;
            bottom.removeAll();
            if (logged) {
                bottom.add(box.picLine, BorderLayout.NORTH);
                bottom.add(box, BorderLayout.CENTER);
                JPanel low = new JPanel(new BorderLayout()); // поле росте вгору, кнопка лишається внизу
                low.setOpaque(false);
                low.add(send, BorderLayout.SOUTH);
                bottom.add(low, BorderLayout.EAST);
                bottom.setPreferredSize(null);
            } else {
                bottom.add(login, BorderLayout.CENTER);
                bottom.setPreferredSize(new Dimension(10, 38));
            }
            bottom.revalidate();
            bottom.repaint();
        }

        /*
         * 20.12.2026, гаммер: «коли гравець відкриває чат, він має як в телеграмі опинитись на тому місці, де він закінчив».
         * Місце зберігається в налаштуваннях лаунчера (переживає закриття панелі, гру з новим вікном і перезапуск):
         * верхнє видиме повідомлення і його зсув, або «був унизу» і останнє побачене. Був унизу, а з'явились нові:
         * чат відкривається на першому непрочитаному (як у Telegram), якщо всі нові не влазять на екран.
         */
        private static final String PREF_POS = "community.chatPos";
        private boolean posLow = true, restoring, restorePending = true;
        private long posId, posSeen;
        /** Останнє побачене до цього відкриття панелі ({@link #settle}). -1: панель зараз не відкривають. */
        private long seenBefore = -1;
        private int posOff;
        private final Timer posSave = new Timer(1000, e -> savePos());
        /**
         * Після відновлення місце тримається за повідомленням (holdId, зсув holdOff), доки гравець сам не прокрутить:
         * картки збірок і реакції нижче довантажуються і ростуть, і без цього верх з'їжджав (проба 20.12: на 3 повідомлення).
         */
        private long holdId;
        private int holdOff;

        private int barVis, barMax;

        /** Чат стоїть унизу (гравець не прокрутив угору і не читає з першого непрочитаного). */
        private boolean low() {
            return posLow && holdId == 0 && !restorePending && shownLast > 0;
        }

        private void keepLow() {
            if (!low()) return;
            JScrollBar b = scroll.getVerticalScrollBar();
            restoring = true;
            try {
                b.setValue(b.getMaximum());
            } finally {
                restoring = false;
            }
            seen();
        }

        private void hold() {
            if (holdId == 0) return;
            MsgRow r = rowById(holdId);
            if (r == null) {
                holdId = 0;
                return;
            }
            JScrollBar b = scroll.getVerticalScrollBar();
            restoring = true;
            try {
                b.setValue(Math.max(0, r.getY() - holdOff));
            } finally {
                restoring = false;
            }
        }

        /** Гравець прокрутив сам (колесо, смуга, середня кнопка, клавіші): більше не тримати. */
        private void userScrolled() {
            if (shownLast > 0 && scroll.getVerticalScrollBar().getValue() <= 500) loadOlder(); // на самому верху подій смуги вже немає
            if (holdId == 0) return;
            holdId = 0;
            remember(false);
        }

        private void loadPos() {
            posSave.setRepeats(false);
            String[] a = LauncherPrefs.getString(PREF_POS, "").split(":");
            if (a.length != 4) return;
            try {
                posLow = "1".equals(a[0]);
                posSeen = Long.parseLong(a[1]);
                posId = Long.parseLong(a[2]);
                posOff = Integer.parseInt(a[3]);
            } catch (NumberFormatException e) {
                posLow = true;
                posSeen = posId = 0;
                posOff = 0;
            }
        }

        /** 23.12.2026: повідомлення прочитане, коли його видно, а не коли з-за краю виглядає смужка в кілька точок. */
        private boolean inSight(Component row, int bottom) {
            return row.getY() + Math.min(row.getHeight() / 2, 40) < bottom;
        }

        private void savePos() {
            posSave.stop();
            LauncherPrefs.set(PREF_POS, (posLow ? "1" : "0") + ":" + posSeen + ":" + posId + ":" + posOff);
        }

        /** Усе, що вище за нижній край екрана, вже побачено (число на кнопці вниз рахує решту). */
        private void seen() {
            if (!chatOn() || shownLast <= 0 || restorePending || scroll.getViewport().getHeight() <= 0) return;
            int bottom = scroll.getVerticalScrollBar().getValue() + scroll.getVerticalScrollBar().getVisibleAmount();
            long was = posSeen;
            for (Component c : list.getComponents()) if (c instanceof MsgRow && inSight(c, bottom)) posSeen = Math.max(posSeen, ((MsgRow) c).id);
            if (posSeen != was) posSave.restart();
        }

        /** Запам'ятати, що зараз на екрані (лише коли панель відкрита і чат розкладено). */
        private void remember(boolean closing) {
            if ((!chatOn() && !closing) || shownLast <= 0 || restorePending || holdId != 0 || scroll.getViewport().getHeight() <= 0) return;
            JScrollBar b = scroll.getVerticalScrollBar();
            int top = b.getValue(), bottom = top + b.getVisibleAmount();
            posLow = bottom >= b.getMaximum() - 40;
            posId = 0;
            posOff = 0;
            for (Component c : list.getComponents()) {
                if (!(c instanceof MsgRow)) continue;
                MsgRow r = (MsgRow) c;
                if (inSight(r, bottom)) posSeen = Math.max(posSeen, r.id);
                if (!posLow && posId == 0 && r.getY() + r.getHeight() > top) {
                    posId = r.id;
                    posOff = r.getY() - top;
                }
            }
            posSave.restart();
        }

        void leave() {
            remember(true);
            if (posSave.isRunning()) savePos();
            if (draftSave.isRunning()) saveDraft();
            backTo = 0;
        }

        private MsgRow rowById(long id) {
            for (Component c : list.getComponents()) if (c instanceof MsgRow && ((MsgRow) c).id == id) return (MsgRow) c;
            return null;
        }

        /** Поставити чат на збережене місце. Розкладка вже має бути порахована. */
        private void restore() {
            if (shownLast <= 0 || scroll.getViewport().getHeight() <= 0) return;
            JScrollBar b = scroll.getVerticalScrollBar();
            smart.stop();
            restoring = true;
            try {
                int maxTop = Math.max(0, b.getMaximum() - b.getVisibleAmount());
                MsgRow r = posLow || posId <= 0 ? null : rowById(posId);
                holdId = 0;
                if (r != null) {
                    b.setValue(Math.max(0, Math.min(maxTop, r.getY() - posOff)));
                    holdId = r.id;
                    holdOff = posOff;
                } else if (!posLow && posId > 0 && shownFirst > 0 && posId < shownFirst) {
                    b.setValue(0); // старше за завантажене: найстарше, що є (історія довантажиться прокруткою вгору)
                } else {
                    MsgRow unread = null;
                    if (posSeen > 0) {
                        for (Component c : list.getComponents()) {
                            if (c instanceof MsgRow && ((MsgRow) c).id > posSeen) {
                                unread = (MsgRow) c;
                                break;
                            }
                        }
                    }
                    if (unread != null && unread.getY() - 24 < maxTop) {
                        int gap = unread.id == freshId ? 64 : 24; // разом з рядком «Нові повідомлення» над ним
                        b.setValue(Math.max(0, unread.getY() - gap));
                        holdId = unread.id;
                        holdOff = gap;
                    } else {
                        b.setValue(b.getMaximum());
                    }
                }
                restorePending = false;
            } finally {
                restoring = false;
            }
            seen();
            smart.refreshDown();
        }

        private static final String PREF_DRAFT = "community.draft";
        private final Timer draftSave = new Timer(700, e -> saveDraft());

        private void saveDraft() {
            draftSave.stop();
            if (editing == null) LauncherPrefs.set(PREF_DRAFT, input.getText()); // текст правки не чернетка
        }

        /** Перше непрочитане на час відкриття чату: над ним рядок «Нові повідомлення». 0: немає. */
        private long freshId;
        /** Звідки перейшли по цитаті: кнопка вниз спершу повертає туди. */
        private long backTo;
        /** Щойно надіслано своє: наступне оновлення показує низ чату. */
        private boolean toLow;

        private boolean findFresh() {
            long was = freshId;
            freshId = 0;
            if (posSeen > 0) {
                for (Community.Message m : Community.messages()) {
                    if (m.id > posSeen && !m.mine()) {
                        freshId = m.id;
                        break;
                    }
                }
            }
            return was != freshId;
        }

        /** Скільки нових нижче за вже побачене (число на кнопці вниз). */
        private int newBelow() {
            int n = 0;
            for (Community.Message m : Community.messages()) if (m.id > posSeen && !m.mine()) n++;
            return n;
        }

        private void goDown() {
            MsgRow r = backTo > 0 ? rowById(backTo) : null;
            backTo = 0;
            if (r != null && r.getY() > scroll.getVerticalScrollBar().getValue() + scroll.getVerticalScrollBar().getVisibleAmount()) show(r, false);
            else smart.toBottom();
        }

        /** Скільки разів чат вели до якогось повідомлення: відкладене «на низ» після цього вже не діє. */
        private int moved;

        /** Плавно показати повідомлення посередині чату. */
        private void show(MsgRow r, boolean flash) {
            moved++;
            userScrolled();
            smart.glideTo(r.getY() - Math.max(24, (scroll.getViewport().getHeight() - r.getHeight()) / 2));
            if (flash) r.flash();
        }

        /**
         * Одразу поставити повідомлення посередині чату, без їзди: розкладка спершу рахується (щойно довантажені рядки
         * ще без місця), а на наступному кроці EDT місце звіряється ще раз, якщо висоти рядків встигли змінитись.
         */
        private void teleport(final long id) {
            moved++;
            if (!place(id)) return;
            userScrolled();
            MsgRow r = rowById(id);
            if (r != null) r.flash();
            SwingUtilities.invokeLater(() -> place(id));
        }

        private boolean place(long id) {
            scroll.validate();
            MsgRow r = rowById(id);
            if (r == null) return false;
            smart.stop();
            JScrollBar b = scroll.getVerticalScrollBar();
            int v = r.getY() - Math.max(24, (scroll.getViewport().getHeight() - r.getHeight()) / 2);
            b.setValue(Math.max(0, Math.min(b.getMaximum() - b.getVisibleAmount(), v)));
            return true;
        }

        /** Скільки сторінок історії довантажити заради одного повідомлення (більше за все, що чат тримає в пам'яті). */
        private static final int PAGES = 60;

        /** Перехід по цитаті з повідомлення {@code from}; далекий оригінал спершу довантажується. */
        void jump(final long id, final long from) {
            MsgRow r = rowById(id);
            // 21.12.2026 (гаммер: «Клік на закріплене не працює - перше він трохи вище посуне, і тільки другий клік
            // відправляє до закріпленого ... клік по закріпленому має перше прогружати, а потім "телепортувати"»): чат
            // їхав до повідомлення біля верху, там спрацьовувало довантаження старших, вони лягали над ним і зсували його.
            // Тепер повідомлення біля верху (чи ще не завантажене) спершу довантажується з запасом зверху, а потім чат
            // одразу стає на нього, без їзди.
            if (r != null && (r.getY() > scroll.getViewport().getHeight() + 600 || !Community.hasOlder())) {
                backTo = from;
                // 23.12.2026: далеке одразу на місце, як і щойно довантажене: поки чат їхав, рядки над ним ще росли
                if (Math.abs(r.getY() - scroll.getVerticalScrollBar().getValue()) > 2 * scroll.getViewport().getHeight()) teleport(id);
                else show(r, true);
                return;
            }
            if (olderBusy) return;
            olderBusy = true;
            status.setText(tr("community.loading"));
            background(() -> {
                for (int i = 0; i < PAGES; i++) {
                    List<Community.Message> ms = Community.messages();
                    if (!ms.isEmpty() && ms.get(0).id <= id || !Community.hasOlder() || Community.loadOlder() <= 0) break;
                }
                // ще одна сторінка над ним: після переходу чат далеко від верху, і довантаження його не зсуне
                if (Community.hasOlder()) Community.loadOlder();
                return null;
            }, x -> {
                olderBusy = false;
                status.setText(" ");
                refresh();
                if (rowById(id) != null) {
                    backTo = from;
                    teleport(id);
                } else {
                    Toasts.done(FunIcon.Kind.CHAT, tr("community.reply.notLoadedTitle"), tr("community.reply.notLoaded"));
                }
            }, ex -> {
                olderBusy = false;
                status.setText(" ");
                toastError(ex);
            });
        }

        private void pickReply(int dir) {
            List<Community.Message> ms = Community.messages();
            int at = ms.size();
            if (replyTo != null) for (int i = 0; i < ms.size(); i++) if (ms.get(i).id == replyTo.id) at = i;
            at += dir;
            if (at < 0 || ServerAccount.saved() == null) return;
            if (at >= ms.size()) {
                setReply(null);
                return;
            }
            setReply(ms.get(at));
            MsgRow r = rowById(ms.get(at).id);
            if (r == null) return;
            JScrollBar b = scroll.getVerticalScrollBar();
            if (r.getY() < b.getValue() || r.getY() + r.getHeight() > b.getValue() + b.getVisibleAmount()) show(r, true);
            else r.flash();
        }

        /** Дата верхнього видимого повідомлення (null: її рядок і так на екрані вгорі). */
        private String topDay() {
            int top = scroll.getVerticalScrollBar().getValue();
            for (Component c : list.getComponents()) {
                if (c instanceof MsgRow && c.getY() + c.getHeight() > top + 30) return ((MsgRow) c).newDay && c.getY() >= top ? null : ChatScroll.dayName(((MsgRow) c).at);
            }
            return null;
        }

        /** Панель відкрив гравець: курсор одразу в полі вводу. */
        void focusInput() {
            if (input.isShowing()) input.requestFocusInWindow();
        }

        /** Після розкладки закритої панелі: чат одразу на своєму місці, а не стрибком уже на екрані. */
        void settle() {
            // поки панель була закрита, нові прийшли вниз: знайти перше непрочитане, поставити над ним рядок «Нові
            // повідомлення» і стати на місце (і під час запуску, і щоразу, коли панель відкривають)
            // 23.12.2026: за одне відкриття сюди заходять двічі (до розкладки панелі та після неї). Перший раз позначав
            // усе на екрані побаченим, і другий уже не знаходив нового: рядка «Нові повідомлення» не було, а при довгій
            // черзі чат ставав на екран нижче за перше нове. Обидва рази рахуємо від побаченого до відкриття.
            if (seenBefore >= 0) {
                posSeen = seenBefore;
            } else {
                seenBefore = posSeen;
                SwingUtilities.invokeLater(() -> seenBefore = -1);
            }
            restorePending = true;
            shownVersion = -1;
            refresh();
        }

        /** {@code Cosmetics.looks()}, з якими намальовано чат. */
        private int looksWas;

        /** Прийшов переклад або минув час крапок. */
        private final Runnable translated = this::again;

        /** Намалювати рядки ще раз, хоч повідомлення ті самі. */
        void again() {
            shownVersion = -2;
            refreshSoon();
        }

        /**
         * 25.12.2026: чат на переклад не чекає. Чуже іншою мовою стоїть одразу, з крапками замість тексту (не довше
         * 1,5 с), і стає перекладеним. До того одне повідомлення тримало все нове в чаті, разом зі щойно надісланим.
         */
        private void translate(List<Community.Message> ms) {
            List<String> said = new ArrayList<String>();
            for (Community.Message m : ms) {
                if (!m.mine()) said.add(words(m));
                if (m.replyId > 0 && !m.replyGone) said.add(replied(m, ms));
            }
            com.gummer.launcher.look.Say.fetch(said, com.gummer.launcher.manage.DescTranslate.TALK, 1500, translated);
        }

        private boolean preparing;
        private final Timer pause = new Timer(250, e -> {
            ((Timer) e.getSource()).stop();
            refreshSoon();
        });
        /** Скільки нових рядків будується за один такт. */
        private static final int PART = 4;

        /**
         * 27.12.2026: вхід в інший акаунт, старша історія чи перший чат після старту будували до 100 рядків одним шматком
         * (50-117 мс завмирання, навіть коли чат закритий). Тепер потрібні рядки готуються по кілька за такт, а
         * {@link #refresh} ставить уже готові. Хто далі шукає рядок за номером, кличе саме {@code refresh}.
         */
        void refreshSoon() {
            if (preparing) return;
            // найперший чат після старту ще ніхто не бачить: перша розкладка ста рядків (до 170 мс) чекає паузи миші.
            // Відкриють чат раніше, його одразу заповнить settle()
            if (shownLast < 0 && !list.isShowing() && com.gummer.launcher.look.PackPrewarm.idleMs() < 700) {
                if (!pause.isRunning()) pause.restart();
                return;
            }
            List<Community.Message> ms = Community.messages();
            long last = ms.isEmpty() ? 0 : ms.get(ms.size() - 1).id;
            if (ms.size() > PART && !(last == shownLast && ms.size() + (out == null ? 0 : out.items().size()) == shownCount && ver() == shownVersion)) {
                if (builtW == 0) builtW = panel.chatW();
                translate(ms); // крапки замість тексту теж частина вигляду рядка
                final List<Runnable> todo = new ArrayList<Runnable>();
                Community.Message prev = null;
                for (final Community.Message m : ms) {
                    final boolean newDay = newDay(prev, m), more = more(prev, m, newDay);
                    prev = m;
                    MsgRow row = rowCache.get(m.id);
                    if (row == null || !(rowSig(m, more) + newDay).equals(row.sig)) todo.add(() -> rowCache.put(m.id, row(m, more, newDay)));
                }
                if (todo.size() > PART) {
                    preparing = true;
                    part(todo.iterator());
                    return;
                }
            }
            refresh();
        }

        private void part(final java.util.Iterator<Runnable> todo) {
            SwingUtilities.invokeLater(() -> {
                boolean on = false;
                try {
                    for (int i = 0; i < PART && todo.hasNext(); i++) todo.next().run();
                    on = todo.hasNext();
                } finally {
                    preparing = on;
                }
                if (on) part(todo);
                else refresh();
            });
        }

        private boolean newDay(Community.Message prev, Community.Message m) {
            return prev == null || !ChatScroll.sameDay(prev.at, m.at);
        }

        /** Кілька повідомлень підряд від того самого за 5 хвилин: нік і голова лише над першим. */
        private boolean more(Community.Message prev, Community.Message m, boolean newDay) {
            return !newDay && m.id != freshId && prev.nick.equals(m.nick) && prev.discord == m.discord && m.at - prev.at < 300;
        }

        /** Рядок цього повідомлення: готовий, якщо в ньому нічого не змінилось. */
        private MsgRow row(Community.Message m, boolean more, boolean newDay) {
            String sg = rowSig(m, more) + newDay;
            MsgRow row = rowCache.get(m.id);
            if (row != null && sg.equals(row.sig)) return row;
            row = new MsgRow(m, more);
            row.sig = sg;
            row.newDay = newDay;
            return row;
        }

        /** 29.12.2026: мої повідомлення в дорозі, як у Telegram: видно одразу після Enter ({@link Outbox}). */
        private Outbox out;
        private final Runnable outChanged = this::outMoved;
        /** Найновіше ненадіслане, про яке вже сказано під полем (номери від'ємні: новіше менше). */
        private long toldBad;

        private void outMoved() {
            refresh();
            for (Outbox.Item i : out.items()) {
                if (i.failed == null || i.id >= toldBad) continue;
                toldBad = i.id;
                bad(i.failed);
            }
        }
        /** Повідомлення в дорозі, готові до показу, за своїм від'ємним номером. */
        private final java.util.Map<Long, Community.Message> going = new java.util.HashMap<Long, Community.Message>();

        /** Черга мого акаунта (після «Змінити акаунт» уже інша). */
        private Outbox out() {
            if (ServerAccount.saved() == null) return null;
            Outbox o = Outbox.of("chat", i -> Community.send(i.text, i.reply, i.aid));
            if (o != out) {
                if (out != null) out.unlisten(outChanged);
                out = o;
                going.clear();
                o.listen(outChanged);
            }
            return o;
        }

        /** Моє в дорозі після справжніх; те, що вже прийшло справжнім, з черги зникає. */
        private List<Community.Message> waiting(List<Community.Message> ms) {
            Outbox o = out();
            if (o == null || o.items().isEmpty()) return java.util.Collections.emptyList();
            List<Outbox.Real> own = new ArrayList<Outbox.Real>();
            for (int k = ms.size() - 1; k >= 0 && ms.get(k).id > o.since(); k--) if (ms.get(k).mine()) own.add(0, new Outbox.Real(ms.get(k).id, ms.get(k).text, ms.get(k).img));
            o.settle(own, Community.newest());
            List<Community.Message> all = new ArrayList<Community.Message>();
            for (Outbox.Item i : o.items()) {
                Community.Message m = going.get(i.id);
                if (m == null) going.put(i.id, m = new Community.Message(i.id, i.at, i.text, i.reply, i.replyNick, i.replyText));
                all.add(m);
            }
            return all;
        }

        private Outbox.Item going(long id) {
            if (id >= 0 || out == null) return null;
            for (Outbox.Item i : out.items()) if (i.id == id) return i;
            return null;
        }

        private int ver() {
            return (Community.version() * 4096 + (out == null ? 0 : out.version() % 4096)) & 0x7fffffff;
        }

        void refresh() {
            relayoutBottom();
            refreshPin();
            List<Community.Message> real = Community.messages(), mine = waiting(real);
            List<Community.Message> ms = real;
            if (!mine.isEmpty()) (ms = new ArrayList<Community.Message>(real)).addAll(mine);
            long last = real.isEmpty() ? 0 : real.get(real.size() - 1).id;
            long firstId = real.isEmpty() ? 0 : real.get(0).id;
            int ver = ver();
            if (shownVersion == -1 || builtW == 0) builtW = panel.chatW();
            if (last == shownLast && ms.size() == shownCount && ver == shownVersion) {
                // 24.12.2026: увесь чат малювався на кожну відповідь сервера про друзів. Голови скінів, щойно готові,
                // перемальовують себе (AccountUi.Avatar), тут лишаються чужі прикраси: колір ніка, рамка, бульбашка
                if (looksWas != com.gummer.launcher.account.Cosmetics.looks()) list.repaint();
                looksWas = com.gummer.launcher.account.Cosmetics.looks();
                if (restorePending && last > 0 && scroll.getViewport().getHeight() > 0) restore();
                if (!oops.isRunning()) status.setText(Community.chatError() != null ? tr("community.offline") : " ");
                gate.settle();
                return;
            }
            translate(ms);
            JScrollBar bar = scroll.getVerticalScrollBar();
            boolean atBottom = shownLast < 0 || low() || bar.getValue() + bar.getVisibleAmount() >= bar.getMaximum() - 40;
            /*
             * 19.12.2026, тест гаммера (144): «коли ставлю реакцію, нижні повідомлення з'їжджають вниз». 20.12.2026: на місці
             * лишається нижнє видиме повідомлення (видалене: наступне над ним), хай там що змінилось: реакції, історія
             * згори чи нові внизу. Раніше трималась відстань до низу, і кожне нове повідомлення зсувало те, що читають.
             */
            final List<long[]> keep = new ArrayList<long[]>();
            if (!atBottom) {
                int low = bar.getValue() + bar.getVisibleAmount();
                for (Component c : list.getComponents()) {
                    if (c instanceof MsgRow && c.getY() < low && c.getY() + c.getHeight() > bar.getValue()) keep.add(0, new long[]{((MsgRow) c).id, c.getY() + c.getHeight() - low});
                }
            }
            if (restorePending) findFresh();
            shownFirst = firstId;
            shownLast = last;
            shownCount = ms.size();
            shownVersion = ver;
            List<Component> rows = new ArrayList<Component>(ms.size() + 1);
            if (ms.isEmpty()) {
                if (!Community.chatLoaded() && Community.chatError() == null) rows.add(new DockUi.Dots(tr("community.loading")));
                else rows.add(DockUi.empty(FunIcon.Kind.CHAT, tr(Community.chatError() != null ? "community.offline" : "community.empty")));
            } else if (Community.hasOlder()) {
                rows.add(note(tr("community.olderHint")));
            }
            Community.Message prev = null;
            java.util.Map<Long, MsgRow> next = new java.util.HashMap<Long, MsgRow>();
            for (Community.Message m : ms) {
                boolean newDay = newDay(prev, m);
                if (newDay) rows.add(ChatScroll.line(ChatScroll.dayName(m.at), false));
                if (m.id == freshId) rows.add(ChatScroll.line(tr("chat.newMessages"), true));
                MsgRow row = row(m, more(prev, m, newDay), newDay);
                next.put(m.id, row);
                rows.add(row);
                prev = m;
            }
            rowCache = next;
            list.show(rows);
            list.revalidate();
            list.repaint();
            // розкладка одразу, і прокрутка стає на місце до першого малювання (без кадру зі зсунутим чатом). Посеред неї
            // нові рядки ще стоять на y = 0: місце і «побачене» в цю мить не записувати
            boolean quiet = restoring;
            restoring = true;
            try {
                if (scroll.isDisplayable()) scroll.validate();
            } finally {
                restoring = quiet;
            }
            if (restorePending && last > 0 && scroll.getViewport().getHeight() > 0) {
                restore(); // перше заповнення відкритого чату: на збережене місце
            } else if (restorePending) {
                // панель закрита (ще не розкладена): місце поставить settle() при відкритті
            } else if (holdId != 0) {
                hold();
                SwingUtilities.invokeLater(this::hold);
            } else if (atBottom || toLow) {
                bar.setValue(bar.getMaximum());
                final int was = moved;
                SwingUtilities.invokeLater(() -> {
                    if (was == moved) bar.setValue(bar.getMaximum()); // за цю мить чат могли повести до закріпленого
                });
            } else {
                for (long[] k : keep) {
                    MsgRow r = rowById(k[0]);
                    if (r == null) continue;
                    restoring = true;
                    try {
                        bar.setValue(Math.max(0, r.getY() + r.getHeight() - (int) k[1] - bar.getVisibleAmount()));
                    } finally {
                        restoring = false;
                    }
                    remember(false);
                    break;
                }
            }
            toLow = false;
            seen();
            smart.refreshDown();
            gate.settle();
        }

        /*
         * 20.12.2026: довге закріплене займало пів чату, а рядки справа обрізались (html міряє ширину інакше, ніж малює).
         * Тепер як у Telegram: один рядок, клік розгортає весь текст, ще клік згортає.
         */
        private void fillPin(final Community.Pin pin) {
            LookTheme.Palette p = LookTheme.palette();
            pinText.removeAll();
            if (pinFull) {
                pinText.add(DockUi.plain(tr("community.pin.title"), 12.5f, true, p.accentText), BorderLayout.NORTH);
                JPanel full = new JPanel(new FlowLayout(FlowLayout.LEFT, 0, 2));
                full.setOpaque(false);
                full.add(DockUi.text(com.gummer.launcher.look.Say.now(pin.text, com.gummer.launcher.manage.DescTranslate.TALK), UIManager.getFont("Label.font").deriveFont(12.5f), p.text, panel.chatW() - 118));
                pinText.add(full, BorderLayout.CENTER);
            } else {
                pinText.add(DockUi.twoLines(tr("community.pin.title"), BuildShare.plain(com.gummer.launcher.look.Say.now(pin.text, com.gummer.launcher.manage.DescTranslate.TALK)).replace((char) 10, ' '), p.accentText, p.text), BorderLayout.CENTER);
            }
            String tip = tr("community.pin.by", pin.by, time(pin.at));
            MouseAdapter toggle = new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e)) return;
                    jumpToPin(pin);
                }
            };
            for (MouseListener l : pinBar.getMouseListeners()) if (l.getClass() == toggle.getClass()) pinBar.removeMouseListener(l);
            pinBar.addMouseListener(toggle);
            pinBar.setToolTipText(tip);
            click(pinText, toggle, tip);
            pinBar.revalidate();
            pinBar.repaint();
        }

        /*
         * 21.12.2026 (гаммер: «Коли я клацаю на закріплене я хочу до нього перейти в чаті (як в телеграмі)»): клік по
         * закріпленому показує саме це повідомлення в чаті і підсвічує його. Закріплене зберігає лише текст, тому
         * повідомлення шукається за текстом серед написаних не пізніше за закріплення (найновіше з них); далеке
         * довантажується, як перехід по цитаті. Не знайшлось (повідомлення видалили чи закріплено з Discord): як раніше,
         * текст розгортається повністю.
         */
        private void jumpToPin(final Community.Pin pin) {
            Community.Message m = pinned(pin);
            if (m != null) {
                jump(m.id, 0);
                return;
            }
            if (olderBusy || !Community.hasOlder()) {
                pinFull = !pinFull;
                fillPin(pin);
                return;
            }
            olderBusy = true;
            status.setText(tr("community.loading"));
            background(() -> {
                for (int i = 0; i < PAGES && pinned(pin) == null; i++) {
                    if (!Community.hasOlder() || Community.loadOlder() <= 0) break;
                }
                return pinned(pin);
            }, got -> {
                olderBusy = false;
                status.setText(" ");
                refresh();
                if (got != null) {
                    jump(got.id, 0);
                } else {
                    pinFull = !pinFull;
                    fillPin(pin);
                }
            }, ex -> {
                olderBusy = false;
                status.setText(" ");
                pinFull = !pinFull;
                fillPin(pin);
            });
        }

        /** Повідомлення, яке закріпили: той самий текст, написане не пізніше за закріплення, найновіше. */
        private Community.Message pinned(Community.Pin pin) {
            List<Community.Message> ms = Community.messages();
            String want = pin.text.trim();
            for (int i = ms.size() - 1; i >= 0; i--) {
                Community.Message m = ms.get(i);
                if (pin.at > 0 && m.at > pin.at + 60) continue;
                if (BuildShare.plain(m.text).trim().equals(want)) return m;
            }
            return null;
        }

        private void click(Container c, MouseListener l, String tip) {
            for (Component k : c.getComponents()) {
                k.addMouseListener(l);
                k.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                if (k instanceof JComponent) ((JComponent) k).setToolTipText(tip);
                if (k instanceof Container) click((Container) k, l, tip);
            }
        }

        private void refreshPin() {
            Community.Pin pin = Community.pin();
            boolean show = pin != null && !pin.text.isEmpty();
            if (show && !com.gummer.launcher.look.Say.ready(java.util.Collections.singletonList(pin.text), com.gummer.launcher.manage.DescTranslate.TALK, 2500, this::refreshPin)) return;
            if (show) {
                String key = pin.by + '|' + pin.at + '|' + com.gummer.launcher.look.Say.now(pin.text, com.gummer.launcher.manage.DescTranslate.TALK);
                if (!key.equals(pinShown)) {
                    if (pinShown != null) pinFull = false;
                    pinShown = key;
                    fillPin(pin);
                }
                unpin.setVisible(PlayerCard.isMod());
            }
            if (pinBar.isVisible() != show) {
                pinBar.setVisible(show);
                revalidate();
            }
        }

        private void loadOlder() {
            if (olderBusy || !Community.hasOlder()) return;
            olderBusy = true;
            background(Community::loadOlder, n -> olderBusy = false, ex -> olderBusy = false);
        }

        /** 18.12.2026: відповісти на повідомлення (смужка «Відповідь для ...» над полем, Esc чи ✕ скасовує). */
        void setReply(Community.Message m) {
            if (m != null && editing != null) endEdit();
            replyTo = m;
            if (m != null) {
                LookTheme.Palette p = LookTheme.palette();
                replyText.removeAll();
                replyText.add(DockUi.twoLines(tr("community.reply.to", m.nick), ChatPics.said(m).replace((char) 10, ' '), p.accentText, p.text2));
                input.requestFocusInWindow();
            }
            replyWrap.setVisible(m != null);
            revalidate();
            repaint();
        }

        /** Новачка вже привітали: хтось відповів на його повідомлення. */
        boolean greeted(Community.Message m) {
            for (Community.Message x : Community.messages()) if (x.replyId > 0 && x.replyNick.equalsIgnoreCase(m.nick)) return true;
            return false;
        }

        /** Перше повідомлення гравця в чаті: кілька підряд від новачка мають одну позначку. */
        boolean newcomer(Community.Message m) {
            if (!m.fresh) return false;
            for (Community.Message x : Community.messages()) if (x.fresh && x.id < m.id && x.nick.equalsIgnoreCase(m.nick)) return false;
            return true;
        }

        /** Чи можна привітати автора: чуже свіже перше повідомлення, на яке ще ніхто не відповів. */
        boolean canGreet(Community.Message m) {
            return newcomer(m) && !m.mine() && System.currentTimeMillis() / 1000 - m.at < 3 * 3600 && ServerAccount.saved() != null && !greeted(m);
        }

        /**
         * Відповідь на перше повідомлення з готовим початком, далі гравець дописує сам. 22.12.2026 (гаммер: «Кнопки
         * привітати дебільні. Зміни їх якось»): замість окремої кнопки під бульбашкою сама позначка біля ніка.
         */
        JComponent greet(final Community.Message m) {
            JButton b = pill(tr("community.newcomer"), new FunIcon(FunIcon.Kind.HAND, 13), mix(LookTheme.palette().surface2, AccountUi.ONLINE, 0.16f), AccountUi.ONLINE, AccountUi.ONLINE);
            b.setBorder(new EmptyBorder(1, 5, 1, 7));
            b.setFont(b.getFont().deriveFont(10.5f));
            b.getAccessibleContext().setAccessibleName(tr("community.greet"));
            b.setToolTipText(tr("community.newcomerTip"));
            b.addActionListener(e -> {
                setReply(m);
                if (input.getText().trim().isEmpty()) input.setText(tr("community.greetText", m.nick));
            });
            return b;
        }

        /** Вставити «@нік » у поле вводу (згадка). */
        void mention(String nick) {
            String t = input.getText();
            String add = "@" + nick + " ";
            input.setText(t.isEmpty() || t.endsWith(" ") ? t + add : t + " " + add);
            input.requestFocusInWindow();
        }

        // ---- правка свого повідомлення (20.12.2026)
        private Community.Message editing;
        /** Що було недописано до правки. */
        private String beforeEdit = "";

        void startEdit(Community.Message m) {
            if (editing == null) {
                if (draftSave.isRunning()) saveDraft();
                beforeEdit = input.getText();
            }
            setReply(null);
            editing = m;
            LookTheme.Palette p = LookTheme.palette();
            String words = ShareCards.words(m.text);
            replyText.removeAll();
            replyText.add(DockUi.twoLines(tr("community.edit.title"), ChatPics.said(m).replace((char) 10, ' '), p.accentText, p.text2));
            replyWrap.setVisible(true);
            input.setText(words);
            input.setCaretPosition(words.length());
            input.requestFocusInWindow();
            revalidate();
            repaint();
        }

        private void endEdit() {
            if (editing == null) return;
            input.setText(beforeEdit);
            editing = null;
            draftSave.stop();
            beforeEdit = "";
            replyWrap.setVisible(false);
            revalidate();
            repaint();
        }

        private void editLast() {
            List<Community.Message> ms = Community.messages();
            for (int i = ms.size() - 1; i >= 0; i--) {
                if (!ms.get(i).mine()) continue;
                if (canEdit(ms.get(i))) startEdit(ms.get(i));
                return;
            }
        }

        private void saveEdit(String words) {
            final Community.Message m = editing;
            StringBuilder b = new StringBuilder(words);
            java.util.regex.Matcher packs = Community.MARK.matcher(m.text); // картки і наліпки лишаються в повідомленні
            while (packs.find()) b.append(b.length() > 0 ? " " : "").append(packs.group());
            final String text = b.toString();
            if (text.isEmpty() && m.img.isEmpty() || text.equals(m.text)) {
                endEdit();
                return;
            }
            // 29.12.2026: змінене видно одразу; сервер відмовив: у чаті знову старе, а новий текст повертається в поле
            endEdit();
            input.requestFocusInWindow();
            background(() -> {
                Community.edit(m.id, text);
                return null;
            }, r -> {
            }, ex -> {
                sendFailed(ex);
                if (editing != null || !input.getText().isEmpty() || !input.isShowing()) return;
                startEdit(m);
                input.setText(words);
            });
        }

        private void doSend() {
            String t = input.getText().trim();
            if (editing != null) saveEdit(t);
            else sendText(t, true, box.pics.isEmpty() ? null : box.pics.get(0));
        }

        /** fromInput: текст з поля (очистити після); інакше позначка збірки, поле не чіпати. */
        private void sendText(final String text, final boolean fromInput) {
            sendText(text, fromInput, null);
        }

        /**
         * 25.12.2026: {@code pic}: скріншот до повідомлення або null; текст з ним може бути порожній. 29.12.2026 (гаммер:
         * «Після ентер нехай пвд одразу покажеться в чаті, а всі обробки серверні йдуть на фоні»): поле вільне тієї ж миті,
         * решту робить {@link Outbox}.
         */
        private void sendText(final String text, final boolean fromInput, final java.io.File pic) {
            Outbox o = text.isEmpty() && pic == null ? null : out();
            if (o == null) return;
            userScrolled(); // своє повідомлення: чат більше не тримається за місце після відкриття
            Community.Message to = replyTo;
            Outbox.Item i = o.add(text, Community.newest(), pic);
            if (to != null) {
                i.reply = to.id;
                i.replyNick = to.nick;
                i.replyText = ChatPics.said(to);
                setReply(null);
            }
            if (fromInput) {
                input.setText("");
                EmojiText.forget(input);
                saveDraft();
            }
            if (pic != null) box.clearPics();
            // як у Telegram: надіслав, і чат унизу, а рядок «Нові повідомлення» зникає
            backTo = 0;
            toLow = true;
            holdId = 0;
            if (freshId != 0) {
                freshId = 0;
                shownVersion = -1;
            }
            refresh();
            smart.toBottom();
            input.requestFocusInWindow();
        }

        /** Помилка під полем ще видна: стан чату її не затирає. */
        private final Timer oops = new Timer(8000, e -> {
            status.setForeground(LookTheme.palette().text3);
            status.setText(" ");
        });

        private void sendFailed(Throwable ex) {
            bad(errorText(ex));
        }

        private void bad(String why) {
            status.setText("<html>" + esc(why) + "</html>");
            status.setForeground(LookTheme.palette().danger);
            oops.setRepeats(false);
            oops.restart();
        }
    }

    /** Найширша бульбашка: панель без полів, голови і смуги прокрутки; у широкій панелі не на всю ширину, інакше рядок важко читати. */
    private int bubble() {
        return Math.min(560, panel.chatW() - 90); // 22.12.2026: з 82 довга бульбашка вилазила на 7 px під смугу прокрутки
    }

    /** Своє повідомлення, якому ще не минула доба. */
    private static boolean canEdit(Community.Message m) {
        return m.mine() && m.at * 1000 > System.currentTimeMillis() - Community.EDIT_SEC * 1000;
    }

    /**
     * Повідомлення бульбашкою, як у «Повідомленнях» акаунта: чуже ліворуч, своє праворуч зелене; над першим з кількох
     * підряд нік, значки і час. Клік по ніку чи голові: картка (своя: «Мій акаунт»); правий клік: меню.
     */
    /** Усе, від чого залежить вигляд рядка: змінилось щось, рядок будується наново. */
    private String rowSig(Community.Message m, boolean more) {
        StringBuilder b = new StringBuilder();
        b.append(bubble()).append('|').append(m.edited).append('|');
        Outbox.Item going = panel.chat.going(m.id);
        if (going != null) b.append(going.failed).append('|');
        b.append(m.text).append('|').append(m.avatar).append('|').append(m.badges).append('|').append(more).append('|')
                .append(m.replyId).append(m.replyGone).append(m.replyText).append('|').append(m.mine()).append('|');
        b.append(speak(m, words(m))).append('|').append(m.replyId > 0 && !m.replyGone ? quoted(m) + com.gummer.launcher.look.Say.waiting(replied(m, null)) : "").append('|');
        if (!m.mine()) b.append(com.gummer.launcher.look.Say.waiting(words(m))).append(com.gummer.launcher.look.Say.asking(words(m))).append('|');
        // не нік акаунта, а те, що від нього залежить: після «Змінити акаунт» наново будуються кілька рядків, а не весь чат
        b.append(m.mentionsMe()).append('|').append(m.fresh && panel.chat.canGreet(m)).append('|');
        java.util.Map<String, Community.Reaction> rx = m.reactions;
        if (rx != null) for (java.util.Map.Entry<String, Community.Reaction> e : new java.util.TreeMap<String, Community.Reaction>(rx).entrySet()) {
            Community.Reaction r = e.getValue();
            b.append(e.getKey()).append(':').append(r.count).append('/').append(r.fromDiscord).append(r.who).append(r.mine()).append(';');
        }
        return b.toString();
    }

    /** Слова повідомлення без карток; тут же лаунчер дізнається, якою мовою пише автор. */
    private static String words(Community.Message m) {
        String s = ShareCards.words(m.text);
        com.gummer.launcher.manage.DescTranslate.wrote(m.lang, s);
        return s;
    }

    /** 25.12.2026: чужі слова мовою лаунчера, якщо переклад є; свої завжди як написано. */
    private static String speak(Community.Message m, String words) {
        return m.mine() ? words : com.gummer.launcher.look.Say.now(words, com.gummer.launcher.manage.DescTranslate.TALK);
    }

    /**
     * 25.12.2026: довгу цитату сервер обрізає, і її початок перекладався б окремо від самого повідомлення. Доки оригінал є в
     * чаті, береться його переклад. {@code ms}: повідомлення чату або null.
     */
    private static String replied(Community.Message m, List<Community.Message> ms) {
        if (m.replyText.length() >= 120 || m.replyText.indexOf((char) 10) >= 0) {
            for (Community.Message o : ms != null ? ms : Community.messages()) { // копія списку лише для обрізаних
                if (o.id != m.replyId) continue;
                String s = words(o);
                if (!s.isEmpty()) return s;
            }
        }
        return replied(m);
    }

    /** Цитата мовою лаунчера. */
    private static String quoted(Community.Message m) {
        String s = com.gummer.launcher.look.Say.now(replied(m, null), com.gummer.launcher.manage.DescTranslate.TALK).replace((char) 10, ' ');
        return s.length() > 120 ? s.substring(0, 120) : s;
    }

    /** Цитата одним рядком. */
    private static String replied(Community.Message m) {
        String s = BuildShare.plain(m.replyText).replace((char) 10, ' ');
        if (s.trim().isEmpty() && m.replyImg) return tr("friends.msg.pic");
        com.gummer.launcher.manage.DescTranslate.wrote(m.replyLang, s);
        return s;
    }

    private final class MsgRow extends JPanel {
        final long id, at;
        String sig;
        /** Перше повідомлення дня: над ним рядок з датою. */
        boolean newDay;
        private final boolean mention;
        /** Реакції (або null) і те, на чий нижній край вони ліпляться: бульбашка чи картка збірки. Див. {@link ChatRows}. */
        final JComponent sticker;
        final Component face;
        final boolean right;
        private boolean flash;

        /** Підсвітити на мить (перехід з цитати). */
        void flash() {
            flash = true;
            repaint();
            Timer t = new Timer(1200, e -> {
                flash = false;
                repaint();
            });
            t.setRepeats(false);
            t.start();
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (!mention && !flash) return;
            // 18.12.2026: мене згадали чи відповіли мені: тло і смужка кольору акценту. Підсвітка цитати тут же, а не
            // setBackground з напівпрозорим кольором: непрозорий рядок з таким тлом показував сміття з буфера
            // (гаммер: «коли тисну на пвд, яке я реплайнув, стаються дикі глітчі»)
            LookTheme.Palette p = LookTheme.palette();
            Graphics2D g = DockUi.smooth(g0);
            g.setColor(flash ? new Color(255, 214, 0, 70) : DockUi.alpha(p.accentText, 30));
            g.fillRoundRect(5, 0, getWidth() - 10, getHeight(), 14, 14);
            if (mention) {
                g.setColor(p.accentText);
                g.fillRoundRect(5, 4, 3, getHeight() - 8, 3, 3);
            }
            g.dispose();
        }

        final Community.Message msg;

        MsgRow(final Community.Message m, boolean more) {
            msg = m;
            id = m.id;
            at = m.at;
            mention = m.mentionsMe();
            setOpaque(false);
            final boolean mine = m.mine();
            // 19.12.2026 (гаммер: «реакції налазять на нік, час і аватарку»): проміжок сталий і більший за те, що звисає з
            // бульбашки (ChatRows.OVER): наклейка нікого не накриває і, коли її ставлять, ніщо не зсувається
            setLayout(Mig.of("insets " + (more ? 12 : 17) + " 12 2 12, gap 8 0, fillx", mine ? "[0:0:,grow,fill][30!]" : "[30!][0:0:,grow,fill]", "[top]"));
            LookTheme.Palette p = LookTheme.palette();
            String side = mine ? "alignx right" : "alignx left";
            JPanel col = new JPanel(Mig.of("insets 0, wrap 1, gap 0 4, fillx", "[0:0:,grow]", ""));
            col.setOpaque(false);
            JLabel head = new JLabel();
            String headAt = "";
            final JLabel name = DockUi.plain(m.nick, 12.5f, true, m.discord ? DISCORD_TEXT : ProfileBadges.nickColor(m.badges, mine ? p.accentText : p.text));
            if (!more) {
                if (m.discord) {
                    head.setIcon(new DiscordIcon(30));
                } else {
                    AccountUi.Face own = new AccountUi.Face(new AccountUi.Avatar(m.nick, 30, null, false, m.uuid, m.avatar), null);
                    headAt = own.at();
                    head = own;
                    name.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
                }
                // довгий нік (з Discord буває на весь рядок) обрізається сам, а позначка і час лишаються видні
                JPanel top = new JPanel(Mig.of("insets 0, gap 0 0", "", "[center]"));
                top.setOpaque(false);
                top.add(name, "wmin 0");
                name.setToolTipText(m.discord ? esc(m.nick) : null);
                ProfileBadges.addIcons(top, m.badges, 14);
                if (m.discord) {
                    JLabel tag = DockUi.plain(tr("community.fromDiscord"), 10.5f, true, DISCORD_TEXT);
                    tag.setToolTipText(tr("community.fromDiscordTip"));
                    top.add(Box.createHorizontalStrut(6));
                    top.add(tag);
                }
                if (panel.chat.canGreet(m)) { // 22.12.2026 (гаммер вибрав: «Перше повідомлення не без відповіді»)
                    top.add(Box.createHorizontalStrut(6));
                    top.add(panel.chat.greet(m));
                } else if (panel.chat.newcomer(m)) {
                    JLabel tag = DockUi.plain(tr("community.newcomer"), 10.5f, true, AccountUi.ONLINE);
                    top.add(Box.createHorizontalStrut(6));
                    top.add(tag);
                }
                top.add(Box.createHorizontalStrut(7));
                top.add(DockUi.plain(time(m.at), 11f, false, p.text3));
                col.add(top, side + ", wmin 0");
            }
            // 18.12.2026: кольорові емодзі; збірки [gcpack:...] окремими картками під бульбашкою
            String own = words(m), words = speak(m, own);
            // переклад у дорозі: бульбашка вже такого розміру, як з оригіналом і позначкою «переклад»
            boolean asking = !mine && com.gummer.launcher.look.Say.asking(own), wait = asking && com.gummer.launcher.look.Say.waiting(own);
            if (!words.isEmpty() || m.replyId > 0) {
                JPanel bubble = new DockUi.Box(Mig.of("insets 6 11 6 11, wrap 1, gap 0 5", "[grow,fill]", ""), Trinkets.bubble(m.badges, mine ? p.accent : p.surface2), 16, null);
                final boolean white = mine || Trinkets.bubble(m.badges, null) != null; // текст на кольоровому тлі білий
                if (m.replyId > 0) bubble.add(quote(m, white));
                if (!words.isEmpty()) {
                    JComponent t = DockUi.text(words, UIManager.getFont("Label.font").deriveFont(13.5f), white ? Color.WHITE : p.text, bubble() - 22);
                    bubble.add(wait ? new WaitDots(t.getPreferredSize(), white ? Color.WHITE : p.text2, tr("community.loading")) : t, "growx 0");
                }
                boolean auto = !words.equals(own);
                if (m.edited > 0 || auto || asking) {
                    JLabel ed = DockUi.plain((m.edited > 0 ? tr("community.edited") : "") + (m.edited > 0 && auto ? " • " : "") + (auto ? tr("say.mark") : m.edited > 0 ? "" : " "),
                            10f, false, white ? DockUi.alpha(Color.WHITE, 190) : p.text3);
                    if (auto || m.edited > 0) ed.setToolTipText(auto ? tr("say.markTip") : tr("community.editedTip", time(m.edited)));
                    bubble.add(ed, "growx 0, alignx right, gaptop -5");
                }
                bubble.setToolTipText(more ? time(m.at) : null);
                col.add(bubble, side);
            }
            if (!m.img.isEmpty()) col.add(ChatPics.open(m.img, m.imgW, m.imgH), side); // 25.12.2026
            final Outbox.Item going = panel.chat.going(m.id);
            if (going != null && going.pic != null) col.add(ChatPics.local(going.pic, going.picW, going.picH), side);
            for (JComponent card : ShareCards.cards(m.text)) col.add(card, side + ", " + ShareCards.wide(card, Math.min(400, bubble())));
            right = mine;
            face = col.getComponentCount() > 0 ? col.getComponent(col.getComponentCount() - 1) : col;
            sticker = going != null ? Outbox.mark(going) : reactions(m); // годинник там, де згодом реакції: рядок від нього не росте
            if (mine) {
                add(col);
                add(head, headAt);
            } else {
                add(head, headAt);
                add(col);
            }
            final JLabel headFace = head;
            if (going != null) { // ще в дорозі: ні реакцій, ні відповіді, лише своє меню
                panel.chat.out.hook(going, col);
                panel.chat.out.hook(going, sticker);
                return;
            }
            hook(this, new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    panel.chat.quick.over(MsgRow.this);
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    panel.chat.quick.over(MsgRow.this);
                }

                @Override
                public void mousePressed(MouseEvent e) {
                    downAt = e.getLocationOnScreen();
                    if (e.isPopupTrigger()) menu(e);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (e.isPopupTrigger()) {
                        menu(e);
                    } else if (!SwingUtilities.isLeftMouseButton(e)) {
                        return;
                    } else if (e.getSource() != name && e.getSource() != headFace) {
                        clicked(e);
                    } else if (!m.discord) {
                        PlayerCard.open(frame, m.nick);
                    }
                }

                // 19.12.2026 (гаммер: «зроби реплай на подвійний клік»): подвійний клік по повідомленню (не по ніку і голові,
                // там картка гравця) відповідає на нього, як «Відповісти» в меню; без акаунта писати не можна, тож нічого
                // 21.12.2026 (гаммер: «коли я хочу подвійним кліком реплайнути, хуйня на секунду пробує виділити
                // повідомлення. Подвійний клік по тексту - виділити. Подвійний клік поза текстом на повідомленні або трішки
                // поряд - реплай»): по самих літерах подвійний клік виділяє слово, а будь-де ще в рядку (поля бульбашки, кінець
                // рядка, місце поряд) відповідає. Текст там слово й не виділяє (Selections.offText)
                // 22.12.2026 (гаммер: «Дуже важко реплаяти на повідомлення в чаті. Дуже швидко ловиться "копіювати виділити
                // текст"»): вільного місця навколо літер у бульбашці майже немає, тож подвійний клік відповідає і по самих
                // літерах; виділяють протягуванням. Рахується за відпусканнями, а не за mouseClicked: коли рука між
                // натисканням і відпусканням здригнеться на кілька пікселів, система кліка не зараховує
                // 22.12.2026, пізніше (гаммер: «а можна виділення подвійним кліком але коли чітко на тексті?»): рівно по літері
                // виділяє слово, на волосину поряд уже відповідає
                private long upAt;
                private Point downAt, up;

                private void clicked(MouseEvent e) {
                    Point p = e.getLocationOnScreen();
                    boolean still = downAt != null && downAt.distance(p) <= (Selections.dragged() ? Selections.SHAKE : 3 * Selections.SHAKE);
                    boolean twice = still && up != null && e.getWhen() - upAt < 500 && up.distance(p) <= 2 * Selections.SHAKE;
                    up = still && !twice ? p : null;
                    upAt = e.getWhen();
                    if (!twice) return;
                    Point at = new Point(e.getX() + downAt.x - p.x, e.getY() + downAt.y - p.y); // де натиснули: рука могла здригнутись
                    if (e.getSource() instanceof javax.swing.text.JTextComponent && Selections.onText((javax.swing.text.JTextComponent) e.getSource(), at)) {
                        Selections.word((javax.swing.text.JTextComponent) e.getSource(), at);
                    } else if (ServerAccount.saved() != null) {
                        panel.chat.setReply(m);
                    }
                }

                private void menu(MouseEvent e) {
                    panel.chat.quick.off();
                    DockUi.showInside(messageMenu(m), e.getComponent(), e.getX(), e.getY());
                }
            });
        }

        /** Слухач миші на весь рядок, крім кнопок (реакції, «Встановити»). */
        private void hook(Component c, MouseAdapter ma) {
            if (c instanceof AbstractButton) return;
            c.addMouseListener(ma);
            c.addMouseMotionListener(ma);
            if (c instanceof Container) for (Component k : ((Container) c).getComponents()) hook(k, ma);
        }

        /** Чи точка екрана над самим повідомленням: нік, бульбашка, картки збірок. Рядок іде на всю ширину чату, решта в ньому порожня. */
        boolean over(Point screen) {
            Container col = face.getParent();
            if (col == null || col == this || !col.isShowing()) return false;
            Rectangle r = null;
            for (Component c : col.getComponents()) r = r == null ? c.getBounds() : r.union(c.getBounds());
            r.grow(8, 6);
            Point p = new Point(screen);
            SwingUtilities.convertPointFromScreen(p, col);
            return r.contains(p);
        }
    }

    /**
     * 21.12.2026 (гаммер: «коли я наводжусь на пвд в чаті я хочу щоб мені як в тг - запропонувало обрати реакцію»): над
     * повідомленням, де стоїть миша, на куті бульбашки кнопка з реакцією; навести на неї, і вона розгортається в усі
     * реакції. Лежить поверх рядків ({@link ChatRows#top}), місця не займає і нічого не зсуває.
     *
     * <p>22.12.2026 (гаммер: «Дуже важко реплаяти на повідомлення в чаті»): поруч з реакцією, ближче до бульбашки, стрілка
     * «Відповісти». Вона стоїть на місці, коли реакції розгортаються.</p>
     */
    private final class QuickReact extends JComponent {
        /** 29.12.2026 (гаммер: «вікно вибору реакцій треба зробити вдвічі меншим, як в телеграмі»): було 138x34, стало 94x24. */
        private static final int CELL = 22, H = 24, SMALL_W = 48, SMALL_H = 24, REPLY = 24;
        /**
         * 21.12.2026 (гаммер: «зроби зону вибору емодзі більшою ("допомога попадання")»): навколо кнопки невидимий запас,
         * що теж ловить мишу. Миша поряд з кнопкою вже розгортає її, а клік поряд з крайньою реакцією влучає в неї.
         */
        private static final int PAD = 10;
        private final ChatRows rows;
        private MsgRow row, next;
        private Community.Message m;
        private boolean wide;
        private int hot = -1;
        /**
         * 29.12.2026 (гаммер: «В тг меню для вибору реакції на пвд відкривається десь за пів секунди ... зроби в нас так»): як у
         * Telegram Desktop ({@code kButtonShowDelay} = 300, {@code Manager::updateButton}): 300 мс від останнього руху миші над
         * повідомленням, кожен рух починає відлік наново. Було 110 мс від наведення.
         */
        private final Timer wait = new Timer(300, e -> open());
        private Point stop;
        /** Чи миша ще над повідомленням чи кнопкою: події виходу приходять і від тексту всередині бульбашки. */
        private final Timer watch = new Timer(40, e -> watch());
        /**
         * 21.12.2026 (гаммер: «Реакції при наведенні є, але я не встигаю до них довести курсор як вони зникають»): дорогою до
         * кнопки миша сходить з бульбашки або йде через сусіднє повідомлення. Поки вона наближається до кнопки, і ще
         * {@link #KEEP} мс після того, кнопка залишається, а сусіднє повідомлення її не перебирає. Коли миша вже була на
         * кнопці і пішла геть, чекати нема чого: {@link #LEFT} мс.
         *
         * <p>22.12.2026 (гаммер: «дуже довго залишається "поставити реакцію" при наведенні»): миша пішла не до кнопки,
         * кнопки немає за {@link #KEEP} мс (було 700), а дорогою до неї тримається щонайбільше {@link #ROAD} мс.</p>
         *
         * <p>29.12.2026 (гаммер: «вікно вибору реакцій дивне, зникає невчасно»): як у Telegram Desktop. Доки миша над
         * повідомленням, кнопка нікуди не зникає (раніше ховалась за 1,8 с нерухомої миші, просто під час читання).
         * Розгорнуті реакції згортаються назад, щойно миша зійшла з них на повідомлення, а не висять поверх тексту. Поява і
         * розгортання плавні: {@link #SHOW} і {@link #GROW} мс.</p>
         */
        private static final int KEEP = 300, ROAD = 900, YIELD = 250, LEFT = 300, FOLD = 250, SHOW = 120, GROW = 150;
        private long nearAt, closerAt, onAt;
        private double far;

        QuickReact(ChatRows rows) {
            this.rows = rows;
            rows.shown = this::keep;
            wait.setRepeats(false);
            setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter ma = new MouseAdapter() {
                @Override
                public void mouseEntered(MouseEvent e) {
                    come(e.getX());
                }

                @Override
                public void mouseMoved(MouseEvent e) {
                    come(e.getX());
                }

                @Override
                public void mouseExited(MouseEvent e) {
                    point(NONE);
                }

                /** Реакції розгортаються, коли миша дійшла до них, а не до стрілки «Відповісти». */
                private void come(int x) {
                    if (!wide && at(x) != ANSWER) {
                        int from = getX();
                        wide(true);
                        x += from - getX(); // кнопка могла рости ліворуч
                    }
                    point(x);
                }

                @Override
                public void mouseReleased(MouseEvent e) {
                    if (!SwingUtilities.isLeftMouseButton(e) || !contains(e.getPoint()) || m == null) return;
                    int i = at(e.getX());
                    if (i == ANSWER) {
                        Community.Message to = m;
                        off();
                        panel.chat.setReply(to);
                        return;
                    }
                    if (i < 0 || !wide) return;
                    String k = Community.REACTIONS[i];
                    boolean mine = mine(k);
                    Community.Message to = m;
                    off();
                    react(to, k, !mine);
                }
            };
            addMouseListener(ma);
            addMouseMotionListener(ma);
        }

        private static final int NONE = -1, ANSWER = -2;

        /** Реакція під мишею, {@link #ANSWER} чи {@link #NONE}. Стрілка з боку бульбашки, запас навколо належить крайнім. */
        private int at(int x) {
            if (x < 0 || x >= getWidth()) return NONE;
            boolean right = row != null && row.right;
            if (right ? x >= getWidth() - PAD - REPLY : x < PAD + REPLY) return ANSWER;
            return Math.max(0, Math.min(Community.REACTIONS.length - 1, (x - PAD - (right ? 4 : REPLY)) / CELL));
        }

        private void point(int x) {
            int i = x < 0 ? NONE : at(x);
            if (i == hot) return;
            hot = i;
            setToolTipText(i == ANSWER ? tr("community.menu.reply") : null);
            repaint();
        }

        private boolean mine(String k) {
            Community.Reaction r = m.reactions == null ? null : m.reactions.get(k);
            return r != null && r.mine();
        }

        /** Відстань від миші до кнопки. */
        private double distance() {
            PointerInfo pi = MouseInfo.getPointerInfo();
            if (pi == null || !isShowing()) return Double.MAX_VALUE;
            Point p = pi.getLocation();
            SwingUtilities.convertPointFromScreen(p, this);
            return Math.hypot(Math.max(0, Math.max(-p.x, p.x - getWidth())), Math.max(0, Math.max(-p.y, p.y - getHeight())));
        }

        private void watch() {
            long now = System.currentTimeMillis();
            double d = distance();
            if (d < far - 0.5) closerAt = now;
            far = d;
            if (near()) nearAt = now;
            if (under(this, 0)) onAt = now;
            boolean gone = wide ? now - nearAt > LEFT : now - Math.max(nearAt, closerAt) > KEEP || now - nearAt > ROAD;
            if (gone) off();
            else if (wide && now - onAt > FOLD) wide(false);
        }

        // ---- плавність: кнопка проявляється, реакції виїжджають з неї
        private long shownAt, turnedAt;
        private final Timer move = new Timer(15, e -> step());

        private void wide(boolean on) {
            if (wide == on) return;
            wide = on;
            hot = NONE;
            turnedAt = System.nanoTime();
            onAt = System.currentTimeMillis();
            place();
            move.start();
        }

        private float part(long from, int ms) {
            float t = Math.max(0, Math.min(1, (System.nanoTime() - from) / 1000000f / ms));
            return 1 - (1 - t) * (1 - t);
        }

        /** Перемальовується лише сама кнопка. */
        private void step() {
            if (part(shownAt, SHOW) >= 1 && part(turnedAt, GROW) >= 1) move.stop();
            repaint();
        }

        /** Миша рухається в рядку {@code r}: показати кнопку, якщо вона над самим повідомленням. */
        void over(MsgRow r) {
            Point at = mouse();
            if (at == null || !r.over(at)) {
                if (next == r) forget();
                return;
            }
            if (r == row) {
                forget();
                return;
            }
            if (r == next && at.equals(stop) || ServerAccount.saved() == null) return; // реагувати може лише гравець з акаунтом
            next = r;
            stop = at;
            wait.restart();
        }

        private void forget() {
            next = null;
            wait.stop();
        }

        private void open() {
            MsgRow to = next;
            Point at = mouse();
            if (to == null || at == null || to.getParent() != rows || !to.over(at) || moving || menuOpen()) {
                next = null;
                return;
            }
            if (row != null && (under(this, 8) || System.currentTimeMillis() - closerAt < YIELD)) { // мишу ведуть до кнопки попереднього
                wait.restart();
                return;
            }
            off();
            row = to;
            m = to.msg;
            rows.top(this);
            place();
            far = distance();
            nearAt = System.currentTimeMillis();
            closerAt = 0;
            shownAt = System.nanoTime();
            turnedAt = 0;
            move.start();
            watch.start();
        }

        /**
         * 21.12.2026 (гаммер: «можливість поставити реакцію на то саме пвд не зявляється, лише на інше»): список перебудовано
         * (нове повідомлення, чиясь реакція), і кнопку з нього знято. Повернути її на те саме повідомлення, а якщо його вже
         * немає, забути: інакше вона вважала б себе показаною, і наведення на нього нічого не робило б.
         */
        private void keep() {
            if (row == null) return;
            MsgRow same = null;
            for (Component c : rows.getComponents()) if (c instanceof MsgRow && ((MsgRow) c).id == row.id) same = (MsgRow) c;
            if (same == null) {
                off();
                return;
            }
            row = same;
            m = same.msg;
            rows.top(this);
            SwingUtilities.invokeLater(this::place); // місце рядків відоме після розкладки
        }

        private boolean menuOpen() {
            return MenuSelectionManager.defaultManager().getSelectedPath().length > 0;
        }

        /** Сховати (прокрутка, меню, миша пішла). */
        void off() {
            forget();
            if (row == null) return;
            watch.stop();
            move.stop();
            row = null;
            m = null;
            wide = false;
            hot = -1;
            rows.top(null);
        }

        /** На нижньому куті бульбашки; де вже висять реакції, поруч з ними. */
        private void place() {
            if (row == null || row.getParent() != rows) return;
            Rectangle at = SwingUtilities.convertRectangle(row.face.getParent(), row.face.getBounds(), rows);
            int w = wide ? REPLY + CELL * Community.REACTIONS.length + 4 : SMALL_W, h = wide ? H : SMALL_H;
            int edge = row.right ? at.x + 14 : at.x + at.width - 14; // край, від якого кнопка росте назовні
            int mid = at.y + at.height - 3;
            if (row.sticker != null) {
                Rectangle s = row.sticker.getBounds();
                edge = row.right ? s.x - 4 : s.x + s.width + 4;
                mid = s.y + s.height / 2;
            }
            int x = row.right ? edge - w : edge;
            x = Math.max(4, Math.min(x, rows.getWidth() - w - 4));
            int y = Math.max(0, Math.min(mid - h / 2, rows.getHeight() - h));
            setBounds(x - PAD, y - PAD, w + 2 * PAD, h + 2 * PAD);
            repaint();
        }

        private boolean near() {
            Point at = mouse();
            return row != null && at != null && row.getParent() == rows && (row.over(at) || under(this, 8));
        }

        /** Де миша на екрані (null: не видно, наприклад екран заблоковано). */
        private Point mouse() {
            PointerInfo pi = MouseInfo.getPointerInfo();
            return pi == null ? null : pi.getLocation();
        }

        private boolean under(Component c, int grow) {
            PointerInfo pi = MouseInfo.getPointerInfo();
            if (pi == null || !c.isShowing()) return false;
            Point p = pi.getLocation();
            SwingUtilities.convertPointFromScreen(p, c);
            Rectangle r = new Rectangle(0, 0, c.getWidth(), c.getHeight());
            r.grow(grow, grow);
            return r.contains(p);
        }

        @Override
        protected void paintComponent(Graphics g0) {
            if (m == null) return;
            Graphics2D g = DockUi.smooth(g0);
            float seen = part(shownAt, SHOW), grow = wide && turnedAt != 0 ? part(turnedAt, GROW) : 1;
            if (seen < 1) g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, seen));
            g.translate(PAD, PAD); // запас навколо не малюється
            int w = getWidth() - 2 * PAD, h = getHeight() - 2 * PAD;
            if (grow < 1) { // росте від краю бульбашки, реакції відкриваються одна за одною
                int full = w;
                w = Math.round(SMALL_W + (full - SMALL_W) * grow);
                if (row != null && row.right) g.translate(full - w, 0);
            }
            LookTheme.Palette p = LookTheme.palette();
            Color base = new Color(p.surface3.getRGB());
            com.gummer.launcher.look.Edge.pill(g, 0, 0, w, h, h, base, mix(base, Color.WHITE, 0.22f));
            boolean right = row != null && row.right;
            if (hot == ANSWER) {
                g.setColor(DockUi.alpha(p.accentText, 70));
                g.fillRoundRect(right ? w - REPLY : 2, 2, REPLY - 2, h - 4, h - 4, h - 4);
            }
            Icon back = new FunIcon(FunIcon.Kind.REPLY, hot == ANSWER ? 15 : 13);
            back.paintIcon(this, g, (right ? w - REPLY - 1 : 1) + (REPLY - back.getIconWidth()) / 2, (h - back.getIconHeight()) / 2);
            if (!wide) {
                Icon i = Emoji.icon(rxEmoji(Community.REACTIONS[0]), 14);
                g.setComposite(AlphaComposite.getInstance(AlphaComposite.SRC_OVER, 0.85f * seen));
                i.paintIcon(this, g, (right ? 1 : REPLY - 1) + (w - REPLY - i.getIconWidth()) / 2, (h - i.getIconHeight()) / 2);
            } else {
                for (int k = 0; k < Community.REACTIONS.length; k++) {
                    int x = right ? w - REPLY - (Community.REACTIONS.length - k) * CELL : REPLY + k * CELL;
                    if (x < 0 || x + CELL > w) continue; // ще не розгорнулось сюди
                    if (mine(Community.REACTIONS[k])) {
                        g.setColor(DockUi.alpha(p.accentText, 80));
                        g.fillOval(x + 1, (h - CELL) / 2 + 1, CELL - 2, CELL - 2);
                    }
                    Icon i = Emoji.icon(rxEmoji(Community.REACTIONS[k]), hot == k ? 18 : 15);
                    i.paintIcon(this, g, x + (CELL - i.getIconWidth()) / 2, (h - i.getIconHeight()) / 2);
                }
            }
            g.dispose();
        }
    }

    /** Колір a з домішкою частки {@code t} кольору b (тло смужок закріпленого і відповіді). */
    static Color mix(Color a, Color b, float t) {
        return new Color(Math.round(a.getRed() + (b.getRed() - a.getRed()) * t), Math.round(a.getGreen() + (b.getGreen() - a.getGreen()) * t),
                Math.round(a.getBlue() + (b.getBlue() - a.getBlue()) * t));
    }

    /** 18.12.2026: емодзі реакції за ключем сервера. */
    static String rxEmoji(String key) {
        return "up".equals(key) ? "thumbsup" : "heart".equals(key) ? "heart" : "joy";
    }

    /** Цитата в бульбашці відповіді: нік і початок тексту; клік прокручує до оригіналу, якщо він у чаті. */
    private JComponent quote(final Community.Message m, boolean mine) {
        LookTheme.Palette p = LookTheme.palette();
        Color main = mine ? Color.WHITE : p.accentText;
        JPanel q = new DockUi.Box(new BorderLayout(), mine ? new Color(0, 0, 0, 45) : DockUi.alpha(Color.WHITE, 16), 10, main);
        q.setBorder(new EmptyBorder(3, 10, 4, m.replyGone ? 8 : 0));
        String text = m.replyGone ? tr("community.reply.gone") : quoted(m);
        JComponent t = m.replyGone ? DockUi.plain(text, 11.5f, false, mine ? DockUi.alpha(Color.WHITE, 200) : p.text3)
                : DockUi.twoLines(m.replyNick, text, main, mine ? DockUi.alpha(Color.WHITE, 210) : p.text2);
        q.add(t);
        Dimension d = q.getPreferredSize();
        if (!m.replyGone && com.gummer.launcher.look.Say.waiting(replied(m, null))) { // місце за оригіналом, а замість слів крапки
            q.remove(t);
            q.add(t = DockUi.twoLines(m.replyNick, "...", main, mine ? DockUi.alpha(Color.WHITE, 210) : p.text2));
        }
        q.setPreferredSize(new Dimension(Math.min(d.width + 2, bubble() - 22), d.height));
        q.setMinimumSize(new Dimension(0, d.height));
        if (!m.replyGone) {
            q.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            MouseAdapter jump = new MouseAdapter() {
                @Override
                public void mouseReleased(MouseEvent e) {
                    if (SwingUtilities.isLeftMouseButton(e)) panel.chat.jump(m.replyId, m.id);
                }
            };
            // підказка робить мітки приймачами миші, тож клік слухають і вони
            for (Component c : new Component[]{q, t}) c.addMouseListener(jump);
            for (Component c : t.getComponents()) c.addMouseListener(jump);
            q.setToolTipText(tr("community.reply.jump"));
        }
        return q;
    }

    /**
     * Реакції наклейкою на краю повідомлення: кнопки «👍 2»; моя підсвічена; клік ставить чи знімає (потрібен вхід). Тло
     * непрозоре: наклейка лежить поверх бульбашки.
     */
    /** Маленька кругла кнопка в чаті: реакція чи привітання новачка. */
    private static JButton pill(String text, Icon icon, final Color fill, final Color edge, Color fg) {
        JButton b = new JButton(text, icon) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                // 19.12.2026 (гаммер: «обрізає рамки реакцій»): рамки лише через Edge, див. EdgeRuleTest
                com.gummer.launcher.look.Edge.pill(g, 0, 0, getWidth(), getHeight(), getHeight(), getModel().isRollover() ? mix(fill, edge, 0.25f) : fill, edge);
                g.dispose();
                super.paintComponent(g0);
            }
        };
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.setMargin(new Insets(1, 6, 1, 7));
        b.setBorder(new EmptyBorder(2, 6, 2, 8));
        b.setIconTextGap(4);
        b.setFont(Fonts.derive(b.getFont(), Font.BOLD, 11f));
        b.setForeground(fg);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        return b;
    }

    private JComponent reactions(final Community.Message m) {
        java.util.Map<String, Community.Reaction> rx = m.reactions;
        if (rx == null || rx.isEmpty()) return null;
        LookTheme.Palette p = LookTheme.palette();
        JPanel row = new JPanel(Mig.of("insets 0, gap 4 0", "", ""));
        row.setOpaque(false);
        for (final java.util.Map.Entry<String, Community.Reaction> e : rx.entrySet()) {
            final Community.Reaction r = e.getValue();
            final boolean mine = r.mine();
            Color base = new Color(p.surface3.getRGB());
            JButton b = pill(String.valueOf(r.count), Emoji.icon(rxEmoji(e.getKey()), 14), mine ? mix(base, p.accentText, 0.28f) : base,
                    mine ? p.accentText : mix(base, Color.WHITE, 0.22f), mine ? p.accentText : p.text2);
            StringBuilder who = new StringBuilder();
            for (String w : r.who) who.append(who.length() > 0 ? ", " : "").append(w);
            int rest = r.count - r.fromDiscord - r.who.size();
            if (rest > 0) who.append(' ').append(tr("community.rx.more", rest));
            if (r.fromDiscord > 0) who.append(who.length() > 0 ? "; " : "").append(tr("community.rx.discord", r.fromDiscord));
            b.setToolTipText(who.toString());
            b.addActionListener(ev -> react(m, e.getKey(), !mine));
            row.add(b);
        }
        return row;
    }

    /** Вікно з кнопками: {@code safe} це «Скасувати», на ній фокус, тож Enter, пробіл, Esc і хрестик нічого не видаляють. */
    interface ClearAsk {
        int pick(String text, Object[] buttons, int safe);
    }

    /**
     * 19.12.2026 (гаммер: «кнопка "очистити чат" де модератор обере видалити останні 10 20 50 чи 100»). 26.12.2026
     * (гаммер: «ПОДВІЙНЕ підтвердження. Це аварійна дія, і треба запобігти її "випадковому" застосуванню»): після вибору ще
     * два вікна. В останньому кнопки навпаки, щоб кілька швидких клацань в одне місце не пройшли до кінця.
     * Скільки видалити, 0: скасовано.
     */
    static int clearCount(ClearAsk ask) {
        final int[] counts = {10, 20, 50, 100};
        String cancel = tr("button.cancel");
        int k = ask.pick(tr("community.mod.clearAsk"), new Object[]{"10", "20", "50", "100", cancel}, 4);
        if (k < 0 || k >= counts.length) return 0;
        int n = counts[k];
        if (ask.pick(tr("community.mod.clearSure", n), new Object[]{tr("community.mod.clearYes", n), cancel}, 1) != 0) return 0;
        return ask.pick(tr("community.mod.clearFinal", n), new Object[]{cancel, tr("community.mod.clear")}, 0) == 1 ? n : 0;
    }

    /** Повідомлення зникають в усіх і в Discord. */
    private static void clearChat(Component owner) {
        final int n = clearCount((text, buttons, safe) -> JOptionPane.showOptionDialog(owner, KidUi.dialogText(text, 380), tr("community.mod.clear"),
                JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, buttons, buttons[safe]));
        if (n == 0) return;
        background(() -> Community.modClear(n),
                r -> Toasts.done(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr("community.mod.cleared", r)),
                CommunityDock::toastError);
    }

    private void react(final Community.Message m, final String key, final boolean on) {
        if (ServerAccount.saved() == null) {
            Toasts.done(FunIcon.Kind.SHIELD, tr("community.needLoginTitle"), tr("community.needLogin"), UiHooks.openAccount);
            return;
        }
        background(() -> {
            Community.react(m.id, key, on);
            return null;
        }, r -> {
        }, CommunityDock::toastError);
    }

    private JPopupMenu messageMenu(final Community.Message m) {
        final JPopupMenu menu = DockUi.menu();
        // 18.12.2026: реакції одним рядком згори, далі «Відповісти» і «Згадати»
        if (ServerAccount.saved() != null) {
            menu.add(DockUi.reactionRow(m, menu, k -> {
                Community.Reaction have = m.reactions.get(k);
                react(m, k, have == null || !have.mine());
            }));
            DockUi.separator(menu);
            DockUi.item(menu, FunIcon.Kind.REPLY, tr("community.menu.reply"), () -> panel.chat.setReply(m));
            if (!m.mine()) DockUi.item(menu, FunIcon.Kind.CHAT, tr("community.menu.mention", DockUi.shortNick(m.nick)), () -> panel.chat.mention(m.nick));
        }
        if (!m.discord) {
            DockUi.item(menu, m.mine() ? FunIcon.Kind.HOUSE : FunIcon.Kind.FRIENDS, tr(m.mine() ? "friends.tabAccount" : "community.menu.card"),
                    () -> PlayerCard.open(frame, m.nick));
        }
        final String own = words(m);
        final boolean auto = !m.mine() && com.gummer.launcher.look.Say.translated(own, com.gummer.launcher.manage.DescTranslate.TALK); // копіюється те, що видно
        if (!m.text.trim().isEmpty()) DockUi.item(menu, FunIcon.Kind.COPY, tr("community.menu.copy"), () -> Toolkit.getDefaultToolkit().getSystemClipboard()
                .setContents(new java.awt.datatransfer.StringSelection(auto ? speak(m, own) : BuildShare.plain(m.text)), null));
        if (!m.mine() && com.gummer.launcher.look.Say.has(own, com.gummer.launcher.manage.DescTranslate.TALK)) {
            DockUi.item(menu, FunIcon.Kind.CHAT, tr(auto ? "desc.showOriginal" : "desc.showTranslation"), () -> {
                com.gummer.launcher.look.Say.flip(own);
                panel.chat.again();
            });
        }
        if (ServerAccount.saved() != null && !m.text.trim().isEmpty()) { // 22.12.2026 («Поділитись будь-чим у розмову»)
            DockUi.item(menu, FunIcon.Kind.SEND, tr("community.share.forward"), () -> ShareCards.send(frame, m.nick + ": " + m.text));
        }
        if (m.mine()) {
            if (canEdit(m)) DockUi.item(menu, FunIcon.Kind.PENCIL, tr("community.menu.edit"), () -> panel.chat.startEdit(m));
            // 18.12.2026 (гаммер: «гравець має могти видалити своє повідомлення», лише в загальному чаті)
            DockUi.item(menu, FunIcon.Kind.TRASH, tr("community.menu.delete"), () -> quietly(() -> Community.deleteMine(m.id)));
        } else {
            DockUi.separator(menu);
            DockUi.item(menu, FunIcon.Kind.EYE, tr("community.menu.ignore", DockUi.shortNick(m.nick)), () -> {
                Community.setIgnored(m.ignoreKey(), true);
                Toasts.done(FunIcon.Kind.EYE, tr("community.ignored.title", m.nick), tr("community.ignored.text"));
            });
            DockUi.item(menu, FunIcon.Kind.FLAG, tr("community.menu.report"), () -> reportMessage(frame, m));
        }
        if (PlayerCard.isMod()) {
            DockUi.separator(menu);
            JMenu mod = DockUi.submenu(menu, FunIcon.Kind.SHIELD, tr("community.mod.section"));
            // 19.12.2026 (гаммер: «модератор має могти повністю видалити пвд, так само як гравець може видалити своє»):
            // «Видалити повідомлення» замість «Сховати»: зникає в усіх, і в Discord теж, і коли воно прийшло з Discord
            DockUi.item(mod, FunIcon.Kind.TRASH, tr("community.mod.delete"), () -> quietly(() -> Community.modDelete(m.id)));
            // 18.12.2026: закріпити текст цього повідомлення згори чату в усіх (замінює попереднє закріплене)
            if (!m.text.trim().isEmpty()) DockUi.item(mod, FunIcon.Kind.PIN, tr("community.pin.this"), () -> quietly(() -> Community.modPin(BuildShare.plain(m.text))));
            // 21.12.2026 (гаммер: «можливість мютити на тиждень і назавжди»): мут на годину одним кліком, як і був, а
            // «Покарати…» відкриває вибір мут чи бан на годину, добу, тиждень або назавжди з причиною
            if (!m.discord) {
                DockUi.item(mod, FunIcon.Kind.MIC, tr("community.mod.mute1h", DockUi.shortNick(m.nick)), () -> background(() -> {
                    Community.modMute(m.nick, 60);
                    return null;
                }, r -> Toasts.done(FunIcon.Kind.SHIELD, tr("community.mod.mutedTitle"), tr("community.mod.muted", m.nick)), CommunityDock::toastError));
                ModTools.items(mod, frame, m.nick, null);
            }
            // 19.12.2026: один пункт і вікно з вибором (вкладене підменю в підменю відкривалось ненадійно). 26.12.2026: у самому
            // низу за лінією, а не поруч з «Видалити повідомлення», щоб не влучити випадково
            DockUi.separator(mod.getPopupMenu());
            DockUi.item(mod, FunIcon.Kind.TRASH, tr("community.mod.clearMenu"), () -> clearChat(frame));
        }
        hiddenItems(menu); // 19.12.2026: перелік прихованих у самому низу
        return menu;
    }

    /*
     * 19.12.2026, тест гаммера (121): «От я приховав повідомлення з дискорду. А що далі? Як його назад повернути?».
     * Картки в людей з Discord немає, тож «Показувати знову» лише на картці не вистачало: у меню кожного повідомлення
     * внизу перелік прихованих, клік повертає.
     */
    private static void hiddenItems(JPopupMenu menu) {
        java.util.Set<String> keys = Community.ignored();
        if (keys.isEmpty()) return;
        DockUi.separator(menu);
        JLabel head = new JLabel(tr("community.ignored.list", keys.size()));
        head.setFont(Fonts.derive(head.getFont(), Font.BOLD, 11.5f));
        head.setForeground(LookTheme.palette().text3);
        head.setBorder(new EmptyBorder(4, 14, 2, 14));
        menu.add(head);
        int n = 0;
        for (final String k : keys) {
            if (++n > 8) break;
            boolean ds = k.startsWith(Community.DISCORD_KEY);
            String name = ds ? tr("community.ignored.discord", k.substring(Community.DISCORD_KEY.length())) : k;
            DockUi.item(menu, FunIcon.Kind.EYE, tr("community.ignored.show", name), () -> Community.setIgnored(k, false));
        }
    }

    private interface Action {
        void run() throws Exception;
    }

    /** Дія на сервері без повідомлення про успіх (результат видно в самому чаті). */
    private static void quietly(Action a) {
        background(() -> {
            a.run();
            return null;
        }, r -> {
        }, CommunityDock::toastError);
    }

    // ------------------------------------------------------------------ онлайн

    private final class OnlineView extends JPanel {
        private final DockFlow list = new DockFlow(280, 0, 0); // 20.12.2026: у широкій панелі гравці в кілька стовпців
        private final JCheckBox hide = new JCheckBox(tr("community.hideMe"));
        private Timer timer;
        private boolean busy;
        private List<Community.Player> last;
        /** Що зараз у списку (null: перебудувати). */
        private String shown;
        /**
         * 19.12.2026 (гаммер: «як воно буде коли буде 1000+ гравців онлайн»): рядків у списку не більше стількох, решта
         * додається, коли доскролили майже до кінця. Інакше тисяча рядків будувалась би в потоці вікна раз на 20 с.
         */
        private static final int PAGE = 80;
        private int limit = PAGE;
        /** Скільки гравців усього (більше за показані: доскролити). */
        private int total;
        private java.util.Map<String, Component> rowCache = new java.util.HashMap<String, Component>();
        /** 18.12.2026 (гаммер: «шукати гравців по ніку (навіть офлайн) і додати в друзі»). */
        private final JTextField search = com.gummer.launcher.look.SearchFocus.of(new JTextField());
        private final Timer searchDelay = new Timer(450, e -> runSearch());
        private int searchSeq;

        OnlineView() {
            super(new BorderLayout());
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            JScrollPane sp = new JScrollPane(list, ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED, ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);
            sp.setOpaque(false);
            sp.getViewport().setOpaque(false);
            sp.setBorder(new EmptyBorder(0, 0, 0, 0)); // як у чаті
            sp.getVerticalScrollBar().setUnitIncrement(16);
            ChatScroll.wideBar(sp.getVerticalScrollBar());
            SmoothWheel.attach(sp); // 21.12.2026: онлайн гортався без плавності, по 48 px за поділку
            sp.getViewport().setScrollMode(JViewport.SIMPLE_SCROLL_MODE);
            sp.getVerticalScrollBar().addAdjustmentListener(e -> {
                JScrollBar b = sp.getVerticalScrollBar();
                if (shown == null || limit >= total || b.getValue() == 0 || b.getValue() + b.getVisibleAmount() < b.getMaximum() - 600) return;
                limit += PAGE;
                shown = null;
                SwingUtilities.invokeLater(this::fill);
            });
            add(sp, BorderLayout.CENTER);
            AccountUi.field(search, tr("community.search"));
            search.putClientProperty("FlatLaf.style", "arc: 999; margin: 6,8,6,8");
            search.putClientProperty("JTextField.leadingIcon", new com.formdev.flatlaf.icons.FlatSearchIcon());
            search.putClientProperty("JTextField.showClearButton", Boolean.TRUE);
            ((AbstractDocument) search.getDocument()).setDocumentFilter(new Limit(16));
            searchDelay.setRepeats(false);
            search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
                public void insertUpdate(javax.swing.event.DocumentEvent e) { searchDelay.restart(); }
                // 19.12.2026, тест гаммера (125): «хрестик тисну - зникає не одразу». Коротше 3 літер пошуку немає,
                // список онлайн повертається тієї ж миті, без паузи 450 мс
                public void removeUpdate(javax.swing.event.DocumentEvent e) {
                    if (query().length() < 3) {
                        searchDelay.stop();
                        runSearch();
                    } else searchDelay.restart();
                }
                public void changedUpdate(javax.swing.event.DocumentEvent e) { }
            });
            JPanel top = new JPanel(new BorderLayout());
            top.setOpaque(false);
            top.setBorder(new EmptyBorder(0, 12, 6, 12));
            top.add(search, BorderLayout.CENTER);
            add(top, BorderLayout.NORTH);
            hide.setOpaque(false);
            hide.setForeground(p.text2);
            hide.setFont(hide.getFont().deriveFont(12f));
            hide.setToolTipText(tr("community.hideMeTip"));
            hide.setBorder(new EmptyBorder(4, 12, 8, 10));
            hide.addActionListener(e -> {
                final boolean h = hide.isSelected();
                background(() -> {
                    Community.setHideOnline(h);
                    return null;
                }, r -> load(), ex -> {
                    hide.setSelected(!h);
                    toastError(ex);
                });
            });
            add(hide, BorderLayout.SOUTH);
            list.add(DockFlow.full(new DockUi.Dots(tr("community.loading"))));
            addHierarchyListener(e -> { // поруч з чатом список вмикається разом з ним
                if ((e.getChangeFlags() & HierarchyEvent.SHOWING_CHANGED) != 0 && isShowing() && timer == null) start();
            });
        }

        /** Список уже є (чи мережі немає), і в ньому немає своїх крапок. */
        boolean ready() {
            return (last != null || failed) && !meBusy && !list.gated();
        }

        private boolean failed, meBusy;

        /** 23.12.2026: список, прочитаний ще під заставкою ({@link Community#onlineNow}). */
        void early() {
            if (last != null || Community.onlineNow() == null) return;
            hide.setVisible(ServerAccount.saved() != null);
            last = Community.onlineNow();
            fill();
        }

        void start() {
            hide.setVisible(ServerAccount.saved() != null);
            early();
            if (ServerAccount.saved() != null) {
                meBusy = last == null;
                background(Community::me, me -> {
                    meBusy = false;
                    hide.setSelected(me.hideOnline);
                }, ex -> meBusy = false);
            }
            if (last == null || timer == null && Community.onlineAge() > 10_000) load();
            if (timer == null) {
                timer = new Timer(20000, e -> {
                    if (isShowing()) load();
                });
                timer.start();
            }
        }

        void stop() {
            if (timer != null) timer.stop();
            timer = null;
        }

        private String query() {
            return search.getText().trim();
        }

        private void runSearch() {
            final String q = query();
            final int seq = ++searchSeq;
            if (q.length() < 3) {
                if (shown != null) return; // список онлайн уже на місці
                if (last != null) fill();
                else load();
                return;
            }
            list.removeAll();
            shown = null; // у списку тепер пошук
            if (ServerAccount.saved() == null) {
                list.add(DockFlow.full(note(tr("community.searchLogin"))));
                list.revalidate();
                list.repaint();
                return;
            }
            list.add(DockFlow.full(new DockUi.Dots(tr("community.searching"))));
            list.revalidate();
            list.repaint();
            background(() -> Community.search(q), found -> {
                if (seq != searchSeq) return;
                list.removeAll();
                if (found.isEmpty()) list.add(DockFlow.full(DockUi.empty(FunIcon.Kind.CONFUSED, tr("community.searchNone", q))));
                for (Community.Found f : found) list.add(new FoundRow(f));
                list.revalidate();
                list.repaint();
            }, ex -> {
                if (seq != searchSeq) return;
                list.removeAll();
                list.add(DockFlow.full(note(errorText(ex))));
                list.revalidate();
                list.repaint();
            });
        }

        void load() {
            if (busy) return;
            busy = true;
            background(Community::online, ps -> {
                busy = false;
                last = ps;
                fill();
            }, ex -> {
                busy = false;
                failed = true;
                if (last == null) {
                    list.removeAll();
                    list.add(DockFlow.full(note(tr("community.offline"))));
                    list.revalidate();
                    list.repaint();
                }
            });
        }

        private void fill() {
            if (query().length() >= 3 || last == null) return; // показано пошук
            Friends.State st = Friends.state();
            List<Community.Player> friends = new ArrayList<Community.Player>(), rest = new ArrayList<Community.Player>();
            for (Community.Player pl : last) {
                if (Community.isIgnored(pl.nick)) continue;
                (relation(st, pl.nick) == Rel.FRIEND ? friends : rest).add(pl);
            }
            // 20.12.2026 (гаммер: «Гаммер, потім модератори, потім донатери, потім всі інші»): у кожному розділі
            // (друзі, гравці); сортування стабільне, тож усередині рівня порядок сервера як був
            java.util.Comparator<Community.Player> rank = java.util.Comparator.comparingInt(pl -> rank(pl.badges));
            friends.sort(rank);
            rest.sort(rank);
            Community.Counts c = Community.counts();
            int anon = c == null ? 0 : Math.max(0, c.launcher - last.size());
            // раз на 20 с приходить майже той самий список: однаковий не перебудовувати (блимання, підсвітка під мишею)
            StringBuilder key = new StringBuilder().append(anon).append('|').append(friends.size()).append('|').append(rest.size());
            total = friends.size() + rest.size();
            List<Component> rows = new ArrayList<Component>();
            java.util.Map<String, Component> next = new java.util.HashMap<String, Component>();
            int left = limit;
            for (List<Community.Player> part : java.util.Arrays.asList(friends, rest)) {
                if (part.isEmpty() || left <= 0) continue;
                java.util.Map<FriendsPanel.Group, Integer> groups = new java.util.EnumMap<FriendsPanel.Group, Integer>(FriendsPanel.Group.class);
                if (part == friends) {
                    rows.add(DockFlow.full(DockUi.section(tr("community.openFriends"), friends.size())));
                    for (Community.Player pl : friends) groups.merge(group(st, pl), 1, Integer::sum);
                    // 21.12.2026 (гаммер схвалив: «Згрупувати їх за тим, у що грають ... як групи друзів у Steam»)
                    friends.sort(java.util.Comparator.comparing(pl -> group(st, pl)));
                }
                FriendsPanel.Group at = null;
                if (part == friends) {
                    // заголовок уже є
                } else if (!friends.isEmpty()) rows.add(DockFlow.full(DockUi.section(tr("community.players"), rest.size())));
                for (Community.Player pl : part) {
                    if (left-- <= 0) break;
                    FriendsPanel.Group g = part == friends ? group(st, pl) : null;
                    if (g != at && !(groups.size() == 1 && g == FriendsPanel.Group.LAUNCHER)) { // усі просто в лаунчері: групи зайві
                        rows.add(DockFlow.full(FriendsPanel.groupLine(g, groups.get(g))));
                        key.append('|').append(g).append(groups.get(g));
                    }
                    at = g;
                    String sig = (part == friends ? "+" : "") + pl.nick + '|' + pl.uuid + '|' + pl.avatar + '|' + pl.badges + '|' + statusText(pl);
                    key.append('|').append(sig);
                    Component row = rowCache.get(sig);
                    if (row == null) row = new PlayerRow(pl, part == friends);
                    next.put(sig, row);
                    rows.add(row);
                }
            }
            if (key.toString().equals(shown)) return;
            shown = key.toString();
            rowCache = next;
            if (limit >= total) {
                JLabel a = note(tr("community.anon", anon));
                a.setToolTipText(tr("community.anonTip"));
                rows.add(DockFlow.full(a));
            }
            list.show(rows);
            list.revalidate();
            list.repaint();
        }
    }

    /** Група друга зі списку онлайн: «Хочу грати» і гра з «Друзів» точніші за загальний список. */
    private static FriendsPanel.Group group(Friends.State st, Community.Player pl) {
        Friends.Playing play = pl.playing;
        boolean want = pl.wantUntil * 1000 > System.currentTimeMillis(), world = false;
        if (st != null) for (Friends.Friend f : st.friends) if (f.nick.equalsIgnoreCase(pl.nick)) {
            if (f.playing != null) play = f.playing;
            world = f.world != null;
        }
        return FriendsPanel.Group.of(want, true, play, world);
    }

    /** Місце в списку онлайн за значками: творець, модератор, донатер, решта. */
    static int rank(List<String> badges) {
        if (badges == null) return 3;
        if (badges.contains("creator")) return 0;
        if (badges.contains("mod")) return 1;
        if (badges.contains("donor")) return 2;
        return 3;
    }

    /** Рядок пошуку: голова, нік, онлайн чи ні, «Додати до друзів» (чи стан заявки). Клік по рядку: картка. */
    private final class FoundRow extends JPanel {
        FoundRow(final Community.Found f) {
            super(new BorderLayout());
            setOpaque(false);
            LookTheme.Palette p = LookTheme.palette();
            DockUi.Row row = new DockUi.Row(Mig.of("insets 6 14 6 14, gap 10 0, fillx", "[][0:0:,grow,fill][]", "[]0[]"), () -> PlayerCard.open(frame, f.nick));
            row.add(new JLabel(new AccountUi.Avatar(f.nick, 32, f.online, false, f.uuid, "")), "spany 2");
            JPanel nameRow = new JPanel(new NameFlow());
            nameRow.setOpaque(false);
            nameRow.add(DockUi.plain(f.nick, 13.5f, true, ProfileBadges.nickColor(f.badges, p.text)));
            ProfileBadges.addIcons(nameRow, f.badges, 14); // 19.12.2026: значки і в пошуку
            row.add(nameRow, "wmin 0");
            final Rel rel = relation(Friends.state(), f.nick);
            if (rel == Rel.NONE || rel == Rel.INCOMING) {
                final JButton b = LookUi.primary(new JButton(PlayerCard.friendLabel(rel)));
                b.setFont(b.getFont().deriveFont(11.5f));
                b.setMargin(new Insets(3, 8, 3, 8));
                b.addActionListener(e -> {
                    if (!needLogin()) return;
                    b.setEnabled(false);
                    background(() -> rel == Rel.INCOMING ? Friends.act("answer", "nick", f.nick, "accept", "1") : Friends.act("add", "nick", f.nick),
                            r -> {
                                b.setText(PlayerCard.friendLabel(rel == Rel.INCOMING ? Rel.FRIEND : Rel.SENT));
                                Friends.refreshNow();
                            }, ex -> {
                                b.setEnabled(true);
                                toastError(ex);
                            });
                });
                row.add(b, "spany 2, wrap");
            } else {
                row.add(DockUi.plain(rel == Rel.SELF ? "" : PlayerCard.friendLabel(rel), 11.5f, false, p.text3), "spany 2, wrap");
            }
            row.add(AccountUi.status(f.online ? tr("community.inLauncher") : FriendsPanel.offlineSince(f.lastSeen), f.online), "wmin 0");
            add(row);
        }
    }

    private final class PlayerRow extends JPanel {
        /** @param isFriend друг: поруч ще кнопка «Написати» */
        PlayerRow(final Community.Player pl, boolean isFriend) {
            super(new BorderLayout());
            setOpaque(false);
            // 24.12.2026: модераторам може написати будь-хто, а модератор будь-кому
            ServerAccount.Login me = ServerAccount.saved();
            final boolean friend = isFriend || me != null && !me.nick.equalsIgnoreCase(pl.nick) && MessagesPanel.mayWrite(pl.badges);
            LookTheme.Palette p = LookTheme.palette();
            DockUi.Row row = new DockUi.Row(Mig.of("insets 6 14 6 14, gap 10 0, fillx", "[][0:0:,grow,fill][]", "[]0[]"), () -> PlayerCard.open(frame, pl.nick));
            row.add(new JLabel(new AccountUi.Avatar(pl.nick, 32, null, false, pl.uuid, pl.avatar)), "spany 2");
            JPanel nameRow = new JPanel(new NameFlow());
            nameRow.setOpaque(false);
            nameRow.add(DockUi.plain(pl.nick, 13.5f, true, ProfileBadges.nickColor(pl.badges, p.text)));
            ProfileBadges.addIcons(nameRow, pl.badges, 14);
            row.add(nameRow, friend ? "wmin 0" : "wrap, wmin 0");
            if (friend) row.add(new DockUi.Round(new FunIcon(FunIcon.Kind.CHAT, 17), 28, null, tr("friends.msg.write"), null, () -> openMail(pl.nick)), "spany 2, aligny center, wrap");
            String what = statusText(pl);
            row.add(PeopleView.statusLabel(what, !what.equals(tr("community.inLauncher"))), "wmin 0"); // вужче: без версії, а не «(Neo...»
            add(row);
        }
    }

    // ------------------------------------------------------------------ спільне

    /** Список рядків, що тягнеться по ширині (текст переноситься), а не вшир. */
    /**
     * 19.12.2026, тест гаммера (144, 149): «реакції не мають нічого сунути ... Реакція має просто ліпитись як наклейка».
     * Рядки чату стовпчиком, а реакції ({@link MsgRow#sticker}) окремими дітьми поверх них, на нижньому куті бульбашки: у
     * висоту рядка вони не входять, тож поставлена чи знята реакція не зсуває жодного повідомлення. Чужому повідомленню
     * наклейка на правий кут, своєму на лівий (там кінець останнього рядка тексту рідше).
     */
    private static final class ChatRows extends Rows {
        /** Наскільки наклейка заходить на бульбашку; решта звисає вниз. */
        private static final int OVER = 6, SIDE = 8;
        /** Місце під наклейку останнього повідомлення; є завжди, щоб і вона нічого не зсувала. */
        private static final int FOOT = 12;

        ChatRows() {
            setLayout(new LayoutManager() {
                @Override
                public void addLayoutComponent(String name, Component c) {
                }

                @Override
                public void removeLayoutComponent(Component c) {
                }

                @Override
                public Dimension preferredLayoutSize(Container p) {
                    int w = 0, h = FOOT;
                    for (Component c : p.getComponents()) {
                        if (c == top || stickers.contains(c) || !c.isVisible()) continue;
                        Dimension d = c.getPreferredSize();
                        w = Math.max(w, d.width);
                        h += d.height;
                    }
                    return new Dimension(w, h);
                }

                @Override
                public Dimension minimumLayoutSize(Container p) {
                    return new Dimension(0, 0);
                }

                @Override
                public void layoutContainer(Container p) {
                    int y = 0, w = p.getWidth();
                    for (Component c : p.getComponents()) {
                        if (c == top || stickers.contains(c) || !c.isVisible()) continue;
                        int h = c.getPreferredSize().height;
                        c.setBounds(0, y, Math.min(w, c.getMaximumSize().width), h);
                        y += h;
                    }
                    for (Component c : p.getComponents()) if (c instanceof MsgRow && ((MsgRow) c).sticker != null) stick((MsgRow) c, w);
                }
            });
        }

        private Component top;
        /** Рядки щойно замінено: те, що лежало поверх них ({@link #top}), знято. */
        Runnable shown = () -> {
        };

        /** Компонент поверх усіх рядків (null: прибрати); розкладка його не бачить, місце він ставить собі сам. */
        void top(Component c) {
            if (top == c) return;
            if (top != null) {
                Rectangle was = top.getBounds();
                super.remove(top);
                repaint(was);
            }
            top = c;
            if (c != null) super.add(c, 0);
        }

        private java.util.Set<Component> stickers = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Component, Boolean>());

        private static void stick(MsgRow row, int w) {
            row.validate(); // місце бульбашки в рядку відоме лише після його розкладки
            Rectangle at = SwingUtilities.convertRectangle(row.face.getParent(), row.face.getBounds(), row.getParent());
            Dimension d = row.sticker.getPreferredSize();
            // коротка бульбашка вужча за наклейку: вона звисає вбік, від краю вікна, а не за нього
            int x = row.right ? Math.min(at.x - SIDE, at.x + at.width - 12 - d.width) : Math.max(at.x + at.width + SIDE - d.width, at.x + 12);
            row.sticker.setBounds(Math.max(4, Math.min(x, w - d.width - 4)), at.y + at.height - OVER, d.width, d.height);
        }

        @Override
        void show(List<? extends Component> rows) {
            top(null);
            java.util.Set<Component> now = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Component, Boolean>());
            List<Component> all = new ArrayList<Component>();
            for (Component c : rows) if (c instanceof MsgRow && ((MsgRow) c).sticker != null) all.add(((MsgRow) c).sticker);
            now.addAll(all);
            all.addAll(rows); // перші діти малюються останніми, тобто поверх
            stickers = now;
            super.show(all);
            shown.run();
        }

        /**
         * 20.12.2026: текст нової бульбашки (JTextArea) своїм курсором просив показати себе, і чат стрибав униз до кожного
         * нового повідомлення, хоч гравець читав старе. Чат прокручують лише гравець і {@link ChatScroll}.
         */
        @Override
        public void scrollRectToVisible(Rectangle r) {
        }

        /** Наклейки лежать поверх рядків: перемальовуючи рядок, малювати і їх. */
        @Override
        public boolean isOptimizedDrawingEnabled() {
            return stickers.isEmpty() && top == null;
        }
    }

    static class Rows extends JPanel implements Scrollable {
        Rows() {
            setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
            setOpaque(false);
        }

        @Override
        public Component add(Component c) {
            if (c instanceof JComponent) ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
            return super.add(c);
        }

        /**
         * 19.12.2026: показати саме ці рядки, чіпаючи лише те, що змінилось: рядок, який лишився, тримає пораховану
         * розкладку. Раніше кожне нове повідомлення знімало і ставило назад увесь чат (до 300 рядків).
         */
        void show(List<? extends Component> rows) {
            java.util.Set<Component> keep = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<Component, Boolean>());
            keep.addAll(rows);
            for (int i = getComponentCount() - 1; i >= 0; i--) if (!keep.contains(getComponent(i))) remove(i);
            for (int i = 0; i < rows.size(); i++) {
                Component c = rows.get(i);
                if (i < getComponentCount() && getComponent(i) == c) continue;
                if (c instanceof JComponent) ((JComponent) c).setAlignmentX(LEFT_ALIGNMENT);
                add(c, i);
            }
        }

        @Override
        public Dimension getPreferredScrollableViewportSize() {
            return getPreferredSize();
        }

        @Override
        public int getScrollableUnitIncrement(Rectangle r, int o, int d) {
            return 16;
        }

        @Override
        public int getScrollableBlockIncrement(Rectangle r, int o, int d) {
            return r.height - 32;
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return false;
        }
    }

    enum Rel { NONE, FRIEND, SENT, INCOMING, SELF }

    static Rel relation(Friends.State st, String nick) {
        ServerAccount.Login l = ServerAccount.saved();
        if (l != null && l.nick.equalsIgnoreCase(nick)) return Rel.SELF;
        if (st == null) return Rel.NONE;
        for (Friends.Friend f : st.friends) if (f.nick.equalsIgnoreCase(nick)) return Rel.FRIEND;
        for (Friends.Request r : st.incoming) if (r.nick.equalsIgnoreCase(nick)) return Rel.INCOMING;
        for (Friends.Request r : st.outgoing) if (r.nick.equalsIgnoreCase(nick)) return Rel.SENT;
        return Rel.NONE;
    }

    /** «Грає на Main 1.21», «Хоче грати разом», «У лаунчері». */
    static String statusText(Community.Player pl) {
        // назву своєї збірки сервер віддає всім без неї (гравець погоджувався показувати її лише друзям); другу з «Друзів»
        Friends.Playing play = pl.playing;
        Friends.State st = Friends.state();
        if (st != null) for (Friends.Friend f : st.friends) if (f.nick.equalsIgnoreCase(pl.nick) && f.playing != null) play = f.playing;
        if (play != null && play.own() && play.title.isEmpty()) return tr("community.playingOwn");
        if (play != null) return FriendJoinFlow.playingText(play);
        if (pl.wantUntil * 1000 > System.currentTimeMillis()) return tr("friends.want.badge");
        return tr("community.inLauncher");
    }

    static String time(long at) {
        long ms = at * 1000;
        boolean today = new SimpleDateFormat("yyyyMMdd").format(new Date(ms)).equals(new SimpleDateFormat("yyyyMMdd").format(new Date()));
        return new SimpleDateFormat(today ? "HH:mm" : "dd.MM HH:mm").format(new Date(ms));
    }

    /** 22.12.2026: «5 хв тому», «2 дн. тому», а давніше за тиждень дата: у списках так видно одразу, свіже це чи старе. */
    static String ago(long at) {
        long sec = Math.max(0, System.currentTimeMillis() / 1000 - at);
        if (sec < 7 * 86400) return FriendsPanel.ago(sec);
        boolean year = new SimpleDateFormat("yyyy").format(new Date(at * 1000)).equals(new SimpleDateFormat("yyyy").format(new Date()));
        return new SimpleDateFormat(year ? "dd.MM" : "dd.MM.yyyy").format(new Date(at * 1000));
    }

    /** Напис «5 хв тому» з точним часом у підказці. */
    static JLabel agoLabel(String before, long at, float size) {
        JLabel l = DockUi.plain(before + ago(at), size, false, LookTheme.palette().text3);
        l.setToolTipText(new SimpleDateFormat("dd.MM.yyyy HH:mm").format(new Date(at * 1000)));
        return l;
    }

    static JLabel note(String text) {
        JLabel l = new JLabel("<html>" + esc(text) + "</html>");
        l.setForeground(LookTheme.palette().text3);
        l.setFont(l.getFont().deriveFont(12f));
        l.setBorder(new EmptyBorder(10, 12, 10, 12));
        return l;
    }

    static String esc(String s) {
        return s == null ? "" : s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }

    static String errorText(Throwable ex) {
        if (ex instanceof ServerAccount.AccountException) {
            ServerAccount.AccountException ae = (ServerAccount.AccountException) ex;
            if ("chat_slow".equals(ae.code) && ae.body != null) return tr("community.err.slow", Math.max(1, ae.body.path("wait").asInt(3)));
            if (("chat_muted".equals(ae.code) || "banned".equals(ae.code)) && ae.body != null) {
                // 21.12.2026: мут і бан назавжди (сервер ставить 01.01.2100), бан у спільноті окремим текстом
                long until = ae.body.path("until").asLong(0);
                boolean ban = "banned".equals(ae.code);
                if (ae.body.path("forever").asBoolean(false) || until >= com.gummer.launcher.account.ModPanel.FOREVER_AT) {
                    return tr(ban ? "community.err.bannedForever" : "community.err.mutedForever");
                }
                return tr(ban ? "community.err.banned" : "community.err.muted", new SimpleDateFormat("dd.MM HH:mm").format(new Date(until * 1000)));
            }
            if ("msg_too_long".equals(ae.code)) return tr("community.err.long");
            String s = com.skcraft.launcher.util.SharedLocale.trOr("community.err." + ae.code, null);
            if (s != null) return s;
        }
        return FriendsPanel.errorText(ex);
    }

    /** Текст помилки сервера за її кодом. */
    static String errorCode(String code) {
        String s = com.skcraft.launcher.util.SharedLocale.trOr("community.err." + code, null);
        return s == null ? tr("friends.noNet") : s;
    }

    static void toastError(Throwable ex) {
        Toasts.show(FunIcon.Kind.CONFUSED, tr("notify.failTitle"), errorText(ex), null);
    }

    static void showRules(Component parent) {
        Window owner = SwingUtilities.getWindowAncestor(parent);
        JDialog d = DockUi.dialog(owner, tr("community.rulesTitle"), false);
        JPanel c = DockUi.column(420);
        c.add(DockUi.head(FunIcon.Kind.SHIELD, tr("community.rulesTitle"), null, 420));
        JPanel card = LookUi.card("insets 12 14 12 14, gap 0 7", "[388!]", "");
        // рядки правил окремими полями, а не розміткою: html у Swing міряє ширину інакше, ніж малює, і краї обрізались
        for (String line : tr("community.rulesText").split("<br>")) {
            String one = LookUi.stripHtml(line);
            if (one.isEmpty()) continue;
            boolean point = one.startsWith("- ");
            JTextArea t = DockUi.fixed(KidUi.text(point ? one.substring(2) : one, 13f, false), point ? 358 : 388);
            if (point) {
                JPanel r = new JPanel(Mig.of("insets 0, gap 10 0", "[16!][358!]", "[top]"));
                r.setOpaque(false);
                r.add(FunIcon.label(FunIcon.Kind.CHECK, 16), "gaptop 2");
                r.add(t);
                card.add(r, "wrap");
            } else {
                card.add(t, "wrap");
            }
        }
        c.add(card);
        JButton ok = LookUi.primary(new JButton(tr("serverAccount.close")));
        ok.addActionListener(e -> d.dispose());
        c.add(DockUi.buttons(ok));
        d.getRootPane().setDefaultButton(ok);
        DockUi.show(d, c, owner);
    }

    /** Скарга на повідомлення: причина (вибір і, за бажання, кілька слів). */
    static void reportMessage(Component parent, final Community.Message m) {
        if (!needLogin()) return;
        final String reason = askReason(parent, tr("community.report.titleMsg", m.nick), "«" + ChatPics.said(m) + "»", true);
        if (reason == null) return;
        background(() -> {
            Community.reportMessage(m.id, reason);
            return null;
        }, r -> Toasts.done(FunIcon.Kind.SHIELD, tr("community.report.sentTitle"), tr("community.report.sent")), CommunityDock::toastError);
    }

    /** Причина скарги або null (скасовано). */
    static String askReason(Component parent, String title, String quote) {
        return askReason(parent, title, quote, false);
    }

    /** chat: разом зі скаргою сервер бере останні повідомлення чату (скарга на повідомлення чату чи гравця). */
    static String askReason(Component parent, String title, String quote, boolean chat) {
        Window owner = parent instanceof Window ? (Window) parent : SwingUtilities.getWindowAncestor(parent);
        final JDialog d = DockUi.dialog(owner, title, true);
        final int w = 360;
        LookTheme.Palette p = LookTheme.palette();
        JPanel c = DockUi.column(w);
        c.add(DockUi.head(FunIcon.Kind.FLAG, title, quote == null ? null : quote.length() > 200 ? quote.substring(0, 200) + "…" : quote, w));
        String[] keys = {"insult", "spam", "links", "danger", "other"};
        FunIcon.Kind[] icons = {FunIcon.Kind.CONFUSED, FunIcon.Kind.BOX, FunIcon.Kind.GLOBE, FunIcon.Kind.SHIELD, FunIcon.Kind.CHAT};
        ButtonGroup g = new ButtonGroup();
        final JToggleButton[] rb = new JToggleButton[keys.length];
        JPanel list = new JPanel(Mig.of("insets 0, wrap 1, gap 0 5, fillx", "[grow,fill]", ""));
        list.setOpaque(false);
        for (int i = 0; i < keys.length; i++) {
            AccountUi.Pill b = new AccountUi.Pill(tr("community.report.reason." + keys[i]));
            b.setIcon(new FunIcon(icons[i], 22));
            b.setIconTextGap(10);
            b.setHorizontalAlignment(SwingConstants.LEADING);
            b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
            b.putClientProperty("FlatLaf.style", "arc: 16; margin: 6,12,6,12; selectedBackground: " + LookUi.hex(p.accent)
                    + "; selectedForeground: #FFFFFF; background: " + LookUi.hex(p.surface2) + "; hoverBackground: " + LookUi.hex(p.surface3)
                    + "; borderWidth: 0; focusWidth: 0");
            rb[i] = b;
            g.add(b);
            list.add(b, "h 38!");
        }
        rb[0].setSelected(true);
        c.add(list);
        JTextField more = AccountUi.field(new JTextField(), tr("community.report.more"));
        ((AbstractDocument) more.getDocument()).setDocumentFilter(new Limit(150));
        c.add(more, "h 38!");
        c.add(DockUi.fixed(KidUi.text(tr(chat ? "community.report.hint" : "community.report.hintPlain"), 12.5f, true), w));
        final boolean[] sent = {false};
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        JButton ok = LookUi.primary(new JButton(tr("community.menu.report")));
        ok.addActionListener(e -> {
            sent[0] = true;
            d.dispose();
        });
        c.add(DockUi.buttons(cancel, ok));
        d.getRootPane().setDefaultButton(ok);
        DockUi.show(d, c, owner);
        if (!sent[0]) return null;
        String why = "";
        for (int i = 0; i < keys.length; i++) if (rb[i].isSelected()) why = tr("community.report.reason." + keys[i]);
        String extra = more.getText().trim();
        return extra.isEmpty() ? why : why + ": " + extra;
    }

    /** Без акаунта: пропозиція ввійти. true: можна далі. */
    static boolean needLogin() {
        if (ServerAccount.saved() != null) return true;
        Toasts.done(FunIcon.Kind.UNLOCK, tr("community.needLoginTitle"), tr("community.needLogin"), () -> {
            Runnable r = UiHooks.openAccount;
            if (r != null) r.run();
        });
        return false;
    }

    /** 23.12.2026: тло розділу поверх скла панелі однією картинкою (DockView.paintSheet): напівпрозора заливка на всю панель
     * коштувала 3-4 мс кожного кадру без відеокарти. */
    static boolean sheet(JComponent c, Graphics2D g, Color fill) {
        for (Container k = c.getParent(); k != null; k = k.getParent()) if (k instanceof Panel) return ((Panel) k).sheet(c, g, fill);
        return false;
    }

    static <T> void background(Callable<T> work, Consumer<T> ok, Consumer<Throwable> err) {
        Thread t = new Thread(() -> {
            try {
                T r = work.call();
                SwingUtilities.invokeLater(() -> ok.accept(r));
            } catch (Throwable e) {
                SwingUtilities.invokeLater(() -> err.accept(e));
            }
        }, "community-action");
        t.setDaemon(true);
        t.start();
    }

    static JButton flat(JButton b) {
        flatten(b);
        return b;
    }

    static void flatten(AbstractButton b) {
        b.setContentAreaFilled(false);
        b.setBorderPainted(false);
        b.setFocusPainted(false);
        b.setOpaque(false);
        b.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        b.setForeground(LookTheme.palette().text);
    }

    static Icon dot(final Color c, final int d) {
        return new Icon() {
            @Override
            public void paintIcon(Component cmp, Graphics g0, int x, int y) {
                Graphics2D g = (Graphics2D) g0.create();
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(c);
                g.fillOval(x, y, d, d);
                g.dispose();
            }

            @Override
            public int getIconWidth() {
                return d;
            }

            @Override
            public int getIconHeight() {
                return d;
            }
        };
    }

    /** Колір Discord (blurple) для повідомлень з каналу #чат-лаунчера. */
    static final Color DISCORD = new Color(88, 101, 242);
    /** Той самий колір для написів, світліший: на темному склі звичайний майже не читався. */
    private static final Color DISCORD_TEXT = new Color(0x9DA8FF);

    /** Значок замість голови скіна в повідомленнях з Discord: кружок кольору Discord з білим «джойстиком». */
    static final class DiscordIcon implements Icon {
        private final int size;

        DiscordIcon(int size) {
            this.size = size;
        }

        @Override
        public void paintIcon(Component c, Graphics g0, int x, int y) {
            Graphics2D g = (Graphics2D) g0.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
                double s = getIconWidth();
                g.translate(x, y);
                g.setColor(DISCORD);
                g.fill(new java.awt.geom.Ellipse2D.Double(0, 0, s, s));
                g.setColor(Color.WHITE);
                g.fill(new java.awt.geom.RoundRectangle2D.Double(s * 0.2, s * 0.3, s * 0.6, s * 0.42, s * 0.3, s * 0.3));
                g.setColor(DISCORD);
                g.fill(new java.awt.geom.Ellipse2D.Double(s * 0.33, s * 0.43, s * 0.12, s * 0.14));
                g.fill(new java.awt.geom.Ellipse2D.Double(s * 0.55, s * 0.43, s * 0.12, s * 0.14));
            } finally {
                g.dispose();
            }
        }

        @Override
        public int getIconWidth() {
            return com.formdev.flatlaf.util.UIScale.scale(size);
        }

        @Override
        public int getIconHeight() {
            return getIconWidth();
        }
    }

    /** Обмеження довжини поля (як на сервері). */
    static final class Limit extends DocumentFilter {
        private final int max;

        Limit(int max) {
            this.max = max;
        }

        @Override
        public void insertString(FilterBypass fb, int off, String s, AttributeSet a) throws BadLocationException {
            replace(fb, off, 0, s, a);
        }

        @Override
        public void replace(FilterBypass fb, int off, int len, String s, AttributeSet a) throws BadLocationException {
            if (s == null) s = "";
            int room = max - (fb.getDocument().getLength() - len);
            if (room <= 0) return;
            super.replace(fb, off, len, s.length() > room ? s.substring(0, room) : s, a);
        }
    }
}
