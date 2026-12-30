/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import android.accounts.Account;
import android.app.Activity;
import android.content.Intent;

import com.google.android.gms.auth.GoogleAuthUtil;
import com.google.android.gms.auth.api.identity.AuthorizationRequest;
import com.google.android.gms.auth.api.identity.AuthorizationResult;
import com.google.android.gms.auth.api.identity.Identity;
import com.google.android.gms.common.api.ApiException;
import com.google.android.gms.common.api.CommonStatusCodes;
import com.google.android.gms.common.api.Scope;
import com.google.android.gms.tasks.Tasks;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;

import java.io.IOException;
import java.util.Collections;
import java.util.Locale;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;

/**
 * El permiso para usar la carpeta de FERAGA en el Google Drive de la persona. La cuenta se elige y se autoriza en una pantalla de
 * Google: FERAGA nunca ve su contraseña, y el permiso solo alcanza para esa carpeta.
 *
 * Google lo da si conoce la app: hay que registrar mx.feraga.app y la huella de su firma en Google Cloud (ver README).
 */
final class DriveAuth {

    /** A quién se le pide la carpeta. */
    static final String SERVER = "https://www.googleapis.com";

    private static final String SCOPE = "https://www.googleapis.com/auth/drive.appdata";
    /** No debe coincidir con otros códigos de LaunchActivity.onActivityResult. */
    static final int REQUEST = 7416;

    /** Google quiere volver a preguntarle a la persona: por ejemplo, porque quitó el permiso en su cuenta. */
    static final class NeedsPersonException extends IOException {
    }

    interface OnReady {
        /**
         * @param token null si no se dio
         * @param error lo que falló; null si la persona se arrepintió
         */
        void run(String token, Exception error);
    }

    private static OnReady waiting;
    private static String last;

    private DriveAuth() {
    }

    private static AuthorizationRequest createRequest(String email) {
        final AuthorizationRequest.Builder request = AuthorizationRequest.builder().setRequestedScopes(Collections.singletonList(new Scope(SCOPE)));
        if (email != null && !email.isEmpty()) {
            request.setAccount(new Account(email, "com.google"));
        }
        return request.build();
    }

    /** Lo pide desde una pantalla. Si hace falta, Google muestra la suya encima. */
    static void ask(Activity activity, String email, OnReady onReady) {
        Identity.getAuthorizationClient(activity).authorize(createRequest(email)).addOnSuccessListener(result -> {
            if (!result.hasResolution()) {
                onReady.run(last = result.getAccessToken(), null);
                return;
            }
            waiting = onReady;
            try {
                activity.startIntentSenderForResult(result.getPendingIntent().getIntentSender(), REQUEST, null, 0, 0, 0);
            } catch (Exception e) {
                waiting = null;
                onReady.run(null, e);
            }
        }).addOnFailureListener(e -> onReady.run(null, e));
    }

    static void onActivityResult(Activity activity, int resultCode, Intent data) {
        final OnReady onReady = waiting;
        waiting = null;
        if (onReady == null) {
            return; // Android cerró la app mientras tanto: se vuelve a tocar el botón
        }
        try {
            final AuthorizationResult result = Identity.getAuthorizationClient(activity).getAuthorizationResultFromIntent(data);
            onReady.run(last = result.getAccessToken(), null);
        } catch (Exception e) {
            FileLog.e(e);
            final boolean cancelled = data == null || resultCode != Activity.RESULT_OK && getCode(e) == CommonStatusCodes.CANCELED && !isSetup(e);
            onReady.run(null, cancelled ? null : e);
        }
    }

    /** Lo pide sin pantalla, desde otro hilo. */
    static String getToken(String email, boolean renew) throws IOException {
        try {
            if (renew && last != null) {
                GoogleAuthUtil.clearToken(ApplicationLoader.applicationContext, last); // si no, entrega otra vez el mismo
            }
            final AuthorizationResult result = Tasks.await(Identity.getAuthorizationClient(ApplicationLoader.applicationContext).authorize(createRequest(email)), 1, TimeUnit.MINUTES);
            if (result.hasResolution() || result.getAccessToken() == null) {
                throw new NeedsPersonException();
            }
            return last = result.getAccessToken();
        } catch (ExecutionException e) {
            throw new IOException(e.getCause());
        } catch (NeedsPersonException e) {
            throw e;
        } catch (Exception e) {
            throw new IOException(e);
        }
    }

    /** true si Google no conoce la app: falta registrarla en Google Cloud, o su firma no es la que se registró. */
    static boolean isSetup(Throwable error) {
        final String message = String.valueOf(error.getMessage()).toLowerCase(Locale.ROOT);
        return getCode(error) == CommonStatusCodes.DEVELOPER_ERROR || message.contains("developer console") || message.contains("28444")
            || message.contains("unregistered"); // con el código 8: UNREGISTERED_ON_API_CONSOLE
    }

    /** El número con el que Google explica por qué no lo dio; 0 si no fue Google. */
    static int getCode(Throwable error) {
        for (Throwable e = error; e != null; e = e.getCause()) {
            if (e instanceof ApiException) {
                return ((ApiException) e).getStatusCode();
            }
        }
        return 0;
    }
}
