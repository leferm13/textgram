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
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.Components.UItem;
import org.telegram.ui.Components.UniversalAdapter;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.Stories.recorder.ButtonWithCounterView;

import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import mx.textgram.Accounts;
import mx.textgram.Analytics;
import mx.textgram.PinnedChats;
import mx.textgram.TextGram;
import mx.textgram.cloud.CloudActivity;
import mx.textgram.notes.LabelsActivity;
import mx.textgram.notes.NotesActivity;
import mx.textgram.notes.NotesBackupUi;
import mx.textgram.web.BrowserActivity;
import mx.textgram.web.WebPages;

/**
 * Qué es gratis en FERAGA, qué lleva Premium y cómo va el plan de la persona. Cada renglón de Premium abre su función si está abierta. No
 * se anuncia lo que no está terminado, y mientras Premium no se venda (ver PlanCatalog) aquí no se habla de pagar.
 *
 * Antes de comprar se ve todo lo que pide Google: cuánto cuesta, cada cuándo se cobra, que se renueva sola, cómo se cancela y que la app
 * se puede usar sin suscribirse.
 */
public class PremiumActivity extends UniversalFragment implements EntitlementManager.Listener {

    /** El de las esquinas de la lista: ver RecyclerListView.setSections. */
    private static final int SECTION_RADIUS = 16;

    private static final int MANAGE = 1;
    private static final int RETRY = 2;
    private static final int RESTORE = 3;
    private static final int CONFIRM = 4;
    private static final int CLEAR_BROWSER = 5;
    private static final int TEST_ON = 6;
    private static final int TEST_CASE = 7;
    /** Más el lugar de la oferta en la lista. */
    private static final int OFFER = 100;

    private static final int[] TEST_CASES = {R.string.TextGramTestFree, R.string.TextGramTestPaid, R.string.TextGramTestCanceled, R.string.TextGramTestLate, R.string.TextGramTestEnded};

    private View headerView;
    private TextView titleView;
    private TextView textView;
    private FrameLayout buyLayout;
    private ButtonWithCounterView buyButton;
    private View[] free;
    private View[] premium;

    /** Lo que se puede comprar; null mientras contesta la tienda. */
    private List<Store.Offer> offers;
    private boolean loadingOffers;
    private License.Period chosen = License.Period.YEAR;
    private boolean buying;

    @Override
    public boolean onFragmentCreate() {
        Analytics.log(Analytics.Event.PREMIUM_OFFER_VIEWED);
        EntitlementManager.addListener(this);
        loadOffers();
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        EntitlementManager.removeListener(this);
        super.onFragmentDestroy();
    }

    /** Regresa de Google Play: pudo cancelar o arreglar su pago. */
    @Override
    public void onResume() {
        super.onResume();
        if (PlanCatalog.isOnSale() && EntitlementManager.getLicense() != null) {
            EntitlementManager.check(null);
        }
    }

    @Override
    public void onPlanChanged() {
        loadOffers(); // pudo terminarse con esta pantalla abierta
        if (fragmentView != null) {
            createPremiumRows(fragmentView.getContext());
            listView.adapter.update(true);
        }
    }

    /** Los precios se preguntan una vez, y solo si la persona no tiene Premium. */
    private void loadOffers() {
        if (offers != null || loadingOffers || !PlanCatalog.isOnSale() || EntitlementManager.hasPremium()) {
            return;
        }
        loadingOffers = true;
        final Store store = Store.get();
        store.getOffers(found -> {
            loadingOffers = false;
            if (store != Store.get()) { // se encendió o se apagó el modo de prueba
                loadOffers();
                return;
            }
            offers = found;
            if (!found.isEmpty() && find(chosen) == null) {
                chosen = found.get(0).period;
            }
            if (listView != null) {
                listView.adapter.update(true);
            }
        });
    }

    private Store.Offer find(License.Period period) {
        if (offers != null) {
            for (Store.Offer offer : offers) {
                if (offer.period == period) {
                    return offer;
                }
            }
        }
        return null;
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
        createPremiumRows(context);
        createBuyButton(context);
        fragmentView = super.createView(context);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        return fragmentView;
    }

