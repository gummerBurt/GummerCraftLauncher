/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.formdev.flatlaf.util.UIScale;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.support.SupportMessage;
import com.gummer.launcher.support.SupportService;
import com.gummer.launcher.support.SupportState;
import com.gummer.launcher.swing.Mig;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.SwingHelper;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.function.Supplier;
import java.util.logging.Level;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 1.32: вікно «Підтримка». Спершу форма звернення (нік, тема, текст, контакт, лог), після відправки - чат цієї
 * розмови: відповіді адмінів з Chatwoot, можна дописувати. Поки вікно відкрите, нові повідомлення перевіряються
 * кожні {@link #POLL_MS} мс.
 * <p>22.12.2026 (гаммер, фото з Linux: «Ось який інтерфейс ... у Вемчика», кнопки зрізані знизу вікна): розмір вікна був
 * сталий, 560 на 640, а з більшими шрифтами вміст вищий. Тепер вікно за вмістом, кнопки окремо від решти і видні завжди,
 * а форма прокручується, лише якщо не влазить на екран. Розмова бульбашками, як в особистих повідомленнях.
 */
@Log
public class SupportDialog extends com.gummer.launcher.look.SizedDialog {

    private static final int POLL_MS = 5000;
    /** 19.12.2026: з живим Push нова відповідь приходить підказкою, а розмова перечитується лише про всяк раз на 2 хв. */
    private static final long PUSH_SAFETY_MS = 120_000L;
    private static SupportDialog open;

    private final SupportService service;
    private final Supplier<Instance> selectedInstance;
    private final JPanel root = new JPanel(new BorderLayout());
    private final JPanel form, chat;

    // форма
    private final JTextField nickField = new JTextField();
    private final JComboBox<String> topicBox = new JComboBox<String>();
    private final JTextArea textArea = new JTextArea();
    private final JTextField contactField = new JTextField();
    private final JCheckBox logsCheck = new JCheckBox("", true);
    /** Що не так: переноситься на кілька рядків (в один рядок довга підказка обрізалась). */
    private final JTextArea formError = KidUi.text("", 13f, false);
    private final JLabel formStatus = com.gummer.launcher.look.Loading.autoDots(new JLabel(" ")); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
    private final JButton sendButton = new JButton(tr("support.send"));
    private final JButton toChatButton = new JButton();

    private final SupportShots formShots = new SupportShots(this, () -> grown(true)), chatShots = new SupportShots(this, () -> grown(false));

    // чат
    /** 20.11.2026: «адміністрація вже відповіла» над чатом, коли звіт з вікна вильоту чекає, а відповідь не прочитана. */
    private final JTextArea chatBanner = KidUi.text("", 13f, false);
    /** 20.11.2026: текст і тема звіту з вікна вильоту, поки гравець читає відповідь (форма їх не губить). */
    private String pendingText;
    /** 11.12.2026: збірка звернення з вікна вильоту (null: вибрана в списку). */
    private Instance pendingInstance;
    private String pendingTopic;
    private final CommunityDock.Rows talk = new CommunityDock.Rows();
    private final JScrollPane talkScroll = DockView.scroll(talk);
    private final JTextArea replyArea = replyField();

    /** Поле відповіді з підказкою; таке саме в оверлеї ({@link SupportView}). */
    static JTextArea replyField() {
        JTextArea a = new JTextArea() {
            @Override
            protected void paintComponent(Graphics g0) {
                super.paintComponent(g0);
                if (getDocument().getLength() > 0) return;
                Graphics2D g = DockUi.smooth(g0);
                g.setFont(getFont());
                g.setColor(LookTheme.palette().text3);
                g.drawString(tr("support.replyHint"), getInsets().left, getInsets().top + g.getFontMetrics().getAscent());
                g.dispose();
            }
        };
        writable(a, UIManager.getFont("Label.font").deriveFont(14f));
        a.getAccessibleContext().setAccessibleName(tr("support.replyHint"));
        return a;
    }

    private final JButton replyButton = new JButton(tr("support.reply"));
    private final JTextArea chatError = KidUi.text("", 13f, false);
    private final JLabel chatStatus = com.gummer.launcher.look.Loading.autoDots(new JLabel(" ")); // 14.12.2026 (гаммер: «три крапочки ... всюди, де це треба»): «...» у тексті стає крапками, що біжать
    private final Timer poll = new Timer(POLL_MS, e -> {
        if (com.gummer.launcher.account.Push.support() && System.currentTimeMillis() - refreshedAt() < PUSH_SAFETY_MS) return;
        refreshChat();
    });
    private final Runnable pushListener = () -> SwingUtilities.invokeLater(this::pushed);
    private long refreshedAt;
    /** Підказка прийшла, поки розмова вантажилась: перечитати ще раз одразу після відповіді. */
    private boolean pushedWhilePolling;
    private boolean polling;
    /** 14.12.2026: розмову вже показано хоч раз (до того порожній чат підписано «Завантажую розмову»). */
    private boolean chatLoaded;
    private long shownMaxId = -1;

    /** 16.11.2026: для значка непрочитаних (SupportUnread): поки вікно відкрите, воно саме показує відповіді. */
    public static boolean isOpen() {
        return open != null && open.isDisplayable() && open.isVisible();
    }

    /**
     * 30.11.2026 (власник: «ні звукового сповіщення, ні спливаючого вікна, ні навіть індикатора на "підтримка"»):
     * вікно відкрите і гравець зараз у ньому (воно активне, не згорнуте і не за іншими вікнами). Лише тоді нові
     * відповіді прочитані; відкрите, але у фоні вікно раніше теж позначало їх прочитаними, і сповіщень не було ніяких.
     */
    public static boolean isWatched() {
        return isOpen() && open.isActive();
    }

    public static void showFor(Window owner, SupportService service, Supplier<Instance> selectedInstance) {
        if (open != null && open.isDisplayable()) {
            open.toFront();
            SupportUnread.readNow();
            return;
        }
        open = new SupportDialog(owner, service, selectedInstance);
        open.setVisible(true);
        SupportUnread.readNow();
    }

    /**
     * 1.32: нове звернення з готовою темою і текстом (з вікна помилки чи вильоту). Якщо вікно вже відкрите,
     * воно перемикається на форму з цим текстом. Лог і звіт про збій додаються галочкою, як завжди.
     */
    public static void showPrefilled(Window owner, SupportService service, Supplier<Instance> selectedInstance, String topic, String text) {
        showPrefilled(owner, service, selectedInstance, topic, text, null);
    }

    /**
     * 11.12.2026 (тікет #333: у зверненні з вікна вильоту стояла «збірка «»» і логи не тієї збірки): {@code instance}
     * збірка, про яку звернення; її назва і логи йдуть у звернення замість вибраної в списку.
     */
    public static void showPrefilled(Window owner, SupportService service, Supplier<Instance> selectedInstance, String topic, String text,
                                     Instance instance) {
        final boolean overGame = GameOverlay.playing() != null; // гра попереду, а оверлея над нею немає
        if (open == null || !open.isDisplayable()) {
            open = new SupportDialog(owner, service, selectedInstance);
        } else if (open.getOwner() != owner && open.idle() && (over(owner) || open.overlay())) {
            open = open.move(owner);
        }
        open.ownWords = null;
        open.usual();
        open.pendingInstance = instance;
        open.pendingTopic = topic;
        open.pendingText = text;
        open.showForm();
        open.setVisible(true);
        // 20.11.2026 (тікет #88: гравець тричі слав новий звіт про той самий виліт, не прочитавши відповідей): якщо на
        // поточну розмову є непрочитана відповідь, спершу чат з нею і поясненням; «Нове звернення» поверне цей звіт
        if (service.hasConversation()) {
            final SupportDialog d = open;
            new SwingWorker<Integer, Void>() {
                @Override
                protected Integer doInBackground() throws Exception {
                    return service.unreadReplies();
                }

                @Override
                protected void done() {
                    try {
                        if (get() > 0 && d.isDisplayable()) {
                            d.showChat();
                            d.chatBanner.setText(tr("support.unreadBeforeNew"));
                            DockUi.fixed(d.chatBanner, W);
                            d.chatBanner.setVisible(true);
                            d.fit(d.chat, false);
                        }
                    } catch (Exception e) {
                        log.log(Level.INFO, "Support: could not check replies before a new report: " + e);
                    }
                }
            }.execute();
        }
        open.toFront();
        // 1.33: звіт про відключення приходить, поки гра на весь екран, а головне вікно сховане. Ненадовго «поверх усіх»,
        // щоб форма не загубилась за грою; далі звичайне вікно, яке можна сховати за інші.
        if (owner == null || !owner.isShowing()) {
            final SupportDialog d = open;
            d.setAlwaysOnTop(true);
            Timer off = new Timer(3000, e -> d.setAlwaysOnTop(false));
            off.setRepeats(false);
            off.start();
            if (overGame) GameOverlay.raise(d);
        }
    }

    // ------------------------------------------------------------------ 28.12.2026: звернення просто в оверлеї

    private static boolean over(Window w) {
        return w != null && w == GameOverlay.window();
    }

    /** Вікно відкрито над оверлеєм гри. */
    private boolean overlay() {
        return over(getOwner());
    }

    /** Зараз нічого не надсилається. */
    private boolean idle() {
        return sendButton.isEnabled() && replyButton.isEnabled();
    }

    /**
     * Те саме вікно з усім написаним, але над іншим вікном: власника Swing змінити не дає, а без оверлея-власника
     * звернення лишилось би за грою.
     */
    private SupportDialog move(Window owner) {
        boolean writing = form.getParent() != null;
        SupportDialog d = new SupportDialog(owner, service, selectedInstance);
        d.pendingInstance = pendingInstance;
        d.pendingTopic = pendingTopic;
        d.pendingText = pendingText;
        d.ownWords = ownWords;
        d.similarFor = similarFor;
        if (writing) {
            d.showForm();
            d.nickField.setText(nickField.getText());
            d.topicBox.setSelectedItem(topicBox.getSelectedItem());
            d.contactField.setText(contactField.getText());
            d.textArea.setText(textArea.getText());
            d.logsCheck.setSelected(logsCheck.isSelected());
        } else {
            d.showChat();
        }
        d.replyArea.setText(replyArea.getText());
        d.formShots.set(formShots.files());
        d.chatShots.set(chatShots.files());
        dispose();
        return d;
    }

    /** Гра закрилась, і оверлей зникає: недописане звернення чи відповідь переходить до вікна лаунчера. Потік Swing. */
    static void leaveOverlay(Window overlay) {
        SupportDialog d = open;
        Window main = CommunityDock.mainWindow();
        if (d == null || main == null || !d.isDisplayable() || d.getOwner() != overlay || !d.idle()) return;
        boolean form = d.form.getParent() != null && !d.textArea.getText().trim().isEmpty();
        if (!form && d.replyArea.getText().trim().isEmpty() && d.chatShots.files().isEmpty()) return;
        open = d.move(main);
        open.setVisible(true);
    }

    /**
     * 28.12.2026 (тікети #725, #742: звіт Помічника «проблем немає» і жодного слова, що не так): без слів самого гравця
     * таке звернення не надсилається. Кликати одразу після {@link #showPrefilled}.
     */
    static void needOwnWords() {
        if (open == null || !open.isDisplayable() || open.pendingText == null) return;
        open.ownWords = open.pendingText.trim();
        if (open.form.getParent() != null) open.say(null, tr("support.errorText"));
    }

    /** Готовий текст звіту, до якого гравець має щось дописати; null: можна надсилати як є. */
    private String ownWords;

    /** Чи гравець дописав до готового звіту {@code report} хоч кілька слів. */
    static boolean hasOwnWords(String text, String report) {
        return report == null || text.replace(report, "").trim().length() >= 10;
    }

    /** 23.12.2026: звернення це замовлення з «Крамнички»: що зробити, коли його надіслано. */
    private Runnable ordered;

    /**
     * 23.12.2026: щойно відкрита форма ({@link #showPrefilled}) це замовлення: свій заголовок, без логів і без схожих тем.
     * {@code sent}: у потоці інтерфейсу, коли сервер прийняв звернення. {@code back}: вікно, що стає активним після
     * закриття звернення (Windows вмикав головне вікно, і Esc «Крамничку» вже не закривав).
     */
    static void order(Runnable sent, final Window back) {
        order(sent, back, tr("shop.order.title"), tr("shop.order.intro"), FunIcon.Kind.SHOP);
    }

    /** 30.12.2026: замовлення сервера з {@link HostShow}: ті самі правила, інші слова в заголовку. */
    static void order(Runnable sent, final Window back, String title, String intro, FunIcon.Kind icon) {
        if (open == null || !open.isDisplayable()) return;
        open.ordered = sent;
        open.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent e) {
                e.getWindow().removeWindowListener(this);
                SwingUtilities.invokeLater(() -> {
                    if (!back.isShowing()) return;
                    back.toFront();
                    back.requestFocus();
                });
            }
        });
        open.logsCheck.setSelected(false);
        open.logs.setVisible(false);
        open.head(title, intro, icon);
        open.similarFor = open.textArea.getText().trim();
        if (open.root.getComponentCount() > 0 && open.root.getComponent(0) == open.form) open.fit(open.form, true);
    }

    /** Звичайне звернення після замовлення. */
    private void usual() {
        if (ordered == null) return;
        ordered = null;
        logsCheck.setSelected(true);
        logs.setVisible(true);
        head(tr("support.formTitle"), tr("support.intro"), FunIcon.Kind.CHAT);
    }

    private final JPanel formHead = new JPanel(new BorderLayout());
    private JPanel logs;

    private void head(String title, String sub, FunIcon.Kind icon) {
        formHead.setOpaque(false);
        formHead.removeAll();
        formHead.add(DockUi.head(icon, title, sub, W));
    }

    private SupportDialog(Window owner, SupportService service, Supplier<Instance> selectedInstance) {
        super(owner, tr("support.title"), ModalityType.MODELESS);
        this.service = service;
        this.selectedInstance = selectedInstance;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        form = buildForm();
        chat = buildChat();
        setContentPane(root);
        LookUi.decorate(this, owner);
        // 30.11.2026: відповіді, що прийшли, поки вікно було у фоні, прочитані, щойно гравець до нього повернувся
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowActivated(java.awt.event.WindowEvent e) {
                if (shownMaxId > 0) service.markSeen(shownMaxId);
                SupportUnread.readNow();
            }
        });
        SupportService.addSwitchListener(switchListener);
        if (service.hasConversation()) {
            showChat();
        } else {
            showForm();
        }
        LookUi.center(this, owner);
    }

    /** 19.12.2026, тест гаммера (158): ввійшли в інший акаунт з відкритим вікном: його розмова або форма, а не чужа. */
    private final Runnable switchListener = () -> SwingUtilities.invokeLater(this::accountSwitched);

    private void accountSwitched() {
        if (!isDisplayable()) return;
        shownMaxId = -1;
        chatLoaded = false;
        talk.removeAll();
        replyArea.setText("");
        chatShots.clear();
        formShots.clear();
        if (service.hasConversation()) showChat();
        else showForm();
    }

    @Override
    public void dispose() {
        poll.stop();
        com.gummer.launcher.account.Push.removeSupportListener(pushListener);
        SupportService.removeSwitchListener(switchListener);
        super.dispose();
    }

    // ------------------------------------------------------------------ форма

    /** Ширина вмісту; з більшими шрифтами (Linux, масштаб) вікно ширше разом з ними. */
    static final int W = UIScale.scale(540);

    /** Вміст форми: на всю висоту вікна, а не влазить, то прокручується. */
    private static final class Page extends CommunityDock.Rows {
        Page(LayoutManager l) {
            setLayout(l);
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() != null && getParent().getHeight() > getPreferredSize().height;
        }
    }

    private static JLabel label(String key) {
        return DockUi.plain(tr(key), 12.5f, true, LookTheme.palette().text2);
    }

    private static JTextArea wrapped(String text, float size, int w) {
        return DockUi.fixed(KidUi.text(text, size, true), w);
    }

    private static void writable(JTextArea a, Font f) {
        a.setLineWrap(true);
        a.setWrapStyleWord(true);
        a.setFont(f);
        a.setMargin(new Insets(8, 10, 8, 10));
        // Tab веде до наступного поля, а не ставить відступ
        a.setFocusTraversalKeys(KeyboardFocusManager.FORWARD_TRAVERSAL_KEYS, null);
        a.setFocusTraversalKeys(KeyboardFocusManager.BACKWARD_TRAVERSAL_KEYS, null);
    }

    /** Сторінка вікна: {@code middle} забирає вільну висоту, {@code bottom} (кнопки) видно завжди. */
    private static JPanel page(JComponent middle, JPanel bottom) {
        JPanel p = new JPanel(new BorderLayout());
        p.setOpaque(false);
        p.add(middle);
        bottom.setOpaque(false);
        p.add(bottom, BorderLayout.SOUTH);
        return p;
    }

    private JPanel buildForm() {
        LookTheme.Palette pal = LookTheme.palette();
        Page p = new Page(Mig.of("insets 18 20 6 20, wrap 1, fill, gap 0 0, hidemode 3", "[" + W + "::,grow,fill]", ""));
        head(tr("support.formTitle"), tr("support.intro"), FunIcon.Kind.CHAT);
        p.add(formHead, "gapbottom 14");

        JPanel two = new JPanel(Mig.of("insets 0, gap 14 6, fillx", "[0:0:,grow 50,fill][0:0:,grow 50,fill]", ""));
        two.setOpaque(false);
        two.add(label("support.nick"));
        two.add(label("support.topic"), "wrap");
        two.add(AccountUi.field(nickField, tr("support.nickHint")), "hmin 38");
        for (String t : SupportService.TOPICS) topicBox.addItem(t);
        topicBox.setFont(nickField.getFont());
        two.add(topicBox, "hmin 38");
        p.add(two, "gapbottom 12");

        p.add(label("support.text"), "gapbottom 6");
        writable(textArea, nickField.getFont());
        p.add(new JScrollPane(textArea), "h " + UIScale.scale(104) + ":" + UIScale.scale(150) + ":, grow, pushy, gapbottom 6");
        formShots.accept(textArea);
        p.add(formShots, "wmin 0, gapbottom 12");

        p.add(label("support.contact"), "gapbottom 6");
        p.add(AccountUi.field(contactField, tr("support.contactHint")), "hmin 38, gapbottom 12");

        logs = LookUi.card("insets 10 14 10 12, gap 12 2, fillx", "[grow,fill][]", "[]0[]");
        logs.add(LookUi.title(tr("support.attachLogs"), 13.5f));
        logsCheck.setOpaque(false);
        logsCheck.getAccessibleContext().setAccessibleName(tr("support.attachLogs"));
        logs.add(logsCheck, "spany 2, wrap");
        logs.add(wrapped(tr("support.attachLogsTooltip"), 12f, W - 26 - 12 - logsCheck.getPreferredSize().width), "wmin 0");
        logs.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        logs.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                logsCheck.doClick();
            }
        });
        p.add(logs, "gapbottom 10");
        p.add(wrapped(tr("support.privacy"), 12f, W), "wmin 0");

        JPanel bottom = new JPanel(Mig.of("insets 6 20 16 20, wrap 1, gap 0 6, hidemode 3", "[0:0:,grow,fill]", ""));
        formError.setForeground(pal.danger);
        formError.setVisible(false);
        formStatus.setForeground(pal.text2);
        formStatus.setVisible(false);
        bottom.add(formError, "wmin 0");
        bottom.add(formStatus, "wmin 0");
        toChatButton.addActionListener(e -> showChat());
        sendButton.addActionListener(e -> submit());
        bottom.add(buttons(toChatButton, sendButton));
        return page(DockView.scroll(p), bottom);
    }

    /** Побічна кнопка ліворуч, головна праворуч. Висота росте разом зі шрифтом. */
    private static JPanel buttons(JButton side, JButton main) {
        JPanel b = new JPanel(Mig.of("insets 0, fillx, hidemode 3", "[]push[]", ""));
        b.setOpaque(false);
        b.add(LookUi.secondary(side), "cell 0 0, hmin 36");
        b.add(LookUi.primary(main), "cell 1 0, hmin 36, wmin " + UIScale.scale(130));
        return b;
    }

    /** Під кнопками форми: помилка чи що зараз робиться (null: нічого). Вікно підростає, щоб текст було видно. */
    private void say(String error, String status) {
        formError.setText(error == null ? "" : error);
        if (error != null) DockUi.fixed(formError, Math.max(W, form.getWidth() - 40));
        formError.setVisible(error != null);
        formStatus.setText(status == null ? " " : status);
        formStatus.setVisible(status != null);
        if (isShowing() && form.isShowing()) fit(form, false);
    }

    /** Скріншот додано чи прибрано: вікно підростає, щоб рядок з ним було видно. */
    private void grown(boolean inForm) {
        JPanel page = inForm ? form : chat;
        if (isShowing() && page.isShowing()) fit(page, false);
    }

    /**
     * Показати сторінку. Вікно за її вмістом, але не вище екрана: зайве прокручується, кнопки лишаються.
     * {@code open}: сторінка щойно відкрита; інакше вікно лише росте (його розмір міг вибрати гравець).
     */
    private void fit(JPanel page, boolean open) {
        if (root.getComponentCount() == 0 || root.getComponent(0) != page) {
            root.removeAll();
            root.add(page);
        }
        int most = (int) (com.gummer.launcher.look.LookUi.workHeight(this) * 0.92) - UIScale.scale(32);
        setMinimumSize(null);
        page.setPreferredSize(null);
        Dimension want = page.getPreferredSize();
        int w = want.width, h = Math.min(want.height, most);
        if (h < want.height) w += UIScale.scale(14); // місце смуги прокрутки
        if (!open) {
            w = Math.max(w, page.getWidth());
            h = Math.max(h, page.getHeight());
        }
        page.setPreferredSize(new Dimension(w, h));
        if (isShowing()) DockUi.refit(this);
        else pack();
        setMinimumSize(new Dimension(Math.min(getWidth(), want.width), Math.min(getHeight(), UIScale.scale(420))));
        root.revalidate();
        root.repaint();
    }

    private void showForm() {
        poll.stop();
        com.gummer.launcher.account.Push.removeSupportListener(pushListener);
        SupportState s = service.getState();
        nickField.setText(service.defaultNick());
        topicBox.setSelectedItem(SupportService.defaultTopic(pendingInstance != null ? pendingInstance : selectedInstance.get()));
        contactField.setText(s.contact != null ? s.contact : "");
        if (pendingTopic != null && SupportService.TOPICS.contains(pendingTopic)) topicBox.setSelectedItem(pendingTopic);
        textArea.setText(pendingText != null ? pendingText : "");
        textArea.setCaretPosition(0);
        say(null, null);
        toChatButton.setVisible(service.hasConversation());
        toChatButton.setText(tr("support.backToChatAll"));
        if (ownWords != null) say(null, tr("support.errorText"));
        fit(form, true);
        SwingUtilities.invokeLater(textArea::requestFocusInWindow);
    }

    /** Текст звернення, для якого схожі теми форуму вже показано (вдруге не питати). */
    private String similarFor;

    /** Схожі вирішені теми «Допомоги». true: однаково писати в підтримку; false: гравець відкрив тему чи скасував. */
    private boolean askSimilar(java.util.List<com.gummer.launcher.account.Forum.Topic> l) {
        JPanel p = new JPanel(Mig.of("insets 0, wrap 1, gap 0 6", "[" + UIScale.scale(420) + "!,fill]", ""));
        p.setOpaque(false);
        p.add(KidUi.dialogText(tr("support.similarText"), 420), "wmin 0, gapbottom 4");
        for (final com.gummer.launcher.account.Forum.Topic t : l) {
            final JButton b = LookUi.secondary(new JButton(t.title, new FunIcon(FunIcon.Kind.CHECK, 18)));
            b.putClientProperty("html.disable", Boolean.TRUE); // назву пише гравець
            b.setHorizontalAlignment(SwingConstants.LEFT);
            b.setToolTipText(tr("support.similarOpen"));
            b.addActionListener(e -> {
                Window w = SwingUtilities.getWindowAncestor(b);
                if (w != null) w.dispose();
                CommunityDock.openTopic(t.tid);
            });
            p.add(b, "wmin 0, hmin 34");
        }
        LookUi.freeze(p); // 23.12.2026: без розміру наперед NPE «xTotal is null»: вікна немає, і звернення не йшло взагалі
        Object[] opts = {tr("support.similarAnyway"), tr("button.cancel")};
        int r = JOptionPane.showOptionDialog(this, p, tr("support.similarTitle"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, opts, opts[1]);
        return r == 0;
    }

    /** 06.12.2026: відповіді перевірки «Забув пароль?» замість номера розмови (номери Chatwoot додатні). */
    private static final int NO_ACCOUNT = -1, NEED_INFO = -2;

    private void submit() {
        final String nick = nickField.getText().trim();
        final String topic = (String) topicBox.getSelectedItem();
        final String text = textArea.getText();
        final String contact = contactField.getText().trim();
        String err = SupportService.validate(nick, topic, text);
        if (err == null && !hasOwnWords(text, ownWords)) {
            textArea.requestFocusInWindow();
            textArea.setCaretPosition(0);
            err = "support.errorText";
        }
        if (err == null) err = service.rateLimitError();
        if (err != null) {
            say(tr(err), null);
            return;
        }
        final boolean logs = logsCheck.isSelected();
        final Instance selected = pendingInstance != null ? pendingInstance : selectedInstance.get();
        final boolean password = SupportService.isPasswordText(text);
        final List<java.io.File> shots = formShots.files();
        // 21.12.2026 (гаммер: «Перед тікетом лаунчер показує схожі вирішені теми»): раз на текст звернення спершу «Допомога»
        // форуму; знайшлось вирішене: гравець може відкрити тему або все одно написати. Форум не відповів: пишемо як раніше
        if (!password && !text.trim().equals(similarFor)) {
            final String q = text.trim();
            sendButton.setEnabled(false);
            say(null, tr("support.similarLooking"));
            new SwingWorker<java.util.List<com.gummer.launcher.account.Forum.Topic>, Void>() {
                @Override
                protected java.util.List<com.gummer.launcher.account.Forum.Topic> doInBackground() {
                    java.util.List<com.gummer.launcher.account.Forum.Topic> out = new java.util.ArrayList<com.gummer.launcher.account.Forum.Topic>();
                    try {
                        for (com.gummer.launcher.account.Forum.Topic t : com.gummer.launcher.account.Forum.similar(q, com.gummer.launcher.account.Forum.HELP)) {
                            if (t.solved > 0 && out.size() < 3) out.add(t);
                        }
                    } catch (java.io.IOException e) {
                        log.log(Level.INFO, "Support: forum similar failed: " + e);
                    }
                    return out;
                }

                @Override
                protected void done() {
                    sendButton.setEnabled(true);
                    say(null, null);
                    similarFor = q;
                    java.util.List<com.gummer.launcher.account.Forum.Topic> l;
                    try {
                        l = get();
                    } catch (Exception e) {
                        l = java.util.Collections.emptyList();
                    }
                    if (l.isEmpty() || askSimilar(l)) submit();
                }
            }.execute();
            return;
        }
        // нік акаунта, від якого забуто пароль, з тексту звернення (поле «Нік» може бути іншим акаунтом лаунчера)
        final String forgotNick = password ? SupportService.passwordNick(text) : null;
        say(null, tr(password ? "support.passwordChecking" : "support.sending"));
        sendButton.setEnabled(false);
        formShots.setEnabled(false);
        final Exception[] shotsFailed = {null};
        new SwingWorker<Integer, Void>() {
            @Override
            protected Integer doInBackground() throws Exception {
                // спершу прочитати файли: не прочитається котрийсь, звернення ще не створено, і гравець його прибере
                List<java.util.Map.Entry<String, byte[]>> pics = SupportShots.read(shots);
                java.util.Map<String, Object> extra = null;
                if (forgotNick != null) {
                    // 06.12.2026 (гаммер, тікети «забув пароль»): спершу сервер акаунтів. Ніка немає: звернення не треба,
                    // лише реєстрація. Адреса не збігається і гравець нічого не дописав: адмін не зможе перевірити.
                    // Адреса збігається: адмін бачить це в нотатці і не питає «напиши свій IP». Сервер не відповів: як раніше.
                    try {
                        com.gummer.launcher.account.ServerAccount.ForgotCheck c =
                                new com.gummer.launcher.account.ServerAccount(service.launcherProperties()).forgot(forgotNick);
                        if (!c.account) return NO_ACCOUNT;
                        if (!c.ipMatches() && !SupportService.passwordInfoAdded(text)) return NEED_INFO;
                        if (c.proof != null) extra = java.util.Collections.<String, Object>singletonMap("forgot_proof", c.proof);
                    } catch (java.io.IOException e) {
                        log.log(Level.INFO, "Support: forgot check failed, sending as before: " + e);
                    }
                }
                return service.submit(nick, topic, text, contact, logs, selected, extra, pics, e -> shotsFailed[0] = e);
            }

            @Override
            protected void done() {
                sendButton.setEnabled(true);
                formShots.setEnabled(true);
                try {
                    int conv = get();
                    if (conv == NO_ACCOUNT) {
                        say(null, null);
                        if (ServerAccountDialog.askCreateAccount(SupportDialog.this, forgotNick)) dispose();
                        return;
                    }
                    if (conv == NEED_INFO) {
                        say(tr("support.passwordNeedInfo"), null);
                        textArea.requestFocusInWindow();
                        textArea.setCaretPosition(textArea.getDocument().getLength());
                        return;
                    }
                    pendingText = null;
                    pendingTopic = null;
                    pendingInstance = null;
                    ownWords = null;
                    Runnable sent = ordered;
                    usual();
                    if (sent != null) sent.run();
                    shownMaxId = -1;
                    formShots.clear();
                    shotsNote = null;
                    if (shotsFailed[0] != null) {
                        // звернення дійшло, картинки ні: вони чекають біля поля відповіді
                        chatShots.set(shots);
                        shotsNote = tr("support.shotsFailed", tr("support.reply"));
                    }
                    // 25.12.2026: вікно закрили під час надсилання: чат відкривався в закритому і далі питав сервер
                    if (isDisplayable() && overlay() && GameOverlay.showing() && shotsFailed[0] == null) {
                        dispose(); // розмова далі у вкладці «Підтримка» самого оверлея
                        CommunityDock.supportWritten();
                    } else if (isDisplayable()) {
                        showChat();
                    }
                } catch (InterruptedException | ExecutionException e) {
                    log.log(Level.WARNING, "Support: submit failed", e);
                    say(failText(e), null);
                }
            }
        }.execute();
    }

    /**
     * Текст помилки надсилання за причиною. До 13.11.2026 будь-яка помилка була «Перевір інтернет», навіть коли інтернет є, а впав
     * сам лаунчер (старий exe, NoSuchMethodError) або сервер відповів кодом помилки: гравцю і нам це нічого не казало.
     */
    static String failText(Exception e) {
        Throwable c = e instanceof ExecutionException && e.getCause() != null ? e.getCause() : e;
        if (c instanceof SupportShots.Unreadable) return c.getMessage();
        if (c instanceof com.gummer.launcher.support.SupportClient.SupportException) {
            return tr("support.sendFailedServer", ((com.gummer.launcher.support.SupportClient.SupportException) c).code);
        }
        if (c instanceof java.io.IOException || c instanceof InterruptedException) {
            return tr("support.sendFailed");
        }
        return tr("support.sendFailedBug", c.getClass().getSimpleName());
    }

    // ------------------------------------------------------------------ чат

    private JPanel buildChat() {
        LookTheme.Palette pal = LookTheme.palette();
        JPanel p = new JPanel(Mig.of("insets 18 20 0 20, wrap 1, fill, gap 0 0, hidemode 3", "[" + W + "::,grow,fill]", "[][][grow,fill]"));
        p.setOpaque(false);
        p.add(DockUi.head(FunIcon.Kind.CHAT, tr("support.chatTitleAll"), tr("support.chatNote"), W), "gapbottom 10");
        chatBanner.setOpaque(true);
        // 18.12.2026: суцільний колір: під напівпрозорим тлом непрозорого поля Swing лишає сміття попереднього малювання
        chatBanner.setBackground(CommunityDock.mix(pal.surface, new Color(0xFFC107), 60 / 255f));
        chatBanner.setForeground(pal.text);
        chatBanner.setBorder(BorderFactory.createEmptyBorder(8, 12, 8, 12));
        chatBanner.setVisible(false);
        p.add(chatBanner, "wmin 0, gapbottom 8");
        p.add(talkScroll, "grow, push, h " + UIScale.scale(120) + ":" + UIScale.scale(340) + ":");

        JPanel bottom = new JPanel(Mig.of("insets 8 20 16 20, wrap 1, gap 0 6, hidemode 3", "[0:0:,grow,fill]", ""));
        bottom.add(new JScrollPane(replyArea), "h " + UIScale.scale(68) + "!");
        chatShots.accept(replyArea);
        bottom.add(chatShots, "wmin 0");
        chatError.setForeground(pal.danger);
        chatError.setVisible(false);
        bottom.add(chatError, "wmin 0");
        chatStatus.setForeground(pal.text2);
        bottom.add(chatStatus, "wmin 0");
        JButton newButton = new JButton(tr("support.newRequest"));
        newButton.addActionListener(e -> showForm());
        replyButton.addActionListener(e -> reply());
        bottom.add(buttons(newButton, replyButton));
        return page(p, bottom);
    }

    /** Звернення дійшло без скріншотів: попередження, доки їх не надішлють або не приберуть (оновлення чату його не стирає). */
    private String shotsNote;

    private void showChat() {
        chatSay(null);
        chatBanner.setVisible(false);
        fit(chat, true);
        refreshChat();
        poll.start();
        com.gummer.launcher.account.Push.removeSupportListener(pushListener); // чат могли відкрити вдруге
        com.gummer.launcher.account.Push.addSupportListener(pushListener);
        SwingUtilities.invokeLater(replyArea::requestFocusInWindow);
    }

    /** Не вдалось (null: прибрати попередження і стан). */
    private void chatSay(String error) {
        if (chatShots.files().isEmpty()) shotsNote = null;
        if (error == null) error = shotsNote;
        chatStatus.setText(" ");
        chatStatus.setVisible(error == null);
        chatError.setText(error == null ? "" : error);
        if (error != null) DockUi.fixed(chatError, Math.max(W, chat.getWidth() - 40));
        chatError.setVisible(error != null);
        chat.revalidate();
    }

    private long refreshedAt() {
        return refreshedAt;
    }

    private void pushed() {
        if (!poll.isRunning()) return; // відкрита форма, а не чат, або вікно закрите
        if (polling) pushedWhilePolling = true;
        else refreshChat();
    }

    private void refreshChat() {
        if (polling) return;
        polling = true;
        refreshedAt = System.currentTimeMillis();
        // 14.12.2026: перше відкриття чату показувало порожнє поле, поки розмова не прийде з сервера
        if (!chatLoaded) chatStatus.setText(tr("support.chatLoading"));
        final int whose = SupportService.generation();
        new SwingWorker<List<SupportMessage>, Void>() {
            @Override
            protected List<SupportMessage> doInBackground() throws Exception {
                return service.messages();
            }

            @Override
            protected void done() {
                polling = false;
                if (whose != SupportService.generation()) { // відповідь про розмову попереднього акаунта
                    if (poll.isRunning()) refreshChat();
                    return;
                }
                try {
                    List<SupportMessage> got = get();
                    if (!chatLoaded) chatSay(null);
                    chatLoaded = true;
                    render(got);
                } catch (InterruptedException | ExecutionException e) {
                    refreshedAt = 0; // наступний тік спробує знову, і з живим push теж
                    log.log(Level.INFO, "Support: could not load messages", e);
                    chatSay(tr("support.loadFailed"));
                }
                if (pushedWhilePolling) {
                    pushedWhilePolling = false;
                    SwingUtilities.invokeLater(SupportDialog.this::pushed);
                }
            }
        }.execute();
    }

    private void render(List<SupportMessage> messages) {
        long max = 0;
        for (SupportMessage m : messages) max = Math.max(max, m.id);
        if (max == shownMaxId) return; // нічого нового: не перемальовуємо (не збиваємо прокрутку)
        // 30.11.2026: нова відповідь адміна, а вікно у фоні (гравець у браузері, грі, іншій програмі): картка поверх
        // усього зі звуком, клік повертає до чату; прочитаною вона стане, коли гравець повернеться у вікно
        SupportMessage fresh = null;
        if (shownMaxId >= 0) {
            for (SupportMessage m : messages) {
                if (!m.isFromPlayer() && m.messageType == 1 && m.id > shownMaxId) fresh = m;
            }
        }
        shownMaxId = max;
        if (isActive()) {
            service.markSeen(max);
        } else if (fresh != null) {
            String body = fresh.content == null ? "" : fresh.content.trim().replaceAll("\\s+", " ");
            if (body.isEmpty() && !fresh.attachments.isEmpty()) body = tr("support.popupAttachment");
            if (body.length() > 140) body = body.substring(0, 140) + "...";
            log.info("Support: new reply " + fresh.id + ", chat in the background: corner card");
            SupportUnread.card(Toasts.news(FunIcon.Kind.CHAT, tr("notify.supportTitle"), body, "support", () -> {
                if (!isDisplayable() || GameOverlay.showing()) { // вікно вже закрили або гравець у грі
                    CommunityDock.openSupport();
                    return;
                }
                // згорнутий лаунчер ховає і це вікно: спершу розгорнути його
                if (getOwner() instanceof Frame && (((Frame) getOwner()).getExtendedState() & Frame.ICONIFIED) != 0) {
                    ((Frame) getOwner()).setExtendedState(((Frame) getOwner()).getExtendedState() & ~Frame.ICONIFIED);
                }
                setVisible(true);
                toFront();
                requestFocus();
                SupportUnread.readNow();
            }));
        }
        chatSay(null);
        fill(talk, messages, W, this);
        SwingUtilities.invokeLater(() -> SwingUtilities.invokeLater(() -> talkScroll.getVerticalScrollBar().setValue(Integer.MAX_VALUE)));
    }

    /** Уся розмова рядками; {@code w}: ширина стовпчика, {@code owner}: біля чого показати помилку, якщо браузер не відкрився. */
    static void fill(CommunityDock.Rows talk, List<SupportMessage> messages, int w, Component owner) {
        SimpleDateFormat time = new SimpleDateFormat("dd.MM HH:mm");
        talk.removeAll();
        if (messages.isEmpty()) talk.add(DockUi.empty(FunIcon.Kind.CHAT, tr("support.noMessages")));
        int conv = -1;
        for (SupportMessage m : messages) {
            // 20.11.2026: спільний чат усіх звернень: перед кожним зверненням рядок з його номером і датою
            if (m.conversationId > 0 && m.conversationId != conv) {
                conv = m.conversationId;
                JLabel l = DockUi.plain(tr("support.convSeparator", conv, time.format(new Date(m.createdAt))), 12f, true, LookTheme.palette().text3);
                l.setHorizontalAlignment(SwingConstants.CENTER);
                l.setBorder(BorderFactory.createEmptyBorder(10, 0, 6, 0));
                l.setMaximumSize(new Dimension(Integer.MAX_VALUE, l.getPreferredSize().height));
                talk.add(l);
            }
            talk.add(message(m, time.format(new Date(m.createdAt)), w, owner));
        }
        talk.revalidate();
        talk.repaint();
    }

    /** Повідомлення: моє кольорове праворуч, підтримки сіре ліворуч з іменем; файли кнопками. */
    private static JPanel message(SupportMessage m, String at, int w, final Component owner) {
        LookTheme.Palette pal = LookTheme.palette();
        boolean mine = m.isFromPlayer();
        final Color bg = mine ? pal.accent : pal.surface2;
        Color fg = mine ? Color.WHITE : pal.text;
        JPanel b = new JPanel(Mig.of("insets 8 12 6 12, wrap 1, gap 0 3", "[]", "")) {
            @Override
            protected void paintComponent(Graphics g0) {
                Graphics2D g = DockUi.smooth(g0);
                g.setColor(bg);
                g.fillRoundRect(0, 0, getWidth(), getHeight(), 16, 16);
                g.dispose();
            }
        };
        b.setOpaque(false);
        if (!mine) {
            String who = m.senderName != null && !m.senderName.isEmpty() ? m.senderName : tr("support.admin");
            b.add(DockUi.plain(who, 12.5f, true, pal.accentText));
        }
        if (m.content != null && !m.content.trim().isEmpty()) {
            JComponent t = DockUi.text(m.content.trim(), UIManager.getFont("Label.font").deriveFont(13.5f), fg, w - UIScale.scale(110));
            if (!mine) ChatLinks.trust(t);
            b.add(t);
        }
        int n = 1;
        for (final String url : m.attachments) {
            boolean pic = SupportShots.picture(url);
            JButton f = LookUi.secondary(new JButton(tr(pic ? "support.attachmentShot" : "support.attachment", n++),
                    new FunIcon(pic ? FunIcon.Kind.CAMERA : FunIcon.Kind.FOLDER, 16)));
            f.addActionListener(e -> SwingHelper.openURL(url, owner));
            b.add(f, "hmin 30");
        }
        b.add(DockUi.plain(at, 11f, false, mine ? new Color(255, 255, 255, 190) : pal.text3), mine ? "alignx right" : "");
        JPanel row = new JPanel(Mig.of("insets 3 0 3 6, fillx", mine ? "push[]" : "[]push", ""));
        row.setOpaque(false);
        row.add(b);
        row.setMaximumSize(new Dimension(Integer.MAX_VALUE, row.getPreferredSize().height));
        return row;
    }

    private void reply() {
        final String text = replyArea.getText().trim();
        final List<java.io.File> shots = chatShots.files();
        if (text.isEmpty() && shots.isEmpty()) return;
        replyButton.setEnabled(false);
        chatShots.setEnabled(false);
        shotsNote = null;
        chatSay(null);
        chatStatus.setText(tr("support.sending"));
        new SwingWorker<Void, Void>() {
            @Override
            protected Void doInBackground() throws Exception {
                service.send(text, SupportShots.read(shots));
                return null;
            }

            @Override
            protected void done() {
                replyButton.setEnabled(true);
                chatShots.setEnabled(true);
                try {
                    get();
                    replyArea.setText("");
                    chatShots.clear();
                    chatSay(null);
                    refreshChat();
                } catch (InterruptedException | ExecutionException e) {
                    log.log(Level.WARNING, "Support: reply failed", e);
                    chatSay(failText(e));
                }
            }
        }.execute();
    }
}
