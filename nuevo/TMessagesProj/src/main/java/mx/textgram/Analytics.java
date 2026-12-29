/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import android.content.Context;
import android.content.SharedPreferences;

import com.google.firebase.analytics.FirebaseAnalytics;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.Utilities;

import java.util.Locale;

/**
 * Las estadísticas de uso: solo el nombre de lo que pasó. A propósito no se le puede agregar nada más, para que nunca lleven
 * mensajes, contactos, notas, archivos ni de qué chat se trata.
 *
 * Las guarda Firebase Analytics, de Google, con un número al azar de la instalación. La persona las apaga en Ayuda de FERAGA. Lo de
 * publicidad está apagado en config/release/AndroidManifest_SDK23.xml. Lo que se agregue aquí hay que decirlo también en la política
 * de privacidad y en la ficha de la tienda.
 */
public final class Analytics {

    public enum Event {
        APP_OPEN,
        ONBOARDING_COMPLETED,
        TELEGRAM_LOGIN_COMPLETED,
        NOTE_CREATED,
        TASK_CREATED,
        SCAN_EXPORTED,
        DRIVE_ATTACH_STARTED,
        PREMIUM_OFFER_VIEWED
        // los de compra se agregan junto con el cobro
    }

    private static final String KEY = "usageStats";

    private static FirebaseAnalytics firebase;

    private Analytics() {
    }

    /** Sin un proyecto de Firebase no hay a quién mandarle nada. */
    public static boolean isAvailable() {
        return BuildConfig.TEXTGRAM_PUSH;
    }

    public static boolean isEnabled() {
        return isAvailable() && getPreferences().getBoolean(KEY, true);
    }

    static void setEnabled(boolean value) {
        getPreferences().edit().putBoolean(KEY, value).apply();
        try {
            getFirebase().setAnalyticsCollectionEnabled(value);
            if (!value) {
                getFirebase().resetAnalyticsData(); // también se borra del teléfono el número de la instalación
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    public static void log(Event event) {
        if (!isEnabled()) {
            return;
        }
        try {
            getFirebase().logEvent(event.name().toLowerCase(Locale.ROOT), null);
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** El número con el que Google guarda lo de esta instalación: hace falta para pedir que se borre. null si no se pudo saber. */
    static void getInstallation(Utilities.Callback<String> callback) {
        try {
            getFirebase().getAppInstanceId().addOnCompleteListener(task -> callback.run(task.isSuccessful() ? task.getResult() : null));
        } catch (Exception e) {
            FileLog.e(e);
            callback.run(null);
        }
    }

    private static FirebaseAnalytics getFirebase() {
        if (firebase == null) {
            firebase = FirebaseAnalytics.getInstance(ApplicationLoader.applicationContext);
            firebase.setAnalyticsCollectionEnabled(isEnabled()); // de fábrica viene apagado
        }
        return firebase;
    }

    private static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("textgram", Context.MODE_PRIVATE);
    }
}