    private void createPremiumRows(Context context) {
        premium = new View[]{
            createPremiumRow(context, PlanCatalog.Feature.BROWSER, R.drawable.textgram_tab_browser_filled, R.string.TextGramPremiumBrowser, R.string.TextGramPremiumBrowserInfo, () -> MainTabsActivity.openTab(this, true)),
            createPremiumRow(context, PlanCatalog.Feature.NOTES_IN_CHAT, R.drawable.msg_msgbubble3, R.string.TextGramPremiumChat, R.string.TextGramPremiumChatInfo, () -> MainTabsActivity.openChats(this, getString(R.string.TextGramChatHint))),
            createPremiumRow(context, PlanCatalog.Feature.TASKS, R.drawable.textgram_task, R.string.TextGramPremiumTasks, R.string.TextGramPremiumTasksInfo, () -> NotesActivity.openTasks(this)),
            createPremiumRow(context, PlanCatalog.Feature.LABELS, R.drawable.menu_tag_edit, R.string.TextGramPremiumLabels, R.string.TextGramPremiumLabelsInfo, () -> presentFragment(new LabelsActivity())),
            createPremiumRow(context, PlanCatalog.Feature.DOCUMENT_TEXT, R.drawable.textgram_scan_text, R.string.TextGramScanText, R.string.TextGramPremiumOcrInfo, () -> NotesActivity.scanText(this)),
            createPremiumRow(context, PlanCatalog.Feature.DOCUMENT_TEXT, R.drawable.textgram_document, R.string.TextGramPremiumReader, R.string.TextGramPremiumReaderInfo, () -> NotesActivity.openDocuments(this)),
            createPremiumRow(context, PlanCatalog.Feature.SYNC, R.drawable.textgram_cloud, R.string.TextGramPremiumCloud, R.string.TextGramPremiumCloudInfo, () -> presentFragment(new CloudActivity())),
        };
        if (premium[premium.length - 1].hasOnClickListeners()) { // al tocarlo, el último se pinta con las esquinas de la lista
            premium[premium.length - 1].setBackground(createSelector(SECTION_RADIUS));
        }
    }

