package com.gummer.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.look.LookUi;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.swing.SwingHelper;
import lombok.extern.java.Log;

import javax.swing.*;
import javax.swing.event.HyperlinkEvent;
import java.awt.*;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.logging.Level;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * «Що нового в лаунчері» (13.12.2026, гаммер: «кудись би додати чейнджлоги прямо в лаунчер. Після апдейту він
 * відкриється автоматично. І кнопочка котрою гравці його зможуть відкрити завжди»).
 *
 * <p>Текст береться з {@code CHANGELOG.md} кореня репо, який збірка кладе в jar ({@code launcher/build.gradle},
 * ресурс {@link #RESOURCE}), тож він завжди про цю версію і показується без інтернету. Українська частина: розділи
 * {@code ## версія} зі списками до {@code ## English changelog}; англійська: абзаци {@code **версія:** текст} або
 * списки під {@code **версія:**} після нього. Рядок {@code   - } з відступом це перелік усередині пункту. Яку частину брати, каже ключ lang {@code whatsNew.part} (uk / en). Показуються останні {@link #SHOWN} версій,
 * решта за посиланням на повну історію на GitHub.</p>
 *
 * <p>Автопоказ ({@link #showIfUpdated}): у теці даних файл {@code whats-new.txt} з версією, для якої вікно вже
 * було. Версія інша: показати і записати. Файла немає: якщо в теці вже є збірки (гравець оновився з версії до цієї
 * функції), показати; нова установка (збірок немає): лише записати, вітати «змінами» новачка нема чим.</p>
 */
@Log
public final class WhatsNew {
    static final String RESOURCE = "/com/gummer/launcher/whatsnew/CHANGELOG.md";
    private static final String SEEN = "whats-new.txt";
    private static final int SHOWN = 6;
    /** 30.12.2026 (гаммер: «Що нового на 1.49 не показувати - ГК хост це єдине "що нового" фактично»): після оновлення на цю
     * версію відкривається лише новинка про ГК хост. Зміни, як завжди, за кнопкою. */
    private static final String QUIET = "1.49";
    private static final Pattern EN_ENTRY = Pattern.compile("^\\*\\*([^*]+?):\\*\\*\\s*(.*)$");

    private WhatsNew() {
    }

    /** Одна версія: назва і пункти (у HTML, уже з екрануванням). */
    static final class Entry {
        final String title;
        final List<String> items = new ArrayList<String>();
        /** 28.12.2026: картинка під пунктом: його номер -> {файл, підпис}. */
        final java.util.Map<Integer, String[]> pics = new java.util.HashMap<Integer, String[]>();

        Entry(String title) {
            this.title = title;
        }
    }

    /** Посилання «Що нового» для бічної панелі, у стилі посилання на код лаунчера. */
    public static JComponent link(final Window owner, final Launcher launcher, final Color normal, final Color hover) {
        final JLabel link = new JLabel(tr("whatsNew.link", launcher.getVersion()));
        link.setFont(Fonts.derive(link.getFont(), Font.BOLD, 12f));
        link.setForeground(normal);
        link.setToolTipText(tr("whatsNew.linkTip"));
        link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        link.setAlignmentX(Component.LEFT_ALIGNMENT);
        link.setBorder(BorderFactory.createEmptyBorder(0, 4, 0, 0));
        link.getAccessibleContext().setAccessibleName(tr("whatsNew.title"));
        link.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                show(owner, launcher, false);
            }

            @Override
            public void mouseEntered(MouseEvent e) {
                link.setForeground(hover);
            }

            @Override
            public void mouseExited(MouseEvent e) {
                link.setForeground(normal);
            }
        });
        return link;
    }

    /** Лаунчер ще жодного разу не відкривали, і збірок немає. */
    static boolean firstEver(Launcher launcher) {
        return launcher != null && !new File(launcher.getBaseDir(), SEEN).isFile() && !hasBuilds(launcher);
    }

    /** Після оновлення лаунчера показати зміни один раз (див. опис класу). Викликати з потоку інтерфейсу. */
    public static void showIfUpdated(Window owner, Launcher launcher) {
        String version = launcher.getVersion();
        if (version == null || version.isEmpty()) return;
        File seen = new File(launcher.getBaseDir(), SEEN);
        String last = null;
        try {
            if (seen.isFile()) last = new String(Files.readAllBytes(seen.toPath()), StandardCharsets.UTF_8).trim();
        } catch (IOException e) {
            log.log(Level.INFO, "What's new: cannot read " + seen, e);
        }
        if (version.equals(last)) {
            FirstRun.start(launcher, false, hasBuilds(launcher)); // ще не відповідав (перший запуск був без інтернету)
            FirstRun.after(() -> HostNews.start(owner, false, () -> {
            }));
            return;
        }
        boolean builds = hasBuilds(launcher), show = last != null || builds;
        if (!show) { // 01.01.2027: новий гравець: «Готово! Грати» після першої збірки і «Що далі?» після першої гри
            FirstReady.fresh();
            AfterGame.fresh();
        }
        FirstRun.start(launcher, !show, builds); // 25.12.2026: нова установка: перенести збірки чи почати з нової
        try {
            Files.write(seen.toPath(), version.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // без запису вікно з'являлося б на кожному старті, тож краще не показати зовсім
            log.log(Level.INFO, "What's new: cannot write " + seen + ", not shown", e);
            return;
        }
        log.info("What's new: " + last + " -> " + version + (show ? ", shown" : ", new install, not shown"));
        // 30.12.2026: спершу новинка про ГК хост (один раз), а зміни, коли її закрито
        if (show) FirstRun.after(() -> HostNews.start(owner, true, () -> {
            if (opens(version)) show(owner, launcher, true);
        }));
        else HostNews.skip();
    }

    /** Чи відкривати зміни самим після оновлення на цю версію. */
    static boolean opens(String version) {
        return !QUIET.equals(version);
    }

    static boolean hasBuilds(Launcher launcher) {
        return com.gummer.launcher.util.DataDirLive.hasBuilds(launcher.getBaseDir());
    }

    /** Вікно зі змінами; {@code afterUpdate} додає вгорі «Лаунчер оновлено до X». */
    public static void show(Window owner, Launcher launcher, boolean afterUpdate) {
        List<Entry> entries = read("en".equals(tr("whatsNew.part")));
        final JDialog d = new JDialog(owner, tr("whatsNew.title"), Dialog.ModalityType.MODELESS); // 29.12.2026: читаєш і одразу пробуєш
        DockUi.single(d, tr("whatsNew.title"));
        d.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE); // 25.12.2026: хрестик лише ховав вікно, і кожне відкриття лишало його в пам'яті
        final Pages pages = new Pages(entries, launcher.getVersion(), afterUpdate, d);
        final JScrollPane scroll = new JScrollPane(pages);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);
        scroll.getViewport().addChangeListener(e -> pages.more());

        JButton close = new JButton(tr("whatsNew.close"));
        close.addActionListener(e -> d.dispose());
        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 12, 10));
        String url = launcher.getProperties().getProperty("sourceCodeUrl");
        if (url != null && !url.trim().isEmpty()) {
            final String all = url.trim() + "/blob/main/" + ("en".equals(tr("whatsNew.part")) ? "CHANGELOG.md#english-changelog" : "CHANGELOG.md");
            JButton history = new JButton(tr("whatsNew.history"));
            history.setToolTipText(all);
            history.addActionListener(e -> SwingHelper.openURL(all, d));
            bottom.add(history);
        }
        bottom.add(close);

        d.getContentPane().setLayout(new BorderLayout());
        d.getContentPane().add(scroll, BorderLayout.CENTER);
        d.getContentPane().add(bottom, BorderLayout.SOUTH);
        d.getRootPane().setDefaultButton(close);
        d.setSize(new Dimension(Math.round(660 * scale()), Math.round(560 * scale())));
        LookUi.center(d, owner);
        SwingUtilities.invokeLater(() -> scroll.getVerticalScrollBar().setValue(0));
        d.setVisible(true);
    }

    /**
     * 23.12.2026: журнал шматками по {@link #PART} пунктів, кожен окремим текстом, і будується, коли до нього лишився екран
     * прокрутки. Одним текстом шість версій розкладались 350 мс у потоці Swing: на стільки завмирав лаунчер.
     */
    private static final class Pages extends JPanel implements Scrollable {
        private static final int PART = 4;
        /** Ще не показані шматки: готовий HTML або картинка. */
        private final java.util.ArrayDeque<Object> left = new java.util.ArrayDeque<Object>();
        private final Window window;
        private boolean busy, guessed;

        Pages(List<Entry> entries, String version, boolean afterUpdate, Window window) {
            super(null);
            this.window = window;
            setOpaque(true);
            setBackground(UIManager.getColor("EditorPane.background"));
            if (afterUpdate || entries.isEmpty()) left.add(html(new ArrayList<Entry>(), version, afterUpdate));
            for (Entry e : entries) {
                for (int i = 0, to; i == 0 || i < e.items.size(); i = to) {
                    to = Math.max(i + 1, Math.min(e.items.size(), i + PART));
                    for (int k = i; k < to; k++) if (e.pics.containsKey(k)) to = k + 1; // картинка одразу під своїм пунктом
                    left.add(part(e, i, Math.min(e.items.size(), to)));
                    if (e.pics.containsKey(to - 1)) left.add(new KitPicture(e.pics.get(to - 1)[1]));
                }
            }
            next();
        }

        private void next() {
            Object o = left.remove();
            add(o instanceof String ? text((String) o) : (Component) o);
        }

        private static String part(Entry e, int from, int to) {
            StringBuilder b = new StringBuilder("<html><body style='margin:0'>");
            if (from == 0) b.append("<h3 style='margin-top:14px;margin-bottom:4px'>").append(e.title).append("</h3>");
            b.append("<ul style='margin-top:0").append(to < e.items.size() ? ";margin-bottom:0" : "").append("'>");
            for (String it : e.items.subList(from, to)) b.append("<li style='margin-bottom:5px'>").append(it).append("</li>");
            return b.append("</ul></body></html>").toString();
        }

        private JEditorPane text(String html) {
            JEditorPane pane = new JEditorPane("text/html", "");
            com.gummer.launcher.look.MacHtml.prepare(pane); // до setText
            // 24.12.2026: курсор нового шматка не прокручує до себе (вікно відкривалось унизу, на старих версіях)
            javax.swing.text.DefaultCaret still = new javax.swing.text.DefaultCaret() {
                @Override
                protected void adjustVisibility(Rectangle r) {
                }
            };
            still.setUpdatePolicy(javax.swing.text.DefaultCaret.NEVER_UPDATE);
            pane.setCaret(still);
            pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
            pane.setFont(UIManager.getFont("Label.font"));
            pane.setText(html);
            pane.setEditable(false);
            pane.setOpaque(false);
            pane.setBorder(BorderFactory.createEmptyBorder(0, 18, 0, 18));
            pane.addHyperlinkListener(e -> {
                if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getURL() != null) {
                    SwingHelper.openURL(e.getURL(), window);
                }
            });
            return pane;
        }

        /** Нижній край близько: наступний шматок. */
        void more() {
            if (busy || left.isEmpty() || !(getParent() instanceof JViewport)) return;
            Rectangle seen = ((JViewport) getParent()).getViewRect();
            if (seen.width <= 0 || getHeight() - seen.y - seen.height > seen.height * 3 / 2) return;
            busy = true;
            SwingUtilities.invokeLater(() -> {
                busy = false;
                if (left.isEmpty()) return;
                next();
                revalidate();
            });
        }

        private int place(int w, boolean set) {
            int y = 14;
            for (Component c : getComponents()) {
                if (c.getWidth() != w) c.setSize(w, Short.MAX_VALUE);
                int h = c.getPreferredSize().height;
                if (set) c.setBounds(0, y, w, h);
                y += h;
            }
            return y + 14;
        }

        @Override
        public Dimension getPreferredSize() {
            int w = getParent() instanceof JViewport ? getParent().getWidth() : 0;
            guessed = w <= 0;
            if (guessed) return new Dimension(600, 10000); // ширини ще немає: не розкладати двічі
            return new Dimension(w, place(w, false));
        }

        @Override
        public void doLayout() {
            place(getWidth(), true);
            if (guessed) SwingUtilities.invokeLater(this::revalidate);
            more();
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
            return Math.max(16, r.height - 32);
        }

        @Override
        public boolean getScrollableTracksViewportWidth() {
            return true;
        }

        @Override
        public boolean getScrollableTracksViewportHeight() {
            return getParent() instanceof JViewport && getParent().getHeight() > getPreferredSize().height;
        }
    }

    private static float scale() {
        Font f = UIManager.getFont("Label.font");
        return f != null ? Math.max(1f, f.getSize2D() / 12f) : 1f;
    }

    static String html(List<Entry> entries, String version, boolean afterUpdate) {
        StringBuilder b = new StringBuilder("<html><body style='margin:0'>");
        if (afterUpdate) {
            b.append("<p style='font-size:1.15em'><b>").append(SwingHelper.htmlEscape(tr("whatsNew.updated", version))).append("</b></p>");
        }
        if (entries.isEmpty() && !afterUpdate) {
            b.append("<p>").append(SwingHelper.htmlEscape(tr("whatsNew.empty"))).append("</p>");
        }
        for (Entry e : entries) {
            b.append("<h3 style='margin-top:14px;margin-bottom:4px'>").append(e.title).append("</h3><ul style='margin-top:0'>");
            for (String it : e.items) b.append("<li style='margin-bottom:5px'>").append(it).append("</li>");
            b.append("</ul>");
        }
        return b.append("</body></html>").toString();
    }

    /** Рядок-картинка під пунктом: {@code ![підпис](docs/images/файл)}. */
    private static final Pattern PIC = Pattern.compile("^!\\[([^\\]]*)\\]\\([^)]*?([^/)]+)\\)$");

    /** Прочитати зміни з ресурсу jar: українська частина чи англійська. */
    static List<Entry> read(boolean english) {
        String text;
        try (InputStream in = WhatsNew.class.getResourceAsStream(RESOURCE)) {
            if (in == null) {
                log.info("What's new: " + RESOURCE + " is not in the jar");
                return new ArrayList<Entry>();
            }
            java.io.ByteArrayOutputStream c = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[16384];
            int n;
            while ((n = in.read(buf)) > 0) c.write(buf, 0, n);
            text = new String(c.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.log(Level.INFO, "What's new: cannot read the changelog", e);
            return new ArrayList<Entry>();
        }
        return parse(text, english);
    }

    static List<Entry> parse(String text, boolean english) {
        List<Entry> out = new ArrayList<Entry>();
        String[] lines = text.replace("\r", "").split("\n");
        boolean inEnglish = false;
        Entry cur = null;
        for (String raw : lines) {
            String line = raw.trim();
            Matcher pic = PIC.matcher(line);
            if (pic.matches()) { // яку лаунчер малювати не вміє, ту видно лише на GitHub
                if (cur != null && !cur.items.isEmpty() && pic.group(2).equals(KitPicture.FILE)) cur.pics.put(cur.items.size() - 1, new String[]{pic.group(2), pic.group(1)});
                continue;
            }
            if (line.startsWith("## ")) {
                String head = line.substring(3).trim();
                if (head.equalsIgnoreCase("English changelog")) {
                    inEnglish = true;
                    if (!english) break;
                    continue;
                }
                if (english) continue;
                if (out.size() >= SHOWN) break;
                cur = new Entry(inline(head));
                out.add(cur);
                continue;
            }
            if (english) {
                if (!inEnglish) continue;
                Matcher m = EN_ENTRY.matcher(line);
                if (m.matches()) {
                    if (out.size() >= SHOWN) break;
                    cur = new Entry(SwingHelper.htmlEscape(m.group(1).trim()));
                    // з 1.46 англійська версія теж список під рядком **версія:**, тоді тексту в самому рядку немає
                    if (!m.group(2).trim().isEmpty()) cur.items.add(inline(m.group(2)));
                    out.add(cur);
                    continue;
                }
                if (!line.startsWith("- ")) continue;
            }
            if (cur == null || line.isEmpty()) continue;
            if (raw.startsWith("  - ") && !cur.items.isEmpty()) {
                // перелік усередині пункту («Панель праворуч» і її розділи)
                int last = cur.items.size() - 1;
                String it = cur.items.get(last), li = "<li>" + inline(line.substring(2)) + "</li></ul>";
                cur.items.set(last, it.endsWith("</ul>") ? it.substring(0, it.length() - 5) + li : it + "<ul style='margin-top:3px;margin-bottom:3px'>" + li);
            } else if (line.startsWith("- ") || line.startsWith("* ")) {
                cur.items.add(inline(line.substring(2)));
            } else if (raw.startsWith("  ") && !cur.items.isEmpty()) {
                int last = cur.items.size() - 1;
                cur.items.set(last, cur.items.get(last) + " " + inline(line));
            } else {
                cur.items.add(inline(line));
            }
        }
        return out;
    }

    /** Розмітка всередині рядка: **жирний**, `код`, [текст](посилання). */
    static String inline(String s) {
        String h = SwingHelper.htmlEscape(s);
        h = h.replaceAll("\\*\\*(.+?)\\*\\*", "<b>$1</b>");
        h = h.replaceAll("`([^`]+)`", "<code>$1</code>");
        h = h.replaceAll("\\[([^\\]]+)\\]\\((https?://[^)\\s]+)\\)", "<a href='$2'>$1</a>");
        h = h.replaceAll("\\[([^\\]]+)\\]\\([^)]*\\)", "$1");
        return h;
    }
}
