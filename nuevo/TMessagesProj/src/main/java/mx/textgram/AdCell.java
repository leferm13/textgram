/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Color;
import android.graphics.PorterDuff;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;

/**
 * La fila de anuncio de la lista de chats: tiene las medidas de un chat y dice que es un anuncio. DialogsAdapter la pone debajo de
 * los chats fijados. Por ahora solo anuncia la versión de paga de FERAGA; no pide nada a internet ni manda datos.
 */
@SuppressLint("ViewConstructor")
public class AdCell extends FrameLayout {

    /** Lo mismo que mide un chat, según el tamaño que la persona haya elegido en Ajustes. */
    public static int getCellHeight() {
        return dp(SharedConfig.useThreeLinesLayout ? 76 : 70);
    }

    public AdCell(Context context) {
        super(context);

        final ImageView icon = new ImageView(context);
        icon.setBackground(createIconBackground(GradientDrawable.OVAL, 0));
        icon.setImageResource(R.drawable.filled_rating_crown);
        icon.setPadding(dp(12), dp(12), dp(12), dp(12));
        addView(icon, LayoutHelper.createFrameRelatively(52, 52, Gravity.START | Gravity.CENTER_VERTICAL, 11, 0, 0, 0));

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        addView(texts, LayoutHelper.createFrameRelatively(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.START | Gravity.CENTER_VERTICAL, 76, 0, 16, 0));

        final LinearLayout top = new LinearLayout(context);
        top.setGravity(Gravity.CENTER_VERTICAL);
        texts.addView(top, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final TextView title = createText(context, 16, 1);
        title.setTypeface(AndroidUtilities.bold());
        title.setText(getString(R.string.TextGramAdTitle));
        ThemeBind.textColor(title, Theme.key_chats_name);
        top.addView(title, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        final TextView label = createText(context, 11, 1);
        label.setTypeface(AndroidUtilities.bold());
        label.setText(getString(R.string.TextGramAd));
        label.setPadding(dp(6), dp(1), dp(6), dp(2));
        ThemeBind.textColor(label, Theme.key_chats_date);
        final GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(9));
        background.setColor(Color.WHITE);
        ThemeBind.drawableColorFilter(label, background, ThemeBind.multAlpha(Theme.key_chats_date, .14f), PorterDuff.Mode.SRC_IN);
        label.setBackground(background);
        final LinearLayout.LayoutParams labelParams = new LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        labelParams.setMarginStart(dp(8));
        top.addView(label, labelParams);

        final TextView text = createText(context, 15, 2);
        text.setText(formatString(R.string.TextGramAdText, Plan.PAID_ACCOUNTS, Plan.PAID_PINNED));
        ThemeBind.textColor(text, Theme.key_chats_message_threeLines);
        texts.addView(text, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 6.5f, 0, 0)); // a la misma altura que en un chat

        // para quien usa un lector de pantalla es una sola cosa, y lo primero que oye es que es un anuncio
        setContentDescription(label.getText() + ". " + title.getText() + ". " + text.getText());
        texts.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS);
        icon.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
    }

    /** El fondo morado de los íconos de la versión de paga. */
    static GradientDrawable createIconBackground(int shape, int radius) {
        final GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF9B51F5, TextGram.COLOR});
        background.setShape(shape);
        background.setCornerRadius(radius);
        return background;
    }

    private static TextView createText(Context context, int size, int lines) {
        final TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setMaxLines(lines);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setIncludeFontPadding(false);
        return view;
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        super.onMeasure(widthMeasureSpec, MeasureSpec.makeMeasureSpec(getCellHeight(), MeasureSpec.EXACTLY));
    }
}
