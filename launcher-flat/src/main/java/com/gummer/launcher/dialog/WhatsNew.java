package com.gummer.launcher.dialog;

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
    private static final Pattern EN_ENTRY = Pattern.compile("^\\*\\*([^*]+?):\\*\\*\\s*(.*)$");

    private WhatsNew() {
    }

    /** Одна версія: назва і пункти (у HTML, уже з екрануванням). */
    static final class Entry {
        final String title;
        final List<String> items = new ArrayList<String>();

        Entry(String title) {
            this.title = title;
        }
    }

    /** Посилання «Що нового» для бічної панелі, у стилі посилання на код лаунчера. */
    public static JComponent link(final Window owner, final Launcher launcher, final Color normal, final Color hover) {
        final JLabel link = new JLabel(tr("whatsNew.link", launcher.getVersion()));
        link.setFont(link.getFont().deriveFont(Font.BOLD, 12f));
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
        if (version.equals(last)) return;
        boolean show = last != null || hasBuilds(launcher);
        try {
            Files.write(seen.toPath(), version.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            // без запису вікно з'являлося б на кожному старті, тож краще не показати зовсім
            log.log(Level.INFO, "What's new: cannot write " + seen + ", not shown", e);
            return;
        }
        log.info("What's new: " + last + " -> " + version + (show ? ", shown" : ", new install, not shown"));
        if (show) show(owner, launcher, true);
    }

    private static boolean hasBuilds(Launcher launcher) {
        File[] dirs = launcher.getInstancesDir().listFiles(File::isDirectory);
        return dirs != null && dirs.length > 0;
    }

    /** Вікно зі змінами; {@code afterUpdate} додає вгорі «Лаунчер оновлено до X». */
    public static void show(Window owner, Launcher launcher, boolean afterUpdate) {
        List<Entry> entries = read("en".equals(tr("whatsNew.part")));
        final JDialog d = new JDialog(owner, tr("whatsNew.title"), Dialog.ModalityType.APPLICATION_MODAL);
        JEditorPane pane = new JEditorPane("text/html", "");
        com.gummer.launcher.look.MacHtml.prepare(pane); // до setText
        pane.setText(html(entries, launcher.getVersion(), afterUpdate));
        pane.setEditable(false);
        pane.putClientProperty(JEditorPane.HONOR_DISPLAY_PROPERTIES, Boolean.TRUE);
        pane.setFont(UIManager.getFont("Label.font"));
        pane.setBorder(BorderFactory.createEmptyBorder(14, 18, 14, 18));
        pane.addHyperlinkListener(e -> {
            if (e.getEventType() == HyperlinkEvent.EventType.ACTIVATED && e.getURL() != null) {
                SwingHelper.openURL(e.getURL(), d);
            }
        });
        pane.setCaretPosition(0);
        JScrollPane scroll = new JScrollPane(pane);
        scroll.setBorder(BorderFactory.createEmptyBorder());
        scroll.getVerticalScrollBar().setUnitIncrement(16);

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

    private static float scale() {
        Font f = UIManager.getFont("Label.font");
        return f != null ? Math.max(1f, f.getSize2D() / 12f) : 1f;
    }

    static String html(List<Entry> entries, String version, boolean afterUpdate) {
        StringBuilder b = new StringBuilder("<html><body style='margin:0'>");
        if (afterUpdate) {
            b.append("<p style='font-size:1.15em'><b>").append(SwingHelper.htmlEscape(tr("whatsNew.updated", version))).append("</b></p>");
        }
        if (entries.isEmpty()) {
            b.append("<p>").append(SwingHelper.htmlEscape(tr("whatsNew.empty"))).append("</p>");
        }
        for (Entry e : entries) {
            b.append("<h3 style='margin-top:14px;margin-bottom:4px'>").append(e.title).append("</h3><ul style='margin-top:0'>");
            for (String it : e.items) b.append("<li style='margin-bottom:5px'>").append(it).append("</li>");
            b.append("</ul>");
        }
        return b.append("</body></html>").toString();
    }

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
