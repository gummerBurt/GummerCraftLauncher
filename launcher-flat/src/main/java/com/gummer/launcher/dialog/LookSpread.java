/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.look.UiPlace;
import com.gummer.launcher.manage.InstanceArt;
import com.gummer.launcher.prefs.UiLayout;
import com.skcraft.launcher.Instance;
import com.skcraft.launcher.Launcher;
import net.miginfocom.swing.MigLayout;

import javax.swing.*;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 22.12.2026 (гаммер: «потрібна кнопка "застосувати цей інтерфейс до всіх збірок"»): інтерфейс однієї збірки на всіх інших
 * встановлених. Логотипи збірок не змінюються: логотип це назва збірки. Попередні інтерфейси і фони зберігаються, доки не
 * застосовано наступний: повернути можна з картки одразу або пізніше з «Пресетів» редактора ({@link UiLayout#spread}).
 */
public final class LookSpread {

    private static final String BEFORE = ".before-all";

    private LookSpread() {
    }

    /** Інші встановлені збірки, інтерфейс яких можна змінювати. */
    static List<Instance> others(Instance src) {
        List<Instance> out = new ArrayList<Instance>();
        Launcher l = BuildShare.launcher;
        if (l != null) for (int i = 0; i < l.getInstances().size(); i++) {
            Instance in = l.getInstances().get(i);
            if (in.isInstalled() && InstanceArt.supported(in) && !in.getName().equals(src.getName())) out.add(in);
        }
        return out;
    }

    /** Чи є кому застосовувати. */
    public static boolean possible(Instance src) {
        return src != null && !others(src).isEmpty();
    }

    /** Спитати; {@code null}: скасовано, інакше чи брати і фон. */
    public static Boolean ask(Component owner, Instance src) {
        List<Instance> to = others(src);
        int own = 0;
        for (Instance in : to) if (UiLayout.touched(in.getName())) own++;
        JPanel p = new JPanel(new MigLayout("insets 0, wrap 1, fillx", "[grow,fill]", ""));
        p.add(KidUi.dialogText(tr("uiedit.all.ask", src.getTitle(), to.size()) + (own > 0 ? "\n\n" + tr("uiedit.all.own", own) : ""), 400));
        JCheckBox back = new JCheckBox(tr("uiedit.all.back"), true);
        back.setOpaque(false);
        boolean has = InstanceArt.backgroundFile(src).isFile();
        if (has) p.add(back, "gaptop 6");
        LookUi.freeze(p);
        Object[] o = {tr("uiedit.all.go"), tr("friends.cancel")};
        if (JOptionPane.showOptionDialog(owner, p, tr("uiedit.all.title"), JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, o, o[0]) != 0) return null;
        return has && back.isSelected();
    }

    /** Застосувати збережений інтерфейс {@code src} до решти. {@code also}: що ще скасувати разом (чи null). Потік вікна. */
    public static void run(final Instance src, final boolean back, final Runnable also) {
        final List<Instance> to = others(src);
        if (to.isEmpty()) return;
        List<String> names = new ArrayList<String>();
        for (Instance in : to) names.add(in.getName());
        UiLayout.spread(src.getName(), names);
        CommunityDock.background(() -> {
            // фони минулого разу вже не повернути: тепер зберігаються ті, що зараз
            for (Instance in : to) {
                File f = InstanceArt.backgroundFile(in), was = new File(f.getPath() + BEFORE), none = new File(f.getPath() + BEFORE + ".none");
                Files.deleteIfExists(was.toPath());
                Files.deleteIfExists(none.toPath());
                if (!back) continue;
                if (f.isFile()) Files.copy(f.toPath(), was.toPath(), StandardCopyOption.REPLACE_EXISTING);
                else Files.write(none.toPath(), new byte[0]);
                Files.copy(InstanceArt.backgroundFile(src).toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
                InstanceArt.forget(f);
            }
            return null;
        }, r -> {
            reload();
            Toasts.done(FunIcon.Kind.PALETTE, tr("uiedit.all.doneTitle"), tr("uiedit.all.done", src.getTitle(), to.size()), 20000,
                    new String[]{tr("community.look.keep"), tr("community.look.undo")}, k -> {
                        if (k != 1) return;
                        undo();
                        if (also != null) also.run();
                    });
        }, ex -> {
            reload();
            CommunityDock.toastError(ex);
        });
    }

    /** Повернути інтерфейси і фони, які були перед останнім «до всіх збірок». Потік вікна. */
    public static void undo() {
        if (!UiLayout.unspread()) return;
        final Launcher l = BuildShare.launcher;
        CommunityDock.background(() -> {
            if (l != null) for (int i = 0; i < l.getInstances().size(); i++) {
                Instance in = l.getInstances().get(i);
                if (InstanceArt.supported(in)) backBack(InstanceArt.backgroundFile(in));
            }
            return null;
        }, r -> reload(), ex -> {
            reload();
            CommunityDock.toastError(ex);
        });
    }

    private static void backBack(File f) throws IOException {
        File was = new File(f.getPath() + BEFORE), none = new File(f.getPath() + BEFORE + ".none");
        if (was.isFile()) {
            Files.move(was.toPath(), f.toPath(), StandardCopyOption.REPLACE_EXISTING);
        } else if (none.isFile()) {
            Files.deleteIfExists(none.toPath());
            InstanceArt.clear(f);
        } else {
            return;
        }
        InstanceArt.forget(f);
    }

    private static void reload() {
        UiPlace p = UiPlace.current();
        if (p != null) p.reload();
    }
}
