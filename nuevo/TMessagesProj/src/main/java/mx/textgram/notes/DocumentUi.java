/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;

import java.io.File;
import java.util.ArrayList;

import mx.textgram.cloud.Cloud;
import mx.textgram.scan.ScanFiles;

/** Lo que se hace con un documento de una nota: abrirlo, mandarlo, cambiarle el nombre y quitarlo. */
final class DocumentUi {

    private static final int MAX_NAME = 100;

    private DocumentUi() {
    }

    static void open(BaseFragment fragment, Note.Scan scan) {
        final Activity activity = fragment.getParentActivity();
        final File file = ScanFiles.get(scan.fileName);
        if (activity == null) {
            return;
        }
        if (Cloud.has(scan.fileName)) {
            Cloud.fetch();
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.ic_download, getString(R.string.TextGramDocumentFetching)).show();
            return;
        }
        if (file == null || !file.exists()) {
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.TextGramScanMissing)).show();
            return;
        }
        try {
            AndroidUtilities.openForView(file, file.getName(), "application/pdf", activity, fragment.getResourceProvider(), false);
        } catch (Exception e) {
            FileLog.e(e);
            BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.TextGramNoPdfApp)).show();
        }
    }

    /** Manda solo el documento, sin lo que dice la nota. */
    static void send(BaseFragment fragment, Note.Scan scan) {
        final Note note = new Note();
        note.scans.add(scan);
        NoteSender.send(fragment, note);
    }

    static void rename(BaseFragment fragment, Note.Scan scan) {
        final String before = scan.fileName;
        NameDialog.show(fragment, getString(R.string.TextGramDocumentRename), getString(R.string.TextGramDocumentName), before.replaceAll("(?i)\\.pdf$", ""), MAX_NAME, getString(R.string.Save), null, name -> {
            if ((name + ".pdf").equals(before)) {
                return;
            }
            final String after = DocumentsStore.getInstance().rename(before, name);
            if (after == null) {
                BulletinFactory.of(fragment).createErrorBulletin(getString(R.string.TextGramScanMissing)).show();
                return;
            }
            final NotesStore store = NotesStore.getInstance();
            store.batch(() -> {
                for (Note note : new ArrayList<>(store.all())) {
                    if (note.renameScan(before, after)) {
                        store.save(note, true);
                    }
                }
            });
        });
    }

    /**
     * @param open  la nota está abierta en la pantalla: aunque se quede vacía, todavía se puede escribir en ella
     * @param query lo que se buscaba, para resaltarlo en el texto
     * @param chat  el chat desde el que se llegó aquí; null si ninguno
     */
    static void addOptions(BaseFragment fragment, ItemOptions options, Note note, Note.Scan scan, String query, boolean open, @Nullable NotesChat chat) {
        if (chat != null && chat.addOptions(fragment, options, scan)) {
            options.addGap();
        }
        options
            .add(R.drawable.textgram_document, getString(R.string.Open), () -> open(fragment, scan))
            .addIf(DocumentsStore.canRead(), R.drawable.textgram_scan_text, getString(R.string.TextGramDocumentText), () -> fragment.presentFragment(new DocumentTextActivity(note, scan.fileName, query)))
            .addIf(!open, R.drawable.textgram_tab_notes_outline, getString(R.string.TextGramDocumentNote), () -> fragment.presentFragment(new NoteEditActivity(note, chat)))
            .add(R.drawable.msg_forward, getString(R.string.TextGramNoteSend), () -> send(fragment, scan))
            .add(R.drawable.msg_edit, getString(R.string.TextGramDocumentRename), () -> rename(fragment, scan))
            .add(R.drawable.msg_delete, getString(R.string.Delete), true, () -> confirmDelete(fragment, note, scan, open));
    }

    static void confirmDelete(BaseFragment fragment, Note note, Note.Scan scan, boolean open) {
        if (fragment.getParentActivity() == null) {
            return;
        }
        fragment.showDialog(new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider())
            .setTitle(getString(R.string.TextGramScanDeleteTitle))
            .setMessage(getString(R.string.TextGramScanDeleteText))
            .setPositiveButton(getString(R.string.Delete), (dialog, which) -> {
                final NotesStore store = NotesStore.getInstance();
                note.scans.remove(scan);
                store.deleteScanFile(scan);
                if (note.isEmpty() && !open) {
                    store.delete(note); // solo llevaba ese documento
                } else {
                    store.save(note, true);
                }
            })
            .setNegativeButton(getString(R.string.Cancel), null)
            .makeRed(AlertDialog.BUTTON_POSITIVE)
            .create());
    }
}
