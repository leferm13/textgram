/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;

import java.util.List;
import java.util.Objects;

/** Lo que va arriba de la lista: qué se está viendo (notas, tareas o documentos) y las etiquetas para ver solo una parte. */
@SuppressLint("ViewConstructor")
final class NotesHeader extends LinearLayout {

    /** El filtro que muestra las notas archivadas. Ninguna etiqueta puede llamarse así: los nombres no llevan saltos de línea. */
    static final String ARCHIVED = "\n";

    private final Theme.ResourcesProvider resourcesProvider;
    private final LinearLayout sections;
    private final HorizontalScrollView filterScroll;
    private final LinearLayout filters;
    private String shownSections;
    private String shownFilters;

    NotesHeader(Context context, Theme.ResourcesProvider resourcesProvider) {
        super(context);
        this.resourcesProvider = resourcesProvider;
        setOrientation(VERTICAL);
        setPadding(0, dp(4), 0, dp(10));

        sections = new LinearLayout(context);
        sections.setPadding(dp(3), dp(3), dp(3), dp(3));
        addView(sections, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 40, 12, 0, 12, 0));

        filterScroll = new HorizontalScrollView(context);
        filterScroll.setHorizontalScrollBarEnabled(false);
        filterScroll.setClipToPadding(false);
        filterScroll.setPadding(dp(12), 0, dp(12), 0);
        filters = new LinearLayout(context);
        filterScroll.addView(filters, new HorizontalScrollView.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        addView(filterScroll, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 10, 0, 0));
    }

    private int color(int key) {
        return Theme.getColor(key, resourcesProvider);
    }

    private static GradientDrawable round(int color, float radius) {
        final GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    /** Con una sola no hay qué elegir y no se muestra. */
    void setSections(String[] names, int selected, Utilities.Callback<Integer> onSelect) {
        final String shown = selected + "\n" + TextUtils.join("\n", names);
        if (shown.equals(shownSections)) {
            return;
        }
        shownSections = shown;
        sections.setVisibility(names.length > 1 ? VISIBLE : GONE);
        sections.setBackground(round(color(Theme.key_windowBackgroundWhite), dp(20)));
        sections.removeAllViews();
        for (int i = 0; i < names.length; i++) {
            final int index = i;
            final boolean on = i == selected;
            final TextView view = createText(names[i], 15, on);
            view.setPadding(dp(4), 0, dp(4), 0);
            view.setBackground(on ? round(Theme.multAlpha(color(Theme.key_windowBackgroundWhiteBlueText2), 0.14f), dp(17)) : null);
            view.setOnClickListener(v -> onSelect.run(index));
            sections.addView(view, LayoutHelper.createLinear(0, LayoutHelper.MATCH_PARENT, 1f));
        }
    }

    /** La primera opción es todas; luego, una por etiqueta, y las archivadas al final si hay alguna. Sin nada que filtrar no se muestra. */
    void setFilters(List<Label> labels, boolean archived, String selected, Utilities.Callback<String> onSelect) {
        final StringBuilder all = new StringBuilder(archived + "\n" + selected);
        for (Label label : labels) {
            all.append('\n').append(label.color).append(label.name);
        }
        final String shown = all.toString();
        if (shown.equals(shownFilters)) {
            return; // casi siempre: la lista cambia con cada nota que se guarda
        }
        shownFilters = shown;
        filterScroll.setVisibility(labels.isEmpty() && !archived ? GONE : VISIBLE);
        filters.removeAllViews();
        addFilter(getString(R.string.TextGramAll), null, -1, selected, onSelect);
        for (Label label : labels) {
            addFilter(label.name, label.name, label.color, selected, onSelect);
        }
        if (archived) {
            addFilter(getString(R.string.TextGramNotesArchived), ARCHIVED, -1, selected, onSelect);
        }
    }

    private void addFilter(String text, String value, int color, String selected, Utilities.Callback<String> onSelect) {
        final boolean on = Objects.equals(value, selected);
        final TextView view = createText(text, 14, on);
        view.setPadding(dp(12), 0, dp(12), 0);
        view.setBackground(round(on ? Theme.multAlpha(color(Theme.key_windowBackgroundWhiteBlueText2), 0.18f) : color(Theme.key_windowBackgroundWhite), dp(16)));
        if (color >= 0) {
            view.setCompoundDrawablesRelativeWithIntrinsicBounds(LabelsUi.createDot(color, 9, resourcesProvider), null, null, null);
            view.setCompoundDrawablePadding(dp(7));
        }
        view.setOnClickListener(v -> onSelect.run(on ? null : value)); // tocar la que ya está puesta la quita
        filters.addView(view, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 32, 0, 0, 7, 0));
        if (on) {
            filterScroll.post(() -> filterScroll.requestChildRectangleOnScreen(filters, new android.graphics.Rect(view.getLeft() - dp(40), 0, view.getRight() + dp(40), view.getHeight()), true));
        }
    }

    private TextView createText(String text, int size, boolean on) {
        final TextView view = new TextView(getContext());
        view.setText(text);
        view.setTextSize(TypedValue.COMPLEX_UNIT_DIP, size);
        view.setTypeface(on ? AndroidUtilities.bold() : null);
        view.setGravity(Gravity.CENTER);
        view.setSingleLine(true);
        view.setEllipsize(TextUtils.TruncateAt.END);
        view.setSelected(on);
        ThemeBind.textColor(view, on ? Theme.key_windowBackgroundWhiteBlueText2 : Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        return view;
    }

    boolean isEmpty() {
        return sections.getVisibility() == GONE && filterScroll.getVisibility() == GONE;
    }

    /** El renglón de las etiquetas se recorre con el dedo: ahí no se cambia de pestaña. */
    boolean canScroll(View list, float x, float y) {
        if (filterScroll.getVisibility() != VISIBLE || !isAttachedToWindow()) {
            return false;
        }
        final int[] place = new int[2], listPlace = new int[2];
        filterScroll.getLocationInWindow(place);
        list.getLocationInWindow(listPlace);
        final float top = place[1] - listPlace[1];
        return y >= top && y <= top + filterScroll.getHeight() && filters.getWidth() > filterScroll.getWidth() - filterScroll.getPaddingLeft() * 2;
    }
}
