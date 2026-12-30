/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.inputmethod.EditorInfo;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;

import androidx.annotation.Nullable;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.EditTextBoldCursor;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;

import java.io.File;

import mx.textgram.cloud.Cloud;
import mx.textgram.cloud.CloudActivity;
import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;
import mx.textgram.scan.DocScanner;
import mx.textgram.scan.ScanFiles;
import mx.textgram.scan.ScanText;

/** Una nota abierta. Se guarda sola mientras se escribe y al salir. */
public class NoteEditActivity extends BaseFragment implements NotesStore.Listener {

    private static final int MENU_SCAN = 1;
    private static final int MENU_SEND = 2;
    private static final int MENU_PIN = 3;
    private static final int MENU_COPY = 4;
    private static final int MENU_DELETE = 5;
    private static final int MENU_KEEP = 6;
    private static final int MENU_LABELS = 7;
    private static final int MENU_ARCHIVE = 8;
    private static final int MENU_CHAT = 9;

    private static final long SAVE_DELAY = 1000;

    private final NotesStore store = NotesStore.getInstance();
    private final Note note;
    private final boolean isNew;
    /** El chat desde el que se llegó a ella; null si ninguno. */
    @Nullable
    private final NotesChat chat;
    private boolean deleted;

    private EditTextBoldCursor titleField;
    private EditTextBoldCursor bodyField;
    private View labelsLayout;
    private LabelsLine labelsLine;
    private LinearLayout scansLayout;
    private ActionBarMenuItem scanItem;
    private ActionBarMenuSubItem pinItem;
    private ActionBarMenuSubItem archiveItem;
    /* Lo último que se puso en la pantalla o se guardó de ella: así se sabe si la nota cambió por otro lado */
    private String shownTitle;
    private String shownBody;
    private String shownScans;

    private final Runnable saveRunnable = this::save;

    public NoteEditActivity(Note note) {
        this(note, null);
    }

    NoteEditActivity(Note note, @Nullable NotesChat chat) {
        super();
        this.note = note;
        this.isNew = note.id == 0;
        this.chat = chat;
    }

    /** 0 mientras no tenga nada escrito. */
    public long getNoteId() {
        return note.id;
    }