    private void createBuyButton(Context context) {
        buyButton = new ButtonWithCounterView(context, getResourceProvider());
        buyButton.setRound();
        buyButton.setOnClickListener(v -> buy());
        buyLayout = new FrameLayout(context);
        buyLayout.addView(buyButton, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 48, Gravity.CENTER, 16, 10, 16, 14));
    }

    private View createHeader(Context context) {
        final LinearLayout layout = new LinearLayout(context);
        layout.setOrientation(LinearLayout.VERTICAL);
        layout.setGravity(Gravity.CENTER_HORIZONTAL);
        layout.setPadding(dp(24), dp(12), dp(24), dp(20));

        layout.addView(createIcon(context, R.drawable.filled_rating_crown, 18, 20), LayoutHelper.createLinear(76, 76));

        titleView = new TextView(context);
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 20);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setGravity(Gravity.CENTER);
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        layout.addView(titleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 12, 0, 0));

        textView = new TextView(context);
        textView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        textView.setGravity(Gravity.CENTER);
        textView.setLineSpacing(dp(2), 1f);
        ThemeBind.textColor(textView, Theme.key_windowBackgroundWhiteGrayText4, getResourceProvider());
        layout.addView(textView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 4, 0, 0));
        return layout;
    }

    /* Cómo va el plan */

    /** Lo que dice el renglón de Ajustes. */
    public static String getSummary() {
        return TestStore.isOn() ? formatString(R.string.TextGramTestSummary, getPlanName()) : getPlanName();
    }

    private static String getPlanName() {
        if (!PlanCatalog.isOnSale()) {
            return getString(R.string.TextGramPremiumSummary);
        }
        final License license = EntitlementManager.getLicense();
        return getString(license == null ? R.string.TextGramPlanFree
            : license.state == License.State.LATE ? R.string.TextGramPlanLate
            : !license.isOpen(System.currentTimeMillis()) ? R.string.TextGramPlanFreeAgain
            : license.period == License.Period.YEAR ? R.string.TextGramPlanYear : R.string.TextGramPlanMonth);
    }

    /** «$10.00 al año» */
    static String getPrice(Store.Offer offer) {
        return formatString(offer.period == License.Period.YEAR ? R.string.TextGramPlanPerYear : R.string.TextGramPlanPerMonth, offer.price);
    }

    private static String formatDay(long time) {
        return DateFormat.getDateInstance(DateFormat.LONG, LocaleController.getInstance().getCurrentLocale()).format(new Date(time));
    }

    private void updateHeader() {
        final License license = EntitlementManager.getLicense();
        final String title;
        final String text;
        if (!PlanCatalog.isOnSale()) {
            title = getString(R.string.TextGramPremiumTitle);
            text = getString(R.string.TextGramPremiumText);
        } else if (license == null) {
            title = getString(R.string.TextGramPlanFree);
            text = getString(R.string.TextGramPlanFreeText);
        } else if (license.state == License.State.LATE && !license.isOpen(System.currentTimeMillis())) {
            title = getString(R.string.TextGramPlanLate);
            text = getString(R.string.TextGramPlanHoldText);
        } else if (!license.isOpen(System.currentTimeMillis())) {
            title = getString(R.string.TextGramPlanEnded);
            text = getString(R.string.TextGramPlanEndedText);
        } else {
            final String day = formatDay(license.until);
            switch (license.state) {
                case WAITING:
                    title = getString(R.string.TextGramPlanWaiting);
                    text = getString(R.string.TextGramPlanWaitingText);
                    break;
                case CANCELED:
                    title = formatString(R.string.TextGramPlanCanceled, day);
                    text = getString(R.string.TextGramPlanCanceledText);
                    break;
                case LATE:
                    title = getString(R.string.TextGramPlanLate);
                    text = formatString(R.string.TextGramPlanLateText, day);
                    break;
                default:
                    title = getString(R.string.TextGramPlanActive);
                    text = formatString(license.until < System.currentTimeMillis() ? R.string.TextGramPlanActiveCheck
                        : license.period == License.Period.YEAR ? R.string.TextGramPlanActiveYear : R.string.TextGramPlanActiveMonth, day);
            }
        }
        titleView.setText(title);
        textView.setText(text);
        EntitlementManager.wasEnded(); // ya lo está viendo aquí
    }

    /** Si Premium se terminó mientras no se usaba la app, lo dice una vez. Lo demás está en esta pantalla. */
    static void announceEnd() {
        final BaseFragment fragment = LaunchActivity.getLastFragmentIncludeMainTabs();
        if (fragment == null || fragment instanceof PremiumActivity || AndroidUtilities.needShowPasscode() || SharedConfig.isWaitingForPasscodeEnter || !BulletinFactory.canShowBulletin(fragment)) {
            return;
        }
        if (EntitlementManager.wasEnded()) {
            BulletinFactory.of(fragment).createSimpleBulletin(R.raw.info, getString(R.string.TextGramPlanEndedNotice), getString(R.string.TextGramPlanEndedSee), Bulletin.DURATION_PROLONG, () -> fragment.presentFragment(new PremiumActivity())).show();
        }
    }

    /** La persona quiso hacer algo que está cerrado en su plan, con algo que hizo cuando tenía Premium. */
    public static void explainClosed(BaseFragment fragment, int text) {
        if (fragment.getParentActivity() != null) {
            fragment.showDialog(new AlertDialog.Builder(fragment.getParentActivity(), fragment.getResourceProvider())
                .setTitle(getString(R.string.TextGramPlanClosed))
                .setMessage(getString(text))
                .setPositiveButton(getString(R.string.TextGramPlanSee), (dialog, which) -> fragment.presentFragment(new PremiumActivity()))
                .setNegativeButton(getString(R.string.Close), null)
                .create());
        }
    }

    /* Comprar */

    private void buy() {
        final Store.Offer offer = find(chosen);
        if (buying || offer == null || getParentActivity() == null) {
            return;
        }
        setBuying(true);
        Store.get().buy(getParentActivity(), offer, outcome -> {
            setBuying(false);
            switch (outcome) {
                case DONE:
                    showDone(R.string.TextGramPlanBought);
                    break;
                case PENDING:
                    showMessage(R.string.TextGramPlanPending, R.string.TextGramPlanPendingText);
                    break;
                case UNCONFIRMED:
                    showMessage(R.string.TextGramPlanWaiting, R.string.TextGramPlanWaitingText);
                    break;
                case FAILED:
                    showMessage(R.string.TextGramPlanFailed, R.string.TextGramPlanFailedText);
                    break;
            }
        });
    }

    private void setBuying(boolean value) {
        buying = value;
        if (buyButton != null) {
            buyButton.setLoading(value);
        }
    }

    private void restore() {
        if (getParentActivity() == null) {
            return;
        }
        final AlertDialog progress = NotesBackupUi.showProgress(getParentActivity());
        EntitlementManager.check(asked -> {
            progress.dismiss();
            final License license = EntitlementManager.getLicense();
            if (license != null && license.state == License.State.WAITING) {
                showMessage(R.string.TextGramPlanWaiting, R.string.TextGramPlanWaitingText); // sigue sin confirmarse
            } else if (EntitlementManager.hasPremium()) {
                showDone(R.string.TextGramPlanRestored);
            } else if (asked) {
                showMessage(R.string.TextGramPlanRestore, R.string.TextGramPlanRestoreNothing);
            } else {
                showMessage(R.string.TextGramPlanRestore, R.string.TextGramPlanNoStore);
            }
        });
    }

    private void showDone(int text) {
        if (BulletinFactory.canShowBulletin(this)) {
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(text)).show();
        }
    }

    private void showMessage(int title, int text) {
        if (getParentActivity() != null) {
            showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider()).setTitle(getString(title)).setMessage(getString(text)).setPositiveButton(getString(R.string.OK), null).create());
        }
    }

    /* La lista */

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
        updateHeader();
        items.add(UItem.asCustomShadow(headerView));
        if (PlanCatalog.isOnSale()) {
            fillPlan(items);
        }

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

        if (TestStore.isAvailable()) {
            items.add(UItem.asHeader(getString(R.string.TextGramTest)));
            items.add(UItem.asCheck(TEST_ON, getString(R.string.TextGramTestOn)).setChecked(TestStore.isOn()));
            if (TestStore.isOn()) {
                items.add(UItem.asButton(TEST_CASE, getString(R.string.TextGramTestCase), getString(TEST_CASES[TestStore.getCase().ordinal()])));
            }
            items.add(UItem.asShadow(getString(TestStore.isOn() ? R.string.TextGramTestOnInfo : R.string.TextGramTestInfo)));
        }
    }

    private void fillPlan(ArrayList<UItem> items) {
        final License license = EntitlementManager.getLicense();
        final boolean open = EntitlementManager.hasPremium();
        if (license != null && license.state == License.State.WAITING) {
            items.add(UItem.asButton(CONFIRM, R.drawable.msg_retry, getString(R.string.TextGramPlanConfirm)).accent());
            items.add(UItem.asShadow(null));
        } else if (open && license.state == License.State.ACTIVE) {
            items.add(UItem.asButton(MANAGE, R.drawable.msg_settings, getString(R.string.TextGramPlanManage)));
            items.add(UItem.asShadow(getString(R.string.TextGramPlanManageInfo)));
        } else if (license != null && (open || license.state == License.State.LATE)) { // cancelada, o falta arreglar el pago
            items.add(UItem.asButton(MANAGE, R.drawable.msg_settings, getString(license.state == License.State.LATE ? R.string.TextGramPlanFix : R.string.TextGramPlanResume)).accent());
            items.add(UItem.asShadow(getString(R.string.TextGramPlanManageOther)));
        } else {
            fillOffers(items);
        }
        if (license != null && !open && WebPages.hasData()) { // ya no está la pestaña desde donde se borran
            items.add(UItem.asButton(CLEAR_BROWSER, R.drawable.msg_delete, getString(R.string.TextGramBrowserClear)).red());
            items.add(UItem.asShadow(getString(R.string.TextGramPlanBrowserInfo)));
        }
    }

    private void fillOffers(ArrayList<UItem> items) {
        if (offers == null) {
            items.add(UItem.asShadow(getString(R.string.TextGramPlanAsking)));
        } else if (offers.isEmpty()) {
            items.add(UItem.asButton(RETRY, R.drawable.msg_retry, getString(R.string.TextGramPlanRetry)).accent());
            items.add(UItem.asShadow(getString(R.string.TextGramPlanNoStore)));
        } else {
            items.add(UItem.asHeader(getString(R.string.TextGramPlanChoose)));
            for (int i = 0; i < offers.size(); i++) {
                final Store.Offer offer = offers.get(i);
                items.add(UItem.asRadio(OFFER + i, getName(offer), getPrice(offer)).setChecked(offer.period == chosen));
            }
            items.get(items.size() - 1).hideDivider = true; // sigue el botón
            final Store.Offer offer = find(chosen);
            buyButton.setText(formatString(R.string.TextGramPlanBuy, getPrice(offer)), false);
            items.add(UItem.asCustom(buyLayout));
            items.add(UItem.asShadow(formatString(offer.period == License.Period.YEAR ? R.string.TextGramPlanTermsYear : R.string.TextGramPlanTermsMonth, offer.price)));
        }
        items.add(UItem.asButton(RESTORE, R.drawable.msg_reset, getString(R.string.TextGramPlanRestore)));
        items.add(UItem.asShadow(getString(R.string.TextGramPlanRestoreInfo)));
    }

    /** «Anual −16%». Se compara con pagar cada mes durante un año. */
    private String getName(Store.Offer offer) {
        if (offer.period == License.Period.MONTH) {
            return getString(R.string.TextGramPlanMonthly);
        }
        final Store.Offer month = find(License.Period.MONTH);
        final int saved = month == null || month.micros <= 0 ? 0 : (int) (100 - offer.micros * 100.0 / (month.micros * 12.0));
        return saved > 0 ? formatString(R.string.TextGramPlanYearlySaves, saved) : getString(R.string.TextGramPlanYearly);
    }

    @Override
    protected void onClick(UItem item, View view, int position, float x, float y) {
        if (item.id >= OFFER && offers != null && item.id - OFFER < offers.size()) {
            if (!buying) {
                chosen = offers.get(item.id - OFFER).period;
                listView.adapter.update(true);
            }
            return;
        }
        switch (item.id) {
            case MANAGE:
                if (getParentActivity() != null) {
                    Store.get().manage(getParentActivity());
                }
                break;
            case RETRY:
                offers = null;
                loadOffers();
                listView.adapter.update(true);
                break;
            case RESTORE:
            case CONFIRM:
                restore();
                break;
            case CLEAR_BROWSER:
                BrowserActivity.confirmClear(this, () -> listView.adapter.update(true));
                break;
            case TEST_ON:
                if (TestStore.isAvailable()) { // así, del paquete para la tienda se quita todo lo del modo de prueba
                    offers = null;
                    TestStore.setOn(!TestStore.isOn()); // avisa en onPlanChanged
                }
                break;
            case TEST_CASE:
                if (TestStore.isAvailable()) {
                    chooseCase();
                }
                break;
        }
    }

    private void chooseCase() {
        if (getParentActivity() == null) {
            return;
        }
        final String[] names = new String[TEST_CASES.length];
        for (int i = 0; i < names.length; i++) {
            names[i] = getString(TEST_CASES[i]);
        }
        showDialog(AlertsCreator.createSingleChoiceDialog(getParentActivity(), names, getString(R.string.TextGramTestCase), TestStore.getCase().ordinal(), (dialog, which) -> TestStore.setCase(TestStore.Case.values()[which])));
    }

    @Override
    protected boolean onLongClick(UItem item, View view, int position, float x, float y) {
        return false;
    }
}
