/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.ConnectException;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

/**
 * La carpeta de FERAGA en el Google Drive de la persona. Es la que Drive aparta para cada app: desde aquí no se puede ver ni tocar
 * nada más de su Drive. Lo que se sube ya va cerrado por {@link Vault}. Sin dependencias de Android, para poder probarlo solo.
 */
final class Drive {

    /** El permiso para usarla con la cuenta de la persona. */
    interface Permission {
        /** @param renew true si Google ya no aceptó el anterior */
        String getToken(boolean renew) throws IOException;
    }

    /** Google respondió que no. */
    static final class RefusedException extends IOException {
        final int code;
        /** El motivo, con la palabra que usa Google: storageQuotaExceeded, accessNotConfigured… */
        final String reason;

        RefusedException(int code, String reason) {
            super(code + " " + reason);
            this.code = code;
            this.reason = reason;
        }
    }

    static final class Item {
        String id;
        String name;
        long size;
        /** Cambia si cambia lo que trae. */
        String check;
        String created;
    }

    private static final String FIELDS = "id,name,size,md5Checksum,createdTime";
    private static final int ATTEMPTS = 4;
    private static final int CONNECT_TIMEOUT = 20_000;
    private static final int READ_TIMEOUT = 60_000;
    private static final int MAX_ANSWER = 16 * 1024 * 1024;

    private final String server;
    private final Permission permission;
    /** Lo que se espera antes del segundo intento; el doble antes del tercero, y así. */
    private final long firstWait;
    private String token;

    Drive(String server, Permission permission, long firstWait) {
        this.server = server;
        this.permission = permission;
        this.firstWait = firstWait;
    }

    /** Todo lo que hay en la carpeta, del más viejo al más nuevo. */
    ArrayList<Item> list() throws IOException {
        final ArrayList<Item> items = new ArrayList<>();
        String page = "";
        do {
            final JSONObject answer = parse(request("GET", "/drive/v3/files?spaces=appDataFolder&pageSize=1000&orderBy=createdTime&fields=" + encode("nextPageToken,files(" + FIELDS + ")") + (page.isEmpty() ? "" : "&pageToken=" + encode(page)), null));
            final JSONArray files = answer.optJSONArray("files");
            for (int i = 0; files != null && i < files.length(); i++) {
                items.add(toItem(files.optJSONObject(i)));
            }
            page = answer.optString("nextPageToken");
        } while (!page.isEmpty());
        return items;
    }

    /** El correo de la cuenta. */
    String getEmail() throws IOException {
        final JSONObject user = parse(request("GET", "/drive/v3/about?fields=" + encode("user(emailAddress)"), null)).optJSONObject("user");
        return user == null ? "" : user.optString("emailAddress");
    }

    interface Reader {
        void read(InputStream in) throws IOException;
    }

    /** Si la conexión falla a la mitad se vuelve a pedir: reader puede correr más de una vez y cada vez empieza de cero. */
    void download(Item item, Reader reader) throws IOException {
        repeat(() -> {
            final HttpURLConnection connection = open("GET", server + "/drive/v3/files/" + encode(item.id) + "?alt=media");
            try {
                check(connection);
                try (InputStream in = connection.getInputStream()) {
                    reader.read(in);
                }
            } finally {
                connection.disconnect();
            }
            return null;
        });
    }

