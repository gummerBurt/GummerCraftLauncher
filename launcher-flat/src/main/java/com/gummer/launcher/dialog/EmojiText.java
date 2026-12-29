/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.formdev.flatlaf.ui.FlatTextAreaUI;
import com.formdev.flatlaf.ui.FlatTextFieldUI;

import javax.swing.*;
import javax.swing.event.DocumentEvent;
import javax.swing.text.*;
import javax.swing.undo.UndoManager;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.font.FontRenderContext;
import java.awt.geom.Rectangle2D;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Поле, у якому пишуть, з кольоровими емодзі.
 * <p>
 * 29.12.2026 (гаммер: «паличка в кінці слова наче лівіше ніж має бути, доданий емодзі наче зменшує текст (інколи, не
 * завжди)»). Два заміри на 100, 125 і 150%:
 * <ul>
 * <li>щойно в поле потрапляв емодзі, Java назавжди (до закриття вікна) переводила документ на розкладку для складного
 * письма ({@code i18n}): вона малює літери обрисами, без ClearType, на піксель правіше і тонше. Тому тут рядки розкладає і
 * малює власний {@link Lines}: літери завжди тим самим звичайним текстом, емодзі сталої ширини;</li>
 * <li>курсор стояв рівно там, де кінчається чорнило літери (проміжок 0), а Java ще й відкидала дробову частину його
 * місця. Тепер {@link Bar} ставить його на цілий піксель екрана, вгору, з проміжком.</li>
 * </ul>
 */
final class EmojiText {

    private EmojiText() {
    }

    /** Розкладка для письма справа наліво лишається за Java: там порядок літер на екрані інший. */
    private static boolean rtl(Document d) {
        try {
            char[] c = d.getText(0, d.getLength()).toCharArray();
            return java.text.Bidi.requiresBidi(c, 0, c.length);
        } catch (BadLocationException e) {
            return false;
        }
    }

    /** Поле на кілька рядків. */
    static final class AreaUI extends FlatTextAreaUI {
        @Override
        public View create(Element e) {
            return rtl(e.getDocument()) ? super.create(e) : new Lines(e);
        }

        @Override
        protected Caret createCaret() {
            return new Bar();
        }

        @Override
        protected void installKeyboardActions() {
            super.installKeyboardActions();
            keys(getComponent());
        }
    }

    /** Поле на один рядок: малює його Java, але без переходу на обриси, а емодзі ставить {@link Emoji#typed}. */
    static final class FieldUI extends FlatTextFieldUI {
        @Override
        public View create(Element e) {
            return rtl(e.getDocument()) ? super.create(e) : new FieldView(e) {
                @Override
                public int getNextVisualPositionFrom(int pos, Position.Bias b, Shape a, int direction, Position.Bias[] ret) throws BadLocationException {
                    int to = step(getDocument(), pos, direction);
                    if (to < 0) return super.getNextVisualPositionFrom(pos, b, a, direction, ret);
                    ret[0] = Position.Bias.Forward;
                    return to;
                }
            };
        }

        @Override
        protected Caret createCaret() {
            return new Bar();
        }

        @Override
        protected void installKeyboardActions() {
            super.installKeyboardActions();
            keys(getComponent());
        }
    }

    // ------------------------------------------------------------------ кроки по емодзі

    /** Стрілка ліворуч чи праворуч переступає емодзі цілим; -1: крок не про це. */
    private static int step(Document d, int pos, int direction) throws BadLocationException {
        if (pos < 0) return -1;
        if (direction == SwingConstants.EAST) return pos >= d.getLength() ? pos : next(d.getText(0, d.getLength()), pos);
        if (direction == SwingConstants.WEST) return pos == 0 ? 0 : prev(d.getText(0, Math.min(pos, d.getLength())), pos);
        return -1;
    }

    /** Де кінчається знак, що починається з {@code i}. */
    static int next(String s, int i) {
        if (i >= s.length()) return s.length();
        return Math.min(s.length(), i + (Emoji.named(s, i) != null ? Emoji.span(s, i) : Character.charCount(s.codePointAt(i))));
    }

    /** Де починається знак, що кінчається перед {@code i}. */
    static int prev(String s, int i) {
        int from = Math.max(0, Math.min(i, s.length()) - 16); // найдовший складений емодзі коротший
        if (from > 0 && Character.isLowSurrogate(s.charAt(from))) from--;
        for (int k = from; k < i; ) {
            int n = next(s, k);
            if (n >= i) return k;
            k = n;
        }
        return Math.max(0, i - 1);
    }

