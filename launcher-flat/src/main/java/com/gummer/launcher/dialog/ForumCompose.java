/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.launcher.dialog;

import com.gummer.launcher.swing.Mig;
import com.gummer.launcher.util.Fonts;
import com.gummer.launcher.account.Forum;
import com.gummer.launcher.account.Hub;
import com.gummer.launcher.look.LookTheme;
import com.gummer.launcher.look.LookUi;
import com.gummer.launcher.support.SupportLogBuffer;

import javax.swing.*;
import javax.swing.text.AbstractDocument;
import java.awt.*;
import java.io.File;
import java.io.IOException;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

import static com.skcraft.launcher.util.SharedLocale.tr;

/**
 * 21.12.2026: нова тема форуму «Обговорення» чи новина (гаммер: «Лог вильоту, скрін чи збірку можна прикріпити одним
 * клацанням, наприклад кнопкою "Спитати спільноту" у вікні вильоту»). У «Допомозі» під текстом схожі вирішені теми, щоб
 * не питати вдруге. Лог перед відправкою чиститься: ім'я користувача Windows і токени входу не йдуть на сервер.
 */
final class ForumCompose {

    private static final int W = 440;

    private ForumCompose() {
    }

    /**
     * Нова тема. {@code board}: дошка (news лише для гаммера), {@code title} і {@code text}: заготовка (можна null),
     * {@code log}: лог вильоту, вже прикріплений (можна null). {@code done} отримує номер теми.
     */
    static void open(Window owner, String board, String title, String text, File log, LongConsumer done) {
        if (!CommunityDock.needLogin()) return;
        final boolean news = Forum.NEWS.equals(board);
        if (DockUi.raise(tr(news ? "community.news.write" : "community.forum.new"))) return; // недописане не губиться
        final JDialog d = DockUi.dialog(owner, tr(news ? "community.news.write" : "community.forum.new"), false);
        JPanel c = DockUi.column(W);
        c.add(DockUi.head(news ? FunIcon.Kind.STAR : FunIcon.Kind.PENCIL, tr(news ? "community.news.write" : "community.forum.new"),
                tr(news ? "community.news.writeSub" : "community.forum.newSub"), W));
        final JComboBox<String> boards = new JComboBox<String>();
        for (String b : Forum.BOARDS) boards.addItem(tr("community.forum.board." + b));
        int at = java.util.Arrays.asList(Forum.BOARDS).indexOf(board);
        boards.setSelectedIndex(Math.max(0, at));
        if (!news) {
            c.add(label(tr("community.forum.boardLabel")));
            c.add(boards, "h 32!");
        }
        final JTextField titleField = AccountUi.field(Emoji.field(title == null ? "" : title), tr("community.forum.titleHint"));
        ((AbstractDocument) titleField.getDocument()).setDocumentFilter(new CommunityDock.Limit(Forum.TITLE));
        c.add(label(tr("community.forum.titleLabel")));
        c.add(titleField, "h 34!");
        final JTextArea area = Emoji.area(text == null ? "" : text, 1, 30);
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setMargin(new Insets(7, 10, 7, 10));
        area.setFont(UIManager.getFont("TextField.font").deriveFont(13.5f));
        ((AbstractDocument) area.getDocument()).setDocumentFilter(new CommunityDock.Limit(Forum.POST));
        JScrollPane sp = new JScrollPane(area);
        c.add(label(tr("community.forum.textLabel")));
        c.add(sp, "h 130!");

        // вкладення
        final List<File> shots = new ArrayList<File>(); // 21.12.2026: до Forum.SHOTS
        final File[] logFile = {log};
        final Hub.Item[] pub = {null};
        /*
         * 21.12.2026 (гаммер: «ЗНОВУ ТИ ЮЗАЄШ СУКА ТОЙ КАСТРОВАНИЙ ПРОВІДНИК ... чому мені не пропонує викласти в тему
         * скріншот заскрінений в грі ... а якого хуя я в темі збірку не можу обрати? ... чому між вкладеннями немає пресету
         * налаштувань дизайна лаунчера?»): вікно вибору файлу від Windows, мініатюри останніх скріншотів гри, логи збірок
         * одним кліком. Збірка й інтерфейс: своя публікація або вивантажити просто звідси (публікацій може й не бути).
         */
        final JPanel attRow = com.gummer.launcher.look.WrapRow.panel(); // 22.12.2026: п'ять кнопок у рядок не влазять
        attRow.setOpaque(false);
        final JPanel attList = new JPanel(Mig.of("insets 0, wrap 1, gap 0 0, fillx", "[0:0:,grow]", ""));
        attList.setOpaque(false);
        final GameFiles.Strip[] strip = {null};
        final Runnable[] show = {null};
        show[0] = () -> {
            attList.removeAll();
            for (final File f : new ArrayList<File>(shots)) attached(attList, tr("community.forum.attShot", f.getName()), () -> {
                shots.remove(f);
                show[0].run();
            });
            if (logFile[0] != null) attached(attList, tr("community.forum.attLog", logFile[0].getName()), () -> {
                logFile[0] = null;
                show[0].run();
            });
            if (pub[0] != null) attached(attList, tr(pub[0].isSchem() ? "community.schem.att" : pub[0].isLook() ? "community.forum.attLook" : "community.forum.attPub", pub[0].title), () -> {
                pub[0] = null;
                show[0].run();
            });
            if (strip[0] != null) strip[0].choose(shots);
            attList.revalidate();
            attList.repaint();
            DockUi.refit(d);
        };
        final Runnable showAtt = show[0];
        if (!news) acceptImages(area, f -> {
            if (addShot(shots, f)) showAtt.run();
        });
        JButton bShot = LookUi.secondary(new JButton(tr("community.forum.attachShot")));
        KidUi.iconButton(bShot, FunIcon.Kind.CAMERA);
        bShot.addActionListener(e -> {
            File f = chooseImage(d);
            if (f != null) addShot(shots, f);
            showAtt.run();
        });
        final JButton bLog = LookUi.secondary(new JButton(tr("community.forum.attachLog")));
        KidUi.iconButton(bLog, FunIcon.Kind.FOLDER);
        bLog.addActionListener(e -> DockUi.menuLater(bLog, () -> GameFiles.logs(5), logs -> {
            JPopupMenu menu = DockUi.menu();
            for (final GameFiles.Log l : logs) {
                DockUi.item(menu, FunIcon.Kind.BOX, tr("community.forum.logBuild", DockUi.shortNick(l.build)), () -> {
                    logFile[0] = l.file;
                    showAtt.run();
                });
            }
            if (!logs.isEmpty()) DockUi.separator(menu);
            DockUi.item(menu, FunIcon.Kind.FOLDER, tr("community.forum.chooseFile"), () -> {
                File f = chooseLog(d, logs.isEmpty() ? null : logs.get(0).file.getParentFile());
                if (f != null) logFile[0] = f;
                showAtt.run();
            });
            DockUi.showInside(menu, bLog, 0, bLog.getHeight());
        }));
        attRow.add(bShot);
        attRow.add(bLog);
        for (final String kind : new String[]{Hub.BUILD, Hub.SCHEM, Hub.LOOK}) {
            final boolean look = Hub.LOOK.equals(kind), schem = Hub.SCHEM.equals(kind);
            final JButton b = LookUi.secondary(new JButton(tr(schem ? "community.schem.one" : look ? "community.forum.attachLook" : "community.forum.attachPub")));
            KidUi.iconButton(b, HubView.icon(kind));
            final Runnable upload = () -> HubPublish.open(d, kind, null, id -> CommunityDock.background(() -> Hub.info(id).item, i -> {
                pub[0] = i;
                showAtt.run();
            }, CommunityDock::toastError));
            b.addActionListener(e -> DockUi.menuLater(b, Hub::mine, m -> {
                JPopupMenu menu = DockUi.menu();
                for (final Hub.Item i : m.items) {
                    if (i.hidden() || !"live".equals(i.state) || !kind.equals(i.kind)) continue;
                    DockUi.item(menu, HubView.icon(kind), i.title, () -> {
                        pub[0] = i;
                        showAtt.run();
                    });
                }
                if (menu.getComponentCount() == 0) { // своїх публікацій ще немає: одразу вивантажити
                    upload.run();
                    return;
                }
                DockUi.separator(menu);
                DockUi.item(menu, FunIcon.Kind.SEND, tr(schem ? "community.schem.head" : look ? "community.forum.uploadLook" : "community.forum.uploadBuild"), upload);
                DockUi.showInside(menu, b, 0, b.getHeight());
            }));
            attRow.add(b);
        }
        if (!news) {
            c.add(label(tr("community.forum.attLabel")));
            c.add(attRow, "wmin 0");
            c.add(DockUi.fixed(KidUi.text(tr("community.forum.pasteTip"), 12f, true), W), "wmin 0");
            strip[0] = new GameFiles.Strip(f -> {
                if (!shots.remove(f)) addShot(shots, f); // ще раз по тій самій: прибрати
                showAtt.run();
            }, () -> {
                DockUi.refit(d);
            });
            c.add(strip[0], "wmin 0, hidemode 3");
            c.add(attList, "wmin 0");
            c.add(DockUi.fixed(KidUi.text(tr("community.forum.logNote"), 11.5f, true), W), "wmin 0");
        }
        showAtt.run();

        // схожі вирішені теми («Допомога»)
        final JPanel similar = new JPanel(Mig.of("insets 0, wrap 1, gap 0 2, fillx, hidemode 3", "[0:0:,grow,fill]", ""));
        similar.setOpaque(false);
        similar.setVisible(false);
        c.add(similar, "wmin 0, hidemode 3");
        final Timer look = new Timer(800, e -> {
            String b = Forum.BOARDS[Math.max(0, boards.getSelectedIndex())];
            final String q = (titleField.getText() + " " + area.getText()).trim();
            if (news || !Forum.HELP.equals(b) || q.length() < 8) {
                similar.setVisible(false);
                DockUi.refit(d);
                return;
            }
            CommunityDock.background(() -> Forum.similar(q, Forum.HELP), list -> {
                List<String> said = new ArrayList<String>();
                for (Forum.Topic t : list) if (!t.by.mine()) said.add(t.title);
                com.gummer.launcher.look.Say.once(said, () -> {
                    if (d.isShowing()) fillSimilar(similar, list, d);
                });
            }, ex -> {
            });
        });
        look.setRepeats(false);
        javax.swing.event.DocumentListener dl = new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent e) {
                look.restart();
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent e) {
                look.restart();
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent e) {
            }
        };
        titleField.getDocument().addDocumentListener(dl);
        area.getDocument().addDocumentListener(dl);
        boards.addActionListener(e -> look.restart());

        final JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        final JButton ok = LookUi.primary(new JButton(tr(news ? "community.news.publish" : "community.forum.publish")));
        ok.addActionListener(e -> {
            final String t = titleField.getText().trim(), body = area.getText().trim();
            if (t.isEmpty() || body.isEmpty()) {
                Toasts.show(FunIcon.Kind.CONFUSED, tr("community.forum.emptyTitle"), tr("community.forum.empty"), null);
                return;
            }
            final String b = news ? Forum.NEWS : Forum.BOARDS[Math.max(0, boards.getSelectedIndex())];
            final List<File> s = new ArrayList<File>(shots);
            final File lg = logFile[0];
            final String p = pub[0] == null ? null : pub[0].id;
            ok.setEnabled(false);
            ok.setText(tr("community.forum.sending"));
            CommunityDock.background(() -> {
                List<String> atts = new ArrayList<String>();
                for (File f : s) atts.add(Forum.attach(false, readShot(f)));
                if (lg != null) atts.add(Forum.attach(true, readLog(lg)));
                return Forum.create(b, t, body, String.join(",", atts), p);
            }, tid -> {
                if (news) ForumView.newsWritten(tid);
                d.dispose();
                if (done != null) done.accept(tid);
            }, ex -> {
                ok.setEnabled(true);
                ok.setText(tr(news ? "community.news.publish" : "community.forum.publish"));
                CommunityDock.toastError(ex);
            });
        });
        c.add(DockUi.buttons(cancel, ok));
        d.getRootPane().setDefaultButton(null);
        look.restart();
        DockUi.show(d, c, owner);
    }

    /** Рядок прикріпленого з хрестиком: клік прибирає. */
    static void attached(JPanel list, String what, Runnable remove) {
        JButton b = CommunityDock.flat(new JButton("×  " + what));
        b.putClientProperty("html.disable", Boolean.TRUE);
        b.setHorizontalAlignment(SwingConstants.LEFT);
        b.setMargin(new Insets(2, 0, 2, 4));
        b.setFont(b.getFont().deriveFont(12f));
        b.setForeground(LookTheme.palette().text2);
        b.setToolTipText(tr("community.forum.attRemove"));
        b.addActionListener(e -> remove.run());
        list.add(b, "wmin 0");
    }

    private static void fillSimilar(JPanel p, List<Forum.Topic> list, JDialog d) {
        p.removeAll();
        if (!list.isEmpty()) {
            p.add(DockUi.plain(tr("community.forum.similar"), 12.5f, true, AccountUi.ONLINE), "wmin 0");
            for (final Forum.Topic t : list.subList(0, Math.min(3, list.size()))) {
                JButton b = CommunityDock.flat(new JButton((t.solved > 0 ? "✓ " : "") + ForumView.name(t)));
                b.setHorizontalAlignment(SwingConstants.LEFT);
                b.setToolTipText(tr("community.forum.similarTip"));
                b.addActionListener(e -> CommunityDock.openTopic(t.tid));
                p.add(b, "wmin 0");
            }
        }
        p.setVisible(!list.isEmpty());
        p.revalidate();
        DockUi.refit(d); // 23.12.2026: не вище екрана
    }

    /** Правка свого допису ({@code title} не null: це перший допис, і назву теми теж можна змінити). */
    static void edit(Window owner, final long pid, String text, String title, final Runnable done) {
        if (DockUi.raise(tr("community.forum.edit"))) return; // недописане не губиться
        final JDialog d = DockUi.beside(owner, tr("community.forum.edit"));
        JPanel c = DockUi.column(W);
        c.add(DockUi.head(FunIcon.Kind.PENCIL, tr("community.forum.edit"), null, W));
        final JTextField titleField = AccountUi.field(Emoji.field(title == null ? "" : title), tr("community.forum.titleHint"));
        ((AbstractDocument) titleField.getDocument()).setDocumentFilter(new CommunityDock.Limit(Forum.TITLE));
        if (title != null) c.add(titleField, "h 34!");
        final JTextArea area = Emoji.area(text, 1, 30);
        area.setCaretPosition(area.getDocument().getLength()); // дописують частіше в кінець, а курсор стояв перед першою літерою
        area.setLineWrap(true);
        area.setWrapStyleWord(true);
        area.setMargin(new Insets(7, 10, 7, 10));
        area.setFont(UIManager.getFont("TextField.font").deriveFont(13.5f));
        ((AbstractDocument) area.getDocument()).setDocumentFilter(new CommunityDock.Limit(Forum.POST));
        c.add(new JScrollPane(area), "h 170!");
        JButton cancel = LookUi.secondary(new JButton(tr("button.cancel")));
        cancel.addActionListener(e -> d.dispose());
        final JButton ok = LookUi.primary(new JButton(tr("community.forum.save")));
        ok.addActionListener(e -> {
            final String t = area.getText().trim(), tt = titleField.getText().trim();
            if (t.isEmpty() || title != null && tt.isEmpty()) return;
            ok.setEnabled(false);
            CommunityDock.background(() -> {
                Forum.edit(pid, t, title == null ? null : tt);
                return null;
            }, r -> {
                d.dispose();
                if (done != null) done.run();
            }, ex -> {
                ok.setEnabled(true);
                CommunityDock.toastError(ex);
            });
        });
        c.add(DockUi.buttons(cancel, ok));
        DockUi.show(d, c, owner);
    }

    /** Лог з допису: текст у вікні, з копіюванням. */
    static void showLog(final Window owner, String aid) {
        CommunityDock.background(() -> new String(Forum.file(aid, false, Forum.LOG_BYTES + 4096), StandardCharsets.UTF_8), s -> {
            JDialog d = DockUi.dialog(owner, tr("community.forum.logTitle"), false);
            JTextArea t = new JTextArea(s);
            t.setEditable(false);
            t.setFont(new Font(Font.MONOSPACED, Font.PLAIN, 12));
            t.setCaretPosition(0);
            JScrollPane sp = new JScrollPane(t);
            sp.setPreferredSize(new Dimension(760, 480));
            JPanel c = new JPanel(new BorderLayout(0, 8));
            c.setBorder(BorderFactory.createEmptyBorder(12, 12, 12, 12));
            c.add(sp, BorderLayout.CENTER);
            JButton copy = LookUi.secondary(new JButton(tr("community.forum.logCopy")));
            copy.addActionListener(e -> Toolkit.getDefaultToolkit().getSystemClipboard().setContents(new java.awt.datatransfer.StringSelection(s), null));
            JButton close = LookUi.primary(new JButton(tr("community.forum.logClose")));
            close.addActionListener(e -> d.dispose());
            c.add(DockUi.buttons(copy, close), BorderLayout.SOUTH);
            d.setContentPane(c);
            LookUi.decorate(d, owner);
            d.pack();
            LookUi.center(d, owner);
            d.setVisible(true);
        }, CommunityDock::toastError);
    }

    // ------------------------------------------------------------------ файли

    /** Найбільший файл картинки, який ще варто читати: завеликий для сервера стискається в JPEG ({@link #readShot}). */
    private static final long IMAGE_MAX = 40L << 20;

    /** Вікно вибору картинки від системи, відкривається в теці найсвіжіших скріншотів гри. */
    static File chooseImage(Component owner) {
        com.gummer.launcher.swing.NativeFileDialog fd = new com.gummer.launcher.swing.NativeFileDialog(owner).title(tr("community.forum.attachShot"))
                .filter(tr("community.pub.pictures"), "png", "jpg", "jpeg", "webp", "gif", "bmp");
        List<File> last = GameFiles.shots(1);
        if (!last.isEmpty()) fd.folder(last.get(0).getParentFile());
        File f = fd.openFile();
        if (f != null && f.length() > IMAGE_MAX) {
            Toasts.show(FunIcon.Kind.CONFUSED, tr("community.forum.tooBigTitle"), tr("community.forum.tooBig", IMAGE_MAX / 1024 / 1024), null);
            return null;
        }
        return f;
    }

    private static File chooseLog(Component owner, File folder) {
        com.gummer.launcher.swing.NativeFileDialog fd = new com.gummer.launcher.swing.NativeFileDialog(owner).title(tr("community.forum.attachLog"))
                .filter("TXT, LOG", "txt", "log");
        if (folder != null) fd.folder(folder);
        return fd.openFile();
    }

    /** Меню кнопки скріншота у відповіді: останні з гри мініатюрами і файл з диска. */
    static void shotMenu(AbstractButton b, Window owner, boolean above, java.util.function.Consumer<File> pick) {
        shotMenu(b, owner, above, pick, null);
    }

    /** {@code more}: що ще додати в меню під скріншотами, або null. */
    static void shotMenu(final AbstractButton b, final Window owner, final boolean above, final java.util.function.Consumer<File> pick, java.util.function.Consumer<JPopupMenu> more) {
        final Object key = Emoji.ask(b); // повторний клік закриває, а не перемальовує
        if (key == null) return;
        final JPopupMenu menu = DockUi.menu();
        final Runnable[] open = {null};
        GameFiles.Strip s = new GameFiles.Strip(f -> {
            menu.setVisible(false);
            pick.accept(f);
        }, () -> open[0].run());
        s.setBorder(BorderFactory.createEmptyBorder(8, 12, 6, 12));
        menu.add(s);
        DockUi.item(menu, FunIcon.Kind.FOLDER, tr("community.forum.chooseFile"), () -> {
            File f = chooseImage(owner);
            if (f != null) pick.accept(f);
        });
        if (more != null) more.accept(menu);
        // показати, коли вже відомо, чи є скріншоти: тоді висота справжня, і меню стає над кнопкою, а не на поле
        open[0] = () -> {
            if (Emoji.ready(b, key) && b.isShowing()) DockUi.showInside(menu, b, 0, above ? -menu.getPreferredSize().height - 6 : b.getHeight());
        };
    }

    /** Байти скріншота; більший за межу сервера (4K з гри) стискається в JPEG. */
    static byte[] readShot(File f) throws IOException {
        return readShot(f, Forum.SHOT_BYTES);
    }

    static byte[] readShot(File f, long max) throws IOException {
        byte[] raw = java.nio.file.Files.readAllBytes(f.toPath());
        if (raw.length <= max) return raw;
        java.awt.image.BufferedImage img = LookPack.picture(raw);
        if (img == null) throw new IOException("too big");
        return HubPublish.jpeg(HubPublish.fit(img));
    }

    /** Кінець лога (до 256 КБ) без імені користувача Windows і токенів входу. */
    static byte[] readLog(File f) throws IOException {
        long len = f.length();
        int take = (int) Math.min(len, Forum.LOG_BYTES - 1024);
        byte[] b = new byte[take];
        try (RandomAccessFile r = new RandomAccessFile(f, "r")) {
            r.seek(len - take);
            r.readFully(b);
        }
        String s = clean(new String(b, StandardCharsets.UTF_8));
        byte[] out = s.getBytes(StandardCharsets.UTF_8);
        return out.length <= Forum.LOG_BYTES ? out : java.util.Arrays.copyOfRange(out, out.length - Forum.LOG_BYTES, out.length);
    }

    /** Шляхи з теки користувача стають «~», ім'я користувача ховається, токени теж. */
    static String clean(String s) {
        s = SupportLogBuffer.redact(s);
        String home = System.getProperty("user.home", "");
        if (home.length() > 3) {
            s = s.replace(home, "~").replace(home.replace('\\', '/'), "~");
        }
        String user = System.getProperty("user.name", "");
        if (user.length() >= 3) s = s.replace(user, "<user>");
        return s;
    }

    private static JLabel label(String s) {
        JLabel l = new JLabel(s);
        l.setForeground(LookTheme.palette().text2);
        l.setFont(Fonts.derive(l.getFont(), Font.BOLD, 12.5f));
        return l;
    }

    /*
     * 21.12.2026 (гаммер: «МОЖЕ в обговорення дати гравцям можливість вставляти свої скріни? Ну там, шоб вони могли логи
     * скрінити?», далі «1-3 го»): скрін з Win + Shift + S лежить лише в буфері, тож його можна вставити в поле теми чи
     * відповіді через Ctrl + V, картинку з провідника можна перетягнути в поле мишею, і в одному дописі до Forum.SHOTS
     * скріншотів. Текст поле вставляє, як і раніше.
     */

    /** Додати скріншот до списку: без повторів, не більше {@link Forum#SHOTS}, не завеликий. Повертає, чи додано. */
    static boolean addShot(List<File> list, File f) {
        return addShot(list, f, "community.forum.shotsMax");
    }

    /** {@code maxKey}: текст, коли скріншотів вже досить (на форумі про допис, у підтримці про повідомлення). */
    static boolean addShot(List<File> list, File f, String maxKey) {
        if (f == null || list.contains(f)) return false;
        if (list.size() >= Forum.SHOTS) {
            Toasts.show(FunIcon.Kind.CONFUSED, tr(maxKey.startsWith("support.") ? "support.shotsMaxTitle" : "community.forum.shotsMaxTitle"),
                    tr(maxKey, Forum.SHOTS), null);
            return false;
        }
        if (f.length() > IMAGE_MAX) {
            Toasts.show(FunIcon.Kind.CONFUSED, tr("community.forum.tooBigTitle"), tr("community.forum.tooBig", IMAGE_MAX / 1024 / 1024), null);
            return false;
        }
        list.add(f);
        return true;
    }

    /** Рядок над полем відповіді: один скріншот чи кілька. */
    static String names(List<File> fs) {
        if (fs.size() == 1) return fs.get(0).getName();
        return String.valueOf(fs.size()); // 23.12.2026: з назвами файлів рядок обривався, і «клацни, щоб прибрати» не було видно
    }

    private static final String[] PICTURES = {"png", "jpg", "jpeg", "webp", "gif", "bmp"};

    /**
     * Поле тексту приймає ще й картинки: Ctrl + V картинки з буфера (скрін Windows) і перетягнуті файли картинок.
     * Решта (текст, вирізати, копіювати) іде звичайному обробнику поля.
     */
    static void acceptImages(javax.swing.text.JTextComponent area, java.util.function.Consumer<File> add) {
        acceptImages(area, add, "community.forum.notPicture", false);
    }

    /** {@code notKey}: пояснення, коли перетягнуто не те; {@code logs}: приймати також .txt і .log (підтримка, тікет #732). */
    static void acceptImages(final javax.swing.text.JTextComponent area, final java.util.function.Consumer<File> add, final String notKey,
                             final boolean logs) {
        final TransferHandler base = area.getTransferHandler();
        area.setTransferHandler(new TransferHandler() {
            @Override
            public boolean canImport(TransferSupport s) {
                if (s.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.imageFlavor)) return true;
                if (s.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                    if (s.isDrop()) s.setDropAction(COPY);
                    return true;
                }
                return base != null && base.canImport(s);
            }

            @Override
            public boolean importData(TransferSupport s) {
                List<File> got;
                try {
                    got = pictures(s.getTransferable(), notKey, logs);
                } catch (Exception e) {
                    CommunityDock.toastError(e);
                    return false;
                }
                if (got == null) return base != null && base.importData(s);
                for (File f : got) add.accept(f);
                return !got.isEmpty();
            }

            @Override
            public int getSourceActions(JComponent c) {
                return base == null ? NONE : base.getSourceActions(c);
            }

            @Override
            public void exportToClipboard(JComponent c, java.awt.datatransfer.Clipboard clip, int action) {
                if (base != null) base.exportToClipboard(c, clip, action);
            }

            @Override
            public void exportAsDrag(JComponent c, java.awt.event.InputEvent e, int action) {
                if (base != null) base.exportAsDrag(c, e, action);
            }
        });
    }

    /** Картинки з буфера чи перетягування; null: картинок там немає (тоді це текст). */
    static List<File> pictures(java.awt.datatransfer.Transferable t, String notKey, boolean logs) throws Exception {
        if (t.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
            List<File> out = new ArrayList<File>();
            for (Object o : (List<?>) t.getTransferData(java.awt.datatransfer.DataFlavor.javaFileListFlavor)) {
                if (!(o instanceof File) || !((File) o).isFile()) continue;
                String n = ((File) o).getName().toLowerCase(java.util.Locale.ROOT);
                for (String ext : PICTURES) if (n.endsWith("." + ext)) out.add((File) o);
                if (logs && SupportShots.logName((File) o)) out.add((File) o);
            }
            if (out.isEmpty()) {
                Toasts.show(FunIcon.Kind.CONFUSED, tr(logs ? "support.notPictureTitle" : "community.forum.notPictureTitle"), tr(notKey), null);
            }
            return out;
        }
        if (!t.isDataFlavorSupported(java.awt.datatransfer.DataFlavor.imageFlavor)) return null;
        Image img = (Image) t.getTransferData(java.awt.datatransfer.DataFlavor.imageFlavor);
        if (img == null) return null;
        java.awt.image.BufferedImage b;
        if (img instanceof java.awt.image.BufferedImage) {
            b = (java.awt.image.BufferedImage) img;
        } else {
            img = new ImageIcon(img).getImage(); // дочекатись, доки картинку буде прочитано
            b = new java.awt.image.BufferedImage(Math.max(1, img.getWidth(null)), Math.max(1, img.getHeight(null)), java.awt.image.BufferedImage.TYPE_INT_RGB);
            Graphics2D g = b.createGraphics();
            g.drawImage(img, 0, 0, null);
            g.dispose();
        }
        File dir = BuildShare.launcher != null ? new File(BuildShare.launcher.getTemporaryDir(), "forum-paste") : new File(System.getProperty("java.io.tmpdir"), "gc-forum-paste");
        if (!dir.isDirectory() && !dir.mkdirs()) throw new IOException("no dir " + dir);
        File f = new File(dir, "screenshot-" + new java.text.SimpleDateFormat("HHmmss").format(new java.util.Date()) + ".png");
        for (int i = 2; f.exists(); i++) f = new File(dir, f.getName().replaceAll("(-[0-9]+)?[.]png$", "") + "-" + i + ".png");
        if (!javax.imageio.ImageIO.write(b, "png", f)) throw new IOException("png");
        List<File> one = new ArrayList<File>();
        one.add(f);
        return one;
    }
}
