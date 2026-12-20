/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher.swing;

import com.gummer.launcher.util.SplashLoader;
import com.skcraft.launcher.dialog.ConsoleFrame;
import com.skcraft.launcher.util.LimitLinesDocumentListener;
import com.skcraft.launcher.util.SimpleLogFormatter;

import javax.swing.*;
import javax.swing.text.*;
import java.awt.*;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.util.logging.Handler;
import java.util.logging.Level;
import java.util.logging.LogRecord;
import java.util.logging.Logger;

import static org.apache.commons.io.IOUtils.closeQuietly;

/**
 * A simple message log.
 */
public class MessageLog extends JPanel {

    /** 19.12.2026: посилання в рядку журналу, клікабельне (див. {@link #log}). */
    private static final java.util.regex.Pattern URL = java.util.regex.Pattern.compile("https?://[^\\s\"'<>]+[^\\s\"'<>.,;:!?)]");
    private static final Object LINK = new Object() {
        @Override
        public String toString() {
            return "gummer-link";
        }
    };

    private static final Logger rootLogger = Logger.getLogger("");

    private final int numLines;
    private final boolean colorEnabled;
    private ConsoleFrame consoleFrame;

    protected JTextComponent textComponent;
    protected Document document;

    private Handler loggerHandler;
    protected final SimpleAttributeSet defaultAttributes = new SimpleAttributeSet();
    protected final SimpleAttributeSet highlightedAttributes;
    protected final SimpleAttributeSet errorAttributes;
    protected final SimpleAttributeSet infoAttributes;
    protected final SimpleAttributeSet debugAttributes;

    private final String[] splashDismissals;

    public MessageLog(int numLines, boolean colorEnabled, ConsoleFrame consoleFrame) {
        this.numLines = numLines;
        this.colorEnabled = colorEnabled;
        this.consoleFrame = consoleFrame;

        this.highlightedAttributes = new SimpleAttributeSet();
        StyleConstants.setForeground(highlightedAttributes, new Color(0xFF7F00));

        this.errorAttributes = new SimpleAttributeSet();
        StyleConstants.setForeground(errorAttributes, new Color(0xFF0000));
        this.infoAttributes = new SimpleAttributeSet();
        this.debugAttributes = new SimpleAttributeSet();

        splashDismissals = SplashLoader.getSplashScreenClientDismissals();

        setLayout(new BorderLayout());

        initComponents();
    }

