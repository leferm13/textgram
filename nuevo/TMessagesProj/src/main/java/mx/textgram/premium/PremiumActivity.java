/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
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
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.MainTabsActivity;

import java.util.ArrayList;

import mx.textgram.Accounts;
import mx.textgram.Analytics;
import mx.textgram.PinnedChats;
import mx.textgram.TextGram;
import mx.textgram.cloud.CloudActivity;
import mx.textgram.notes.LabelsActivity;
import mx.textgram.notes.NotesActivity;

/**
 * Qué es gratis en FERAGA y qué lleva Premium. Cada renglón de Premium abre su función. Aquí no se compra nada, y no se anuncia lo que no
 * está terminado (ver PlanCatalog).
 */
public class PremiumActivity extends UniversalFragment {

    /** El de las esquinas de la lista: ver RecyclerListView.setSections. */
    private static final int SECTION_RADIUS = 16;

    private View headerView;
    private View[] free;
    private View[] premium;

    @Override
    public boolean onFragmentCreate() {
        Analytics.log(Analytics.Event.PREMIUM_OFFER_VIEWED);
        return super.onFragmentCreate();
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    protected CharSequence getTitle() {
        return getString(R.string.TextGramPremium);
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        headerView = createHeader(context);
        final int official = getMessagesController().config.maxPinnedDialogsCountDefault.get();
        free = new View[]{
            createRow(context, R.drawable.settings_chat, R.string.TextGramFreeMessages, getString(R.string.TextGramFreeMessagesInfo), null),
            createRow(context, R.drawable.textgram_tab_notes_filled, R.string.TextGramFreeNotes, getString(R.string.TextGramFreeNotesInfo), null),
            createRow(context, R.drawable.textgram_files_cloud, R.string.TextGramFreeFiles, getString(R.string.TextGramFreeFilesInfo), null),
            createRow(context, R.drawable.msg_pin, R.string.TextGramFreeLimits, formatString(R.string.TextGramFreeLimitsInfo, Accounts.getLimit(), PinnedChats.getLimit(official), official), null),
        };
        premium = new View[]{
            createPremiumRow(context, PlanCatalog.Feature.BROWSER, R.drawable.textgram_tab_browser_filled, R.string.TextGramPremiumBrowser, R.string.TextGramPremiumBrowserInfo, () -> MainTabsActivity.openTab(this, true)),
            createPremiumRow(context, PlanCatalog.Feature.NOTES_IN_CHAT, R.drawable.msg_msgbubble3, R.string.TextGramPremiumChat, R.string.TextGramPremiumChatInfo, () -> MainTabsActivity.openChats(this, getString(R.string.TextGramChatHint))),
            createPremiumRow(context, PlanCatalog.Feature.TASKS, R.drawable.textgram_task, R.string.TextGramPremiumTasks, R.string.TextGramPremiumTasksInfo, () -> NotesActivity.openTasks(this)),
            createPremiumRow(context, PlanCatalog.Feature.LABELS, R.drawable.menu_tag_edit, R.string.TextGramPremiumLabels, R.string.TextGramPremiumLabelsInfo, () -> presentFragment(new LabelsActivity())),
            createPremiumRow(context, PlanCatalog.Feature.DOCUMENT_TEXT, R.drawable.textgram_scan_text, R.string.TextGramScanText, R.string.TextGramPremiumOcrInfo, () -> NotesActivity.scanText(this)),
            createPremiumRow(context, PlanCatalog.Feature.DOCUMENT_TEXT, R.drawable.textgram_document, R.string.TextGramPremiumReader, R.string.TextGramPremiumReaderInfo, () -> NotesActivity.openDocuments(this)),
            createPremiumRow(context, PlanCatalog.Feature.SYNC, R.drawable.textgram_cloud, R.string.TextGramPremiumCloud, R.string.TextGramPremiumCloudInfo, () -> presentFragment(new CloudActivity())),
        };
        // al tocarlo, el último se pinta con las esquinas de la lista
        premium[premium.length - 1].setBackground(createSelector(SECTION_RADIUS));
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return fragmentView;
    }

    private View createHeader(Context context) {
        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.setPadding(dp(24), dp(12), dp(24), dp(20));

        layout.addView(createIcon(context, R.drawable.filled_rating_crown, 18, 20), LayoutHelper.createLinear(76, 76));

        final TextView title = new TextView(context);
        title.setText(getString(R.string.TextGramPremiumTitle));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(AndroidUtilities.bold());
        title.setGravity(Gravity.CENTER);
        ThemeBind.textColor(title, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        layout.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));

        final TextView text = new TextView(context);
        text.setText(getString(R.string.TextGramPremiumText));
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        text.setGravity(Gravity.CENTER);
        text.setLineSpacing(dp(2), 1f);
        ThemeBind.textColor(text, Theme.key_windowBackgroundWhiteGrayText4, getResourceProvider());
        layout.addView(text, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        return layout;
    }

    /** Un ícono blanco en un cuadro con los colores de FERAGA. */
    public static ImageView createIcon(Context context, int icon, int padding, int radius) {
        final GradientDrawable background = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, new int[]{0xFF9B51F5, TextGram.COLOR});
        background.setCornerRadius(dp(radius));
        final ImageView view = new ImageView(context);
        view.setBackground(background);
        view.setImageResource(icon);
        view.setColorFilter(0xFFFFFFFF);
        view.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    private Drawable createSelector(int bottomRadius) {
        return Theme.createRadSelectorDrawable(getThemedColor(Theme.key_listSelector), 0, bottomRadius);
    }

    /** Un renglón que abre su función. Si está cerrada en este plan, solo la explica. */
    private View createPremiumRow(Context context, PlanCatalog.Feature feature, int icon, int title, int text, Runnable open) {
        return createRow(context, icon, title, getString(text), FeatureGate.isOpen(feature) ? open : null);
    }

    /** @param open lo que pasa al tocarlo; null si solo informa */
    private View createRow(Context context, int icon, int title, CharSequence text, Runnable open) {
        final LinearLayout layout = new LinearLayout(context);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setPadding(dp(18), dp(11), dp(18), dp(12));
        layout.addView(createIcon(context, icon, 6, 11), LayoutHelper.createLinear(36, 36));

        final LinearLayout texts = new LinearLayout(context);
        texts.setOrientation(LinearLayout.VERTICAL);
        final LinearLayout.LayoutParams textsParams = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        textsParams.setMarginStart(dp(16));
        layout.addView(texts, textsParams);

        final TextView titleView = new TextView(context);
        titleView.setText(getString(title));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        texts.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT));

