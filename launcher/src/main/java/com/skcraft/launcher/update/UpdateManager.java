/*
 * SKCraft Launcher
 * Copyright (C) 2010-2014 Albert Pham <http://www.sk89q.com> and contributors
 * Please see LICENSE.txt for license information.
 */

package com.skcraft.launcher.update;

import com.google.common.util.concurrent.FutureCallback;
import com.google.common.util.concurrent.Futures;
import com.google.common.util.concurrent.ListenableFuture;
import com.gummer.launcher.util.SelfRestart;
import com.skcraft.concurrency.ObservableFuture;
import com.skcraft.launcher.Launcher;
import com.skcraft.launcher.persistence.Persistence;
import com.skcraft.launcher.dialog.ProgressDialog;
import com.skcraft.launcher.selfupdate.LatestVersionInfo;
import com.skcraft.launcher.selfupdate.SelfUpdater;
import com.skcraft.launcher.selfupdate.UpdateChecker;
import com.skcraft.launcher.swing.SwingHelper;
import com.skcraft.launcher.util.SharedLocale;
import com.skcraft.launcher.util.SwingExecutor;
import lombok.Getter;

import javax.swing.event.SwingPropertyChangeSupport;
import java.awt.*;
import java.beans.PropertyChangeListener;
import java.io.File;
import java.net.URL;

public class UpdateManager {

    @Getter
    private final SwingPropertyChangeSupport propertySupport = new SwingPropertyChangeSupport(this);
    private final Launcher launcher;
    private LatestVersionInfo pendingUpdate;

    public UpdateManager(Launcher launcher) {
        this.launcher = launcher;
    }

    public void addPropertyChangeListener(PropertyChangeListener listener) {
        propertySupport.addPropertyChangeListener(listener);
    }

    public void removePropertyChangeListener(PropertyChangeListener listener) {
        propertySupport.removePropertyChangeListener(listener);
    }

    public boolean getPendingUpdate() {
        return pendingUpdate != null;
    }

    public void checkForUpdate(final Window window) {
        ListenableFuture<LatestVersionInfo> future = launcher.getExecutor().submit(new UpdateChecker(launcher));

        Futures.addCallback(future, new FutureCallback<LatestVersionInfo>() {
            @Override
            public void onSuccess(LatestVersionInfo result) {
                if (result != null) {
                    requestUpdate(result);
                    // оновлення без питань: одразу ставимо й перезапускаємось. Якщо цю саму версію вже ставили автоматично, а лаунчер досі старий
                    // (новий jar не запустився) - не зациклюємось, лишаємо кнопку оновлення.
                    if (!result.getVersion().equals(launcher.getConfig().getAutoUpdatedTo())) {
                        launcher.getConfig().setAutoUpdatedTo(result.getVersion());
                        Persistence.commitAndForget(launcher.getConfig());
                        performUpdate(window);
                    }
                }
            }

            @Override
            public void onFailure(Throwable t) {
                if (t instanceof InterruptedException || t instanceof java.util.concurrent.CancellationException) {
                    return;
                }
                // 1.32: без інтернету перевірка оновлення лаунчера мовчить (гра без інтернету), лише запис у лог
                if (com.skcraft.launcher.dialog.AccountSelectDialog.isNetworkFailure(t)) {
                    java.util.logging.Logger.getLogger(UpdateManager.class.getName()).log(java.util.logging.Level.INFO, "Launcher update check skipped: no connection", t);
                    return;
                }
                String message = t.getLocalizedMessage() != null ? t.getLocalizedMessage()
                        : com.skcraft.launcher.util.SharedLocale.tr("errors.genericError");
                java.util.logging.Logger.getLogger(UpdateManager.class.getName()).log(java.util.logging.Level.WARNING, "Task failed", t);
                SwingHelper.showErrorDialog(window, message, com.skcraft.launcher.util.SharedLocale.tr("errorTitle"),
                        t instanceof com.skcraft.launcher.LauncherException && t.getCause() != null ? t.getCause() : t);
            }
        }, SwingExecutor.INSTANCE);
    }

    public void performUpdate(final Window window) {
        final URL url = pendingUpdate.getUrl();

        if (url != null) {
            SelfUpdater downloader = new SelfUpdater(launcher, url, pendingUpdate.getSha256());
            ObservableFuture<File> future = new ObservableFuture<File>(
                    launcher.getExecutor().submit(downloader), downloader);

            Futures.addCallback(future, new FutureCallback<File>() {
                @Override
                public void onSuccess(File result) {
                    propertySupport.firePropertyChange("pendingUpdate", true, false);
                    UpdateManager.this.pendingUpdate = null;
                    // перезапуск через бутстрапер (він стартує щойно завантажений jar); не вийшло - просимо перезапустити вручну
                    // 29.12.2026: спершу докачати те, що в черзі завантажень: перезапуск обірвав би встановлення
                    com.gummer.launcher.install.Downloads.whenIdle(() -> SwingExecutor.INSTANCE.execute(() -> {
                        if (!SelfRestart.relaunchBootstrap()) {
                            SwingHelper.showMessageDialog(window, SharedLocale.tr("launcher.selfUpdateComplete"),
                                    SharedLocale.tr("launcher.selfUpdateCompleteTitle"), null, javax.swing.JOptionPane.INFORMATION_MESSAGE);
                        }
                    }));
                }

                @Override
                public void onFailure(Throwable t) {
                }
            }, SwingExecutor.INSTANCE);

            ProgressDialog.showProgress(window, future, SharedLocale.tr("launcher.selfUpdatingTitle"), SharedLocale.tr("launcher.selfUpdatingStatus"));
            SwingHelper.addErrorDialogCallback(window, future);
        } else {
            propertySupport.firePropertyChange("pendingUpdate", false, false);
        }
    }

    private void requestUpdate(LatestVersionInfo url) {
        propertySupport.firePropertyChange("pendingUpdate", getPendingUpdate(), url != null);
        this.pendingUpdate = url;
    }


}