    @Override
    public boolean onFragmentCreate() {
        store.addListener(this);
        store.addEditor(saveRunnable);
        return super.onFragmentCreate();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setTitle(getString(R.string.TextGramNote));
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                onMenuClick(id);
            }
        });

        final ActionBarMenu menu = actionBar.createMenu();
        scanItem = menu.addItem(MENU_SCAN, R.drawable.textgram_scan);
        scanItem.setContentDescription(getString(R.string.TextGramScanDocument));
        final ActionBarMenuItem otherItem = menu.addItem(0, R.drawable.ic_ab_other);
        otherItem.setContentDescription(getString(R.string.AccDescrMoreOptions));
        if (chat != null && chat.canWrite()) {
            otherItem.addSubItem(MENU_CHAT, R.drawable.msg_edit, getString(R.string.TextGramChatWrite));
        }
        otherItem.addSubItem(MENU_SEND, R.drawable.msg_forward, getString(R.string.TextGramNoteSend));
        otherItem.addSubItem(MENU_KEEP, R.drawable.msg_openin, getString(R.string.TextGramKeepSend));
        pinItem = otherItem.addSubItem(MENU_PIN, R.drawable.msg_pin, getString(R.string.PinToTop));
        if (FeatureGate.isOpen(PlanCatalog.Feature.LABELS)) {
            otherItem.addSubItem(MENU_LABELS, R.drawable.menu_tag_edit, getString(R.string.TextGramLabels));
        }
        if (FeatureGate.isOpen(PlanCatalog.Feature.LABELS) || note.archived) {
            archiveItem = otherItem.addSubItem(MENU_ARCHIVE, R.drawable.msg_archive, getString(R.string.TextGramNoteArchive));
        }
        otherItem.addSubItem(MENU_COPY, R.drawable.msg_copy, getString(R.string.Copy));
        otherItem.addSubItem(MENU_DELETE, R.drawable.msg_delete, getString(R.string.Delete))
            .setColors(getThemedColor(Theme.key_text_RedRegular), getThemedColor(Theme.key_text_RedRegular));
        updateMenu();

        final FrameLayout contentView = new FrameLayout(context);
        ThemeBind.backgroundColor(contentView, Theme.key_windowBackgroundWhite, getResourceProvider());
        fragmentView = contentView;

        final ScrollView scrollView = new ScrollView(context);
        scrollView.setFillViewport(true);
        contentView.addView(scrollView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(0, dp(12), 0, dp(16));
        scrollView.addView(layout, new ScrollView.LayoutParams(ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));

        titleField = createField(context, 20, R.string.TextGramNoteTitleHint);
        titleField.setTypeface(AndroidUtilities.bold());
        titleField.setSingleLine(true);
        titleField.setImeOptions(EditorInfo.IME_ACTION_NEXT | EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        titleField.setOnEditorActionListener((v, actionId, event) -> {
            if (actionId == EditorInfo.IME_ACTION_NEXT) {
                bodyField.requestFocus();
                return true;
            }
            return false;
        });
        layout.addView(titleField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 0));

        labelsLine = new LabelsLine(context, getResourceProvider());
        final FrameLayout labelsFrame = new FrameLayout(context);
        labelsFrame.setPadding(dp(20), dp(8), dp(20), dp(8));
        labelsFrame.addView(labelsLine, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));
        labelsFrame.setOnClickListener(v -> chooseLabels());
        labelsLayout = labelsFrame;
        layout.addView(labelsLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        if (note.getOrigin() != null) {
            layout.addView(createOriginView(context, note.getOrigin()), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 6, 16, 2));
        }

        scansLayout = new LinearLayout(context);
        scansLayout.setOrientation(LinearLayout.VERTICAL);
        layout.addView(scansLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 16, 0, 16, 0));

        bodyField = createField(context, 17, R.string.TextGramNoteBodyHint);
        bodyField.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES | InputType.TYPE_TEXT_FLAG_MULTI_LINE | InputType.TYPE_TEXT_FLAG_AUTO_CORRECT);
        bodyField.setImeOptions(EditorInfo.IME_FLAG_NO_EXTRACT_UI);
        bodyField.setLineSpacing(dp(3), 1f);
        layout.addView(bodyField, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 0, 1f, 20, 0, 20, 0));

        fillFields();
        final TextWatcher watcher = new TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int start, int count, int after) {
            }

            @Override
            public void onTextChanged(CharSequence s, int start, int before, int count) {
            }

            @Override
            public void afterTextChanged(Editable s) {
                AndroidUtilities.cancelRunOnUIThread(saveRunnable);
                AndroidUtilities.runOnUIThread(saveRunnable, SAVE_DELAY);
            }
        };
        titleField.addTextChangedListener(watcher);
        bodyField.addTextChangedListener(watcher);

        shownScans = null;
        updateLabels();
        updateScans();
        return fragmentView;
    }

    private void fillFields() {
        shownTitle = note.title;
        shownBody = note.body;
        titleField.setText(shownTitle);
        bodyField.setText(shownBody);
        bodyField.setSelection(bodyField.length());
    }

    private EditTextBoldCursor createField(Context context, int textSize, int hint) {
        final EditTextBoldCursor field = new EditTextBoldCursor(context);
        field.setTextSize(TypedValue.COMPLEX_UNIT_DIP, textSize);
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_CAP_SENTENCES);
        field.setBackground(null);
        field.setPadding(0, dp(8), 0, dp(8));
        field.setGravity((LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT) | Gravity.TOP);
        field.setHint(getString(hint));
        field.setCursorSize(dp(textSize + 3));
        field.setCursorWidth(1.5f);
        ThemeBind.textColor(field, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        ThemeBind.hintTextColor(field, Theme.key_windowBackgroundWhiteHintText, getResourceProvider());
        ThemeBind.cursorColor(field, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        return field;
    }

    private void onMenuClick(int id) {
        if (id == -1) {
            finishFragment();
        } else if (id == MENU_SCAN) {
            save();
            ScanText.choose(this, scanItem,
                () -> DocScanner.start(getParentActivity(), (pdf, pages) -> addScan(pdf, pages, null)),
                () -> ScanText.start(getParentActivity(), this::addScan));
        } else if (id == MENU_CHAT) {
            save();
            chat.write(this, note);
        } else if (id == MENU_SEND) {
            save();
            NoteSender.send(this, note);
        } else if (id == MENU_KEEP) {
            save();
            KeepUi.send(this, note);
        } else if (id == MENU_PIN) {
            save();
            note.pinned = !note.pinned;
            if (!note.isEmpty()) {
                store.save(note, false);
            }
            updateMenu();
        } else if (id == MENU_LABELS) {
            chooseLabels();
        } else if (id == MENU_ARCHIVE) {
            save();
            if (note.id != 0) {
                NotesActivity.archive(this, note);
            }
        } else if (id == MENU_COPY) {
            save();
            NotesActivity.copy(this, note);
        } else if (id == MENU_DELETE) {
            save();
            if (note.id == 0) {
                finishFragment(); // vacía y sin guardar: no hay nada que confirmar
            } else {
                NotesActivity.confirmDelete(this, note, () -> {
                    deleted = true;
                    finishFragment();
                });
            }
        }
    }

    private void updateMenu() {
        pinItem.setTextAndIcon(getString(note.pinned ? R.string.UnpinFromTop : R.string.PinToTop), note.pinned ? R.drawable.msg_unpin : R.drawable.msg_pin);
        if (archiveItem != null) {
            archiveItem.setTextAndIcon(getString(note.archived ? R.string.TextGramNoteUnarchive : R.string.TextGramNoteArchive), note.archived ? R.drawable.msg_unarchive : R.drawable.msg_archive);
        }
    }

    private void chooseLabels() {
        save();
        LabelsUi.choose(this, note.labels, (name, on) -> {
            if (note.setLabel(name, on)) {
                if (!note.isEmpty()) {
                    store.save(note, false);
                }
                updateLabels();
            }
        });
    }

    private void updateLabels() {
        labelsLine.setLabels(note.labels);
        labelsLayout.setVisibility(labelsLine.getVisibility());
    }

    /* Guardado */

    private void save() {
        AndroidUtilities.cancelRunOnUIThread(saveRunnable);
        if (deleted || titleField == null || bodyField == null) {
            return;
        }
        final String title = titleField.getText().toString(), body = bodyField.getText().toString();
        if (title.equals(shownTitle) && body.equals(shownBody)) {
            return;
        }
        shownTitle = title;
        shownBody = body;
        if (note.setContent(title, body) && !note.isEmpty()) {
            store.save(note, true);
        }
    }

    /** Algo cambió en la lista: puede ser esta nota, desde otra pantalla o desde otro teléfono. */
    @Override
    public void onNotesChanged() {
        if (deleted || titleField == null) {
            return;
        }
        if (note.id != 0 && store.isLoaded() && store.get(note.id) == null) {
            deleted = true;
            finishFragment();
            return;
        }
        final boolean untouched = titleField.getText().toString().equals(shownTitle) && bodyField.getText().toString().equals(shownBody);
        if (untouched && (!note.title.equals(shownTitle) || !note.body.equals(shownBody))) {
            final String title = shownTitle, body = shownBody;
            fillFields();
            if (store.isReceiving()) {
                showReceived(title, body);
            }
        }
        updateMenu();
        updateLabels();
        updateScans();
    }

    private void showReceived(String title, String body) {
        String other = null;
        for (Note candidate : store.snapshot()) {
            if (CloudActivity.isOtherVersion(candidate.title, candidate.body, title, body)) {
                other = candidate.title;
            }
        }
        CloudActivity.showChanged(this, other);
    }

    @Override
    public void onResume() {
        super.onResume();
        AndroidUtilities.requestAdjustResize(getParentActivity(), classGuid);
    }

    @Override
    public void onPause() {
        super.onPause();
        save();
    }

    @Override
    public void clearViews() {
        save(); // al cambiar de tema se vuelve a crear la pantalla y los campos se llenan desde la nota
        super.clearViews();
    }

    @Override
    public void onFragmentDestroy() {
        save();
        store.removeEditor(saveRunnable);
        store.removeListener(this);
        if (!deleted && note.id != 0 && note.isEmpty()) {
            store.delete(note); // se borró todo su contenido
        }
        AndroidUtilities.removeAdjustResize(getParentActivity(), classGuid);
        super.onFragmentDestroy();
    }

    @Override
    public void onTransitionAnimationEnd(boolean isOpen, boolean backward) {
        super.onTransitionAnimationEnd(isOpen, backward);
        if (isOpen && !backward && isNew && bodyField != null) {
            bodyField.requestFocus();
            AndroidUtilities.showKeyboard(bodyField);
        }
    }

    /* Documentos escaneados */

    /** @param text lo que dice la hoja, si se pidió: se escribe al final, además de agregar el PDF */
    private void addScan(File pdf, int pages, @Nullable String text) {
        if (deleted) {
            store.createWithScan(pdf, pages);
            return;
        }
        save();
        note.scans.add(new Note.Scan(pdf.getName(), pages));
        if (!TextUtils.isEmpty(text)) {
            note.addText(text);
        }
        store.save(note, true); // al avisar que cambió, se llenan los campos
        updateScans();
    }

    /** Lo que se muestra del texto de un documento: cómo empieza, vacío mientras se lee y null si no hace falta. */
    @Nullable
    private String getTextLine(Note.Scan scan) {
        final DocumentsStore documents = DocumentsStore.getInstance();
        if (!DocumentsStore.canRead()) {
            return null;
        }
        if (documents.needsReading(scan.fileName)) {
            return "";
        }
        final String start = documents.getStart(scan.fileName);
        return start.isEmpty() || note.body.contains(DocumentsStore.toPlain(documents.getDoc(scan.fileName).text)) ? null : start;
    }

    private void updateScans() {
        final StringBuilder all = new StringBuilder();
        for (Note.Scan scan : note.scans) {
            all.append(scan.fileName).append('\n').append(scan.pages).append(DocumentsStore.getInstance().isMissing(scan.fileName)).append(getTextLine(scan)).append('\n');
        }
        if (scansLayout == null || all.toString().equals(shownScans)) {
            return;
        }
        shownScans = all.toString();
        scansLayout.removeAllViews();
        for (Note.Scan scan : note.scans) {
            scansLayout.addView(createScanView(scansLayout.getContext(), scan), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6, 0, 2));
            final String text = getTextLine(scan);
            if (text != null) {
                scansLayout.addView(createTextView(scansLayout.getContext(), scan, text), LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 2));
            }
        }
    }

    /** El texto que se leyó en el documento, debajo de él y a la vista. */
    private View createTextView(Context context, Note.Scan scan, String text) {
        final ItemRow row = new ItemRow(context, R.drawable.textgram_scan_text, getResourceProvider());
        if (text.isEmpty()) {
            return row.setText(getString(R.string.TextGramDocumentReading), null);
        }
        row.setOnClickListener(v -> {
            save();
            presentFragment(new DocumentTextActivity(note, scan.fileName, ""));
        });
        return row.setText(getString(R.string.TextGramDocumentText), text).addArrow();
    }

    private View createScanView(Context context, Note.Scan scan) {
        final File file = ScanFiles.get(scan.fileName);
        String info = getString(Cloud.has(scan.fileName) ? R.string.TextGramDocumentCloud : R.string.TextGramScanMissing);
        if (file != null && file.exists()) {
            // de un PDF que llegó por un chat no se sabe cuántas páginas tiene
            info = (scan.pages > 0 ? LocaleController.formatPluralString("TextGramPages", scan.pages) + " · " : "") + AndroidUtilities.formatFileSize(file.length());
        }
        final ItemRow row = new ItemRow(context, R.drawable.textgram_document, getResourceProvider()).setText(scan.fileName, info).cutInTheMiddle();
        row.setOnClickListener(v -> DocumentUi.open(this, scan));
        row.setOnLongClickListener(v -> {
            save();
            final ItemOptions options = ItemOptions.makeOptions(this, row);
            DocumentUi.addOptions(this, options, note, scan, "", true, chat);
            options.show();
            return true;
        });
        row.addButton(R.drawable.msg_close, getString(R.string.Delete), v -> {
            save();
            DocumentUi.confirmDelete(this, note, scan, true);
        });
        return row;
    }

    /** De qué chat salió la nota. Al tocarlo se abre en ese mensaje. */
    private View createOriginView(Context context, Note.Origin origin) {
        final ItemRow row = new ItemRow(context, R.drawable.msg_msgbubble3, getResourceProvider()).setText(origin.name, LocaleController.formatDateTime(origin.date, true)).addArrow();
        row.setContentDescription(LocaleController.formatString(R.string.TextGramNoteOrigin, origin.name));
        row.setOnClickListener(v -> {
            save();
            MessageNotes.openOrigin(this, origin);
        });
        return row;
    }
}
