/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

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

/** Qué incluye la versión de paga (ver Plan). Mientras no haya cobro, aquí se enciende y se apaga para probarla. */
public class PlanActivity extends UniversalFragment {

    private static final int ID_TRY = 1;

    private View headerView;
    private View[] features;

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
        return getString(R.string.TextGramPlan);
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        headerView = createHeader(context);
        features = new View[]{
            createFeature(context, R.drawable.menu_feature_noads, getString(R.string.TextGramPlanAds), getString(R.string.TextGramPlanAdsInfo)),
            createFeature(context, R.drawable.settings_group, formatString(R.string.TextGramPlanAccounts, Plan.PAID_ACCOUNTS), formatString(R.string.TextGramPlanAccountsInfo, Plan.FREE_ACCOUNTS)),
            createFeature(context, R.drawable.msg_pin, formatString(R.string.TextGramPlanPinned, Plan.PAID_PINNED), formatString(R.string.TextGramPlanPinnedInfo, getMessagesController().config.maxPinnedDialogsCountDefault.get())),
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
        title.setText(getString(R.string.TextGramAdTitle));
        title.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        title.setTypeface(AndroidUtilities.bold());
        title.setGravity(Gravity.CENTER);
        ThemeBind.textColor(title, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        layout.addView(title, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));

        final TextView text = new TextView(context);
        text.setText(getString(R.string.TextGramPlanOnce));
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        text.setGravity(Gravity.CENTER);
        ThemeBind.textColor(text, Theme.key_windowBackgroundWhiteGrayText4, getResourceProvider());
        layout.addView(text, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 3, 0, 0));
        return layout;
    }

    private static ImageView createIcon(Context context, int icon, int padding, int radius) {
        final ImageView view = new ImageView(context);
        view.setBackground(AdCell.createIconBackground(GradientDrawable.RECTANGLE, dp(radius)));
        view.setImageResource(icon);
        view.setPadding(dp(padding), dp(padding), dp(padding), dp(padding));
        view.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        return view;
    }

    private View createFeature(Context context, int icon, CharSequence title, CharSequence text) {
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
        titleView.setText(title);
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

        items.add(UItem.asHeader(getString(R.string.TextGramPlanIncludes)));
        for (View feature : features) {
            items.add(UItem.asCustom(feature));
        }
        items.add(UItem.asShadow(getString(R.string.TextGramPlanTelegramAds)));

        items.add(UItem.asCheck(ID_TRY, getString(R.string.TextGramPlanTry)).setChecked(Plan.isPaid()));
        items.add(UItem.asShadow(getString(R.string.TextGramPlanTryInfo)));
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id == ID_TRY) {
            Plan.setPaid(!Plan.isPaid());
            listView.adapter.update(true);
        }
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
