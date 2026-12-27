/*
 * Ferraga: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.Uri;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;

/** Las apps de Google con las que trabaja esta. Deben estar en queries, en el manifiesto, para poder saber si están. */
public final class OtherApps {

    public static final String DRIVE = "com.google.android.apps.docs";
    public static final String KEEP = "com.google.android.keep";

    private OtherApps() {
    }

    public static boolean isInstalled(Context context, String packageName) {
        try {
            return context.getPackageManager().getApplicationInfo(packageName, 0).enabled;
        } catch (PackageManager.NameNotFoundException e) {
            return false;
        }
    }

    /** Avisa que falta la app y ofrece abrir su página en la tienda. */
    public static void askInstall(BaseFragment fragment, String packageName, String name) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        fragment.showDialog(new AlertDialog.Builder(activity, fragment.getResourceProvider())
            .setTitle(name)
            .setMessage(formatString(R.string.TextGramNotInstalled, name))
            .setPositiveButton(getString(R.string.TextGramInstall), (dialog, which) -> {
                try {
                    activity.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=" + packageName)));
                } catch (Exception e) {
                    FileLog.e(e);
                }
            })
            .setNegativeButton(getString(R.string.Cancel), null)
            .create());
    }
}
