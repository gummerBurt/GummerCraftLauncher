package com.gummer.launcher.account;

import com.gummer.launcher.util.LauncherUa;
import com.fasterxml.jackson.databind.JsonNode;
import com.gummer.launcher.account.ServerAccount.AccountException;
import com.gummer.launcher.account.ServerAccount.Login;
import com.gummer.launcher.shared.Toolbox;
import com.gummer.launcher.shared.TrustedTls;
import com.gummer.launcher.util.Json;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.LongConsumer;

/**
 * 29.11.2026, друзі етап 3: передача файлу збірки (.mrpack з {@code MrpackExport}) від того, хто кличе, до друга через
 * наш сервер ({@code launcherSocial.php}, дії {@code upload} і {@code download}).
 *
 * <p>Відправка шматками по {@link #CHUNK} байт (PHP на сервері приймає до 8 МБ за запит), токен і зсув у заголовках;
 * сервер перевіряє, що це zip, рахує SHA-256 і зберігає лише байти. Отримання: файл у тимчасову теку, перевірка розміру і
 * SHA-256 з даних запрошення; далі збірку перевіряє {@link FriendPackCheck}, і лише потім вона встановлюється.</p>
 */
public final class FriendTransfer {

    public static final long MAX_SIZE = 300L * 1024 * 1024;
    static final int CHUNK = 4 * 1024 * 1024;
    private static final int TIMEOUT_MS = 60000;

    private FriendTransfer() {
    }

    /** Помилка з кодом сервера (текст: {@code serverAccount.error.<code>}), для коду поза пакетом. */
    public static AccountException error(String code) {
        return new AccountException(code, 0, null);
    }

