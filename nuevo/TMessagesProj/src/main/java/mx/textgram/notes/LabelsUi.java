/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.CheckBox2;
import org.telegram.ui.Components.LayoutHelper;

import java.util.ArrayList;
import java.util.List;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;
import mx.textgram.premium.PremiumActivity;

/** Los cuadros con los que se ponen, se crean y se cambian las etiquetas. */
public final class LabelsUi {

    public interface OnChange {
        void run(String name, boolean on);
    }

    private LabelsUi() {
    }

    /** Si el plan deja ponerlas y cambiarlas. Las que ya hay se ven siempre, y también sirven para filtrar. */
    public static boolean isOpen() {
        return FeatureGate.isOpen(PlanCatalog.Feature.LABELS);
    }

    /** Un círculo del color de la etiqueta. */
    static GradientDrawable createDot(int color, int size, Theme.ResourcesProvider resourcesProvider) {
        final GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setSize(dp(size), dp(size));
        dot.setColor(LabelsLine.getColor(color, resourcesProvider));
        return dot;
    }

    /** La lista de etiquetas para ponerle o quitarle a una nota o tarea. Cada toque cuenta de inmediato. */
    public static void choose(BaseFragment fragment, List<String> current, OnChange onChange) {
        if (!isOpen()) {
            PremiumActivity.explainClosed(fragment, R.string.TextGramPlanClosedLabels);
            return;
        }
        final LabelsStore store = LabelsStore.getInstance();
        store.whenLoaded(() -> {
            final Activity activity = fragment.getParentActivity();
            if (activity == null) {
                return;
            }
            final ArrayList<String> selected = new ArrayList<>(current);
            store.ensure(selected);
            if (store.getAll().isEmpty()) { // todavía no hay ninguna: directo a crear la primera
                edit(fragment, null, label -> onChange.run(label.name, true));
                return;
            }
            final Theme.ResourcesProvider resourcesProvider = fragment.getResourceProvider();
            final LinearLayout list = new LinearLayout(activity);
            list.setOrientation(LinearLayout.VERTICAL);
            final ScrollView scroll = new ScrollView(activity) {
                @Override
                protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) { // con muchas etiquetas se recorre la lista
                    super.onMeasure(widthMeasureSpec, View.MeasureSpec.makeMeasureSpec((int) (AndroidUtilities.displaySize.y * 0.5f), View.MeasureSpec.AT_MOST));
                }
            };
            scroll.addView(list);
            for (Label label : store.getAll()) {
                final Row row = new Row(activity, resourcesProvider);
                row.set(label.name, label.color, Label.contains(selected, label.name));
                row.setOnClickListener(v -> {
                    final boolean on = !Label.contains(selected, label.name);
                    if (on) {
                        Label.add(selected, label.name);
                    } else {
                        Label.remove(selected, label.name);
                    }
                    row.set(label.name, label.color, on);
                    onChange.run(label.name, on);
                });
                list.addView(row, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 50));
            }
            fragment.showDialog(new AlertDialog.Builder(activity, resourcesProvider)
                .setTitle(getString(R.string.TextGramLabels))
                .setView(scroll)
                .setPositiveButton(getString(R.string.Done), null)
                .setNeutralButton(getString(R.string.TextGramLabelNew), (dialog, which) -> edit(fragment, null, label -> onChange.run(label.name, true)))
                .create());
        });
    }

    /** Un renglón con el color, el nombre y una marca si está puesta. */
    private static final class Row extends LinearLayout {
        private final Theme.ResourcesProvider resourcesProvider;
        private final ImageView icon;
        private final TextView text;
        private final CheckBox2 checkBox;

        Row(Context context, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            this.resourcesProvider = resourcesProvider;
            setGravity(Gravity.CENTER_VERTICAL);
            setPadding(dp(20), 0, dp(20), 0);
            setBackground(Theme.createSelectorDrawable(Theme.getColor(Theme.key_dialogButtonSelector, resourcesProvider), Theme.RIPPLE_MASK_ALL));

            icon = new ImageView(context);
            icon.setScaleType(ImageView.ScaleType.CENTER);
            addView(icon, LayoutHelper.createLinear(24, 24));

            text = new TextView(context);
            text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
            text.setSingleLine(true);
            text.setEllipsize(TextUtils.TruncateAt.END);
            ThemeBind.textColor(text, Theme.key_dialogTextBlack, resourcesProvider);
            addView(text, LayoutHelper.createLinear(0, LayoutHelper.WRAP_CONTENT, 1f, Gravity.CENTER_VERTICAL, 20, 0, 12, 0));

            checkBox = new CheckBox2(context, 21, resourcesProvider);
            checkBox.setColor(Theme.key_radioBackgroundChecked, Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_checkboxCheck);
            checkBox.setDrawUnchecked(true);
            checkBox.setDrawBackgroundAsArc(10);
            checkBox.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
            addView(checkBox, LayoutHelper.createLinear(24, 24));
        }

        void set(String name, int color, boolean on) {
            icon.setImageDrawable(createDot(color, 14, resourcesProvider));
            text.setText(name);
            checkBox.setChecked(on, isAttachedToWindow());
            setContentDescription(formatString(on ? R.string.TextGramLabelOn : R.string.TextGramLabelOff, name));
        }
    }

    /** Crea una etiqueta, o le cambia el nombre y el color a una que ya existe. Entrega la que quedó. */
    static void edit(BaseFragment fragment, Label label, Utilities.Callback<Label> onDone) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final LabelsStore store = LabelsStore.getInstance();
        final int[] color = {label != null ? label.color : store.getNextColor()};
        final LinearLayout colors = new LinearLayout(activity);
        final ColorView[] views = new ColorView[Label.COLORS];
        for (int i = 0; i < views.length; i++) {
            final int index = i;
            views[i] = new ColorView(activity, i, fragment.getResourceProvider());
            views[i].setChosen(i == color[0]);
            views[i].setOnClickListener(v -> {
                color[0] = index;
                for (int k = 0; k < views.length; k++) {
                    views[k].setChosen(k == index);
                }
            });
            colors.addView(views[i], LayoutHelper.createLinear(0, 40, 1f));
        }
        NameDialog.show(fragment, getString(label == null ? R.string.TextGramLabelNew : R.string.TextGramLabel), getString(R.string.TextGramLabelName),
            label == null ? "" : label.name, Label.MAX_NAME, getString(label == null ? R.string.TextGramLabelCreate : R.string.Save), colors, name -> {
                if (label != null) {
                    store.rename(label, name);
                }
                final Label result = label == null ? store.create(name) : store.get(name);
                if (result != null) {
                    store.setColor(result, color[0]);
                    onDone.run(result);
                }
            });
    }

    /** Uno de los colores que se pueden elegir. */
    private static final class ColorView extends FrameLayout {
        private final ImageView check;

        ColorView(Context context, int color, Theme.ResourcesProvider resourcesProvider) {
            super(context);
            final View circle = new View(context);
            circle.setBackground(createDot(color, 28, resourcesProvider));
            addView(circle, LayoutHelper.createFrame(28, 28, Gravity.CENTER));
            check = new ImageView(context);
            check.setImageResource(R.drawable.msg_text_check);
            check.setColorFilter(0xFFFFFFFF);
            addView(check, LayoutHelper.createFrame(20, 20, Gravity.CENTER));
            setContentDescription(formatString(R.string.TextGramLabelColor, color + 1));
        }

        void setChosen(boolean chosen) {
            check.setVisibility(chosen ? VISIBLE : GONE);
            setSelected(chosen);
        }
    }
}
