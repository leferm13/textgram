/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.Bitmap;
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

import androidx.annotation.Nullable;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;

/** Una página abierta o un acceso: su ícono, su nombre y su dirección. */
@SuppressLint("ViewConstructor")
class SiteCell extends LinearLayout {

    private final ImageView iconView;
    private final TextView titleView;
    private final TextView addressView;
    private final ImageView closeView;
    private boolean needDivider;

    SiteCell(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        setGravity(Gravity.CENTER_VERTICAL);
        setPadding(dp(16), dp(10), dp(8), dp(10));
        setMinimumHeight(dp(62));
        setWillNotDraw(false);

        final GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(11));
        background.setColor(0xFFFFFFFF); // los íconos de los sitios están hechos para fondo claro
        background.setStroke(dp(1), 0x18000000);
        iconView = new ImageView(context);
        iconView.setBackground(background);
        iconView.setPadding(dp(7), dp(7), dp(7), dp(7));
        iconView.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        addView(iconView, LayoutHelper.createLinear(38, 38));

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        final LayoutParams textsParams = new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        textsParams.setMarginStart(dp(14));
        textsParams.setMarginEnd(dp(8));
        addView(texts, textsParams);

        titleView = createText(context, 16);
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        texts.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        addressView = createText(context, 14);
        ThemeBind.textColor(addressView, Theme.key_windowBackgroundWhiteGrayText2, resourcesProvider);
        texts.addView(addressView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        closeView = new ImageView(context);
        closeView.setScaleType(ImageView.ScaleType.CENTER);
        closeView.setImageResource(R.drawable.ic_close_white);
        ThemeBind.colorFilter(closeView, Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider, PorterDuff.Mode.SRC_IN);
        closeView.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), 1));
        addView(closeView, LayoutHelper.createLinear(42, 42));
    }

    private static TextView createText(Context context, int size) {
        final TextView view = new TextView(context);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setGravity(LocaleController.isRTL ? Gravity.RIGHT : Gravity.LEFT);
        return view;
    }

    /** onClose: null si no hay nada que cerrar. */
    void set(String title, String url, @Nullable Runnable onClose, boolean divider) {
        titleView.setText(title);
        addressView.setText(WebSites.getLabel(url));
        final Bitmap icon = WebPages.getIcon(url);
        if (icon != null) {
            iconView.setImageBitmap(icon);
            iconView.setColorFilter(null);
        } else {
            iconView.setImageResource(R.drawable.textgram_tab_browser_outline);
            iconView.setColorFilter(0xFF6D15E4);
        }
        closeView.setVisibility(onClose == null ? GONE : VISIBLE);
        closeView.setContentDescription(formatString(R.string.TextGramBrowserCloseNamed, title));
        closeView.setOnClickListener(onClose == null ? null : v -> onClose.run());
        if (needDivider != divider) {
            needDivider = divider;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        if (needDivider) {
            final int start = dp(68);
            canvas.drawLine(LocaleController.isRTL ? 0 : start, getHeight() - 1, getWidth() - (LocaleController.isRTL ? start : 0), getHeight() - 1, Theme.dividerPaint);
        }
    }
}
