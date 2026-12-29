/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.text.SpannableString;
import android.text.Spanned;
import android.text.style.BackgroundColorSpan;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenu;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;

/** El texto que se leyó en un documento, página por página, para copiarlo o pasarlo a una nota. */
public final class DocumentTextActivity extends BaseFragment {

    private static final int MENU_COPY = 1;
    private static final int MENU_ADD = 2;
    private static final int MENU_SEND = 3;
    private static final int MENU_OPEN = 4;

    private final Note note;
    private final String fileName;
    private final String query;
    private ScrollView scrollView;
    /** Donde está lo primero que se encontró. */
    private TextView foundView;
    private int foundAt;

    /** @param query lo que se buscaba al llegar aquí, para resaltarlo; vacío si nada */
    public DocumentTextActivity(Note note, String fileName, String query) {
        super();
        this.note = note;
        this.fileName = fileName;
        this.query = query;
    }

    private String getText() {
        final DocumentsStore.Doc doc = DocumentsStore.getInstance().getDoc(fileName);
        return doc == null ? "" : doc.text;
    }

    /** Para sacarlo de aquí: las páginas quedan separadas por un renglón vacío. */
    private String getPlainText() {
        return getText().replaceAll("\\s*" + DocumentsStore.PAGE + "\\s*", "\n\n").trim();
    }

    @Override
    public View createView(Context context) {
        actionBar.setBackButtonImage(R.drawable.ic_ab_back);
        actionBar.setAllowOverlayTitle(true);
        actionBar.setTitle(fileName);
        actionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                if (id == -1) {
                    finishFragment();
                } else if (id == MENU_COPY) {
                    if (AndroidUtilities.addToClipboard(getPlainText())) {
                        BulletinFactory.of(DocumentTextActivity.this).createCopyBulletin(getString(R.string.TextCopied)).show();
                    }
                } else if (id == MENU_OPEN) {
                    openDocument();
                } else if (id == MENU_ADD) {
                    addToNote();
                } else if (id == MENU_SEND) {
                    final Note text = new Note();
                    text.setContent("", getPlainText());
                    NoteSender.send(DocumentTextActivity.this, text);
                }
            }
        });

        final String text = getText();
        final ActionBarMenu menu = actionBar.createMenu();
        menu.addItem(MENU_OPEN, R.drawable.textgram_document).setContentDescription(getString(R.string.Open));
        if (!text.isEmpty()) {
            menu.addItem(MENU_COPY, R.drawable.msg_copy).setContentDescription(getString(R.string.TextGramDocumentCopy));
            final ActionBarMenuItem other = menu.addItem(0, R.drawable.ic_ab_other);
            other.setContentDescription(getString(R.string.AccDescrMoreOptions));
            other.addSubItem(MENU_ADD, R.drawable.msg_edit, getString(R.string.TextGramDocumentToNote));
            other.addSubItem(MENU_SEND, R.drawable.msg_forward, getString(R.string.TextGramNoteSend));
        }

        final FrameLayout contentView = new FrameLayout(context);
        ThemeBind.backgroundColor(contentView, Theme.key_windowBackgroundWhite, getResourceProvider());
        fragmentView = contentView;

        if (text.isEmpty()) {
            contentView.addView(createText(context, getString(getEmptyReason()), 15, Theme.key_windowBackgroundWhiteGrayText2, Gravity.CENTER), LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER, 40, 0, 40, 40));
            return fragmentView;
        }

        scrollView = new ScrollView(context);
        contentView.addView(scrollView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setPadding(0, dp(12), 0, dp(24));
        scrollView.addView(layout);

        foundView = null;
        final String[] words = Note.words(query);
        final String[] pages = text.split(String.valueOf(DocumentsStore.PAGE), -1);
        for (int i = 0; i < pages.length; i++) {
            if (pages.length > 1) {
                final TextView title = createText(context, formatString(R.string.TextGramDocumentPage, i + 1), 14, Theme.key_windowBackgroundWhiteBlueHeader, LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
                title.setTypeface(AndroidUtilities.bold());
                layout.addView(title, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, i == 0 ? 0 : 18, 20, 6));
            }
            final boolean blank = pages[i].trim().isEmpty();
            final TextView view = createText(context, blank ? getString(R.string.TextGramDocumentBlankPage) : highlight(pages[i], words), 16, blank ? Theme.key_windowBackgroundWhiteGrayText2 : Theme.key_windowBackgroundWhiteBlackText, LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
            view.setTextIsSelectable(!blank);
            layout.addView(view, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 20, 0, 20, 0));
            if (foundView == null && view.getText() instanceof Spanned) {
                final BackgroundColorSpan[] spans = ((Spanned) view.getText()).getSpans(0, view.length(), BackgroundColorSpan.class);
                if (spans.length > 0) {
                    foundView = view;
                    foundAt = ((Spanned) view.getText()).getSpanStart(spans[0]);
                }
            }
        }
        if (foundView != null) {
            scrollView.post(this::scrollToFound);
        }
        return fragmentView;
    }

    private TextView createText(Context context, CharSequence text, int size, int color, int gravity) {
        final TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setLineSpacing(dp(3), 1f);
        view.setGravity(gravity);
        ThemeBind.textColor(view, color, getResourceProvider());
        view.setText(text);
        return view;
    }

    private CharSequence highlight(String text, String[] words) {
        final SpannableString result = new SpannableString(text);
        if (words.length > 0) {
            final int color = Theme.multAlpha(getThemedColor(Theme.key_windowBackgroundWhiteBlueText2), 0.28f);
            for (int[] place : new TextSearch(text).find(words)) {
                result.setSpan(new BackgroundColorSpan(color), place[0], place[1], Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }
        return result;
    }

    private void scrollToFound() {
        if (foundView != null && foundView.getLayout() != null) {
            scrollView.scrollTo(0, Math.max(0, foundView.getTop() + foundView.getLayout().getLineTop(foundView.getLayout().getLineForOffset(foundAt)) - scrollView.getHeight() / 3));
        }
    }

    private int getEmptyReason() {
        final DocumentsStore store = DocumentsStore.getInstance();
        final DocumentsStore.Doc doc = store.getDoc(fileName);
        return store.isMissing(fileName) ? R.string.TextGramScanMissing : store.needsReading(fileName) ? R.string.TextGramDocumentReadingInfo
            : doc != null && doc.state == DocumentsStore.FAILED ? R.string.TextGramDocumentFailed : R.string.TextGramDocumentEmpty;
    }

    private void openDocument() {
        for (Note.Scan scan : note.scans) {
            if (scan.fileName.equals(fileName)) {
                DocumentUi.open(this, scan);
                return;
            }
        }
    }

    private void addToNote() {
        final Note target = NotesStore.getInstance().get(note.id);
        if (target == null) {
            return;
        }
        final String body = target.body.trim();
        target.setContent(target.title, body.isEmpty() ? getPlainText() : body + "\n\n" + getPlainText());
        NotesStore.getInstance().save(target, true);
        BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.TextGramDocumentAdded)).show();
    }
}
