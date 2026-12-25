/*
 * SK's Minecraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher.dialog;

import com.gummer.launcher.util.Fonts;
import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.concurrency.ProgressObservable;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;
import lombok.extern.java.Log;

import javax.swing.*;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.lang.ref.WeakReference;
import java.util.Timer;
import java.util.TimerTask;

import static com.skcraft.launcher.util.SharedLocale.tr;

@Log
public class ProgressDialog extends JDialog {

    private static WeakReference<ProgressDialog> lastDialogRef;

    private final String defaultTitle;
    private final String defaultMessage;
    private final JLabel label = new JLabel();
    private final JLabel head = new JLabel();
    private final JLabel percent = new JLabel(" ");
    private final JPanel textAreaPanel = new JPanel(new BorderLayout());
    private final JProgressBar progressBar = new JProgressBar();
    private final JTextArea logText = new JTextArea();
    private final JScrollPane logScroll = new JScrollPane(logText);
    private final JButton detailsButton = new JButton();
    private final JButton logButton = new JButton(SharedLocale.tr("progress.viewLog"));
    private final JButton cancelButton = new JButton(SharedLocale.tr("button.cancelsm"));

    public ProgressDialog(Window owner, String title, String message) {
        this(owner, title, message, ModalityType.DOCUMENT_MODAL);
    }

    protected ProgressDialog(Window owner, String title, String message, ModalityType modality) {
        super(owner, title, modality);

        setResizable(true);
        initComponents();
        head.setText(title);
        label.setText(message);
        defaultTitle = title;
        defaultMessage = message;
        com.gummer.launcher.ui.UiHooks.skin(this);
        setCompactSize();
        setLocationRelativeTo(owner);

        setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent event) {
                if (confirmCancel()) {
                    cancel();
                    dispose();
                }
            }
        });
    }

    private void setCompactSize() {
        detailsButton.setText(SharedLocale.tr("progress.details"));
        logButton.setVisible(false);
        setMinimumSize(new Dimension(580, 100)); // «51 з 52 · 293,5 з 308,5 МБ · 7,5 МБ/с» вміщається цілим
        pack();
    }

    private void setDetailsSize() {
        detailsButton.setText(SharedLocale.tr("progress.less"));
        logButton.setVisible(true);
        setSize(620, 400);
    }

    private void initComponents() {
        // 22.12.2026 (гаммер: «Легасі-вікна треба поперероблячти»): велика назва, рядок стану, тонка смужка з відсотком
        Color dim = UIManager.getColor("Label.disabledForeground");
        head.setFont(Fonts.derive(head.getFont(), Font.BOLD, 17f));
        label.setFont(label.getFont().deriveFont(13f));
        percent.setFont(Fonts.derive(percent.getFont(), Font.BOLD, 13f));
        for (JButton b : new JButton[]{detailsButton, logButton}) {
            b.putClientProperty("JButton.buttonType", "borderless");
            b.setFont(b.getFont().deriveFont(13f));
            if (dim != null) b.setForeground(dim);
        }
        cancelButton.setFont(Fonts.derive(cancelButton.getFont(), Font.BOLD, 13f));

        progressBar.setMaximum(1000);
        progressBar.setMinimum(0);
        progressBar.setIndeterminate(true);
        progressBar.setPreferredSize(new Dimension(0, 8));
        progressBar.setBorderPainted(false);
        // фокус не на «Деталі»: зелена рамка виглядала як обрана кнопка, а пробіл розгортав журнал
        progressBar.setFocusable(true);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent e) {
                progressBar.requestFocusInWindow();
            }
        });

        logScroll.setVerticalScrollBarPolicy(ScrollPaneConstants.VERTICAL_SCROLLBAR_ALWAYS);
        logText.setEditable(false);
        logText.setLineWrap(true);
        logText.setWrapStyleWord(false);
        logText.setFont(new JLabel().getFont());

        textAreaPanel.add(logScroll, BorderLayout.CENTER);
        JPanel p = new JPanel(new net.miginfocom.swing.MigLayout("insets 20 22 16 22, gap 0 0, hidemode 3", "[0:0:,grow,fill]", "[]6[]10[]14[grow,fill,0:0:]0[]"));
        // 22.12.2026 (гаммер, скріншот: кнопки обрізані, «Будь...»): місце кожного рядка назване прямо. Прихований журнал
        // свого рядка не займав, і кнопки ставали в його рядок нульової висоти, а їхня ширина забирала місце в тексту
        JPanel line = new JPanel(new net.miginfocom.swing.MigLayout("insets 0, gap 12 0, hidemode 3", "[0:0:,grow,fill][]", ""));
        line.setOpaque(false);
        line.add(label, "wmin 0");
        line.add(percent);
        p.add(head, "cell 0 0, wmin 0");
        p.add(line, "cell 0 1");
        p.add(progressBar, "cell 0 2, h 8!");
        p.add(textAreaPanel, "cell 0 3, grow, gapbottom 12");
        JPanel row = new JPanel(new net.miginfocom.swing.MigLayout("insets 0, gap 4 0, hidemode 3, fillx", "[][]push[]", ""));
        row.setOpaque(false);
        row.add(detailsButton, "h 34!");
        row.add(logButton, "h 34!");
        row.add(cancelButton, "h 34!");
        p.add(row, "cell 0 4");
        add(p, BorderLayout.CENTER);

        textAreaPanel.setVisible(false);
        cancelButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (confirmCancel()) {
                    cancel();
                    dispose();
                }
            }
        });

        detailsButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                toggleDetails();
            }
        });

        logButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                ConsoleFrame.showMessages();
                //ConsoleFrame.showMessagesColor(launcher.getConfig().isConsoleUseColors());
            }
        });
    }

    boolean confirmCancel() {
        return SwingHelper.confirmDialog(this, SharedLocale.tr("progress.confirmCancel"), SharedLocale.tr("progress.confirmCancelTitle"));
    }

    protected void cancel() {
    }

    private void toggleDetails() {
        if (textAreaPanel.isVisible()) {
            textAreaPanel.setVisible(false);
            setCompactSize();
        } else {
            textAreaPanel.setVisible(true);
            setDetailsSize();
        }
        setLocationRelativeTo(getOwner());
    }

    public static void showProgress(final Window owner, final ObservableFuture<?> future, String title, String message) {
        showProgress(owner, future, future, title, message);
    }

    /**
     * 20.12.2026 (гаммер: «встановлення збірки, оновлення ітд., все шо має прогрес бар, повністю блокує лаунчер ... Дай
     * гравцям під час встановлення відкривати бокову панель та писати в чаті, але нічого такого, що б зламало оновлення
     * чи встановлення збірки»). Клієнтська властивість {@link JRootPane} головного вікна: {@code Supplier<Component[]>}
     * того, чим можна користуватись, поки йде прогрес (бокова панель спільноти). Є вона: вікно прогресу не модальне, а
     * решту головного вікна закриває {@link Guard}. Немає (інші вікна, старі вигляди): як раніше, модальне.
     */
    public static final String ALLOW_DURING = "gc.progressAllow";

    private static final java.util.concurrent.atomic.AtomicInteger busy = new java.util.concurrent.atomic.AtomicInteger();

    /** Іде встановлення чи оновлення з вікном прогресу (у будь-якому вікні). */
    public static boolean isBusy() {
        return busy.get() > 0;
    }

    /**
     * Дія з бокової панелі, яка може зламати встановлення (встановити збірку друга, запустити гру): поки йде прогрес,
     * повідомлення і true (дію не робити).
     */
    public static boolean refuseWhileBusy(Component owner) {
        if (!isBusy()) return false;
        SwingHelper.showMessageDialog(owner, SharedLocale.tr("progress.busyAction"), SharedLocale.tr("progress.busyTitle"), null,
                JOptionPane.INFORMATION_MESSAGE);
        return true;
    }

    @SuppressWarnings("unchecked")
    private static java.util.function.Supplier<Component[]> allowedOf(Window owner) {
        if (!(owner instanceof JFrame)) return null;
        Object o = ((JFrame) owner).getRootPane().getClientProperty(ALLOW_DURING);
        return o instanceof java.util.function.Supplier ? (java.util.function.Supplier<Component[]>) o : null;
    }

    public static void showProgress(final Window owner, final ListenableFuture<?> future, ProgressObservable observable, String title, String message) {
        final java.util.function.Supplier<Component[]> allowed = allowedOf(owner);
        final ProgressDialog dialog = new ProgressDialog(owner, title, message,
                allowed != null ? ModalityType.MODELESS : ModalityType.DOCUMENT_MODAL) {
            @Override
            protected void cancel() {
                future.cancel(true);
            }
        };

        lastDialogRef = new WeakReference<ProgressDialog>(dialog);

        final Timer timer = new Timer();
        timer.scheduleAtFixedRate(new UpdateProgress(dialog, observable), 400, 400);

        Futures.addCallback(future, new FutureCallback<Object>() {
            @Override
            public void onSuccess(Object result) {
                timer.cancel();
                dialog.dispose();
            }

            @Override
            public void onFailure(Throwable t) {
                timer.cancel();
                dialog.dispose();
            }
        }, SwingExecutor.INSTANCE);

        if (allowed == null) {
            busy.incrementAndGet();
            try {
                dialog.setVisible(true);
            } finally {
                busy.decrementAndGet();
            }
            return;
        }
        // не модальне вікно, але виклик, як і раніше, повертається лише після кінця (виклики на це покладаються)
        final Guard guard = new Guard((JFrame) owner, dialog, allowed);
        final SecondaryLoop loop = Toolkit.getDefaultToolkit().getSystemEventQueue().createSecondaryLoop();
        final boolean[] closed = {false};
        dialog.addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosed(WindowEvent e) {
                closed[0] = true;
                loop.exit();
            }
        });
        busy.incrementAndGet();
        guard.on();
        try {
            dialog.setVisible(true);
            if (!closed[0] && dialog.isDisplayable()) loop.enter();
        } finally {
            guard.off();
            busy.decrementAndGet();
        }
    }

    /**
     * Поки йде прогрес: миша і клавіатура головного вікна не доходять ні до чого, крім дозволеного (бокова панель
     * спільноти), заголовок вікна лишається (згорнути, розгорнути), а хрестик вікна питає про скасування замість виходу.
     * Інші вікна цього вікна, відкриті до прогресу, вимкнені.
     */
    private static final class Guard extends JComponent implements KeyEventDispatcher {
        private final JFrame frame;
        private final ProgressDialog dialog;
        private final java.util.function.Supplier<Component[]> allowed;
        private int closeOp;
        private InputMap rootKeys;
        private final java.util.List<Window> disabled = new java.util.ArrayList<Window>();
        private final WindowAdapter closing = new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) {
                if (!dialog.isDisplayable()) return;
                dialog.toFront();
                if (dialog.confirmCancel()) {
                    dialog.cancel();
                    dialog.dispose();
                }
            }
        };

        Guard(JFrame frame, ProgressDialog dialog, java.util.function.Supplier<Component[]> allowed) {
            this.frame = frame;
            this.dialog = dialog;
            this.allowed = allowed;
            setOpaque(false);
            // слухачі, щоб Swing віддавав події сюди, а не кнопкам під вартовим
            addMouseListener(new java.awt.event.MouseAdapter() {
            });
            addMouseMotionListener(new java.awt.event.MouseMotionAdapter() {
            });
            addMouseWheelListener(e -> {
            });
        }

        void on() {
            JLayeredPane lp = frame.getLayeredPane();
            setBounds(0, 0, lp.getWidth(), lp.getHeight());
            lp.add(this, JLayeredPane.MODAL_LAYER);
            lp.addComponentListener(fit);
            closeOp = frame.getDefaultCloseOperation();
            frame.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
            frame.addWindowListener(closing);
            JRootPane root = frame.getRootPane();
            rootKeys = root.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW);
            root.setInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW, new ComponentInputMap(root));
            for (Window w : frame.getOwnedWindows()) {
                if (w != dialog && w.isVisible() && w.isEnabled() && !(w instanceof JWindow)) {
                    w.setEnabled(false);
                    disabled.add(w);
                }
            }
            KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(this);
            lp.repaint();
        }

        void off() {
            KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(this);
            JLayeredPane lp = frame.getLayeredPane();
            lp.removeComponentListener(fit);
            lp.remove(this);
            lp.repaint();
            frame.removeWindowListener(closing);
            frame.setDefaultCloseOperation(closeOp);
            if (rootKeys != null) frame.getRootPane().setInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW, rootKeys);
            for (Window w : disabled) w.setEnabled(true);
            disabled.clear();
        }

        private final java.awt.event.ComponentAdapter fit = new java.awt.event.ComponentAdapter() {
            @Override
            public void componentResized(java.awt.event.ComponentEvent e) {
                JLayeredPane lp = frame.getLayeredPane();
                setBounds(0, 0, lp.getWidth(), lp.getHeight());
            }
        };

        private boolean allowedAt(int x, int y) {
            Component[] cs = allowed.get();
            if (cs == null) return false;
            JLayeredPane lp = frame.getLayeredPane();
            for (Component c : cs) {
                if (c == null || !c.isShowing() || c.getParent() == null) continue;
                Rectangle r = SwingUtilities.convertRectangle(c.getParent(), c.getBounds(), lp);
                if (r.contains(x, y)) return true;
            }
            return false;
        }

        @Override
        public boolean contains(int x, int y) {
            Container cp = frame.getContentPane();
            Rectangle content = SwingUtilities.convertRectangle(cp.getParent(), cp.getBounds(), frame.getLayeredPane());
            // заголовок вікна (FlatLaf) лишається: згорнути, розгорнути; хрестик питає про скасування
            if (!content.contains(x, y)) return false;
            return !allowedAt(x, y);
        }

        @Override
        public boolean dispatchKeyEvent(KeyEvent e) {
            Component c = e.getComponent();
            if (c == null) return false;
            Window w = c instanceof Window ? (Window) c : SwingUtilities.getWindowAncestor(c);
            if (w != frame) return false;
            Component[] cs = allowed.get();
            if (cs != null) for (Component k : cs) if (k != null && SwingUtilities.isDescendingFrom(c, k)) return false;
            e.consume();
            return true;
        }
    }

    public static ProgressDialog getLastDialog() {
        WeakReference<ProgressDialog> ref = lastDialogRef;
        if (ref != null) {
            return ref.get();
        }

        return null;
    }

    private static class UpdateProgress extends TimerTask {
        private final ProgressDialog dialog;
        private final ProgressObservable observable;

        public UpdateProgress(ProgressDialog dialog, ProgressObservable observable) {
            this.dialog = dialog;
            this.observable = observable;
        }

        @Override
        public void run() {
            SwingUtilities.invokeLater(new Runnable() {
                @Override
                public void run() {
                    JProgressBar progressBar = dialog.progressBar;
                    JTextArea logText = dialog.logText;
                    JLabel label = dialog.label;

                    double progress = observable.getProgress();
                    if (progress >= 0) {
                        dialog.setTitle(tr("progress.percentTitle",
                                Math.round(progress * 100 * 100) / 100.0, dialog.defaultTitle));
                        progressBar.setValue((int) (progress * 1000));
                        dialog.percent.setText(Math.round(Math.min(1, progress) * 100) + "%");
                        progressBar.setIndeterminate(false);
                    } else {
                        dialog.setTitle( dialog.defaultTitle);
                        dialog.percent.setText(" ");
                        progressBar.setIndeterminate(true);
                    }

                    String status = observable.getStatus();
                    if (status == null) {
                        status = SharedLocale.tr("progress.defaultStatus");
                        label.setText(dialog.defaultMessage);
                    } else {
                        int index = status.indexOf('\n');
                        if (index == -1) {
                            label.setText(status);
                        } else {
                            label.setText(status.substring(0, index));
                        }
                    }
                    label.setToolTipText(label.getText());
                    logText.setText(status);
                    logText.setCaretPosition(0);
                }
            });
        }
    }

}
