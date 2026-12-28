/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.scan;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;

import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning;
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;

import java.io.File;

import mx.textgram.Analytics;
import mx.textgram.notes.NotesStore;

/**
 * Escanea documentos con la cámara y entrega un PDF.
 *
 * Usa el escáner de documentos de Google (ML Kit): detecta los bordes, endereza la hoja, quita sombras y junta varias
 * páginas. La pantalla de la cámara la ponen los Servicios de Google Play, así que la app no necesita más permisos.
 */
public final class DocScanner {

    public interface Callback {
        void onScanned(File pdf, int pages);
    }

    /** No debe coincidir con otros códigos de LaunchActivity.onActivityResult. */
    private static final int REQUEST_CODE = 7410;

    private static Callback pendingCallback;

    private DocScanner() {
    }

    /** Abre el escáner. El resultado llega en el hilo principal; si la persona cancela, no se llama a nada. */
    public static void start(Activity activity, Callback callback) {
        if (activity == null || activity.isFinishing()) {
            return;
        }
        pendingCallback = callback;
        try {
            final GmsDocumentScannerOptions options = new GmsDocumentScannerOptions.Builder()
                .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                .setGalleryImportAllowed(true)
                .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_PDF)
                .build();
            GmsDocumentScanning.getClient(options).getStartScanIntent(activity)
                .addOnSuccessListener(sender -> {
                    try {
                        activity.startIntentSenderForResult(sender, REQUEST_CODE, null, 0, 0, 0);
                    } catch (Exception e) {
                        fail(activity, e);
                    }
                })
                .addOnFailureListener(e -> fail(activity, e));
        } catch (Exception e) {
            fail(activity, e);
        }
    }

    /** La llama LaunchActivity con cada resultado. Devuelve true si era del escáner. */
    public static boolean onActivityResult(Activity activity, int requestCode, int resultCode, Intent data) {
        if (requestCode != REQUEST_CODE) {
            return false;
        }
        final Callback callback = pendingCallback;
        pendingCallback = null;
        if (resultCode != Activity.RESULT_OK) {
            return true;
        }
        final GmsDocumentScanningResult result = GmsDocumentScanningResult.fromActivityResultIntent(data);
        final GmsDocumentScanningResult.Pdf pdf = result == null ? null : result.getPdf();
        if (pdf == null) {
            fail(activity, null);
            return true;
        }
        final Uri uri = pdf.getUri();
        final int pages = pdf.getPageCount();
        final String namePrefix = getString(R.string.TextGramScanFileName);
        Utilities.globalQueue.postRunnable(() -> {
            final File file = ScanFiles.importPdf(uri, namePrefix);
            AndroidUtilities.runOnUIThread(() -> {
                if (file == null) {
                    fail(activity, null);
                    return;
                }
                Analytics.log(Analytics.Event.SCAN_EXPORTED);
                if (callback != null) {
                    callback.onScanned(file, pages);
                } else {
                    // Android cerró la app mientras la cámara estaba abierta y ya no se sabe quién pidió el escaneo:
                    // se guarda como nota para no perderlo
                    NotesStore.getInstance().createWithScan(file, pages);
                }
            });
        });
        return true;
    }

    private static void fail(Activity activity, Exception e) {
        pendingCallback = null;
        if (e != null) {
            FileLog.e(e);
        }
        if (activity.isFinishing()) {
            return;
        }
        try {
            new AlertDialog.Builder(activity)
                .setTitle(getString(R.string.TextGramScanErrorTitle))
                .setMessage(getString(R.string.TextGramScanErrorText))
                .setPositiveButton(getString(R.string.OK), null)
                .show();
        } catch (Exception e2) {
            FileLog.e(e2);
        }
    }
}
