/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.scan;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.view.View;

import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.ItemOptions;

import java.io.File;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/**
 * El otro modo del escáner: saca el texto de la hoja en cuanto se escanea (OCR). Lo lee {@link TextReader}, dentro del teléfono y sin
 * internet.
 */
public final class ScanText {

    public interface Callback {
        /** @param text lo que dice la hoja; vacío si no se encontró texto y null si no se quiso esperar. En los dos casos queda el PDF */
        void onScanned(File pdf, int pages, String text);
    }

    private ScanText() {
    }

    /** false si leer el texto está cerrado en este plan. */
    public static boolean isOpen() {
        return FeatureGate.isOpen(PlanCatalog.Feature.DOCUMENT_TEXT);
    }

    /** Pregunta, junto al botón del escáner, si se quiere el PDF o el texto. */
    public static void choose(BaseFragment fragment, View button, Runnable onDocument, Runnable onText) {
        if (!isOpen()) {
            onDocument.run();
            return;
        }
        ItemOptions.makeOptions(fragment, button)
            .add(R.drawable.textgram_scan, getString(R.string.TextGramScanDocument), onDocument)
            .add(R.drawable.textgram_scan_text, getString(R.string.TextGramScanText), onText)
            .show();
    }

    /** Escanea y lee. El resultado llega en el hilo principal; si la persona cancela el escaneo, no se llama a nada. */
    public static void start(Activity activity, Callback callback) {
        DocScanner.start(activity, (pdf, pages) -> {
            final AlertDialog progress = new AlertDialog(activity, AlertDialog.ALERT_TYPE_SPINNER);
            final boolean[] done = new boolean[1];
            final Utilities.Callback<String> finish = text -> {
                if (done[0]) {
                    return; // ya no se quiso esperar
                }
                done[0] = true;
                progress.dismiss();
                callback.onScanned(pdf, pages, text);
                if (text != null && text.isEmpty()) {
                    showNothing(activity);
                }
            };
            progress.setOnCancelListener(dialog -> finish.run(null));
            progress.showDelayed(300);
            TextReader.readNow(pdf, finish);
        });
    }

    private static void showNothing(Activity activity) {
        if (activity.isFinishing()) {
            return;
        }
        try {
            new AlertDialog.Builder(activity)
                .setTitle(getString(R.string.TextGramScanTextNoneTitle))
                .setMessage(getString(R.string.TextGramScanTextNone))
                .setPositiveButton(getString(R.string.OK), null)
                .show();
        } catch (Exception e) {
            FileLog.e(e);
        }
    }
}
