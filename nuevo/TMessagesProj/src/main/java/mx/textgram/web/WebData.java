/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import android.annotation.SuppressLint;
import android.content.Context;
import android.content.SharedPreferences;
import android.webkit.CookieManager;
import android.webkit.WebStorage;
import android.webkit.WebView;

import androidx.webkit.Profile;
import androidx.webkit.ProfileStore;
import androidx.webkit.WebStorageCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.telegram.messenger.ApplicationLoader;

/**
 * Lo que los sitios guardan en el teléfono: las sesiones iniciadas, las cookies y las copias de sus archivos.
 *
 * Va aparte de lo que guardan las miniapps y los enlaces que se abren desde un chat, para que ni unos lean lo del otro ni borrar una
 * cosa borre la otra. Los WebView más viejos no saben separarlo; ahí va todo junto.
 */
final class WebData {

    private static final String PROFILE = "navegador";
    private static final String KEY_OWN_PROFILE = "ownProfile";

    private static Boolean ownProfile;

    private WebData() {
    }

    static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("textgram_browser", Context.MODE_PRIVATE);
    }

    /** Se decide una sola vez: si cambiara al actualizarse WebView, se perderían las sesiones. */
    private static boolean hasOwnProfile() {
        if (ownProfile == null) {
            final boolean supported = WebViewFeature.isFeatureSupported(WebViewFeature.MULTI_PROFILE);
            final SharedPreferences preferences = getPreferences();
            if (!preferences.contains(KEY_OWN_PROFILE)) {
                preferences.edit().putBoolean(KEY_OWN_PROFILE, supported).apply();
            }
            ownProfile = supported && preferences.getBoolean(KEY_OWN_PROFILE, supported);
        }
        return ownProfile;
    }

    private static Profile getProfile() {
        return ProfileStore.getInstance().getOrCreateProfile(PROFILE);
    }

    static void setProfile(WebView view) {
        if (hasOwnProfile()) {
            getProfile();
            WebViewCompat.setProfile(view, PROFILE);
        }
    }

    static CookieManager getCookies() {
        return hasOwnProfile() ? getProfile().getCookieManager() : CookieManager.getInstance();
    }

    /** Escribe en el teléfono lo que todavía estuviera en memoria. */
    static void flush() {
        getCookies().flush();
    }

    /** Borra todo. Antes hay que soltar las páginas, menos una, que hace falta para borrar las copias de archivos. */
    @SuppressLint("RequiresFeature")
    static void clear(WebView view, Runnable done) {
        view.clearCache(true);
        view.clearFormData();
        final CookieManager cookies = getCookies();
        final WebStorage storage = hasOwnProfile() ? getProfile().getWebStorage() : WebStorage.getInstance();
        cookies.removeAllCookies(removed -> {
            cookies.flush();
            if (WebViewFeature.isFeatureSupported(WebViewFeature.DELETE_BROWSING_DATA)) {
                WebStorageCompat.deleteBrowsingData(storage, done);
            } else {
                storage.deleteAllData();
                done.run();
            }
        });
    }
}
