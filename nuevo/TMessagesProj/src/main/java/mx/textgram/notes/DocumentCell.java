/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatPluralString;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalRecyclerView;

import mx.textgram.cloud.Cloud;

/** Un documento en la lista: su nombre, de qué nota es y, al buscar, el pedazo de texto en el que se encontró. */
@SuppressLint("ViewConstructor")
final class DocumentCell extends LinearLayout {

    /** Un documento con la nota que lo lleva. */
    static final class Item {
        final Note note;
        final Note.Scan scan;
        /** Lo que se está buscando. */
        final String query;

        Item(Note note, Note.Scan scan, String query) {
            this.note = note;
            this.scan = scan;
            this.query = query;
        }

        /** Se busca en el nombre, en lo que dice y en el título de su nota. */
        boolean matches() {
            final String text = DocumentsStore.getInstance().get(scan.fileName);
            final String names = Note.normalize(scan.fileName + "\n" + note.getListTitle());
            for (String word : Note.words(query)) {
                if (!names.contains(word) && (text == null || !text.contains(word))) {
                    return false;
                }
            }
            return true;
        }
    }

    private final Theme.ResourcesProvider resourcesProvider;
    private final TextView nameView;
    private final TextView infoView;
    private final TextView textView;
    private final ImageView textButton;
    private boolean needDivider;

    DocumentCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setOrientation(HORIZONTAL);
        setPadding(LocaleController.isRTL ? dp(8) : dp(18), dp(10), LocaleController.isRTL ? dp(18) : dp(8), dp(11));
        setWillNotDraw(false);
        final int side = LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT;

        final ImageView icon = new ImageView(context);
        icon.setImageResource(R.drawable.textgram_document);
        icon.setPadding(dp(8), dp(8), dp(8), dp(8));
        ThemeBind.colorFilter(icon, Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider, PorterDuff.Mode.SRC_IN);
        final GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(12));
        background.setColor(Theme.multAlpha(Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider), 0.12f));
        icon.setBackground(background);
        addView(icon, LayoutHelper.createLinear(40, 40, Gravity.TOP, 0, 1, 14, 0));

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

        nameView = new TextView(context);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        nameView.setTypeface(AndroidUtilities.bold());
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        nameView.setGravity(side);
        ThemeBind.textColor(nameView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        texts.addView(nameView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        infoView = new TextView(context);
        infoView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        infoView.setSingleLine(true);
        infoView.setEllipsize(TextUtils.TruncateAt.END);
        infoView.setGravity(side);
        ThemeBind.textColor(infoView, Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
        texts.addView(infoView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        textView = new TextView(context);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        textView.setMaxLines(2);
        textView.setEllipsize(TextUtils.TruncateAt.END);
        textView.setGravity(side);
        ThemeBind.textColor(textView, Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
        texts.addView(textView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 3, 0, 0));

        textButton = new ImageView(context);
        textButton.setScaleType(ImageView.ScaleType.CENTER);
        textButton.setImageResource(R.drawable.textgram_scan_text);
        textButton.setContentDescription(getString(R.string.TextGramDocumentText));
        textButton.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), Theme.RIPPLE_MASK_CIRCLE_20DP));
        ThemeBind.colorFilter(textButton, Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider, PorterDuff.Mode.SRC_IN);
        addView(textButton, LayoutHelper.createLinear(44, 44, Gravity.CENTER_VERTICAL, 6, 0, 0, 0));
    }

    /** @param onText lo que hace el botón que muestra el texto, si el documento tiene */
    void set(Item item, boolean divider, OnClickListener onText) {
        textButton.setOnClickListener(onText);
        textButton.setVisibility(DocumentsStore.getInstance().getStart(item.scan.fileName).isEmpty() ? GONE : VISIBLE);
        nameView.setText(item.scan.fileName);
        infoView.setText(describe(item));
        final CharSequence snippet = DocumentsStore.getInstance().getSnippet(item.scan.fileName, item.query, Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider));
        textView.setText(snippet);
        textView.setVisibility(TextUtils.isEmpty(snippet) ? GONE : VISIBLE);
        if (needDivider != divider) {
            needDivider = divider;
            invalidate();
        }
    }

    /** «2 páginas · Recibo de la luz», y si todavía no se puede buscar en él, por qué. */
    private static String describe(Item item) {
        final DocumentsStore store = DocumentsStore.getInstance();
        final DocumentsStore.Doc doc = store.getDoc(item.scan.fileName);
        final int pages = item.scan.pages > 0 ? item.scan.pages : doc == null ? 0 : doc.pages;
        final StringBuilder text = new StringBuilder();
        if (pages > 0) {
            text.append(formatPluralString("TextGramPages", pages)).append(" · ");
        }
        if (store.isMissing(item.scan.fileName)) {
            return text.append(getString(Cloud.has(item.scan.fileName) ? R.string.TextGramDocumentCloud : R.string.TextGramDocumentMissing)).toString();
        }
        if (store.needsReading(item.scan.fileName) && DocumentsStore.canRead()) {
            return text.append(getString(R.string.TextGramDocumentReading)).toString();
        }
        final String title = item.note.getListTitle();
        return text.append(title.isEmpty() ? LocaleController.stringForMessageListDate(item.note.updated / 1000L) : title).toString();
    }

    /** De lado a lado: la lista solo le dice cuánto cabe. */
    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(MeasureSpec.makeMeasureSpec(MeasureSpec.getSize(widthMeasureSpec), MeasureSpec.EXACTLY), heightMeasureSpec);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (needDivider) {
            final int y = getMeasuredHeight() - 1;
            canvas.drawLine(LocaleController.isRTL ? 0 : dp(72), y, getMeasuredWidth() - (LocaleController.isRTL ? dp(72) : 0), y, Theme.dividerPaint);
        }
    }

    static final class Factory extends UItem.UItemFactory<DocumentCell> {
        static {
            setup(new Factory());
        }

        @Override
        public DocumentCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new DocumentCell(context, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((DocumentCell) view).set((Item) item.object, divider, item.clickCallback);
        }

        static UItem of(Item document, OnClickListener onText) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.object = document;
            item.clickCallback = onText;
            return item;
        }

        @Override
        public boolean equals(UItem a, UItem b) {
            return ((Item) a.object).scan == ((Item) b.object).scan;
        }

        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return false;
        }
    }
}
