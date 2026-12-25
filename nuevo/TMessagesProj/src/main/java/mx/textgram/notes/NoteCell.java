/*
 * TextGram: app no oficial basada en el código de Telegram para Android.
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
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;

/** Una nota en la lista: título, fecha, dos líneas de texto y, si lleva escaneos, cuántas páginas son. */
@SuppressLint("ViewConstructor")
public class NoteCell extends LinearLayout {

    private final TextView titleView;
    private final TextView dateView;
    private final ImageView pinView;
    private final TextView previewView;
    private final LinearLayout scanLayout;
    private final TextView scanView;
    private boolean needDivider;

    public NoteCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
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

        scanLayout = new LinearLayout(context);
        scanLayout.setOrientation(HORIZONTAL);
        scanLayout.setGravity(Gravity.CENTER_VERTICAL);
        addView(scanLayout, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, side, 0, 5, 0, 0));

        final ImageView scanIconView = new ImageView(context);
        scanIconView.setImageResource(R.drawable.textgram_document);
        ThemeBind.colorFilter(scanIconView, Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider, PorterDuff.Mode.SRC_IN);
        scanLayout.addView(scanIconView, LayoutHelper.createLinear(18, 18, Gravity.CENTER_VERTICAL));

        scanView = new TextView(context);
        scanView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        scanView.setSingleLine(true);
        ThemeBind.textColor(scanView, Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider);
        scanLayout.addView(scanView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 5, 0, 0, 0));
    }

    public void setNote(Note note, boolean divider) {
        final boolean hasScans = !note.scans.isEmpty();
        String title = note.getListTitle();
        if (title.isEmpty()) {
            title = getString(hasScans ? R.string.TextGramScannedDocument : R.string.TextGramNoteUntitled);
        }
        titleView.setText(title);
        dateView.setText(LocaleController.stringForMessageListDate(note.updated / 1000L));
        pinView.setVisibility(note.pinned ? VISIBLE : GONE);

        final String preview = note.getListPreview();
        previewView.setText(preview);
        previewView.setVisibility(preview.isEmpty() ? GONE : VISIBLE);

        scanLayout.setVisibility(hasScans ? VISIBLE : GONE);
        if (hasScans) {
            scanView.setText(LocaleController.formatPluralString("TextGramPages", note.getScannedPages()));
        }
        if (needDivider != divider) {
            needDivider = divider;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (needDivider) {
            final int y = getMeasuredHeight() - 1;
            canvas.drawLine(LocaleController.isRTL ? 0 : dp(18), y, getMeasuredWidth() - (LocaleController.isRTL ? dp(18) : 0), y, Theme.dividerPaint);
        }
    }
}
