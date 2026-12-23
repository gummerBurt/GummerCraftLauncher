/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.look;

import com.gummer.launcher.manage.AutoBackground;
import com.gummer.launcher.manage.InstanceArt;
import com.gummer.launcher.prefs.UiLayout;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.swing.InstanceTable;
import com.skcraft.launcher.swing.InstanceTableModel;

import javax.swing.SwingUtilities;
import javax.swing.Timer;
import java.awt.Image;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BiConsumer;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * 23.12.2026 (гаммер: «Перемикання між збірками з кастомним інтерфейсом довше, ніж між збірками з класичним. Інколи навіть
 * критично довше»). Класичні збірки ділять кілька фонів, готових від старту, а в збірки зі своїм інтерфейсом свої фон,
 * логотип і картинки кнопок, і все це читалось з диска й масштабувалось після кліку. Тепер картинки збірки, над якою
 * миша (і сусідів вибраної, для стрілок), готуються у фоні, доки гравець до неї дотягується.
 */
public final class PackAhead {

    /** Скільки миша стоїть над рядком, перш ніж готувати його збірку: проводячи мишею через список, не читати все. */
    private static final int DWELL_MS = 45;

    private static final ExecutorService WORKER = Executors.newSingleThreadExecutor(r -> {
        Thread t = new Thread(r, "GummerCraft pack pictures");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        return t;
    });
    /** Номер останнього запиту миші: застарілі пропускаються. */
    private static final AtomicInteger LAST = new AtomicInteger();

    private static final String OVER = "gc.packAhead";

    private PackAhead() {
    }

    /** @param ready фон прочитано (потік Swing): порахувати його під розмір вікна */
    public static void hook(final InstanceTable table, final File assets, final BooleanSupplier on, final BiConsumer<Instance, Image> ready) {
        final int[] row = {-1};
        final Timer dwell = new Timer(DWELL_MS, e -> prepare(at(table, row[0]), assets, on, ready, LAST.incrementAndGet()));
        dwell.setRepeats(false);
        final IntConsumer over = r -> {
            if (r == row[0]) return;
            row[0] = r;
            if (r >= 0 && r != table.getSelectedRow()) dwell.restart();
            else dwell.stop();
        };
        table.putClientProperty(OVER, over);
        MouseAdapter m = new MouseAdapter() {
            @Override
            public void mouseMoved(MouseEvent e) {
                over.accept(table.rowAtPoint(e.getPoint()));
            }

            @Override
            public void mouseExited(MouseEvent e) {
                over.accept(-1);
            }
        };
        table.addMouseListener(m);
        table.addMouseMotionListener(m);
        final Timer near = new Timer(700, e -> { // після переходу, щоб йому не заважати
            int s = table.getSelectedRow();
            if (s < 0 || !table.isShowing()) return;
            prepare(at(table, s + 1), assets, on, ready, 0);
            prepare(at(table, s - 1), assets, on, ready, 0);
        });
        near.setRepeats(false);
        table.getSelectionModel().addListSelectionListener(e -> {
            if (!e.getValueIsAdjusting()) near.restart();
        });
    }

    /** Миша над збіркою {@code row} в іншому списку (полиця «Бібліотеки» замість бокового меню); -1: ні над чим. */
    public static void hover(InstanceTable table, int row) {
        Object over = table.getClientProperty(OVER);
        if (over instanceof IntConsumer) ((IntConsumer) over).accept(row);
    }

    private static Instance at(InstanceTable table, int row) {
        if (row < 0 || row >= table.getRowCount() || !(table.getModel() instanceof InstanceTableModel)) return null;
        InstanceTableModel m = (InstanceTableModel) table.getModel();
        Instance i = m.getInstanceAt(row);
        return i == null || InstanceTableModel.isBrowser(i) || InstanceTableModel.isAddRow(i) || m.isCollapsedStub(i) ? null : i;
    }

    private static void prepare(final Instance i, final File assets, BooleanSupplier on, final BiConsumer<Instance, Image> ready, final int id) {
        if (i == null || LookTheme.LITE || !on.getAsBoolean()) return;
        WORKER.execute(() -> {
            if (id != 0 && id != LAST.get()) return; // миша вже над іншою
            Image art = InstanceArt.background(i);
            if (art == null && AutoBackground.applies(i)) art = AutoBackground.of(i, assets, null);
            InstanceArt.logo(i);
            for (String f : UiLayout.imagesOf(i.getName())) if (UiLayout.imageName(f)) InstanceArt.image(new File(UiLayout.imageDir(), f));
            final Image bg = art;
            if (bg != null) SwingUtilities.invokeLater(() -> ready.accept(i, bg));
        });
    }
}
