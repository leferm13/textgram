/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import android.content.Context;
import android.content.SharedPreferences;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsActivity;

import java.util.ArrayList;

import mx.textgram.cloud.Cloud;
import mx.textgram.scan.TextReader;
import mx.textgram.web.BrowserActivity;

/**
 * A qué tiene derecho la persona según su plan. Cuando eso cambia, porque pagó o porque se terminó, las funciones aparecen o se quitan
 * en ese momento, sin cerrar la app.
 *
 * Nada de lo que la persona hizo se borra. Lo que ya tenía sigue a la vista: sus tareas, con sus avisos, las etiquetas de sus notas, sus
 * documentos y las copias que guardó en su Drive. Lo que se cierra es hacer más.
 */
public final class EntitlementManager {

    public interface Listener {
        /** También cuando cambia algo del pago y el plan sigue igual. */
        void onPlanChanged();
    }

    /** Cada cuánto se le pregunta a la tienda si algo cambió. */
    private static final long EVERY = 12 * 60 * 60_000L;

    private static final String KEY_CHECKED = "checked";
    /** Cómo había quedado, para saber al abrir la app que se terminó mientras estaba cerrada. */
    private static final String KEY_OPEN = "open";
    /** Se terminó y todavía no se le ha dicho a la persona. */
    private static final String KEY_ENDED = "ended";

    private static final ArrayList<Listener> listeners = new ArrayList<>();

    /** Si lo de Premium está abierto; null hasta que alguien pregunta. */
    private static volatile Boolean open;

    private EntitlementManager() {
    }

    static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("feraga_premium", Context.MODE_PRIVATE);
    }

    static boolean isEntitled(PlanCatalog.Feature feature) {
        return feature.plan == PlanCatalog.Plan.FREE || isPremiumOpen();
    }

    private static boolean isPremiumOpen() {
        Boolean value = open;
        if (value == null) { // si estaba abierto y la licencia ya venció, espera a preguntar: pudo renovarse
            open = value = shouldBeOpen() || getPreferences().getBoolean(KEY_OPEN, false);
        }
        return value;
    }

    private static boolean shouldBeOpen() {
        return !PlanCatalog.isOnSale() || hasPremium();
    }

    static boolean hasPremium() {
        final License license = getLicense();
        return license != null && license.isOpen(System.currentTimeMillis());
    }

    /** null si nunca ha tenido. */
    @Nullable
    static License getLicense() {
        return PlanCatalog.isOnSale() ? Store.get().getLicense() : null;
    }

    public static void addListener(Listener listener) {
        if (!listeners.contains(listener)) {
            listeners.add(listener);
        }
    }

    public static void removeListener(Listener listener) {
        listeners.remove(listener);
    }

    /** Cada vez que la app pasa al frente: es cuando se nota que se terminó, para no quitarle nada de las manos a quien lo está usando. */
    public static void onAppOpened() {
        if (!PlanCatalog.isOnSale()) {
            return;
        }
        AndroidUtilities.runOnUIThread(() -> {
            final boolean ending = isPremiumOpen() && !hasPremium();
            if (!ending) {
                refresh();
            }
            final long passed = System.currentTimeMillis() - getPreferences().getLong(KEY_CHECKED, 0);
            final License license = getLicense();
            final boolean late = license != null && license.state == License.State.LATE; // en cualquier momento arregla su pago
            if (ending || late || passed < 0 || passed > EVERY || Store.get().isExpecting()) {
                check(null);
            }
        });
        AndroidUtilities.runOnUIThread(PremiumActivity::announceEnd, 1500); // cuando ya se ve la app
    }

    /** La próxima vez que se abra la app se pregunta, aunque se haya preguntado hace poco. */
    static void forgetChecked() {
        getPreferences().edit().remove(KEY_CHECKED).apply();
    }

    /** @param onDone recibe false si no se pudo preguntar; puede ser null */
    static void check(@Nullable Utilities.Callback<Boolean> onDone) {
        Store.get().check(asked -> {
            if (asked) {
                getPreferences().edit().putLong(KEY_CHECKED, System.currentTimeMillis()).apply();
            }
            refresh();
            if (onDone != null) {
                onDone.run(asked);
            }
        });
    }

    /** Vuelve a ver a qué tiene derecho la persona. Hay que llamarla con cada cambio de la licencia. */
    static void refresh() {
        final boolean before = isPremiumOpen();
        final boolean now = shouldBeOpen();
        open = now;
        final boolean ended = before && !now && getLicense() != null;
        final SharedPreferences.Editor editor = getPreferences().edit().putBoolean(KEY_OPEN, now && PlanCatalog.isOnSale());
        if (now || ended) {
            editor.putBoolean(KEY_ENDED, ended);
        }
        editor.apply();
        if (now != before) {
            apply(now);
        }
        for (Listener listener : new ArrayList<>(listeners)) {
            listener.onPlanChanged();
        }
        if (ended) {
            AndroidUtilities.runOnUIThread(PremiumActivity::announceEnd, 500); // con las pestañas ya en su lugar
        }
    }

    private static void apply(boolean opened) {
        final LaunchActivity activity = LaunchActivity.instance;
        if (!opened) {
            BrowserActivity.closeAll(activity);
        }
        MainTabsActivity.checkBrowserTab();
        if (activity != null) {
            for (BaseFragment fragment : activity.getOpenFragments()) {
                if (fragment instanceof ChatActivity) {
                    ((ChatActivity) fragment).updateNotesItem();
                }
            }
        }
        Cloud.onAppOpened(); // empieza otra vez, o deja de hacer copias
        TextReader.update();
    }

    /** true, una sola vez, si se terminó y la persona todavía no lo sabe. */
    static boolean wasEnded() {
        final boolean ended = getPreferences().getBoolean(KEY_ENDED, false);
        if (ended) {
            getPreferences().edit().remove(KEY_ENDED).apply();
        }
        return ended;
    }
}