        final TextView textView = new TextView(context);
        textView.setText(text);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 14);
        textView.setLineSpacing(dp(1), 1f);
        ThemeBind.textColor(textView, Theme.key_windowBackgroundWhiteGrayText2, getResourceProvider());
        texts.addView(textView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, 0, 2, 0, 0));

        if (open != null) {
            final ImageView arrow = new ImageView(context);
            arrow.setScaleType(ImageView.ScaleType.CENTER);
            arrow.setImageResource(R.drawable.msg_arrowright);
            arrow.setScaleX(LocaleController.isRTL ? -1 : 1);
            ThemeBind.colorFilter(arrow, Theme.key_windowBackgroundWhiteGrayIcon, getResourceProvider(), PorterDuff.Mode.SRC_IN);
            final LinearLayout.LayoutParams arrowParams = new LinearLayout.LayoutParams(dp(24), dp(24));
            arrowParams.setMarginStart(dp(8));
            layout.addView(arrow, arrowParams);
            layout.setBackground(createSelector(0));
            layout.setOnClickListener(v -> open.run());
        }
        return layout;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asCustomShadow(headerView));

        items.add(UItem.asHeader(getString(R.string.TextGramPremiumList)));
        for (View row : premium) {
            items.add(UItem.asCustom(row));
        }
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.TextGramFree)));
        for (View row : free) {
            items.add(UItem.asCustom(row));
        }
        items.add(UItem.asShadow(null));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