    public static String sha256(File f) throws IOException {
        try (InputStream in = new FileInputStream(f)) {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] buf = new byte[65536];
            int r;
            while ((r = in.read(buf)) != -1) md.update(buf, 0, r);
            StringBuilder sb = new StringBuilder();
            for (byte b : md.digest()) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IOException(e);
        }
    }

    /** Надіслати збірку до запрошення. {@code progress} отримує, скільки байт уже на сервері. */
    public static void upload(String inviteId, File pack, LongConsumer progress) throws IOException, InterruptedException {
        upload("upload", inviteId, pack, MAX_SIZE, "pack_too_big", progress);
    }

    /** 20.12.2026: той самий шлях і для публікацій спільноти ({@link Hub}): своя дія сервера і своя межа розміру. */
    static void upload(String action, String inviteId, File pack, long max, String tooBig, LongConsumer progress) throws IOException, InterruptedException {
        Login l = ServerAccount.saved();
        if (l == null) throw new AccountException("token_invalid", 0, null);
        long total = pack.length();
        if (total > max) throw new AccountException(tooBig, 0, null);
        String sha = sha256(pack);
        String url = Friends.api().socialUrl(action);
        byte[] buf = new byte[CHUNK];
        long off = 0;
        int retries = 0;
        try (RandomAccessFile raf = new RandomAccessFile(pack, "r")) {
            while (off < total) {
                if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                int len = (int) Math.min(CHUNK, total - off);
                raf.seek(off);
                raf.readFully(buf, 0, len);
                JsonNode n;
                try {
                    n = send(url, l, inviteId, off, total, sha, buf, len);
                } catch (AccountException e) {
                    // обрив на шматку: сервер каже, скільки в нього є, продовжуємо звідти (до 5 разів)
                    if (!"network".equals(e.code) && !"upload_offset".equals(e.code) || ++retries > 5) throw e;
                    off = e.have >= 0 ? e.have : off;
                    Thread.sleep(1500L * retries);
                    continue;
                }
                if (n.path("ready").asBoolean(false)) {
                    progress.accept(total);
                    return;
                }
                off = n.path("have").asLong(off + len);
                progress.accept(off);
            }
        }
    }

    /** Один запит із сирими байтами (картинка публікації); {@code n} іде в заголовку зсуву. */
    static JsonNode post(String action, String id, int n, byte[] data) throws IOException {
        Login l = ServerAccount.saved();
        if (l == null) throw new AccountException("token_invalid", 0, null);
        return send(Friends.api().socialUrl(action), l, id, n, data.length, "", data, data.length);
    }

    /** Відповідь-файл без входу (картинка) у пам'ять, не більше {@code max} байт. */
    static byte[] bytes(String action, int max, String... kv) throws IOException {
        TrustedTls.install();
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(Friends.api().socialUrl(action)).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i + 1 < kv.length; i += 2) sb.append(i > 0 ? "&" : "").append(kv[i]).append('=').append(URLEncoder.encode(kv[i + 1], "UTF-8"));
            try (OutputStream os = c.getOutputStream()) {
                os.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            }
            int code = c.getResponseCode();
            String type = c.getContentType();
            if (code != 200 || type == null || type.startsWith("application/json")) {
                InputStream err = code >= 400 ? c.getErrorStream() : c.getInputStream();
                check(err == null ? new byte[0] : readSmall(err), code);
                throw new AccountException("pub_gone", 0, null);
            }
            try (InputStream in = c.getInputStream()) {
                ByteArrayOutputStream out = new ByteArrayOutputStream();
                byte[] buf = new byte[16384];
                int r;
                while ((r = in.read(buf)) != -1) {
                    out.write(buf, 0, r);
                    if (out.size() > max) throw new AccountException("server_error", 0, null);
                }
                return out.toByteArray();
            }
        } catch (AccountException e) {
            throw e;
        } catch (IOException e) {
            throw new AccountException("network", 0, e);
        }
    }

    private static JsonNode send(String url, Login l, String id, long off, long total, String sha, byte[] data, int len)
            throws IOException {
        TrustedTls.install();
        HttpURLConnection c;
        int code;
        byte[] resp;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setFixedLengthStreamingMode(len);
            c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
            c.setRequestProperty("Content-Type", "application/octet-stream");
            c.setRequestProperty("X-GC-Token", l.token);
            c.setRequestProperty("X-GC-Invite", id);
            c.setRequestProperty("X-GC-Offset", String.valueOf(off));
            c.setRequestProperty("X-GC-Total", String.valueOf(total));
            c.setRequestProperty("X-GC-Sha256", sha);
            try (OutputStream os = c.getOutputStream()) {
                os.write(data, 0, len);
            }
            code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            resp = in == null ? new byte[0] : readSmall(in);
        } catch (IOException e) {
            throw new AccountException("network", 0, e);
        }
        return check(resp, code);
    }

    /** Скачати збірку запрошення у файл і перевірити розмір і SHA-256. */
    public static void download(String inviteId, long size, String sha, File target, LongConsumer progress) throws IOException, InterruptedException {
        download("download", inviteId, size, sha, target, progress);
    }

    static void download(String action, String inviteId, long size, String sha, File target, LongConsumer progress) throws IOException, InterruptedException {
        Login l = ServerAccount.saved();
        if (l == null) throw new AccountException("token_invalid", 0, null);
        fetch(action, l.token, inviteId, size, sha, target, progress);
    }

    /** 27.12.2026: файл за посиланням «Гра з другом», без входу ({@link PlayLink}). */
    static void downloadOpen(String action, String id, long size, String sha, File target, LongConsumer progress) throws IOException, InterruptedException {
        fetch(action, null, id, size, sha, target, progress);
    }

    private static void fetch(String action, String token, String inviteId, long size, String sha, File target, LongConsumer progress) throws IOException, InterruptedException {
        TrustedTls.install();
        HttpURLConnection c;
        try {
            c = (HttpURLConnection) new URL(Friends.api().socialUrl(action)).openConnection();
            c.setConnectTimeout(20000);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", LauncherUa.USER_AGENT);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded; charset=UTF-8");
            byte[] body = ((token == null ? "" : "token=" + URLEncoder.encode(token, "UTF-8") + "&") + "id=" + URLEncoder.encode(inviteId, "UTF-8"))
                    .getBytes(StandardCharsets.UTF_8);
            try (OutputStream os = c.getOutputStream()) {
                os.write(body);
            }
            int code = c.getResponseCode();
            String type = c.getContentType();
            if (code != 200 || type == null || !type.startsWith("application/octet-stream")) {
                InputStream err = code >= 400 ? c.getErrorStream() : c.getInputStream();
                check(err == null ? new byte[0] : readSmall(err), code);
                throw new AccountException("pack_gone", 0, null);
            }
            long got = 0;
            try (InputStream in = c.getInputStream(); OutputStream out = new FileOutputStream(target)) {
                byte[] buf = new byte[65536];
                int r;
                while ((r = in.read(buf)) != -1) {
                    if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
                    got += r;
                    if (got > MAX_SIZE || (size > 0 && got > size)) throw new AccountException("pack_hash", 0, null);
                    out.write(buf, 0, r);
                    progress.accept(got);
                }
            }
        } catch (AccountException | InterruptedException e) {
            target.delete();
            throw e;
        } catch (IOException e) {
            target.delete();
            throw new AccountException("network", 0, e);
        }
        if ((size > 0 && target.length() != size) || (sha != null && !sha.isEmpty() && !sha.equalsIgnoreCase(sha256(target)))) {
            target.delete();
            throw new AccountException("pack_hash", 0, null);
        }
    }

    private static JsonNode check(byte[] resp, int code) throws AccountException {
        JsonNode n;
        try {
            n = Json.newMapper().readTree(resp);
        } catch (IOException e) {
            n = null;
        }
        if (n == null || !n.isObject()) throw new AccountException(code >= 500 || code == 0 ? "server_down" : "server_error", 0, null);
        if (!n.path("ok").asBoolean(false)) {
            AccountException e = new AccountException(n.path("error").asText("server_error"), 0, null);
            e.have = n.path("have").asLong(-1);
            throw e;
        }
        return n;
    }

    private static byte[] readSmall(InputStream in) throws IOException {
        try (InputStream is = in) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = is.read(buf)) != -1) {
                out.write(buf, 0, r);
                if (out.size() > 65536) break;
            }
            return out.toByteArray();
        }
    }
}
