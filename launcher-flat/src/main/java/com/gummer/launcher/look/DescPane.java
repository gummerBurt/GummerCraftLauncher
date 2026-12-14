package com.gummer.launcher.look;

import com.gummer.launcher.manage.DescTranslate;

import net.miginfocom.swing.MigLayout;

import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JTextArea;
import javax.swing.Timer;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.util.function.Consumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 14.12.2026: опис мода, що перекладається ({@link DescTranslate}). Поки перекладу немає, на місці опису біжать три
 * крапки, оригінал перед перекладом не показується. Місце під опис одразу таке, як для оригіналу, тож картки не
 * стрибають. Під перекладеним описом окремий рядок {@link #toggle}: примітка
 * «Машинний переклад» і посилання, яке показує оригінал і назад (у рядку метаданих він обрізав автора і завантаження).
 */
public final class DescPane extends JPanel {

    /** Довше не чекати: показати оригінал (переклад, що прийде пізніше, буде з кешу наступного разу). */
    private static final int WAIT_MS = 12_000;

    private final JComponent view;
    private final Consumer<String> setter;
    private final String original;
    private final Loading.Dots dots = new Loading.Dots();
    /** Примітка «Машинний переклад» і посилання «Показати оригінал»; сховано, поки перекладу немає. */
    public final JPanel toggle = new JPanel(new MigLayout("insets 0, gap 6, hidemode 3", "[][]", "[]"));
    private final JLabel note = new JLabel(tr("desc.auto"));
    private final JLabel link = new JLabel();
    private String translated;
    private boolean showOriginal;
    private boolean waiting;
    /** 14.12.2026: опис чекав на переклад; не прийшов (ліміт, сервер): місце під примітку лишити, інакше картки їдуть угору. */
    private boolean waited;

    /** Опис у текстовому полі; {@code max} символів у картці. */
    public static DescPane of(JTextArea area, String original, String name, int max) {
        return new DescPane(area, s -> area.setText(cut(LookUi.plainText(LookUi.stripHtml(s)).replaceAll("\\s*\\n\\s*", " ").trim(), max)),
                original, name);
    }

    /**
     * @param view   компонент опису, у ньому вже оригінал
     * @param setter поставити в нього інший текст
     */
    public DescPane(JComponent view, Consumer<String> setter, String original, String name) {
        super(null);
        this.view = view;
        this.setter = setter;
        this.original = original;
        setOpaque(false);
        add(view);
        add(toggle);
        toggle.setVisible(false);
        toggle.setOpaque(false);
        note.setFont(view.getFont().deriveFont(11.5f));
        note.setForeground(LookTheme.palette().text3);
        note.setToolTipText(tr("desc.autoTip"));
        link.setFont(note.getFont());
        link.setText(tr("desc.showOriginal"));
        link.setForeground(LookTheme.palette().accent);
        link.setCursor(Cursor.getPredefinedCursor(Cursor.HAND_CURSOR));
        toggle.add(note);
        toggle.add(link);
        link.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                showOriginal = !showOriginal;
                refresh();
            }
        });
        String plain = LookUi.plainText(LookUi.stripHtml(original == null ? "" : original));
        String ready = DescTranslate.cached(plain, name);
        if (ready != null) {
            translated = ready;
            refresh();
            return;
        }
        if (!DescTranslate.wanted(plain)) return;
        waiting = true;
        waited = true;
        view.setVisible(false);
        dots.setFont(view.getFont());
        dots.setForeground(view.getForeground());
        dots.busy("");
        add(dots);
        Timer limit = new Timer(WAIT_MS, e -> finish(null));
        limit.setRepeats(false);
        limit.start();
        DescTranslate.request(plain, name, s -> {
            limit.stop();
            finish(s);
        });
    }

    private void finish(String text) {
        if (!waiting) return;
        waiting = false;
        dots.idle("");
        remove(dots);
        view.setVisible(true);
        translated = text;
        refresh();
    }

    private void refresh() {
        if (translated != null) {
            setter.accept(showOriginal ? original : translated);
            note.setVisible(!showOriginal); // над оригіналом примітка була б неправдою
            link.setText(tr(showOriginal ? "desc.showTranslation" : "desc.showOriginal"));
            toggle.setVisible(true);
        }
        revalidate();
        repaint();
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).trim() + "…";
    }

    @Override
    public void doLayout() {
        int row = noteHeight();
        view.setBounds(0, 0, getWidth(), getHeight() - row);
        Dimension t = toggle.getPreferredSize();
        toggle.setBounds(0, getHeight() - t.height, Math.min(getWidth(), t.width), t.height);
        if (waiting) dots.setBounds(0, 0, Math.min(getWidth(), dots.getPreferredSize().width), dots.getPreferredSize().height);
    }

    /** Рядок примітки: місце під нього є вже під час крапок, щоб картка не стрибала. */
    private int noteHeight() {
        return waited || translated != null ? toggle.getPreferredSize().height + 2 : 0;
    }

    private Dimension withNote(Dimension d) {
        return new Dimension(d.width, d.height + noteHeight());
    }

    @Override
    public Dimension getPreferredSize() {
        return withNote(view.getPreferredSize());
    }

    @Override
    public Dimension getMinimumSize() {
        return withNote(view.getMinimumSize());
    }
}
