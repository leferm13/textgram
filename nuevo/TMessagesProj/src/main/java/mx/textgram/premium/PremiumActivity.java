/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.premium;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.formatString;
import static org.telegram.messenger.LocaleController.getString;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;

import java.util.ArrayList;

import mx.textgram.Accounts;
import mx.textgram.Analytics;
import mx.textgram.PinnedChats;
import mx.textgram.TextGram;

/** Qué es gratis en FERAGA y qué se prepara para Premium. Solo informa: aquí no se compra nada (ver PlanCatalog). */
public class PremiumActivity extends UniversalFragment {

    private View headerView;
    private View[] free;
    private View[] upcoming;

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
            createRow(context, R.drawable.msg_message, R.string.TextGramFreeMessages, getString(R.string.TextGramFreeMessagesInfo)),
            createRow(context, R.drawable.textgram_tab_notes_filled, R.string.TextGramFreeNotes, getString(R.string.TextGramFreeNotesInfo)),
            createRow(context, R.drawable.textgram_tab_browser_filled, R.string.TextGramFreeFiles, getString(R.string.TextGramFreeFilesInfo)),
            createRow(context, R.drawable.msg_pin, R.string.TextGramFreeLimits, formatString(R.string.TextGramFreeLimitsInfo, Accounts.getLimit(), PinnedChats.getLimit(official), official)),
        };
        upcoming = new View[]{
            createRow(context, R.drawable.menu_tag_edit, R.string.TextGramPremiumLabels, getString(R.string.TextGramPremiumLabelsInfo)),
            createRow(context, R.drawable.msg_search, R.string.TextGramPremiumSearch, getString(R.string.TextGramPremiumSearchInfo)),
            createRow(context, R.drawable.msg_archive, R.string.TextGramPremiumBackup, getString(R.string.TextGramPremiumBackupInfo)),
            createRow(context, R.drawable.msg_select, R.string.TextGramPremiumTasks, getString(R.string.TextGramPremiumTasksInfo)),
            createRow(context, R.drawable.msg_retry, R.string.TextGramPremiumSync, getString(R.string.TextGramPremiumSyncInfo)),
        };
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

    private static ImageView createIcon(Context context, int icon, int padding, int radius) {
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

    private View createRow(Context context, int icon, int title, CharSequence text) {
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
        return layout;
    }

    @Override
    protected void fillItems(ArrayList<UItem> items, UniversalAdapter adapter) {
        items.add(UItem.asCustomShadow(headerView));

        items.add(UItem.asHeader(getString(R.string.TextGramFree)));
        for (View row : free) {
            items.add(UItem.asCustom(row));
        }
        items.add(UItem.asShadow(null));

        items.add(UItem.asHeader(getString(R.string.TextGramPremiumUpcoming)));
        for (View row : upcoming) {
            items.add(UItem.asCustom(row));
        }
        items.add(UItem.asShadow(getString(R.string.TextGramPremiumUpcomingInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