    private void initComponents() {
        // 19.12.2026 (тест 1.46): завжди JTextPane (раніше без кольорів JTextArea), щоб посилання було синім і підкресленим
        // і в журналі без кольорів; решта тексту там одного кольору (defaultAttributes), рядки переносяться як раніше
        JTextPane text = new JTextPane() {
            @Override
            public boolean getScrollableTracksViewportWidth() {
                return true;
            }
        };
        this.textComponent = text;

        // 19.12.2026 (тест 1.46, гаммер: «досі є оте неклікабельне посилання для завантаження логів»): посилання в журналі
        // (лог у сховищі після «відправити лог») відкривається кліком, над ним курсор-рука. Посилання шукається в тексті
        // рядка під курсором, а не за стилем
        final JTextComponent tc = textComponent;
        java.awt.event.MouseAdapter links = new java.awt.event.MouseAdapter() {
            @Override
            public void mouseClicked(java.awt.event.MouseEvent e) {
                String url = SwingUtilities.isLeftMouseButton(e) ? linkAt(tc, e.getPoint()) : null;
                if (url != null) SwingHelper.openURL(url, tc);
            }

            @Override
            public void mouseMoved(java.awt.event.MouseEvent e) {
                tc.setCursor(linkAt(tc, e.getPoint()) != null ? Cursor.getPredefinedCursor(Cursor.HAND_CURSOR) : Cursor.getDefaultCursor());
            }
        };
        tc.addMouseListener(links);
        tc.addMouseMotionListener(links);
        textComponent.setFont(new JLabel().getFont());
        textComponent.setEditable(false);
        textComponent.setComponentPopupMenu(TextFieldPopupMenu.INSTANCE);
        DefaultCaret caret = (DefaultCaret) textComponent.getCaret();
        caret.setUpdatePolicy(DefaultCaret.NEVER_UPDATE);
        document = textComponent.getDocument();
        document.addDocumentListener(new LimitLinesDocumentListener(numLines, true));

        JScrollPane scrollText = new JScrollPane(textComponent);
        scrollText.setBorder(null);
        scrollText.setVerticalScrollBarPolicy(
                ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
        scrollText.setHorizontalScrollBarPolicy(
                ScrollPaneConstants.HORIZONTAL_SCROLLBAR_NEVER);

        add(scrollText, BorderLayout.CENTER);
    }

    /** Посилання під точкою {@code p} у тексті журналу, або null. */
    static String linkAt(JTextComponent tc, Point p) {
        try {
            @SuppressWarnings("deprecation") int pos = tc.viewToModel(p);
            if (pos < 0) return null;
            @SuppressWarnings("deprecation") Rectangle r = tc.modelToView(pos);
            if (r == null || Math.abs(r.getCenterY() - p.y) > r.getHeight()) return null; // нижче за останній рядок
            Document d = tc.getDocument();
            Element line = d.getDefaultRootElement().getElement(d.getDefaultRootElement().getElementIndex(pos));
            int start = line.getStartOffset();
            String text = d.getText(start, line.getEndOffset() - start);
            java.util.regex.Matcher m = URL.matcher(text);
            while (m.find()) {
                if (pos >= start + m.start() && pos < start + m.end()) return m.group();
            }
        } catch (BadLocationException | RuntimeException ignored) {
            // не посилання
        }
        return null;
    }

    public String getPastableText() {
        return pastable(textComponent.getText());
    }

    /** Потоки, які читають вивід гри, і сам вивід без вікна (його очищає закриття консолі), до {@link #CAPTURE_MAX}. */
    private final java.util.List<Thread> consumers = new java.util.concurrent.CopyOnWriteArrayList<Thread>();
    private final StringBuilder captured = new StringBuilder();
    private static final int CAPTURE_MAX = 512 * 1024;

    /**
     * 07.12.2026 (тікет #301): повний вивід гри після її закриття. Вивід читають окремі потоки, а у вікно він потрапляє ще
     * пізніше, через EDT. Коли Java не стартує і закривається за частки секунди, {@link #getPastableText} одразу після
     * {@code waitFor} повертав порожній текст (проба: 15 разів з 15), і причина, яку Java написала, губилась: у лаунчері
     * «Причину визначити не вдалося», у зверненні порожній game-console.log. Чекає кінця читання, не довше {@code ms}.
     * Не з EDT.
     */
    public String textAfterExit(long ms) {
        long until = System.currentTimeMillis() + ms;
        try {
            for (Thread t : consumers) {
                long left = until - System.currentTimeMillis();
                if (left <= 0) break;
                t.join(left);
            }
            final java.util.concurrent.CountDownLatch drawn = new java.util.concurrent.CountDownLatch(1);
            SwingUtilities.invokeLater(drawn::countDown);
            drawn.await(Math.max(200L, until - System.currentTimeMillis()), java.util.concurrent.TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        String shown = getPastableText();
        String raw;
        synchronized (captured) {
            raw = captured.toString();
        }
        raw = pastable(raw);
        // у вікні є ще рядки лаунчера, тож воно довше; коротше означає, що його очистили чи не встигли намалювати
        return shown.length() >= raw.length() ? shown : raw;
    }

    private static String pastable(String source) {
        String text = source.replaceAll("[\r\n]+", "\n");
        text = text.replaceAll("Session ID is [A-Fa-f0-9]+", "Session ID is [redacted]");
        text = text.replaceAll("--uuid, [A-Fa-f0-9_.-]+", "--uuid, [redacted]");
        text = text.replaceAll("(--accessToken,\\s*)[^,]+", "$1[redacted]");
        return text;
    }

    public void clear() {
        textComponent.setText("");
    }

    /**
     * Log a message given the {@link javax.swing.text.AttributeSet}.
     *
     * @param line line
     * @param attributes attribute set, or null for none
     */
    public void log(final String line, AttributeSet attributes) {
        final Document d = document;
        final JTextComponent t = textComponent;
        if (colorEnabled) {
            if (line.startsWith("(!!)")) {
                attributes = highlightedAttributes;
            }
        }
        final AttributeSet a = attributes;

        SwingUtilities.invokeLater(new Runnable() {
            @Override
            public void run() {
                try {
                    AttributeSet base = (a != null && colorEnabled) ? a : defaultAttributes;
                    // 19.12.2026 (тест 1.46, гаммер: «досі є оте неклікабельне посилання для завантаження логів»): посилання
                    // в рядку (лог у сховищі після «відправити лог») синє, підкреслене і відкривається кліком
                    java.util.regex.Matcher m = URL.matcher(line);
                    int from = 0;
                    while (m != null && m.find()) {
                        d.insertString(d.getLength(), line.substring(from, m.start()), base);
                        SimpleAttributeSet link = new SimpleAttributeSet(base);
                        StyleConstants.setForeground(link, new Color(0x4DA3FF));
                        StyleConstants.setUnderline(link, true);
                        link.addAttribute(LINK, m.group());
                        d.insertString(d.getLength(), m.group(), link);
                        from = m.end();
                    }
                    d.insertString(d.getLength(), line.substring(from), base);
                    t.setCaretPosition(d.getLength());
                } catch (BadLocationException ble) {

                }
            }
        });
    }

    /**
     * Get an output stream that can be written to.
     *
     * @return output stream
     */
    public ConsoleOutputStream getOutputStream() {
        return getOutputStream((AttributeSet) null);
    }

    /**
     * Get an output stream with the given attribute set.
     *
     * @param attributes attributes
     * @return output stream
     */
    public ConsoleOutputStream getOutputStream(AttributeSet attributes) {
        return new ConsoleOutputStream(attributes);
    }

    /**
     * Get an output stream using the give color.
     *
     * @param color color to use
     * @return output stream
     */
    public ConsoleOutputStream getOutputStream(Color color) {
        SimpleAttributeSet attributes = new SimpleAttributeSet();
        StyleConstants.setForeground(attributes, color);
        return getOutputStream(attributes);
    }

    /**
     * Consume an input stream and print it to the dialog. The consumer
     * will be in a separate daemon thread.
     *
     * @param from stream to read
     */
    public void consume(InputStream from) {
        consume(from, getOutputStream());
    }

    /**
     * Consume an input stream and print it to the dialog. The consumer
     * will be in a separate daemon thread.
     *
     * @param from stream to read
     * @param color color to use
     */
    public void consume(InputStream from, Color color) {
        consume(from, getOutputStream(color));
    }

    /**
     * Consume an input stream and print it to the dialog. The consumer
     * will be in a separate daemon thread.
     *
     * @param from stream to read
     * @param attributes attributes
     */
    public void consume(InputStream from, AttributeSet attributes) {
        consume(from, getOutputStream(attributes));
    }

    /**
     * Internal method to consume a stream.
     *
     * @param from stream to consume
     * @param outputStream console stream to write to
     */
    private void consume(InputStream from, ConsoleOutputStream outputStream) {
        final InputStream in = from;
        // 18.12.2026 (#479, #485): у вікно UTF-8 (інакше літери поза кодуванням Windows стають «?»)
        final PrintWriter out = new PrintWriter(new java.io.OutputStreamWriter(outputStream,
                java.nio.charset.StandardCharsets.UTF_8), true);
        final com.gummer.launcher.util.GameText text = new com.gummer.launcher.util.GameText();
        Thread thread = new Thread(new Runnable() {
            @Override
            public void run() {
                byte[] buffer = new byte[1024];
                try {
                    int len;
                    while (true) {
                        len = in.read(buffer);
                        String s = len == -1 ? text.end() : text.next(buffer, len);
                        if (consoleFrame.isSplashVisible()) {
                            for (String dismissal : splashDismissals) {
                                if (s.contains(dismissal)) {
                                    System.out.println("matched dismissal: " + dismissal);
                                    consoleFrame.hideSplash();
                                    break;
                                }
                            }
                        }

                        System.out.print(s);
                        synchronized (captured) {
                            captured.append(s);
                            if (captured.length() > CAPTURE_MAX * 2) captured.delete(0, captured.length() - CAPTURE_MAX);
                        }
                        out.append(s);
                        out.flush();
                        if (len == -1) break;
                    }
                } catch (IOException e) {
                } finally {
                    closeQuietly(in);
                    closeQuietly(out);
                }
            }
        });
        thread.setDaemon(true);
        consumers.add(thread);
        thread.start();
    }

    /**
     * Register a global logger listener.
     */
    public void registerLoggerHandler() {
        loggerHandler = new ConsoleLoggerHandler();
        rootLogger.addHandler(loggerHandler);
    }

    /**
     * Detach the handler on the global logger.
     */
    public void detachGlobalHandler() {
        if (loggerHandler != null) {
            rootLogger.removeHandler(loggerHandler);
            loggerHandler = null;
        }
    }

    public SimpleAttributeSet asDefault() {
        return defaultAttributes;
    }

    public SimpleAttributeSet asHighlighted() {
        return highlightedAttributes;
    }

    public SimpleAttributeSet asError() {
        return errorAttributes;
    }

    public SimpleAttributeSet asInfo() {
        return infoAttributes;
    }

    public SimpleAttributeSet asDebug() {
        return debugAttributes;
    }

    /**
     * Used to send logger messages to the console.
     */
    private class ConsoleLoggerHandler extends Handler {
        private final SimpleLogFormatter formatter = new SimpleLogFormatter();

        @Override
        public void publish(LogRecord record) {
            Level level = record.getLevel();
            Throwable t = record.getThrown();
            AttributeSet attributes = defaultAttributes;

            if (level.intValue() >= Level.WARNING.intValue()) {
                attributes = errorAttributes;
            } else if (level.intValue() < Level.INFO.intValue()) {
                attributes = debugAttributes;
            }

            log(formatter.format(record), attributes);
        }

        @Override
        public void flush() {
        }

        @Override
        public void close() throws SecurityException {
        }
    }

    /**
     * Used to send console messages to the console.
     */
    private class ConsoleOutputStream extends ByteArrayOutputStream {
        private AttributeSet attributes;

        private ConsoleOutputStream(AttributeSet attributes) {
            this.attributes = attributes;
        }

        @Override
        public void flush() {
            String data = new String(toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            if (data.length() == 0) return;
            log(data, attributes);
            reset();
        }
    }

}
