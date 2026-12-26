/*
 * Copyright (C) 2021-2026 GummerCraft <http://gummercraft.fun>
 */

package com.gummer.friendtunnel;

import tech.kwik.core.ConnectionTerminatedEvent;
import tech.kwik.core.QuicClientConnection;
import tech.kwik.core.QuicStream;

import java.io.ByteArrayOutputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 27.12.2026: «Гра з другом» через інтернет без мода у збірці. Маленька програма поруч із грою: тримає з'єднання з
 * ретранслятором e4mc ({@code e4mc.link}, той самий, що і в мода e4mc) і передає гравців, які зайшли за адресою
 * {@code xxx.e4mc.link}, у світ, відкритий на цьому ПК для мережі ({@code 127.0.0.1:порт}). Нічого не знає про гру, тож
 * працює з будь-якою версією Minecraft і модлоадером.
 *
 * <p>Запускає її java-агент у грі (модуль {@code lan-agent}), щойно світ відкрито. Аргумент: порт світу. Що пише в
 * stdout, по рядку:</p>
 * <ul>
 * <li>{@code domain xxx.e4mc.link}: адреса для друга (після обриву зв'язку приходить нова);</li>
 * <li>{@code message ...}: повідомлення ретранслятора гравцеві;</li>
 * <li>{@code lost ...}: з'єднання обірвалось чи не вийшло, програма пробує знову;</li>
 * </ul>
 * <p>Завершується, коли закрився stdin: світ закрито чи гри більше немає.</p>
 *
 * <p>Протокол ретранслятора: QUIC, ALPN {@code quiclime}. Клієнт відкриває потік керування, повідомлення це довжина
 * (VarInt, як у грі) і JSON. На кожного гравця ретранслятор відкриває свій двобічний потік з тим, що надіслала гра.</p>
 */
public final class Tunnel {

    private static final String BROKER = System.getProperty("gummer.tunnel.broker", "https://broker.e4mc.link/getBestRelay");
    private static final String ALPN = "quiclime";
    /** Скільки гравців одночасно: з запасом, бо кожне оновлення списку серверів теж окремий потік. */
    private static final int STREAMS = 512;
    private static final int BUFFER = 32 * 1024;
    private static final int IDLE_S = 30, KEEP_ALIVE_S = 8;
    /** Паузи між спробами з'єднатись, секунди. */
    private static final int[] RETRY = {1, 2, 5, 10, 20, 30};

    private final int port;
    private volatile QuicClientConnection connection;
    private volatile boolean stopping;

    private Tunnel(int port) {
        this.port = port;
    }

    public static void main(String[] args) throws Exception {
        int port = args.length == 1 && args[0].matches("\\d{1,5}") ? Integer.parseInt(args[0]) : 0;
        if (port < 1 || port > 65535) {
            System.err.println("usage: <port of the opened world>");
            System.exit(2);
        }
        Tunnel t = new Tunnel(port);
        daemon("stdin", t::untilGameGone);
        t.run();
    }

    private static void say(String s) {
        synchronized (System.out) {
            System.out.println(s.replaceAll("[\\r\\n]+", " "));
            System.out.flush();
        }
    }

    private static Thread daemon(String name, Runnable r) {
        Thread t = new Thread(r, "tunnel " + name);
        t.setDaemon(true);
        t.start();
        return t;
    }

    // ------------------------------------------------------------------ коли зупинитись

    private void untilGameGone() {
        try {
            while (System.in.read() >= 0) {
                // команд немає, чекаємо лише на кінець
            }
        } catch (IOException e) {
            // те саме, що кінець
        }
        stop();
    }

    private void stop() {
        stopping = true;
        QuicClientConnection c = connection;
        // друзі одразу бачать, що світу немає, а не чекають на тайм-аут
        if (c != null) {
            Thread t = daemon("close", c::close);
            try {
                t.join(1500);
            } catch (InterruptedException e) {
                // виходимо і так
            }
        }
        System.exit(0);
    }

    private static void sleep(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    // ------------------------------------------------------------------ з'єднання з ретранслятором

    private void run() {
        int failed = 0;
        while (true) {
            long since = System.currentTimeMillis();
            try {
                session();
            } catch (Exception | LinkageError e) {
                if (!stopping) say("lost " + e);
            }
            // з'єднання, яке трималось хвилину, було справжнім: лічильник невдач з нуля
            failed = System.currentTimeMillis() - since > 60_000 ? 1 : failed + 1;
            sleep(RETRY[Math.min(failed, RETRY.length) - 1] * 1000L);
        }
    }

    private void session() throws Exception {
        String relay = get(BROKER);
        String host = field(relay, "host");
        Matcher p = Pattern.compile("\"port\"\\s*:\\s*(\\d{1,5})").matcher(relay);
        if (host == null || !p.find()) throw new IOException("the relay list answered: " + shorten(relay));
        final CountDownLatch gone = new CountDownLatch(1);
        final String[] why = {"connection closed"};
        QuicClientConnection c = QuicClientConnection.newBuilder()
                .host(host).port(Integer.parseInt(p.group(1)))
                .applicationProtocol(ALPN)
                .connectTimeout(Duration.ofSeconds(10))
                .maxIdleTimeout(Duration.ofSeconds(IDLE_S))
                .maxOpenPeerInitiatedBidirectionalStreams(STREAMS)
                .build();
        c.setConnectionListener((ConnectionTerminatedEvent e) -> {
            why[0] = "connection closed: " + e.closeReason() + (e.closedByPeer() ? " by the relay" : "");
            gone.countDown();
        });
        c.setPeerInitiatedStreamCallback(this::guest);
        connection = c;
        try {
            c.connect();
            c.keepAlive(KEEP_ALIVE_S);
            final QuicStream control = c.createStream(true);
            send(control.getOutputStream(), "{\"kind\":\"request_domain_assignment\"}");
            daemon("control", () -> {
                try {
                    InputStream in = control.getInputStream();
                    while (true) told(receive(in));
                } catch (IOException | RuntimeException e) {
                    why[0] = "control stream closed: " + e;
                    gone.countDown();
                }
            });
            gone.await();
            if (!stopping) say("lost " + why[0]);
        } finally {
            connection = null;
            try {
                c.close();
            } catch (RuntimeException e) {
                // уже закрите
            }
        }
    }

    private static void told(String json) {
        String kind = field(json, "kind");
        if ("domain_assignment_complete".equals(kind)) {
            String domain = field(json, "domain");
            // адреса йде в лог гри і другові: лише ім'я хоста, нічого іншого
            if (domain != null && domain.matches("[A-Za-z0-9.-]{3,200}")) say("domain " + domain);
        } else if ("request_message_broadcast".equals(kind)) {
            String m = field(json, "message");
            if (m != null) say("message " + shorten(m));
        }
    }

    // ------------------------------------------------------------------ гравець

    /** Новий гравець (або оновлення списку серверів): свій потік до свого з'єднання зі світом. */
    private void guest(QuicStream stream) {
        daemon("guest", () -> {
            Socket s = new Socket();
            try {
                s.setTcpNoDelay(true);
                s.connect(new InetSocketAddress(InetAddress.getLoopbackAddress(), port), 5000);
                InputStream fromWorld = s.getInputStream();
                Thread back = daemon("world to guest", () -> {
                    try (OutputStream out = stream.getOutputStream()) {
                        pipe(fromWorld, out);
                    } catch (IOException | RuntimeException e) {
                        // гравець вийшов чи світ закрив з'єднання
                    } finally {
                        closeQuietly(s);
                    }
                });
                pipe(stream.getInputStream(), s.getOutputStream());
                s.shutdownOutput();
                back.join(5000);
            } catch (IOException | RuntimeException e) {
                // гравець вийшов чи світ закрив з'єднання
                stream.resetStream(0);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } finally {
                closeQuietly(s);
            }
        });
    }

    private static void pipe(InputStream in, OutputStream out) throws IOException {
        byte[] b = new byte[BUFFER];
        int n;
        while ((n = in.read(b)) >= 0) {
            out.write(b, 0, n);
            out.flush();
        }
    }

    private static void closeQuietly(Socket s) {
        try {
            s.close();
        } catch (IOException e) {
            // уже закритий
        }
    }

    // ------------------------------------------------------------------ повідомлення

    /** Довжина як VarInt гри: по 7 бітів у байті від молодших, старший біт каже «далі ще». */
    static void send(OutputStream out, String json) throws IOException {
        byte[] b = json.getBytes(StandardCharsets.UTF_8);
        ByteArrayOutputStream o = new ByteArrayOutputStream();
        int n = b.length;
        for (; n > 127; n >>>= 7) o.write(n & 127 | 128);
        o.write(n);
        o.write(b);
        out.write(o.toByteArray());
        out.flush();
    }

    static String receive(InputStream in) throws IOException {
        int len = 0, x;
        for (int shift = 0; ; shift += 7) {
            x = in.read();
            if (x < 0) throw new EOFException("the relay said goodbye");
            len |= (x & 127) << shift;
            if (x < 128) break;
            if (shift >= 14) throw new IOException("a message of a strange length");
        }
        byte[] b = in.readNBytes(len);
        if (b.length < len) throw new EOFException("half of a message");
        return new String(b, StandardCharsets.UTF_8);
    }

    /** Рядкове поле пласкої відповіді; повноцінний JSON тут не потрібен. */
    static String field(String json, String name) {
        Matcher m = Pattern.compile("\"" + name + "\"\\s*:\\s*\"((?:[^\"\\\\]|\\\\.)*)\"").matcher(json);
        if (!m.find()) return null;
        String raw = m.group(1);
        if (raw.indexOf('\\') < 0) return raw;
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char ch = raw.charAt(i);
            if (ch != '\\') {
                sb.append(ch);
                continue;
            }
            char n = raw.charAt(++i);
            if (n == 'u' && i + 4 < raw.length() && raw.substring(i + 1, i + 5).matches("[0-9a-fA-F]{4}")) {
                sb.append((char) Integer.parseInt(raw.substring(i + 1, i + 5), 16));
                i += 4;
            } else {
                sb.append(n == 'n' || n == 'r' || n == 't' ? ' ' : n);
            }
        }
        return sb.toString();
    }

    private static String shorten(String s) {
        return s.length() > 300 ? s.substring(0, 300) : s;
    }

    private static String get(String url) throws IOException {
        HttpURLConnection h = (HttpURLConnection) new URL(url).openConnection();
        h.setConnectTimeout((int) TimeUnit.SECONDS.toMillis(8));
        h.setReadTimeout((int) TimeUnit.SECONDS.toMillis(8));
        try (InputStream in = h.getInputStream()) {
            return new String(in.readNBytes(65536), StandardCharsets.UTF_8);
        } finally {
            h.disconnect();
        }
    }
}
