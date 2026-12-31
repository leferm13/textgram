/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.graphics.PorterDuff;
import android.text.TextUtils;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.webkit.WebChromeClient;
import android.webkit.WebView;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.annotation.Nullable;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.ui.ActionBar.ActionBar;
import org.telegram.ui.ActionBar.ActionBarMenuItem;
import org.telegram.ui.ActionBar.ActionBarMenuSubItem;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BackDrawable;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.BottomSheet;
import org.telegram.ui.ActionBar.SimpleActionBarMenu;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.Bulletin;
import org.telegram.ui.Components.BulletinFactory;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;
import org.telegram.ui.Components.LineProgressView;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.DialogsActivity;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.utils.glass.source.GlassSourceRenderNode;

import java.util.ArrayList;

import mx.textgram.TextGram;
import mx.textgram.notes.Note;
import mx.textgram.notes.NotesStore;

/**
 * El navegador: una de las pestañas principales de la app. Muestra la página abierta o, si no hay, el inicio con las que están
 * abiertas y los accesos. También sale encima de un chat, solo con la página, cuando se abre ahí uno de sus enlaces. Las páginas no
 * son suyas: viven en WebPages.
 */
public class BrowserActivity extends BaseFragment implements MainTabsActivity.TabFragmentDelegate, WebPages.Screen {

    private static final int MENU_ADDRESS = 1;
    private static final int MENU_RELOAD = 2;
    private static final int MENU_OTHER = 3;
    private static final int MENU_CLEAR = 4;
    private static final int MENU_DESKTOP = 5;
    private static final int MENU_EXPAND = 6;
    private static final int MENU_SHORTCUT = 7;
    private static final int MENU_NOTE = 8;
    private static final int MENU_SHARE = 9;
    private static final int MENU_OPEN_OUTSIDE = 10;
    private static final int MENU_CLOSE = 11;
    private static final int MENU_WHATSAPP = 12;
    private static final int MENU_LINKS = 13;

    private static final int[] PAGE_MENU = {MENU_WHATSAPP, MENU_EXPAND, MENU_DESKTOP, MENU_SHORTCUT, MENU_NOTE, MENU_SHARE, MENU_OPEN_OUTSIDE, MENU_CLOSE};

    private static final String KEY_WHATSAPP_HELP = "whatsappHelpShown";

    private final WebPages pages = WebPages.getInstance();
    /** Está encima de otra pantalla y no en su pestaña: no tiene inicio, y al salir de la página se regresa a lo que había. */
    private final boolean over;

    private RecyclerListView listView;
    private HomeAdapter adapter;
    private FrameLayout pageLayout;
    private LineProgressView progressView;
    private LinearLayout errorView;
    private TextView errorTextView;
    private ActionBarMenuItem addressItem;
    private ActionBarMenuItem reloadItem;
    private ActionBarMenuItem otherItem;

    /** La vista de la página que está puesta en la pantalla. */
    @Nullable private WebView shownView;
    /** La página que se mostró la última vez, para saber si cambió. */
    @Nullable private WebPage shownPage;
    private boolean visible;
    /** Sin encabezado ni barra de pestañas, para que la página ocupe todo. */
    private boolean expanded;
    private int keyboardHeight;
    @Nullable private View videoView;
    @Nullable private WebChromeClient.CustomViewCallback videoCallback;

    public BrowserActivity() {
        this(false);
    }

    public BrowserActivity(boolean over) {
        super();
        this.over = over;
    }

    @Override
    public boolean onFragmentCreate() {
        pages.setScreen(this);
        return super.onFragmentCreate();
    }

    @Override
    public void onFragmentDestroy() {
        hideVideo();
        removePage();
        pages.removeScreen(this);
        super.onFragmentDestroy();
    }

    @Override
    public void clearViews() {
        setExpanded(false);
        removePage();
        super.clearViews();
    }

    @Override
    protected boolean useSimpleActionBar() {
        return true;
    }

