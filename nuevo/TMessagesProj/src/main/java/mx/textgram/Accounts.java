/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.LocaleController.formatString;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ContactsController;
import org.telegram.messenger.DownloadController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.LoginActivity;

/**
 * Las cuentas que caben en la app.
 *
 * El código de Telegram reserva un lugar para cada una y al abrir prepara todos, haya o no una cuenta ahí: su base de datos, su
 * conexión y sus hilos. Con los 4 de la app oficial no se nota; con los de FERAGA sí, así que los demás se quedan sin abrir
 * hasta que se usan.
 */
public final class Accounts {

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

    /**
     * Abre el inicio de sesión para otra cuenta o, si ya no caben más, dice por qué. Siempre devuelve true, para escribir
     * «if (add(fragment)) return» antes de lo que hace la app oficial.
     */
    public static boolean add(BaseFragment fragment) {
        if (UserConfig.getActivatedAccountsCount() >= Plan.maxAccounts()) {
            Plan.showAccountsLimit(fragment);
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

    /** «Puedes tener hasta 3 cuentas. Con la versión de paga, hasta 10.», con el enlace a esa pantalla. */
    public static CharSequence getLimitText(BaseFragment fragment) {
        if (!Plan.showsAds()) {
            return formatString(R.string.TextGramAccountsInfoMax, Plan.maxAccounts());
        }
        return AndroidUtilities.replaceSingleTag(formatString(R.string.TextGramAccountsInfoFree, Plan.maxAccounts(), Plan.PAID_ACCOUNTS), () -> Plan.open(fragment));
    }

    /**
     * El número del aviso que junta los mensajes de una cuenta. La app oficial usa el 1, el 2, el 3… pero del 4 al 6 ya los ocupan
     * los avisos de sus servicios (videos, música y ubicación).
     */
    public static int getNotificationId(int account) {
        return account < 3 ? account + 1 : 100 + account;
    }
}
