/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.ClipData;
import android.content.Intent;
import android.net.Uri;
import android.widget.Toast;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;

/**
 * Archivos de Google Drive para mandarlos por un chat. Se eligen en la app de Drive o en el selector de Android, que ya
 * tienen la sesión de la persona: la app no pide su cuenta ni ve más archivos que los elegidos.
 */
public final class DriveFiles {

    private DriveFiles() {
    }

    /** Abre Drive. Lo elegido le llega al fragmento en onActivityResultFragment, con el código dado. */
    public static void choose(BaseFragment fragment, int requestCode) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        if (!OtherApps.isInstalled(activity, OtherApps.DRIVE)) {
            OtherApps.askInstall(fragment, OtherApps.DRIVE, "Google Drive");
            return;
        }
        Analytics.log(Analytics.Event.DRIVE_ATTACH_STARTED);
        final Intent own = createIntent(Intent.ACTION_GET_CONTENT).setPackage(OtherApps.DRIVE);
        if (own.resolveActivity(activity.getPackageManager()) != null && start(fragment, own, requestCode)) {
            return;
        }
        // las versiones recientes de Drive no abren su propio selector: aparecen dentro del de Android
        if (start(fragment, createIntent(Intent.ACTION_OPEN_DOCUMENT), requestCode)) {
            Toast.makeText(activity, getString(R.string.TextGramDriveHint), Toast.LENGTH_LONG).show();
        } else {
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.TextGramDriveError)).show();
        }
    }

    /** Un archivo de Drive tarda en bajar antes de empezar a enviarse: se avisa para que no parezca que no pasó nada. */
    public static void onPicked(BaseFragment fragment, Intent data) {
        if (data == null || !isFromDrive(data.getData()) && !isFromDrive(data.getClipData())) {
            return;
        }
        (BulletinFactory.canShowBulletin(fragment) ? BulletinFactory.of(fragment) : BulletinFactory.global())
            .createSimpleBulletin(R.raw.ic_download, getString(R.string.TextGramDrivePreparing)).show();
    }

    private static boolean isFromDrive(Uri uri) {
        return uri != null && uri.getAuthority() != null && uri.getAuthority().startsWith(OtherApps.DRIVE);
    }

    private static boolean isFromDrive(ClipData clip) {
        return clip != null && clip.getItemCount() > 0 && isFromDrive(clip.getItemAt(0).getUri());
    }

    private static Intent createIntent(String action) {
        return new Intent(action)
            .addCategory(Intent.CATEGORY_OPENABLE) // un documento de Google no es un archivo que se pueda mandar
            .setType("*/*")
            .putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
    }

    private static boolean start(BaseFragment fragment, Intent intent, int requestCode) {
        try {
            fragment.startActivityForResult(intent, requestCode);
            return true;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }
}
