/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.content.SharedPreferences;

import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildConfig;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

/**
 * La versión gratuita y la de paga: qué permite cada una.
 *
 * La gratuita tiene los límites de la app oficial y una fila de anuncio en la lista de chats (AdCell). La de paga quita esa fila
 * y abre más cuentas (Accounts) y más chats fijados (PinnedChats).
 *
 * El cobro todavía no existe. En el APK cualquiera puede encender la versión de paga para probarla, en su pantalla
 * (PlanActivity); el paquete para Google Play ni siquiera la menciona mientras no se pueda comprar ahí.
 */
public final class Plan {

    /** Las cuentas que permite la app oficial a quien tiene Telegram Premium en alguna. */
    public static final int TELEGRAM_PREMIUM_ACCOUNTS = 4;

    static final int FREE_ACCOUNTS = UserConfig.MAX_ACCOUNT_DEFAULT_COUNT;
    static final int PAID_ACCOUNTS = UserConfig.MAX_ACCOUNT_COUNT;
    static final int PAID_PINNED = 20;

    private static final String KEY_TRYING = "paidPlanOnTrial";

    private static volatile Boolean paid;

    private Plan() {
    }

    /** true si la app habla de la versión de paga. */
    public static boolean isOffered() {
        return !BuildConfig.TEXTGRAM_TIENDA;
    }

    public static boolean isPaid() {
        if (!isOffered()) {
            return false;
        }
        if (paid == null) {
            paid = getPreferences().getBoolean(KEY_TRYING, false);
        }
        return paid;
    }

    static void setPaid(boolean value) {
        paid = value;
        getPreferences().edit().putBoolean(KEY_TRYING, value).apply();
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) { // la lista de chats gana o pierde el anuncio y los fijados de más
            if (UserConfig.getInstance(a).isClientActivated()) {
                MessagesController.getInstance(a).sortDialogs(null);
                NotificationCenter.getInstance(a).postNotificationName(NotificationCenter.dialogsNeedReload);
            }
        }
    }

    private static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("textgram", Context.MODE_PRIVATE);
    }

    public static boolean showsAds() {
        return isOffered() && !isPaid();
    }

    /** Quien ya tenga más no pierde ninguna: solo no puede agregar otra. */
    public static int maxAccounts() {
        return isPaid() ? PAID_ACCOUNTS : UserConfig.hasPremiumOnAccounts() ? TELEGRAM_PREMIUM_ACCOUNTS : FREE_ACCOUNTS;
    }

    /** official: los chats que Telegram deja fijar en la lista principal. */
    public static int maxPinned(int official) {
        return isPaid() ? Math.max(official, PAID_PINNED) : official;
    }

    /** Abre la pantalla que explica la versión de paga. */
    public static void open(BaseFragment fragment) {
        fragment.presentFragment(new PlanActivity());
    }

    /** El renglón de abajo en Ajustes. */
    public static String getSummary() {
        return getString(isPaid() ? R.string.TextGramPlanOn : R.string.TextGramPlanSummary);
    }

    // ---------- Cuando se llega a un límite ----------

    static void showAccountsLimit(BaseFragment fragment) {
        showLimit(fragment, R.string.TextGramAccountsLimit, R.string.TextGramAccountsLimitFree, R.string.TextGramAccountsLimitMax, maxAccounts(), PAID_ACCOUNTS);
    }

    /** Siempre devuelve true, para escribir «if (!showPinnedLimit(...))» antes del aviso de la app oficial. */
    public static boolean showPinnedLimit(BaseFragment fragment, int max) {
        showLimit(fragment, R.string.TextGramPinnedLimit, R.string.TextGramPinnedLimitFree, R.string.TextGramPinnedLimitMax, max, PAID_PINNED);
        return true;
    }

    private static void showLimit(BaseFragment fragment, int title, int textFree, int textMax, int max, int paidMax) {
        final Context context = fragment.getParentActivity();
        if (context == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(context, fragment.getResourceProvider()).setTitle(getString(title));
        if (showsAds()) {
            builder.setMessage(formatString(textFree, max, paidMax))
                .setPositiveButton(getString(R.string.TextGramPlanSee), (dialog, which) -> open(fragment))
                .setNegativeButton(getString(R.string.Close), null);
        } else {
            builder.setMessage(formatString(textMax, max))
                .setPositiveButton(getString(R.string.OK), null);
        }
        fragment.showDialog(builder.create());
    }
}
