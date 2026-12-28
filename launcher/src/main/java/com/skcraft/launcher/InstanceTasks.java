/*
 * SKCraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Copyright (C) 2021-2025 GummerCraft <http://gummercraft.fun>
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher;

import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.update.HardResetter;
import com.skcraft.launcher.update.Remover;
import com.skcraft.launcher.util.SharedLocale;

import java.awt.*;

import static com.skcraft.launcher.util.SharedLocale.tr;

public class InstanceTasks {

    private final Launcher launcher;

    public InstanceTasks(Launcher launcher) {
        this.launcher = launcher;
    }

    public ObservableFuture<Instance> delete(Window window, Instance instance) {
        // Execute the deleter
        final Remover resetter = new Remover(instance);
        // GummerCraft 19.11.2026: вибір відеокарти, який лаунчер записав у Windows для Java цієї збірки, прибрати
        // разом зі збіркою (якщо ця Java не потрібна іншій збірці з вибраною відеокартою), див. Gpu
        ObservableFuture<Instance> future = new ObservableFuture<Instance>(
                launcher.getExecutor().submit(() -> {
                    // 28.12.2026 (гаммер: «підтримую»): світи спершу в кошик; не вдалось їх зберегти: збірка залишається
                    java.io.File kept = com.gummer.launcher.manage.DeletedWorlds.save(instance);
                    com.gummer.launcher.util.Gpu.forget(launcher.getBaseDir(), instance);
                    try {
                        return resetter.call();
                    } finally {
                        if (kept != null) javax.swing.SwingUtilities.invokeLater(() -> javax.swing.JOptionPane.showMessageDialog(window,
                                tr("instance.delete.worldsKept", kept.getAbsolutePath()), SharedLocale.tr("instance.deletingTitle"),
                                javax.swing.JOptionPane.INFORMATION_MESSAGE));
                    }
                }), resetter);

        // Show progress
        ProgressDialog.showProgress(
                window, future, SharedLocale.tr("instance.deletingTitle"), tr("instance.deletingStatus", instance.getTitle()));
        SwingHelper.addErrorDialogCallback(window, future);

        return future;
    }

    public ObservableFuture<Instance> hardUpdate(Window window, Instance instance) {
        // Execute the resetter
        HardResetter resetter = new HardResetter(instance);
        ObservableFuture<Instance> future = new ObservableFuture<Instance>(
                launcher.getExecutor().submit(resetter), resetter);

        // Show progress
        ProgressDialog.showProgress(window, future, SharedLocale.tr("instance.resettingTitle"),
                tr("instance.resettingStatus", instance.getTitle()));
        SwingHelper.addErrorDialogCallback(window, future);

        return future;
    }

    public ObservableFuture<InstanceList> reloadInstances(Window window) {
        InstanceList.Enumerator loader = launcher.getInstances().createEnumerator();
        ObservableFuture<InstanceList> future = new ObservableFuture<InstanceList>(launcher.getExecutor().submit(loader), loader);

        ProgressDialog.showProgress(window, future, SharedLocale.tr("launcher.checkingTitle"), SharedLocale.tr("launcher.checkingStatus"));
        SwingHelper.addErrorDialogCallback(window, future);

        return future;
    }

}