    Item create(String name, File content) throws IOException {
        try {
            return upload("/upload/drive/v3/files", null, new JSONObject().put("name", name).put("parents", new JSONArray().put("appDataFolder")), content);
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    /** Cambia lo que trae. Mientras no termina de subir, los demás siguen viendo lo de antes. */
    Item update(Item item, File content) throws IOException {
        return upload("/upload/drive/v3/files/" + encode(item.id), "PATCH", new JSONObject(), content);
    }

    /** No falla si ya no estaba. */
    void delete(Item item) throws IOException {
        try {
            request("DELETE", "/drive/v3/files/" + encode(item.id), null);
        } catch (RefusedException e) {
            if (e.code != 404) {
                throw e;
            }
        }
    }

    /** En dos pasos, como lo pide Google para lo que puede pesar mucho: se avisa qué se va a subir y luego se manda. */
    private Item upload(String path, String method, JSONObject about, File content) throws IOException {
        return toItem(parse(repeat(() -> {
            final HttpURLConnection start = open("POST", server + path + "?uploadType=resumable&fields=" + encode(FIELDS));
            final String place;
            try {
                if (method != null) {
                    start.setRequestProperty("X-HTTP-Method-Override", method); // HttpURLConnection no siempre deja usarlo directo
                }
                start.setRequestProperty("X-Upload-Content-Type", "application/octet-stream");
                start.setRequestProperty("X-Upload-Content-Length", String.valueOf(content.length()));
                send(start, about);
                check(start);
                place = start.getHeaderField("Location");
                readAll(start.getInputStream());
            } finally {
                start.disconnect();
            }
            if (place == null || !place.startsWith("https://") && !place.startsWith(server)) {
                throw new IOException("no dijo a dónde subirlo");
            }
            final HttpURLConnection connection = open("PUT", place);
            try {
                connection.setDoOutput(true);
                connection.setRequestProperty("Content-Type", "application/octet-stream");
                connection.setFixedLengthStreamingMode(content.length());
                try (InputStream in = new FileInputStream(content); OutputStream out = connection.getOutputStream()) {
                    final byte[] buffer = new byte[64 * 1024];
                    for (int read; (read = in.read(buffer)) != -1; ) {
                        out.write(buffer, 0, read);
                    }
                }
                check(connection);
                return readAll(connection.getInputStream());
            } finally {
                connection.disconnect();
            }
        })));
    }

    private String request(String method, String path, JSONObject body) throws IOException {
        return repeat(() -> {
            final HttpURLConnection connection = open(method, server + path);
            try {
                if (body != null) {
                    send(connection, body);
                }
                check(connection);
                return connection.getResponseCode() == HttpURLConnection.HTTP_NO_CONTENT ? "" : readAll(connection.getInputStream());
            } finally {
                connection.disconnect();
            }
        });
    }

    private interface Call {
        String run() throws IOException;
    }

    /** Lo intenta otra vez si puede servir de algo: con un permiso nuevo, o después de esperar un poco. */
    private String repeat(Call call) throws IOException {
        boolean renewed = false;
        for (int attempt = 1; ; attempt++) {
            try {
                if (token == null) {
                    token = permission.getToken(false);
                }
                return call.run();
            } catch (RefusedException e) {
                if (e.code == HttpURLConnection.HTTP_UNAUTHORIZED && !renewed) {
                    renewed = true;
                    token = permission.getToken(true);
                    continue;
                }
                final boolean busy = e.code == 429 || e.code >= 500 || e.code == HttpURLConnection.HTTP_FORBIDDEN && e.reason.toLowerCase(Locale.ROOT).contains("ratelimit");
                if (!busy || attempt >= ATTEMPTS) {
                    throw e;
                }
            } catch (IOException e) {
                if (attempt >= ATTEMPTS || Thread.currentThread().isInterrupted()) {
                    throw e;
                }
            }
            try {
                Thread.sleep(firstWait << (attempt - 1));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new IOException(e);
            }
        }
    }

    private HttpURLConnection open(String method, String address) throws IOException {
        final HttpURLConnection connection = (HttpURLConnection) new URL(address).openConnection();
        connection.setRequestMethod(method);
        connection.setConnectTimeout(CONNECT_TIMEOUT);
        connection.setReadTimeout(READ_TIMEOUT);
        connection.setUseCaches(false);
        connection.setInstanceFollowRedirects(false);
        connection.setRequestProperty("Authorization", "Bearer " + token);
        return connection;
    }

    private static void send(HttpURLConnection connection, JSONObject body) throws IOException {
        final byte[] bytes = body.toString().getBytes(StandardCharsets.UTF_8);
        connection.setDoOutput(true);
        connection.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        connection.setFixedLengthStreamingMode(bytes.length);
        try (OutputStream out = connection.getOutputStream()) {
            out.write(bytes);
        }
    }

    private static void check(HttpURLConnection connection) throws IOException {
        final int code;
        try {
            code = connection.getResponseCode();
        } catch (IOException e) {
            throw (IOException) new ConnectException("sin respuesta").initCause(e); // se cortó de la forma que haya sido: es la conexión
        }
        if (code >= 200 && code < 300) {
            return;
        }
        String reason = "";
        try (InputStream in = connection.getErrorStream()) {
            final JSONObject error = in == null ? null : new JSONObject(readAll(in)).optJSONObject("error");
            final JSONArray errors = error == null ? null : error.optJSONArray("errors");
            if (errors != null && errors.length() > 0) {
                reason = errors.getJSONObject(0).optString("reason");
            }
        } catch (JSONException | IOException e) {
            reason = ""; // basta con el número
        }
        throw new RefusedException(code, reason);
    }

    private static Item toItem(JSONObject json) throws IOException {
        final Item item = new Item();
        item.id = json == null ? "" : json.optString("id");
        if (item.id.isEmpty()) {
            throw new IOException("respuesta sin id");
        }
        item.name = json.optString("name");
        item.size = json.optLong("size");
        item.check = json.optString("md5Checksum");
        item.created = json.optString("createdTime");
        return item;
    }

    private static JSONObject parse(String text) throws IOException {
        try {
            return new JSONObject(text);
        } catch (JSONException e) {
            throw new IOException(e);
        }
    }

    private static String readAll(InputStream in) throws IOException {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[8 * 1024];
        for (int read; (read = in.read(buffer)) != -1; ) {
            out.write(buffer, 0, read);
            if (out.size() > MAX_ANSWER) {
                throw new IOException("respuesta demasiado grande");
            }
        }
        return new String(out.toByteArray(), StandardCharsets.UTF_8);
    }

    private static String encode(String text) throws IOException {
        return URLEncoder.encode(text, "UTF-8");
    }
}
