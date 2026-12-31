/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import android.util.Base64;

import androidx.annotation.Nullable;

import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.Signature;
import java.security.spec.X509EncodedKeySpec;

/**
 * Le pregunta al servidor de FERAGA (ver servidor/) si una compra es de verdad y cómo va. Él lo consulta con Google y contesta con una
 * licencia firmada, que se guarda tal cual: si alguien la cambia en el teléfono, la firma ya no coincide y no vale.
 *
 * Al servidor solo se le manda la clave de la compra, que da Google Play. Nada de Telegram, ni de las notas, ni de quién es la persona.
 */
final class PurchaseValidator {

    interface Answer {
        /**
         * @param license la licencia firmada, o null si no la hay
         * @param unknown true si el servidor contestó que esa compra no existe; false si no se le pudo preguntar
         */
        void run(@Nullable String license, boolean unknown);
    }

    private static final int TIMEOUT = 20_000;
    private static final int MAX_SIZE = 16 * 1024;

    private PurchaseValidator() {
    }

    static boolean isAvailable() {
        return !BuildConfig.TEXTGRAM_LICENSES_URL.isEmpty() && !BuildConfig.TEXTGRAM_LICENSES_KEY.isEmpty();
    }

    static void ask(String token, Answer answer) {
        Utilities.globalQueue.postRunnable(() -> {
            String license = null;
            boolean unknown = false;
            try {
                final HttpURLConnection connection = (HttpURLConnection) new URL(BuildConfig.TEXTGRAM_LICENSES_URL).openConnection();
                try {
                    connection.setConnectTimeout(TIMEOUT);
                    connection.setReadTimeout(TIMEOUT);
                    connection.setInstanceFollowRedirects(false);
                    connection.setDoOutput(true);
                    connection.setRequestProperty("Content-Type", "application/json");
                    final byte[] body = new JSONObject().put("package", ApplicationLoader.applicationContext.getPackageName()).put("token", token).toString().getBytes(StandardCharsets.UTF_8);
                    connection.setFixedLengthStreamingMode(body.length);
                    try (OutputStream out = connection.getOutputStream()) {
                        out.write(body);
                    }
                    final int code = connection.getResponseCode();
                    if (code == HttpURLConnection.HTTP_OK) {
                        final String signed = new JSONObject(readAll(connection.getInputStream())).getString("license");
                        license = read(signed, token) == null ? null : signed;
                    }
                    unknown = code == HttpURLConnection.HTTP_NOT_FOUND;
                } finally {
                    connection.disconnect();
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
            final String result = license;
            final boolean missing = unknown;
            AndroidUtilities.runOnUIThread(() -> answer.run(result, missing));
        });
    }

    private static String readAll(InputStream in) throws Exception {
        final ByteArrayOutputStream out = new ByteArrayOutputStream();
        final byte[] buffer = new byte[2048];
        try (InputStream stream = in) {
            for (int count; (count = stream.read(buffer)) > 0 && out.size() < MAX_SIZE; ) {
                out.write(buffer, 0, count);
            }
        }
        return out.toString("UTF-8");
    }

    /** null si no la firmó el servidor o si es de otra compra. */
    @Nullable
    static License read(String signed, String token) {
        try {
            final int dot = signed.indexOf('.');
            if (dot <= 0) {
                return null;
            }
            final byte[] content = Base64.decode(signed.substring(0, dot), Base64.URL_SAFE);
            final Signature signature = Signature.getInstance("SHA256withRSA");
            signature.initVerify(KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(Base64.decode(BuildConfig.TEXTGRAM_LICENSES_KEY, Base64.DEFAULT))));
            signature.update(content);
            if (!signature.verify(Base64.decode(signed.substring(dot + 1), Base64.URL_SAFE))) {
                return null;
            }
            final JSONObject json = new JSONObject(new String(content, StandardCharsets.UTF_8));
            final String hash = Utilities.bytesToHex(MessageDigest.getInstance("SHA-256").digest(token.getBytes(StandardCharsets.UTF_8)));
            final License.Period period = License.Period.of(json.getString("period"));
            if (period == null || !hash.equalsIgnoreCase(json.getString("token")) || !ApplicationLoader.applicationContext.getPackageName().equals(json.getString("package"))) {
                return null;
            }
            return new License(period, License.State.valueOf(json.getString("state")), json.getLong("until"));
        } catch (Exception e) {
            FileLog.e(e);
            return null;
        }
    }
}
