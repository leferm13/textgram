/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;

/** Un renglón dentro de una nota o de una tarea abierta: ícono, nombre, una línea de datos y, al final, un botón o una flecha. */
@SuppressLint("ViewConstructor")
public final class ItemRow extends LinearLayout {

    private final Theme.ResourcesProvider resourcesProvider;
    private final TextView nameView;
    private final TextView infoView;

    public ItemRow(Context context, int icon, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setOrientation(HORIZONTAL);
        setGravity(Gravity.CENTER_VERTICAL);
        setMinimumHeight(dp(52));
        setPadding(dp(12), 0, dp(4), 0);
        setBackground(Theme.createSimpleSelectorRoundRectDrawable(dp(12), Theme.getColor(Theme.key_windowBackgroundGray, resourcesProvider), Theme.getColor(Theme.key_listSelector, resourcesProvider)));

        final ImageView iconView = new ImageView(context);
        iconView.setImageResource(icon);
        iconView.setScaleType(ImageView.ScaleType.FIT_CENTER);
        ThemeBind.colorFilter(iconView, Theme.key_windowBackgroundWhiteBlueText2, resourcesProvider, PorterDuff.Mode.SRC_IN);
        addView(iconView, LayoutHelper.createLinear(28, 28, Gravity.CENTER_VERTICAL));

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(VERTICAL);
        addView(texts, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 12, 8, 8, 8));

        nameView = new TextView(context);
        nameView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        nameView.setSingleLine(true);
        nameView.setEllipsize(TextUtils.TruncateAt.END);
        ThemeBind.textColor(nameView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        texts.addView(nameView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        infoView = new TextView(context);
        infoView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 13);
        infoView.setSingleLine(true);
        infoView.setEllipsize(TextUtils.TruncateAt.END);
        ThemeBind.textColor(infoView, Theme.key_windowBackgroundWhiteGrayText, resourcesProvider);
        texts.addView(infoView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 1, 0, 0));
    }

    /** Sin datos, el nombre queda solo y centrado. */
    public ItemRow setText(CharSequence name, CharSequence info) {
        nameView.setText(name);
        infoView.setText(info);
        infoView.setVisibility(TextUtils.isEmpty(info) ? GONE : VISIBLE);
        return this;
    }

    /** Para nombres de archivo, que terminan en lo que los distingue. */
    public ItemRow cutInTheMiddle() {
        nameView.setEllipsize(TextUtils.TruncateAt.MIDDLE);
        return this;
    }

    public void setNameColor(int key) {
        ThemeBind.textColor(nameView, key, resourcesProvider);
    }

    /** La flecha de los renglones que abren otra pantalla. */
    public ItemRow addArrow() {
        final ImageView view = addIcon(R.drawable.msg_arrowright);
        view.setScaleX(LocaleController.isRTL ? -1 : 1);
        return this;
    }

    public ImageView addButton(int icon, String description, OnClickListener onClick) {
        final ImageView view = addIcon(icon);
        view.setContentDescription(description);
        view.setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), Theme.RIPPLE_MASK_CIRCLE_20DP));
        view.setOnClickListener(onClick);
        return view;
    }

    private ImageView addIcon(int icon) {
        final ImageView view = new ImageView(getContext());
        view.setScaleType(ImageView.ScaleType.CENTER);
        view.setImageResource(icon);
        ThemeBind.colorFilter(view, Theme.key_windowBackgroundWhiteGrayIcon, resourcesProvider, PorterDuff.Mode.SRC_IN);
        addView(view, LayoutHelper.createLinear(44, 44, Gravity.CENTER_VERTICAL));
        return view;
    }
}
