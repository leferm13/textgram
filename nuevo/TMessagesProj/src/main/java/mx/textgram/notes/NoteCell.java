/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.PorterDuff;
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

/** Una nota en la lista: título, fecha, dos líneas de texto y, si los tiene, sus documentos, el chat del que salió y sus etiquetas. */
@SuppressLint("ViewConstructor")
public class NoteCell extends LinearLayout {

    private final TextView titleView;
    private final TextView dateView;
    private final ImageView pinView;
    private final TextView previewView;
    private final LinearLayout infoLayout;
    private final ImageView scanIconView;
    private final TextView scanView;
    private final ImageView originIconView;
    private final TextView originView;
    private final LabelsLine labelsView;
    private final Theme.ResourcesProvider resourcesProvider;
    private boolean needDivider;

    public NoteCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setOrientation(VERTICAL);
        setPadding(dp(18), dp(9), dp(18), dp(11));
        setWillNotDraw(false);

        final int side = LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT;

        final LinearLayout topLayout = new LinearLayout(context);
        topLayout.setOrientation(HORIZONTAL);
        topLayout.setGravity(Gravity.CENTER_VERTICAL);
        topLayout.setMinimumHeight(dp(24)); // lo que mide el ícono de fijada: así todas las notas quedan parejas
        addView(topLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setSingleLine(true);
        titleView.setEllipsize(TextUtils.TruncateAt.END);
        titleView.setGravity(side | Gravity.CENTER_VERTICAL);
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        topLayout.addView(titleView, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL));

        pinView = new ImageView(context);
        pinView.setScaleType(ImageView.ScaleType.CENTER);
        pinView.setImageResource(R.drawable.list_pin);
        pinView.setContentDescription(getString(R.string.TextGramNotePinned));
        ThemeBind.colorFilter(pinView, Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider, PorterDuff.Mode.SRC_IN);
        topLayout.addView(pinView, LayoutHelper.createLinear(24, 24, Gravity.CENTER_VERTICAL, 6, 0, 0, 0));

        dateView = new TextView(context);
        dateView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        dateView.setSingleLine(true);
        ThemeBind.textColor(dateView, Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
        topLayout.addView(dateView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 6, 0, 0, 0));

        previewView = new TextView(context);
        previewView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        previewView.setMaxLines(2);
        previewView.setEllipsize(TextUtils.TruncateAt.END);
        previewView.setGravity(side);
        ThemeBind.textColor(previewView, Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
        addView(previewView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        infoLayout = new LinearLayout(context);
        infoLayout.setOrientation(HORIZONTAL);
        infoLayout.setGravity(side | Gravity.CENTER_VERTICAL);
        addView(infoLayout, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 5, 0, 0));

        scanIconView = addInfoIcon(R.drawable.textgram_document, resourcesProvider);
        scanView = addInfoText(resourcesProvider);
        originIconView = addInfoIcon(R.drawable.msg_msgbubble3, resourcesProvider);
        originView = addInfoText(resourcesProvider);
        originView.setEllipsize(TextUtils.TruncateAt.END);

        labelsView = new LabelsLine(context, resourcesProvider);
        addView(labelsView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 7, 0, 1));
    }

    private ImageView addInfoIcon(int icon, Theme.ResourcesProvider resourcesProvider) {
        final ImageView view = new ImageView(getContext());
        view.setImageResource(icon);
        ThemeBind.colorFilter(view, Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider, PorterDuff.Mode.SRC_IN);
        infoLayout.addView(view, LayoutHelper.createLinear(18, 18, Gravity.CENTER_VERTICAL));
        return view;
    }

    private TextView addInfoText(Theme.ResourcesProvider resourcesProvider) {
        final TextView view = new TextView(getContext());
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        view.setSingleLine(true);
        ThemeBind.textColor(view, Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider);
        infoLayout.addView(view, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 5, 0, 14, 0));
        return view;
    }

    /** @param query lo que se está buscando: si se encontró en un documento, en lugar del resumen va ese pedazo */
    public void setNote(Note note, String query, boolean divider) {
        final boolean hasScans = !note.scans.isEmpty();
        String title = note.getListTitle();
        if (title.isEmpty()) {
            title = getString(hasScans ? R.string.TextGramScannedDocument : R.string.TextGramNoteUntitled);
        }
        titleView.setText(title);
        dateView.setText(LocaleController.stringForMessageListDate(note.updated / 1000L));
        pinView.setVisibility(note.pinned ? VISIBLE : GONE);

        final Note.Scan found = note.findScan(query);
        CharSequence preview = found == null ? null : DocumentsStore.getInstance().getSnippet(found.fileName, query, Theme.getColor(Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider));
        if (preview == null) {
            preview = note.getListPreview();
        }
        previewView.setText(preview);
        previewView.setVisibility(preview.length() == 0 ? GONE : VISIBLE);

        final Note.Origin origin = note.getOrigin();
        infoLayout.setVisibility(hasScans || origin != null ? VISIBLE : GONE);
        scanIconView.setVisibility(hasScans ? VISIBLE : GONE);
        scanView.setVisibility(hasScans ? VISIBLE : GONE);
        if (hasScans) {
            final int pages = note.getScannedPages();
            scanView.setText(pages > 0 ? LocaleController.formatPluralString("TextGramPages", pages) : LocaleController.formatPluralString("TextGramScansCount", note.scans.size()));
        }
        originIconView.setVisibility(origin != null ? VISIBLE : GONE);
        originView.setVisibility(origin != null ? VISIBLE : GONE);
        if (origin != null) {
            originView.setText(origin.name);
        }
        labelsView.setLabels(note.labels);
        if (needDivider != divider) {
            needDivider = divider;
            invalidate();
        }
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
            canvas.drawLine(LocaleController.isRTL ? 0 : dp(18), y, getMeasuredWidth() - (LocaleController.isRTL ? dp(18) : 0), y, Theme.dividerPaint);
        }
    }

    static final class Factory extends UItem.UItemFactory<NoteCell> {
        static {
            setup(new Factory());
        }

        @Override
        public NoteCell createView(Context context, RecyclerListView listView, int currentAccount, int classGuid, Theme.ResourcesProvider resourcesProvider) {
            return new NoteCell(context, resourcesProvider);
        }

        @Override
        public void bindView(View view, UItem item, boolean divider, UniversalAdapter adapter, UniversalRecyclerView listView) {
            ((NoteCell) view).setNote((Note) item.object, item.text.toString(), divider);
        }

        static UItem of(Note note, String query) {
            final UItem item = UItem.ofFactory(Factory.class);
            item.object = note;
            item.text = query;
            return item;
        }

        /** La misma nota, aunque haya cambiado de lugar. */
        @Override
        public boolean equals(UItem a, UItem b) {
            return a.object == b.object;
        }

        /** El objeto es el mismo y no se sabe qué le cambió: se vuelve a dibujar. */
        @Override
        public boolean contentsEquals(UItem a, UItem b) {
            return false;
        }
    }
}