    @Override
    public View createView(Context context) {
        setHasOwnBackground(true);
        shownPage = null;

        simpleActionBar.setActionBarMenuOnItemClick(new ActionBar.ActionBarMenuOnItemClick() {
            @Override
            public void onItemClick(int id) {
                onMenuClick(id);
            }
        });
        final SimpleActionBarMenu menu = simpleActionBar.createMenu();
        addressItem = menu.addItem(MENU_ADDRESS, R.drawable.outline_header_search);
        addressItem.setIsSearchField(true).setActionBarMenuItemSearchListener(new ActionBarMenuItem.ActionBarMenuItemSearchListener() {
            @Override
            public void onSearchPressed(EditText editText) {
                go(editText.getText().toString());
            }
        });
        addressItem.setSearchFieldHint(getString(R.string.TextGramBrowserAddress));
        reloadItem = menu.addItem(MENU_RELOAD, R.drawable.msg_reset);
        reloadItem.setContentDescription(getString(R.string.TextGramBrowserReload));
        otherItem = menu.addItem(MENU_OTHER, R.drawable.ic_ab_other);
        otherItem.setContentDescription(getString(R.string.AccDescrMoreOptions));
        otherItem.addSubItem(MENU_LINKS, R.drawable.msg_link, getString(R.string.TextGramLinks));
        otherItem.addSubItem(MENU_CLEAR, R.drawable.msg_clearcache, getString(R.string.TextGramBrowserClear));
        otherItem.addSubItem(MENU_WHATSAPP, R.drawable.msg_help, getString(R.string.TextGramWhatsAppHow));
        otherItem.addSubItem(MENU_EXPAND, R.drawable.textgram_browser_expand, getString(R.string.TextGramBrowserExpand));
        otherItem.addSubItem(MENU_DESKTOP, R.drawable.textgram_browser_desktop, getString(R.string.TextGramBrowserDesktop));
        otherItem.addSubItem(MENU_SHORTCUT, R.drawable.menu_browser_bookmarks, getString(R.string.TextGramBrowserShortcutAdd));
        otherItem.addSubItem(MENU_NOTE, R.drawable.textgram_tab_notes_outline, getString(R.string.TextGramNoteSave));
        otherItem.addSubItem(MENU_SHARE, R.drawable.msg_share, getString(R.string.TextGramBrowserShare));
        otherItem.addSubItem(MENU_OPEN_OUTSIDE, R.drawable.msg_openin, getString(R.string.TextGramBrowserOutside));
        otherItem.addSubItem(MENU_CLOSE, R.drawable.msg_cancel, getString(R.string.TextGramBrowserClose));

        final FrameLayout contentView = new FrameLayout(context);
        ThemeBind.backgroundColor(contentView, Theme.key_windowBackgroundGray, getResourceProvider());
        fragmentView = contentView;

        listView = new RecyclerListView(context, getResourceProvider());
        listView.setCaptureSectionsDecoratorAllowed(true);
        listView.setSections();
        listView.setSectionsDrawBackground(true);
        listView.setClipToPadding(false);
        listView.setLayoutManager(new LinearLayoutManager(context, LinearLayoutManager.VERTICAL, false));
        listView.setAdapter(adapter = new HomeAdapter(context));
        listView.setOnItemClickListener((view, position) -> adapter.rows.get(position).click());
        listView.setOnItemLongClickListener((view, position) -> showRowMenu(view, adapter.rows.get(position)));
        contentView.addView(listView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));

        pageLayout = new FrameLayout(context);
        contentView.addView(pageLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        createErrorView(context);
        pageLayout.addView(errorView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
        progressView = new LineProgressView(context);
        pageLayout.addView(progressView, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, 2, Gravity.TOP));

        contentView.addView(simpleActionBar);

        Bulletin.addDelegate(this, new Bulletin.Delegate() {
            @Override
            public int getBottomOffset(int tag) {
                return Math.max(keyboardHeight, mSystemInsets.bottom + (expanded || over ? 0 : dp(DialogsActivity.MAIN_TABS_HEIGHT + DialogsActivity.MAIN_TABS_MARGIN)));
            }
        });
        ViewCompat.setOnApplyWindowInsetsListener(fragmentView, (view, insets) -> {
            keyboardHeight = insets.getInsets(WindowInsetsCompat.Type.ime()).bottom;
            return onInsetsInternal(view, insets);
        });
        updateColors();
        updateMargins();
        update();
        return fragmentView;
    }

