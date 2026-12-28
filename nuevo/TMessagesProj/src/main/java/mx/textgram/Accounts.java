/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LoginActivity;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/**
 * Las cuentas que caben en la app.
 *
 * El código de Telegram reserva un lugar para cada una y al abrir prepara todos, haya o no una cuenta ahí: su base de datos, su
 * conexión y sus hilos. Con los 4 de la app oficial no se nota; con los de FERAGA sí, así que los demás se quedan sin abrir
 * hasta que se usan.
 */
public final class Accounts {

    /** Las que permite la app oficial a quien tiene Telegram Premium en alguna. A los demás, 3. */
    public static final int TELEGRAM_PREMIUM_LIMIT = 4;

    private static final int ALWAYS_OPEN = 4;

    private static final boolean[] opened = new boolean[UserConfig.MAX_ACCOUNT_COUNT];

    private Accounts() {
    }

    /** false si ese lugar está vacío y no hay para qué abrirlo. */
    public static boolean isUsed(int account) {
        return account < ALWAYS_OPEN || opened[account] || account == UserConfig.selectedAccount || UserConfig.getInstance(account).isClientActivated();
    }

    /** Abre un lugar vacío para iniciar sesión en él, con los mismos pasos que da la app con los demás al arrancar. */
    public static void prepare(int account) {
        if (isUsed(account)) {
            return;
        }
        opened[account] = true;
        MessagesController.getInstance(account);
        ConnectionsManager.getInstance(account);
        ContactsController.getInstance(account).checkAppAccount();
        DownloadController.getInstance(account);
    }

    /** Cuántas se pueden tener. Quien ya tenga más no pierde ninguna: solo no puede agregar otra. */
    public static int getLimit() {
        if (FeatureGate.isOpen(PlanCatalog.Feature.MORE_ACCOUNTS)) {
            return UserConfig.MAX_ACCOUNT_COUNT;
        }
        return UserConfig.hasPremiumOnAccounts() ? TELEGRAM_PREMIUM_LIMIT : UserConfig.MAX_ACCOUNT_DEFAULT_COUNT;
    }

    /**
     * Abre el inicio de sesión para otra cuenta o, si ya no caben más, dice por qué. Siempre devuelve true, para escribir
     * «if (add(fragment)) return» antes de lo que hace la app oficial.
     */
    public static boolean add(BaseFragment fragment) {
        if (UserConfig.getActivatedAccountsCount() >= getLimit()) {
            if (fragment.getParentActivity() != null) {
                fragment.showDialog(new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider())
                    .setTitle(getString(R.string.TextGramAccountsLimit))
                    .setMessage(formatString(R.string.TextGramAccountsLimitText, getLimit()))
                    .setPositiveButton(getString(R.string.OK), null)
                    .create());
            }
            return true;
        }
        for (int a = 0; a < UserConfig.MAX_ACCOUNT_COUNT; a++) {
            if (!UserConfig.getInstance(a).isClientActivated()) {
                fragment.presentFragment(new LoginActivity(a));
                break;
            }
        }
        return true;
    }

    public static String getLimitText() {
        return formatString(R.string.TextGramAccountsInfo, getLimit());
    }

    /**
     * El número del aviso que junta los mensajes de una cuenta. La app oficial usa el 1, el 2, el 3… pero del 4 al 6 ya los ocupan
     * los avisos de sus servicios (videos, música y ubicación).
     */
    public static int getNotificationId(int account) {
        return account < 3 ? account + 1 : 100 + account;
    }
}
