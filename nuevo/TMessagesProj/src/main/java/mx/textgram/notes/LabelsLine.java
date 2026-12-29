/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.text.TextPaint;
import android.text.TextUtils;
import android.view.View;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.ui.ActionBar.Theme;

import java.util.ArrayList;
import java.util.List;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/** Las etiquetas de una nota o de una tarea en un renglón. Si no caben todas, al final dice cuántas faltan. */
@SuppressLint("ViewConstructor")
public final class LabelsLine extends View {

    /** Los de cada tema para los nombres de los chats: se leen bien de día y de noche. */
    private static final int[] COLORS = {
        Theme.key_avatar_nameInMessageViolet,
        Theme.key_avatar_nameInMessageBlue,
        Theme.key_avatar_nameInMessageCyan,
        Theme.key_avatar_nameInMessageGreen,
        Theme.key_avatar_nameInMessageOrange,
        Theme.key_avatar_nameInMessageRed,
        Theme.key_avatar_nameInMessagePink,
        Theme.key_windowBackgroundWhiteGrayText2
    };

    private static final int HEIGHT = 20;
    private static final int PADDING = 7;
    private static final int GAP = 5;

    private final Theme.ResourcesProvider resourcesProvider;
    private final TextPaint textPaint = new TextPaint(Paint.ANTI_ALIAS_FLAG);
    private final Paint backgroundPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    private final ArrayList<String> names = new ArrayList<>();

    public LabelsLine(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        textPaint.setTextSize(dp(12));
        textPaint.setTypeface(AndroidUtilities.bold());
    }

    public static int getColor(int color, Theme.ResourcesProvider resourcesProvider) {
        return Theme.getColor(COLORS[Math.floorMod(color, COLORS.length)], resourcesProvider);
    }

    /** Si las etiquetas están apagadas en este plan no se ven, pero siguen guardadas. */
    public void setLabels(List<String> labels) {
        names.clear();
        if (FeatureGate.isOpen(PlanCatalog.Feature.LABELS)) {
            names.addAll(labels);
        }
        setContentDescription(TextUtils.join(", ", names));
        setVisibility(names.isEmpty() ? GONE : VISIBLE);
        invalidate();
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(dp(HEIGHT), MeasureSpec.EXACTLY));
    }

    @Override
    protected void onDraw(Canvas canvas) {
        final int width = getWidth();
        float x = 0;
        for (int i = 0; i < names.size(); i++) {
            final int left = names.size() - i - 1;
            // lo que hay que dejar libre para decir cuántas faltan
            final float reserved = left == 0 ? 0 : dp(GAP) + textPaint.measureText("+" + left) + dp(PADDING);
            final float space = width - x - reserved - dp(PADDING * 2);
            final String name = names.get(i);
            final float size = textPaint.measureText(name);
            if (size > space && i > 0) {
                textPaint.setColor(Theme.getColor(Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider));
                drawText(canvas, "+" + (left + 1), x + dp(2), width);
                return;
            }
            final CharSequence text = size > space ? TextUtils.ellipsize(name, textPaint, Math.max(0, space), TextUtils.TruncateAt.END) : name;
            final float end = x + textPaint.measureText(text, 0, text.length()) + dp(PADDING * 2);
            final int color = getColor(LabelsStore.getInstance().getColor(name), resourcesProvider);
            backgroundPaint.setColor(Theme.multAlpha(color, 0.14f));
            rect.set(LocaleController.isRTL ? width - end : x, 0, LocaleController.isRTL ? width - x : end, getHeight());
            canvas.drawRoundRect(rect, dp(HEIGHT / 2f), dp(HEIGHT / 2f), backgroundPaint);
            textPaint.setColor(color);
            drawText(canvas, text.toString(), x + dp(PADDING), width);
            x = end + dp(GAP);
        }
    }

    private void drawText(Canvas canvas, String text, float x, int width) {
        final float left = LocaleController.isRTL ? width - x - textPaint.measureText(text) : x;
        canvas.drawText(text, left, getHeight() / 2f - (textPaint.ascent() + textPaint.descent()) / 2f, textPaint);
    }
}