    private void createErrorView(Context context) {
        errorView = new LinearLayout(context);
        errorView.setOrientation(LinearLayout.VERTICAL);
        errorView.setGravity(Gravity.CENTER);
        errorView.setPadding(dp(40), 0, dp(40), dp(24));
        errorView.setClickable(true);
        ThemeBind.backgroundColor(errorView, Theme.key_windowBackgroundGray, getResourceProvider());

        final ImageView imageView = new ImageView(context);
        imageView.setImageResource(R.drawable.textgram_tab_browser_outline);
        ThemeBind.colorFilter(imageView, Theme.key_windowBackgroundWhiteGrayIcon, getResourceProvider(), PorterDuff.Mode.SRC_IN);
        errorView.addView(imageView, LayoutHelper.createLinear(64, 64));

        final TextView titleView = new TextView(context);
        titleView.setText(getString(R.string.TextGramBrowserError));
        titleView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 18);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setGravity(Gravity.CENTER);
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, getResourceProvider());
        errorView.addView(titleView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 14, 0, 0));

        errorTextView = new TextView(context);
        errorTextView.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        errorTextView.setGravity(Gravity.CENTER);
        errorTextView.setLineSpacing(dp(2), 1f);
        ThemeBind.textColor(errorTextView, Theme.key_windowBackgroundWhiteGrayText2, getResourceProvider());
        errorView.addView(errorTextView, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, LayoutHelper.WRAP_CONTENT, 0, 8, 0, 0));

        final TextView button = new TextView(context);
        button.setText(getString(R.string.TextGramBrowserRetry));
        button.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 15);
        button.setTypeface(AndroidUtilities.bold());
        button.setGravity(Gravity.CENTER);
        button.setPadding(dp(24), 0, dp(24), 0);
        ThemeBind.textColor(button, Theme.key_featuredStickers_buttonText, getResourceProvider());
        button.setBackground(Theme.AdaptiveRipple.filledRectByKey(Theme.key_featuredStickers_addButton, 22));
        button.setOnClickListener(v -> {
            if (pages.getCurrent() != null) {
                pages.getCurrent().reload();
                update();
            }
        });
        errorView.addView(button, LayoutHelper.createLinear(LayoutHelper.WRAP_CONTENT, 44, 0, 20, 0, 0));
    }

    // ---------- Qué se ve ----------

    private void update() {
        if (fragmentView == null) {
            return;
        }
        final WebPage page = pages.getCurrent();
        WebView view = page == null ? null : page.view;
        if (page != null && view == null && page.error == null && visible) {
            view = page.getView(getParentActivity()); // tarda un poco: se espera a que la pestaña termine de entrar
        } else if (view != null) {
            page.setActivity(getParentActivity());
        }
        if (shownView != view || view != null && view.getParent() != pageLayout) { // otra pantalla se la pudo llevar
            removePage();
            if (view != null) {
                AndroidUtilities.removeFromParent(view);
                pageLayout.addView(view, 0, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.MATCH_PARENT));
                shownView = view;
            }
        }
        if (page == null && expanded) {
            setExpanded(false);
        }
        final boolean changed = shownPage != page;
        shownPage = page;
        pageLayout.setVisibility(page != null ? View.VISIBLE : View.GONE);
        listView.setVisibility(page == null ? View.VISIBLE : View.GONE);
        if (page == null) {
            adapter.update();
        }
        if (changed) {
            simpleActionBar.closeSearchField();
            progressView.setProgress(0, false);
        }
        updateHeader();
        updateStatus();
    }

    private void updateHeader() {
        final WebPage page = pages.getCurrent();
        if (page == null || simpleActionBar.getBackButtonDrawable() == null) {
            simpleActionBar.setBackButtonDrawable(page != null || over ? new BackDrawable(false) : null);
            simpleActionBar.setBackButtonContentDescription(getString(over ? R.string.AccDescrGoBack : R.string.TextGramBrowserPages));
        }
        final String title = page != null ? page.getTitle() : getString(R.string.TextGramBrowser);
        final String address = page != null ? WebSites.getLabel(page.url) : "";
        simpleActionBar.setTitle(title);
        simpleActionBar.setSubtitle(address.isEmpty() || address.equals(title) ? null : address);
        simpleActionBar.setTitleClickListener(page != null ? this::editAddress : null, false);
        addressItem.setVisibility(page == null ? View.VISIBLE : View.GONE);
        reloadItem.setVisibility(page != null ? View.VISIBLE : View.GONE);
        otherItem.setSubItemShown(MENU_LINKS, page == null);
        otherItem.setSubItemShown(MENU_CLEAR, page == null);
        for (int id : PAGE_MENU) {
            otherItem.setSubItemShown(id, page != null);
        }
        if (page != null) {
            otherItem.setSubItemShown(MENU_WHATSAPP, WebSites.getHost(page.url).equals(WebSites.getHost(WebSites.WHATSAPP)));
            setSubItem(MENU_DESKTOP, page.isDesktop() ? R.drawable.textgram_browser_phone : R.drawable.textgram_browser_desktop, page.isDesktop() ? R.string.TextGramBrowserMobile : R.string.TextGramBrowserDesktop);
            final boolean saved = pages.findShortcut(page.url) != null;
            setSubItem(MENU_SHORTCUT, saved ? R.drawable.msg_delete : R.drawable.menu_browser_bookmarks, saved ? R.string.TextGramBrowserShortcutRemove : R.string.TextGramBrowserShortcutAdd);
        }
    }

    private void setSubItem(int id, int icon, int text) {
        final View item = otherItem.getSubItem(id);
        if (item instanceof ActionBarMenuSubItem) {
            ((ActionBarMenuSubItem) item).setTextAndIcon(getString(text), icon);
        }
    }

    private void updateStatus() {
        final WebPage page = pages.getCurrent();
        final String error = page == null ? null : page.error;
        errorView.setVisibility(error != null ? View.VISIBLE : View.GONE);
        errorTextView.setText(error);
        if (shownView != null) {
            shownView.setVisibility(error != null ? View.INVISIBLE : View.VISIBLE); // debajo está el aviso de error de WebView
        }
        if (page != null) {
            final boolean loading = page.progress < 100 && error == null;
            if (loading && progressView.getCurrentProgress() > page.progress / 100f) {
                progressView.setProgress(0, false); // empezó otra vez
            }
            progressView.setProgress(loading ? Math.max(.08f, page.progress / 100f) : 1f, true);
        }
    }

    /** Quita la página de la pantalla. Sigue abierta en WebPages. */
    private void removePage() {
        if (shownView != null && shownView.getParent() == pageLayout) { // si no, ya la tiene otra pantalla
            pageLayout.removeView(shownView);
        }
        shownView = null;
    }

    private void updateColors() {
        if (progressView != null) {
            progressView.setProgressColor(getThemedColor(Theme.key_featuredStickers_addButton));
        }
    }

    @Override
    public void onThemeColorsChanged() {
        updateColors();
        pages.onThemeChanged(getParentActivity());
    }

    @Override
    public void onPagesChanged() {
        if (over && pages.getCurrent() == null) {
            finishFragment(); // se cerró la página
        } else {
            update();
        }
    }

    @Override
    public void onPageChanged(WebPage page) {
        if (fragmentView != null && page == pages.getCurrent()) {
            updateHeader();
            updateStatus();
        }
    }

    // ---------- Acciones ----------

    private void editAddress() {
        final WebPage page = pages.getCurrent();
        simpleActionBar.openSearchField(page != null && page.url != null ? page.url : "", true);
        simpleActionBar.getSearchField().selectAll();
    }

    private void go(String text) {
        final String url = WebSites.fromText(text);
        if (url == null) {
            return;
        }
        final WebPage page = pages.getCurrent();
        simpleActionBar.closeSearchField();
        if (page == null) {
            pages.open(url);
        } else {
            page.desktop = null;
            page.load(url);
        }
    }

    private void onMenuClick(int id) {
        if (id == MENU_CLEAR) {
            confirmClear(this, null);
            return;
        }
        if (id == MENU_LINKS) {
            WebLinks.choose(this, () -> {
            });
            return;
        }
        if (id == -1 && over) {
            finishFragment();
            return;
        }
        final WebPage page = pages.getCurrent();
        final Activity activity = getParentActivity();
        if (page == null || activity == null) {
            return;
        }
        if (id == -1) {
            pages.show(null);
        } else if (id == MENU_RELOAD) {
            page.reload();
        } else if (id == MENU_CLOSE) {
            pages.close(page);
        } else if (page.url == null) {
            return;
        } else if (id == MENU_WHATSAPP) {
            showWhatsAppHelp();
        } else if (id == MENU_EXPAND) {
            setExpanded(true);
            BulletinFactory.of(this).createSimpleBulletin(R.raw.info, getString(R.string.TextGramBrowserExpanded)).show();
        } else if (id == MENU_DESKTOP) {
            page.desktop = !page.isDesktop();
            page.load(page.url);
        } else if (id == MENU_SHORTCUT) {
            final WebPages.Shortcut saved = pages.findShortcut(page.url);
            if (saved != null) {
                pages.removeShortcut(saved);
            } else {
                pages.addShortcut(page.url, page.getTitle());
                BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.TextGramBrowserShortcutAdded)).show();
            }
            updateHeader();
        } else if (id == MENU_NOTE) {
            final Note note = new Note();
            note.title = page.getTitle();
            note.body = page.url;
            NotesStore.getInstance().save(note, true);
            BulletinFactory.of(this).createSimpleBulletin(R.raw.contact_check, getString(R.string.TextGramNoteSaved)).show();
        } else if (id == MENU_SHARE) {
            WebPrompts.share(activity, page.url, page.getTitle());
        } else if (id == MENU_OPEN_OUTSIDE) {
            WebPrompts.openInOtherBrowser(activity, page.url);
        }
    }

    /** También desde la pantalla de Premium, para quien ya no lo tiene. */
    public static void confirmClear(BaseFragment fragment, @Nullable Runnable onDone) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        fragment.showDialog(new AlertDialog.Builder(activity, fragment.getResourceProvider())
            .setTitle(getString(R.string.TextGramBrowserClear))
            .setMessage(getString(R.string.TextGramBrowserClearText))
            .setPositiveButton(getString(R.string.Delete), (dialog, which) -> WebPages.getInstance().clear(activity, () -> {
                if (fragment.getFragmentView() != null) {
                    BulletinFactory.of(fragment).createSimpleBulletin(R.raw.contact_check, getString(R.string.TextGramBrowserCleared)).show();
                }
                if (onDone != null) {
                    onDone.run();
                }
            }))
            .setNegativeButton(getString(R.string.Cancel), null)
            .makeRed(AlertDialog.BUTTON_POSITIVE)
            .create());
    }

    private void showWhatsAppHelp() {
        if (getParentActivity() == null) {
            return;
        }
        WebData.getPreferences().edit().putBoolean(KEY_WHATSAPP_HELP, true).apply();
        showDialog(new AlertDialog.Builder(getParentActivity(), getResourceProvider())
            .setTitle(getString(R.string.TextGramWhatsAppHow))
            .setMessage(AndroidUtilities.replaceTags(getString(R.string.TextGramWhatsAppHowText)))
            .setPositiveButton(getString(R.string.OK), null)
            .create());
    }

    private boolean showRowMenu(View view, Row row) {
        if (row.page == null && row.shortcut == null) {
            return false;
        }
        final String url = row.page != null ? row.page.url : row.shortcut.url;
        ItemOptions.makeOptions(this, view)
            .setScrimViewBackground(listView.getClipBackground(view))
            .addIf(row.page != null && url != null && pages.findShortcut(url) == null, R.drawable.menu_browser_bookmarks, getString(R.string.TextGramBrowserShortcutAdd), () -> {
                pages.addShortcut(url, row.page.getTitle());
                adapter.update();
            })
            .addIf(url != null, R.drawable.msg_copy, getString(R.string.CopyLink), () -> copy(url))
            .addIf(row.page != null, R.drawable.msg_cancel, getString(R.string.TextGramBrowserClose), () -> pages.close(row.page))
            .addIf(row.shortcut != null, R.drawable.msg_delete, getString(R.string.TextGramBrowserShortcutRemove), true, () -> pages.removeShortcut(row.shortcut))
            .show();
        return true;
    }

    private void copy(String url) {
        if (AndroidUtilities.addToClipboard(url)) {
            BulletinFactory.of(this).createCopyLinkBulletin().show();
        }
    }

    /** Al dejar el dedo sobre un enlace o una imagen. En lo demás, WebView selecciona el texto. */
    @Override
    public boolean showPageMenu(WebPage page, WebView.HitTestResult target) {
        final Activity activity = getVisibleActivity();
        final String url = target.getExtra();
        final int type = target.getType();
        final boolean image = type == WebView.HitTestResult.IMAGE_TYPE || type == WebView.HitTestResult.SRC_IMAGE_ANCHOR_TYPE;
        if (activity == null || TextUtils.isEmpty(url) || !image && type != WebView.HitTestResult.SRC_ANCHOR_TYPE) {
            return false;
        }
        if (image) {
            showDialog(new BottomSheet.Builder(activity, false, getResourceProvider())
                .setItems(new CharSequence[]{getString(R.string.TextGramBrowserSaveImage)}, new int[]{R.drawable.msg_download}, (dialog, which) -> WebDownload.start(pages, page, url, null, "image/jpeg", 0, true))
                .create());
        } else {
            showDialog(new BottomSheet.Builder(activity, false, getResourceProvider())
                .setTitle(url)
                .setItems(new CharSequence[]{getString(R.string.TextGramBrowserOpenNew), getString(R.string.CopyLink)}, new int[]{R.drawable.msg_openin, R.drawable.msg_copy}, (dialog, which) -> {
                    if (which == 1) {
                        copy(url);
                    } else if (WebSites.isWeb(url)) {
                        pages.open(url);
                    } else {
                        WebPrompts.openOutside(activity, url);
                    }
                })
                .create());
        }
        return true;
    }

    // ---------- Pantalla completa ----------

    private void setExpanded(boolean value) {
        if (expanded == value) {
            return;
        }
        expanded = value;
        if (simpleActionBar != null) {
            simpleActionBar.setVisibility(value ? View.GONE : View.VISIBLE);
        }
        if (getParentLayout() != null && !over) {
            for (BaseFragment fragment : getParentLayout().getFragmentStack()) {
                if (fragment instanceof MainTabsActivity) {
                    ((MainTabsActivity) fragment).setTabsVisibleByTab(!value);
                }
            }
        }
        updateMargins();
    }

    @Override
    public void showVideo(View video, WebChromeClient.CustomViewCallback callback) {
        final Activity activity = getVisibleActivity();
        if (activity == null || videoView != null) {
            callback.onCustomViewHidden();
            return;
        }
        videoView = video;
        videoCallback = callback;
        video.setBackgroundColor(0xFF000000);
        ((ViewGroup) activity.getWindow().getDecorView()).addView(video, new ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        activity.getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        activity.findViewById(android.R.id.content).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS); // lo que quedó tapado
        setSystemBarsVisible(activity, false);
    }

    @Override
    public void hideVideo() {
        if (videoView == null) {
            return;
        }
        final Activity activity = AndroidUtilities.findActivity(videoView.getContext());
        AndroidUtilities.removeFromParent(videoView);
        videoView = null;
        videoCallback.onCustomViewHidden();
        videoCallback = null;
        if (activity != null) {
            activity.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            activity.findViewById(android.R.id.content).setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_AUTO);
            setSystemBarsVisible(activity, true);
        }
    }

    private static void setSystemBarsVisible(Activity activity, boolean visible) {
        final WindowInsetsControllerCompat controller = new WindowInsetsControllerCompat(activity.getWindow(), activity.getWindow().getDecorView());
        controller.setSystemBarsBehavior(WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
        if (visible) {
            controller.show(WindowInsetsCompat.Type.systemBars());
        } else {
            controller.hide(WindowInsetsCompat.Type.systemBars());
        }
    }

    // ---------- Márgenes del sistema, del teclado y de la barra de pestañas ----------

    @Override
    public boolean isSupportEdgeToEdge() {
        return true;
    }

    @Override
    public boolean drawEdgeNavigationBar() {
        return false; // en su pestaña, debajo está la barra de pestañas, que pinta su propio fondo. Y con true no se sabría la altura del teclado
    }

    @Override
    public void onInsets(int left, int top, int right, int bottom) {
        updateMargins();
    }

    private void updateMargins() {
        if (listView == null || pageLayout == null) {
            return;
        }
        TextGram.setListMargins(listView, mSystemInsets.top, mSystemInsets.bottom, ActionBar.getCurrentActionBarHeight(), dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
        final int top = mSystemInsets.top + (expanded ? 0 : ActionBar.getCurrentActionBarHeight() + dp(6));
        final int bottom = mSystemInsets.bottom + (expanded || over ? 0 : dp(DialogsActivity.MAIN_TABS_HEIGHT_WITH_MARGINS));
        AndroidUtilities.setViewLayoutMargins(pageLayout, 0, top, 0, Math.max(bottom, keyboardHeight));
    }

    // ---------- La pestaña ----------

    @Override
    public void onResume() {
        super.onResume();
        pages.setScreen(this);
        AndroidUtilities.requestAdjustResize(getParentActivity(), classGuid);
        if (fragmentView != null) {
            update();
        }
        if (over && getParentActivity() instanceof LaunchActivity && ((LaunchActivity) getParentActivity()).isSplit()) {
            AndroidUtilities.runOnUIThread(this::moveToTab); // se desdobló o se giró, y ya cabe junto al chat
        }
    }

    /** Premium se terminó: quita las páginas que estén encima de otra pantalla y suelta todas. La pestaña la quita {@link MainTabsActivity}. */
    public static void closeAll(@Nullable LaunchActivity activity) {
        if (activity != null) {
            for (BaseFragment fragment : activity.getOpenFragments()) {
                if (fragment instanceof BrowserActivity) {
                    fragment.removeSelfFromStack(true);
                }
            }
        }
        WebPages.sleep();
    }

    private void moveToTab() {
        final Activity activity = getParentActivity();
        if (activity != null && !isFinishing() && MainTabsActivity.showBrowser((LaunchActivity) activity)) {
            finishFragment(false);
        }
    }

    @Override
    public void onPause() {
        super.onPause();
        hideVideo(); // taparía el código de bloqueo al regresar
        AndroidUtilities.removeAdjustResize(getParentActivity(), classGuid);
        if (simpleActionBar != null) {
            simpleActionBar.closeSearchField();
        }
    }

    @Override
    public void onBecomeFullyVisible() {
        super.onBecomeFullyVisible();
        visible = true;
        update();
        final WebPage page = pages.getCurrent();
        if (page != null && WebSites.WHATSAPP.equals(page.url)) {
            checkWhatsAppHelp();
        }
    }

    @Override
    public void onBecomeFullyHidden() {
        super.onBecomeFullyHidden();
        visible = false;
        if (shownView != null) {
            AndroidUtilities.hideKeyboard(shownView);
        }
    }

    @Nullable
    @Override
    public Activity getVisibleActivity() {
        return visible && !isPaused && !SharedConfig.appLocked ? getParentActivity() : null;
    }

    private void checkWhatsAppHelp() {
        if (!WebData.getPreferences().getBoolean(KEY_WHATSAPP_HELP, false)) {
            showWhatsAppHelp();
        }
    }

    /** Atrás regresa por la página; si ya no hay a dónde, al inicio del navegador o a la pantalla que está debajo. */
    @Override
    public boolean onBackPressed(boolean invoked) {
        final WebPage page = pages.getCurrent();
        if (videoView != null) {
            if (invoked) hideVideo();
        } else if (expanded) {
            if (invoked) setExpanded(false);
        } else if (page != null && !(over && !page.canGoBack() && page.opener == null)) {
            if (invoked && !page.goBack()) {
                if (page.opener != null) {
                    pages.close(page);
                } else {
                    pages.show(null);
                }
            }
        } else {
            return super.onBackPressed(invoked);
        }
        return false;
    }

    @Override
    public boolean canParentTabsSlide(MotionEvent ev, boolean forward) {
        return pages.getCurrent() == null; // dentro de una página, deslizar es de la página
    }

    @Override
    public boolean isSwipeBackEnabled(MotionEvent event) {
        return !over; // por lo mismo
    }

    /** Tocar otra vez la pestaña lleva al inicio del navegador, y ahí, hasta arriba. */
    @Override
    public void onParentScrollToTop() {
        if (pages.getCurrent() != null) {
            pages.show(null);
        } else if (listView != null) {
            listView.smoothScrollToPosition(0);
        }
    }

    @Nullable
    @Override
    protected RecyclerListView getListViewForSimpleGlass() {
        return listView;
    }

    @Override
    public GlassSourceRenderNode getGlassSource() {
        return pages.getCurrent() == null ? getBaseSimpleGlass().getGlassSource() : null;
    }

    @Override
    public GlassSourceRenderNode getFrostedGlassSource() {
        return pages.getCurrent() == null ? getBaseSimpleGlass().getFrostedGlassSource() : null;
    }

    // ---------- El inicio ----------

    private class Row {
        final int type;
        final String text;
        @Nullable final WebPage page;
        @Nullable final WebPages.Shortcut shortcut;
        boolean last;

        Row(int type, String text, @Nullable WebPage page, @Nullable WebPages.Shortcut shortcut) {
            this.type = type;
            this.text = text;
            this.page = page;
            this.shortcut = shortcut;
        }

        void click() {
            if (type == HomeAdapter.TYPE_ADDRESS) {
                editAddress();
            } else if (page != null) {
                pages.show(page);
            } else if (shortcut != null) {
                pages.open(shortcut);
                if (WebSites.WHATSAPP.equals(shortcut.url)) {
                    checkWhatsAppHelp();
                }
            }
        }
    }

    private class HomeAdapter extends RecyclerListView.SelectionAdapter {

        private static final int TYPE_ADDRESS = 0;
        private static final int TYPE_HEADER = 1;
        private static final int TYPE_SITE = 2;
        private static final int TYPE_INFO = 3;

        private final Context context;
        private final ArrayList<Row> rows = new ArrayList<>();

        HomeAdapter(Context context) {
            this.context = context;
        }

        void update() {
            rows.clear();
            rows.add(new Row(TYPE_ADDRESS, null, null, null));
            rows.add(new Row(TYPE_INFO, "", null, null));
            if (!pages.getPages().isEmpty()) {
                rows.add(new Row(TYPE_HEADER, getString(R.string.TextGramBrowserPages), null, null));
                for (WebPage page : pages.getPages()) {
                    rows.add(new Row(TYPE_SITE, page.getTitle(), page, null));
                }
                rows.get(rows.size() - 1).last = true;
                rows.add(new Row(TYPE_INFO, getString(R.string.TextGramBrowserPagesInfo), null, null));
            }
            if (!pages.getShortcuts().isEmpty()) {
                rows.add(new Row(TYPE_HEADER, getString(R.string.TextGramBrowserShortcuts), null, null));
                for (WebPages.Shortcut shortcut : pages.getShortcuts()) {
                    rows.add(new Row(TYPE_SITE, shortcut.name, null, shortcut));
                }
                rows.get(rows.size() - 1).last = true;
                rows.add(new Row(TYPE_INFO, getString(R.string.TextGramBrowserShortcutsInfo), null, null));
            }
            notifyDataSetChanged();
        }

        @Override
        public boolean isEnabled(RecyclerView.ViewHolder holder) {
            return holder.getItemViewType() == TYPE_ADDRESS || holder.getItemViewType() == TYPE_SITE;
        }

        @Override
        public int getItemCount() {
            return rows.size();
        }

        @Override
        public int getItemViewType(int position) {
            return rows.get(position).type;
        }

        @Override
        public RecyclerView.ViewHolder onCreateViewHolder(ViewGroup parent, int viewType) {
            final View view;
            if (viewType == TYPE_ADDRESS) {
                view = createAddressRow(context);
            } else if (viewType == TYPE_HEADER) {
                view = new HeaderCell(context, getResourceProvider());
            } else if (viewType == TYPE_SITE) {
                view = new SiteCell(context, getResourceProvider());
            } else {
                view = new TextInfoPrivacyCell(context, getResourceProvider());
            }
            view.setLayoutParams(new RecyclerView.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
            return new RecyclerListView.Holder(view);
        }

        @Override
        public void onBindViewHolder(RecyclerView.ViewHolder holder, int position) {
            final Row row = rows.get(position);
            if (row.type == TYPE_HEADER) {
                ((HeaderCell) holder.itemView).setText(row.text);
            } else if (row.type == TYPE_SITE) {
                ((SiteCell) holder.itemView).set(row.text, row.page != null ? row.page.url : row.shortcut.url, row.page != null ? () -> pages.close(row.page) : null, !row.last);
            } else if (row.type == TYPE_INFO) {
                final TextInfoPrivacyCell cell = (TextInfoPrivacyCell) holder.itemView;
                cell.setFixedSize(row.text.isEmpty() ? 12 : 0);
                cell.setText(row.text);
            }
        }
    }

    private View createAddressRow(Context context) {
        final LinearLayout layout = new LinearLayout(context);
        layout.setGravity(Gravity.CENTER_VERTICAL);
        layout.setPadding(dp(16), 0, dp(16), 0);
        layout.setMinimumHeight(dp(52));

        final ImageView icon = new ImageView(context);
        icon.setImageResource(R.drawable.outline_header_search);
        ThemeBind.colorFilter(icon, Theme.key_windowBackgroundWhiteGrayIcon, getResourceProvider(), PorterDuff.Mode.SRC_IN);
        layout.addView(icon, LayoutHelper.createLinear(24, 24));

        final TextView text = new TextView(context);
        text.setText(getString(R.string.TextGramBrowserAddress));
        text.setTextSize(TypedValue.COMPLEX_UNIT_DIP, 16);
        ThemeBind.textColor(text, Theme.key_windowBackgroundWhiteHintText, getResourceProvider());
        final LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        params.setMarginStart(dp(14));
        layout.addView(text, params);
        return layout;
    }
}