    /** Backspace і Delete стирають емодзі цілим, Ctrl+Z і Ctrl+Y скасовують і повертають. */
    private static void keys(final JTextComponent t) {
        ActionMap was = t.getActionMap();
        final Action back = was.get(DefaultEditorKit.deletePrevCharAction), del = was.get(DefaultEditorKit.deleteNextCharAction);
        ActionMap am = new javax.swing.plaf.ActionMapUIResource();
        am.setParent(SwingUtilities.getUIActionMap(t));
        am.put(DefaultEditorKit.deletePrevCharAction, whole(t, back, true));
        am.put(DefaultEditorKit.deleteNextCharAction, whole(t, del, false));
        am.put("gc.undo", action(() -> undo(t, false)));
        am.put("gc.redo", action(() -> undo(t, true)));
        SwingUtilities.replaceUIActionMap(t, am);
        InputMap im = new javax.swing.plaf.InputMapUIResource();
        im.setParent(SwingUtilities.getUIInputMap(t, JComponent.WHEN_FOCUSED));
        int cmd = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac") ? InputEvent.META_DOWN_MASK : InputEvent.CTRL_DOWN_MASK;
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, cmd), "gc.undo");
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_Y, cmd), "gc.redo");
        im.put(KeyStroke.getKeyStroke(KeyEvent.VK_Z, cmd | InputEvent.SHIFT_DOWN_MASK), "gc.redo");
        SwingUtilities.replaceUIInputMap(t, JComponent.WHEN_FOCUSED, im);
        if (t.getClientProperty(UNDO) == null) {
            final UndoManager u = new UndoManager();
            u.setLimit(300);
            t.putClientProperty(UNDO, u);
            t.getDocument().addUndoableEditListener(u);
            t.addPropertyChangeListener("document", e -> {
                if (e.getOldValue() instanceof Document) ((Document) e.getOldValue()).removeUndoableEditListener(u);
                if (e.getNewValue() instanceof Document) ((Document) e.getNewValue()).addUndoableEditListener(u);
                u.discardAllEdits();
            });
        }
    }

    private static final String UNDO = "gc.undo";

    private static Action action(final Runnable r) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                r.run();
            }
        };
    }

    private static Action whole(final JTextComponent t, final Action usual, final boolean back) {
        return new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int at = t.getCaretPosition();
                if (t.isEditable() && t.isEnabled() && t.getSelectionStart() == t.getSelectionEnd()) {
                    String s = t.getText();
                    int a = back ? prev(s, at) : at, b = back ? at : next(s, at);
                    if (b - a > 1) {
                        try {
                            t.getDocument().remove(a, b - a);
                        } catch (BadLocationException x) {
                            // текст щойно змінився
                        }
                        return;
                    }
                }
                if (usual != null) usual.actionPerformed(e);
            }
        };
    }

    private static void undo(JTextComponent t, boolean redo) {
        UndoManager u = (UndoManager) t.getClientProperty(UNDO);
        if (u == null || !t.isEditable()) return;
        if (redo ? u.canRedo() : u.canUndo()) {
            if (redo) u.redo();
            else u.undo();
        }
    }

    /** Поле показує вже інший текст (надіслано, інша розмова): Ctrl+Z не має повертати попередній. */
    static void forget(JTextComponent t) {
        UndoManager u = (UndoManager) t.getClientProperty(UNDO);
        if (u != null) u.discardAllEdits();
    }

    // ------------------------------------------------------------------ курсор

    /** Курсор на цілому пікселі екрана, праворуч від чорнила літери. */
    static final class Bar extends DefaultCaret {
        private static final int ROOM = 3;
        /** Під час попередньої зміни щось було виділено. */
        private boolean marked;

        /**
         * 29.12.2026 (гаммер: «виділення зламане», на знімку синє починалось і кінчалось посеред літер): Java стирає старе
         * виділення лише там, де його намалював її власний рядок, а тут рядки малює {@link Lines}. Коли виділення
         * меншало чи знімалось кліком, від нього лишались синій слід і вирізи там, де блимав курсор. Тепер кожна зміна
         * виділення малює все поле.
         */
        @Override
        protected void fireStateChanged() {
            super.fireStateChanged();
            boolean now = getDot() != getMark();
            if (now || marked) all();
            marked = now;
        }

        @Override
        public void setSelectionVisible(boolean on) {
            boolean was = isSelectionVisible();
            super.setSelectionVisible(on);
            if (was != on && getDot() != getMark()) all();
        }

        private void all() {
            JTextComponent t = getComponent();
            if (t != null) t.repaint();
        }

        private Rectangle2D place(Graphics2D g) {
            JTextComponent t = getComponent();
            if (t == null || t.getUI() == null) return null;
            try {
                Rectangle2D r = null;
                View v = t.getUI().getRootView(t);
                Insets in = t.getInsets();
                Rectangle a = new Rectangle(in.left, in.top, t.getWidth() - in.left - in.right, t.getHeight() - in.top - in.bottom);
                if (v.getViewCount() > 0 && v.getView(0) instanceof Lines) r = ((Lines) v.getView(0)).at(getDot(), a);
                if (r == null) r = t.modelToView(getDot());
                if (r == null) return null;
                double k = g == null ? 1 : Math.max(0.5, Math.abs(g.getTransform().getScaleX())), tx = g == null ? 0 : g.getTransform().getTranslateX();
                double w = Math.max(1, Math.round(1.25 * k)); // пікселів екрана
                double x = Math.ceil(r.getX() * k + tx - 0.01) + (getDot() > 0 ? Math.round(0.6 * k) : 0);
                double end = Math.floor((t.getWidth() - in.right) * k + tx) - w;
                if (r.getX() > in.left) x = Math.min(x, Math.max(end, Math.ceil(in.left * k + tx)));
                return new Rectangle2D.Double((x - tx) / k, r.getY() + 1, w / k, Math.max(4, r.getHeight() - 2));
            } catch (BadLocationException e) {
                return null;
            }
        }

        @Override
        protected synchronized void damage(Rectangle r) {
            if (r == null) return;
            x = r.x - ROOM;
            y = r.y;
            width = 2 * ROOM + 3;
            height = r.height;
            repaint();
        }

        @Override
        public void paint(Graphics g0) {
            if (!isVisible() || !(g0 instanceof Graphics2D)) return;
            JTextComponent t = getComponent();
            Graphics2D g = (Graphics2D) g0.create();
            Rectangle2D r = place(g);
            if (r != null) {
                if (!contains(r.getBounds())) { // текст над курсором перерозкладено: межі, які він сам стирає, застаріли
                    x = (int) Math.floor(r.getX()) - ROOM;
                    y = (int) Math.floor(r.getY()) - 1;
                    width = 2 * ROOM + 3;
                    height = (int) Math.ceil(r.getHeight()) + 2;
                }
                g.setColor(t.getCaretColor() != null ? t.getCaretColor() : t.getForeground());
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_OFF);
                g.fill(r);
            }
            g.dispose();
        }
    }

    // ------------------------------------------------------------------ рядки

    /** Текст поля: перенос по словах, емодзі картинками, усі місця дробові і ті самі, що намальовано. */
    static final class Lines extends View {
        /** Рядок: від якого знака, до якого (без нього), де в ньому кінчається кожен знак. */
        private static final class Line {
            int from, to;
            float[] x;
        }

        private final List<Line> lines = new ArrayList<Line>();
        private String text = "";
        private float width = -1;
        private FontMetrics fm;
        private Font font;
        private final Map<Integer, Float> adv = new HashMap<Integer, Float>();
        private boolean stale = true;

        Lines(Element e) {
            super(e);
        }

        private boolean wraps() {
            Container c = getContainer();
            return !(c instanceof JTextArea) || ((JTextArea) c).getLineWrap();
        }

        /** Сторона картинки емодзі: трохи вища за літери, але рядок від неї не росте. */
        private int side() {
            return Math.min(fm.getHeight(), Math.max(14, Math.round(font.getSize2D() * 1.3f)));
        }

        private float advance(String s, int i, int end) {
            if (Emoji.named(s, i) != null) return side() + 1.5f;
            int cp = s.codePointAt(i);
            if (cp == '\n') return 0;
            if (cp == '\t') return 4 * advance(" ", 0, 1);
            Float w = adv.get(cp);
            if (w == null) adv.put(cp, w = (float) font.getStringBounds(s.substring(i, end), fm.getFontRenderContext()).getWidth());
            return w;
        }

        private void layout() {
            Container c = getContainer();
            if (c == null) return;
            Font f = c.getFont();
            FontMetrics m = c.getFontMetrics(f);
            FontRenderContext was = fm == null ? null : fm.getFontRenderContext();
            boolean same = f.equals(font) && was != null && was.equals(m.getFontRenderContext());
            if (!stale && same) return;
            if (!same) adv.clear();
            font = f;
            fm = m;
            stale = false;
            Document d = getDocument();
            try {
                text = d.getText(0, d.getLength());
            } catch (BadLocationException e) {
                text = "";
            }
            lines.clear();
            float max = wraps() && width > 0 ? width : Float.MAX_VALUE;
            int n = text.length(), from = 0;
            float[] w = new float[n];
            while (true) {
                float x = 0;
                int i = from, word = -1; // word: де починається останнє слово цього рядка
                boolean broke = false;
                while (i < n && text.charAt(i) != '\n') {
                    int e = next(text, i);
                    float a = advance(text, i, e);
                    boolean space = text.charAt(i) == ' ' || text.charAt(i) == '\t';
                    // пробіли в кінці рядка звисають за край, як у кожному текстовому полі
                    if (!space && x + a > max && i > from) {
                        if (word > from) i = word;
                        broke = true;
                        break;
                    }
                    x += a;
                    for (int k = i; k < e; k++) w[k] = k == e - 1 ? a : 0;
                    if (space) word = e;
                    i = e;
                }
                Line l = new Line();
                l.from = from;
                l.to = i;
                l.x = new float[i - from + 1];
                float at = 0;
                for (int k = from; k < i; k++) {
                    at += w[k];
                    l.x[k - from + 1] = at;
                }
                lines.add(l);
                if (broke) {
                    from = i;
                    continue;
                }
                if (i >= n) return;
                from = i + 1; // після переносу рядка, навіть коли далі порожньо
            }
        }

        private Line line(int pos) {
            for (int i = lines.size() - 1; i >= 0; i--) if (pos >= lines.get(i).from) return lines.get(i);
            return lines.get(0);
        }

        Rectangle2D at(int pos, Rectangle a) {
            layout();
            if (lines.isEmpty()) return null;
            Line l = line(pos);
            float x = l.x[Math.max(0, Math.min(l.x.length - 1, pos - l.from))];
            return new Rectangle2D.Float(a.x + (wraps() ? Math.min(x, a.width) : x), a.y + lines.indexOf(l) * fm.getHeight(), 1, fm.getHeight());
        }

        @Override
        public Shape modelToView(int pos, Shape a, Position.Bias b) throws BadLocationException {
            Rectangle2D r = at(pos, a.getBounds());
            if (r == null) return a;
            return r;
        }

        @Override
        public int viewToModel(float x, float y, Shape a, Position.Bias[] bias) {
            bias[0] = Position.Bias.Forward;
            layout();
            if (lines.isEmpty()) return 0;
            Rectangle r = a.getBounds();
            int n = (int) Math.floor((y - r.y) / fm.getHeight());
            if (n < 0) return 0;
            if (n >= lines.size()) return text.length();
            Line l = lines.get(n);
            float want = x - r.x;
            for (int i = l.from; i < l.to; ) {
                int e = Math.min(l.to, next(text, i));
                float a0 = l.x[i - l.from], a1 = l.x[e - l.from];
                if (want < (a0 + a1) / 2) return i;
                i = e;
            }
            // кінець перенесеного рядка це вже початок наступного, тож курсор стає перед останнім пробілом
            boolean wrapped = n + 1 < lines.size() && lines.get(n + 1).from == l.to && l.to > l.from;
            return wrapped ? prev(text, l.to) : l.to;
        }

        @Override
        public int getNextVisualPositionFrom(int pos, Position.Bias b, Shape a, int direction, Position.Bias[] ret) throws BadLocationException {
            int to = step(getDocument(), pos, direction);
            if (to < 0) return super.getNextVisualPositionFrom(pos, b, a, direction, ret);
            ret[0] = Position.Bias.Forward;
            return to;
        }

        @Override
        public float getPreferredSpan(int axis) {
            layout();
            if (fm == null) return 0;
            if (axis == Y_AXIS) return Math.max(1, lines.size()) * fm.getHeight();
            float w = 0;
            for (Line l : lines) w = Math.max(w, l.x[l.x.length - 1]);
            return w + 2;
        }

        @Override
        public float getMinimumSpan(int axis) {
            return axis == X_AXIS && wraps() ? 0 : getPreferredSpan(axis);
        }

        @Override
        public float getMaximumSpan(int axis) {
            return axis == X_AXIS ? Integer.MAX_VALUE : getPreferredSpan(axis);
        }

        @Override
        public int getResizeWeight(int axis) {
            return axis == X_AXIS ? 1 : 0;
        }

        @Override
        public void setSize(float w, float h) {
            if (w == width || w <= 0) return;
            width = w;
            if (wraps()) again();
        }

        /** Перерозкласти; висота інша: поле росте чи стискається. */
        private void again() {
            int was = lines.size();
            stale = true;
            layout();
            if (lines.size() != was) preferenceChanged(null, false, true);
            else if (!wraps()) preferenceChanged(null, true, false);
            Container c = getContainer();
            if (c != null) c.repaint();
        }

        @Override
        public void insertUpdate(DocumentEvent e, Shape a, ViewFactory f) {
            again();
        }

        @Override
        public void removeUpdate(DocumentEvent e, Shape a, ViewFactory f) {
            again();
        }

        @Override
        public void changedUpdate(DocumentEvent e, Shape a, ViewFactory f) {
            again();
        }

        @Override
        public void paint(Graphics g0, Shape a) {
            Rectangle r = a.getBounds();
            if (r.width != width && r.width > 0) setSize(r.width, r.height);
            layout();
            JTextComponent t = (JTextComponent) getContainer();
            Graphics2D g = (Graphics2D) g0.create();
            com.gummer.launcher.look.TextAA.apply(g);
            g.setFont(font);
            int s0 = t.getSelectionStart(), s1 = t.getSelectionEnd(), h = fm.getHeight();
            boolean marks = s0 != s1 && t.getCaret() != null && t.getCaret().isSelectionVisible();
            double cap = font.createGlyphVector(fm.getFontRenderContext(), "Н").getVisualBounds().getHeight();
            Rectangle clip = g.getClipBounds();
            Color fg = t.isEnabled() ? t.getForeground() : t.getDisabledTextColor();
            for (int n = 0; n < lines.size(); n++) {
                Line l = lines.get(n);
                int y = r.y + n * h;
                if (clip != null && (y + h < clip.y || y > clip.y + clip.height)) continue;
                int a0 = Math.max(s0, l.from), a1 = Math.min(s1, l.to);
                boolean on = marks && (a0 < a1 || s0 <= l.to && s1 > l.to);
                if (on) {
                    float x0 = l.x[Math.max(0, Math.min(a0, l.to) - l.from)], x1 = l.x[Math.max(0, a1 - l.from)];
                    if (s1 > l.to) x1 = Math.max(x1 + 5, x0 + 5); // виділено і перенос рядка
                    g.setColor(t.getSelectionColor());
                    g.fill(new Rectangle2D.Float(r.x + x0, y, Math.min(x1, r.width) - x0, h));
                }
                int run = l.from;
                for (int i = l.from; i <= l.to; ) {
                    boolean edge = i == l.to || marks && (i == s0 || i == s1);
                    String name = i < l.to ? Emoji.named(text, i) : null;
                    boolean tab = i < l.to && text.charAt(i) == '\t';
                    if ((edge || name != null || tab) && i > run) {
                        g.setColor(marks && run >= s0 && run < s1 && t.getSelectedTextColor() != null ? t.getSelectedTextColor() : fg);
                        g.drawString(text.substring(run, i), r.x + l.x[run - l.from], y + fm.getAscent());
                    }
                    if (edge || name != null || tab) run = i;
                    if (i == l.to) break;
                    int e = Math.min(l.to, next(text, i));
                    if (name != null) {
                        int px = side();
                        // по середині великих літер того самого рядка
                        Emoji.icon(name, px).paintIcon(t, g, Math.round(r.x + l.x[i - l.from] + 0.5f), (int) Math.round(y + fm.getAscent() - cap / 2 - px / 2.0));
                    }
                    if (name != null || tab) run = e;
                    i = e;
                }
            }
            g.dispose();
        }
    }
}
