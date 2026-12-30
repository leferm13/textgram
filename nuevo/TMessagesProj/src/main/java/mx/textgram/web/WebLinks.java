/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import static org.telegram.messenger.AndroidUtilities.dp;
import static org.telegram.messenger.LocaleController.getString;

import android.app.Activity;
import android.content.Context;
import android.widget.LinearLayout;

import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ArticleViewer;
import org.telegram.ui.BubbleActivity;
import org.telegram.ui.Cells.RadioColorCell;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsActivity;
import org.telegram.ui.PhotoViewer;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/**
 * Con qué se abren los enlaces de los mensajes.
 *
 * Al tocar uno, con lo que la persona escogió en Ajustes de chat: el navegador del teléfono, que sale encima; el de FERAGA; o el del
 * teléfono como otra app. Al dejarlo presionado, también con el que no escogió. El de FERAGA solo aparece si el plan lo incluye: si se
 * apaga, desaparece de los dos lugares y todo se abre con el del teléfono.
 *
 * El navegador que trae la app de Telegram ya solo abre los sitios .ton, que no funcionan en los demás.
 */
public final class WebLinks {

    /** El del teléfono, encima de lo que se está viendo: al cerrarlo se regresa ahí. */
    private static final int OVER = 0;
    private static final int OWN = 1;
    /** El del teléfono, como otra app. */
    private static final int OUTSIDE = 2;

    private static final int[] NAMES = {R.string.TextGramLinksOver, R.string.TextGramLinksOwn, R.string.TextGramLinksOutside};
    private static final int[] EXPLANATIONS = {R.string.TextGramLinksOverInfo, R.string.TextGramLinksOwnInfo, R.string.TextGramLinksOutsideInfo};

    private static final String KEY_MODE = "links";

    private WebLinks() {
    }

    /** Lo que la persona escogió se conserva aunque se apague el navegador, por si se vuelve a encender. */
    private static int getMode() {
        final int mode = WebData.getPreferences().getInt(KEY_MODE, OVER);
        return mode == OWN && !hasBrowser() ? OVER : mode;
    }

    private static boolean hasBrowser() {
        return FeatureGate.isOpen(PlanCatalog.Feature.BROWSER);
    }

    public static boolean isOver() {
        return getMode() == OVER;
    }

    /** Para el renglón de los ajustes. */
    public static String getName() {
        return getString(NAMES[getMode()]);
    }

    /** onChange: cuando ya se escogió. */
    public static void choose(BaseFragment fragment, Runnable onChange) {
        final Activity activity = fragment.getParentActivity();
        if (activity == null) {
            return;
        }
        final AlertDialog.Builder builder = new AlertDialog.Builder(activity, fragment.getResourceProvider());
        final LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        for (int mode = 0; mode < NAMES.length; mode++) {
            if (mode == OWN && !hasBrowser()) {
                continue;
            }
            final int choice = mode;
            final RadioColorCell cell = new RadioColorCell(activity, fragment.getResourceProvider());
            cell.setPadding(dp(4), 0, dp(4), 0);
            cell.setTextAndText2AndValue(getString(NAMES[mode]), getString(EXPLANATIONS[mode]), mode == getMode());
            ThemeBind.selectorBackground(cell, Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector), Theme.RIPPLE_MASK_ALL), null, ThemeBind.of(Theme.key_listSelector));
            cell.setOnClickListener(v -> {
                builder.getDismissRunnable().run();
                WebData.getPreferences().edit().putInt(KEY_MODE, choice).apply();
                onChange.run();
            });
            layout.addView(cell);
        }
        fragment.showDialog(builder.setTitle(getString(R.string.TextGramLinks))
            .setView(layout)
            .setNegativeButton(getString(R.string.Cancel), null)
            .create());
    }

    // ---------- Abrirlos ----------

    /** Al tocar un enlace. Devuelve true si se escogió el navegador de FERAGA y ya lo abrió ahí, o en su propia app si tiene una. */
    public static boolean openOnTap(Context context, String url, boolean allowIntent) {
        return getMode() == OWN && canOpen(url) && (Browser.openInExternalApp(context, url, allowIntent) || open(url));
    }

    /** En el menú de un enlace, la otra forma de abrirlo; la primera es la de siempre. onOpen: antes de abrirlo. */
    public static void addOption(ItemOptions options, Context context, String url, Runnable onOpen) {
        if (!canOpen(url)) {
            return;
        }
        if (getMode() == OWN) {
            options.add(R.drawable.msg_openin, getString(R.string.TextGramLinkOutside), () -> {
                onOpen.run();
                Browser.openInExternalBrowser(context, url, false);
            });
        } else {
            options.add(R.drawable.textgram_tab_browser_outline, getString(R.string.TextGramLinkOwn), () -> {
                onOpen.run();
                open(url);
            });
        }
    }

    /** En una burbuja no hay dónde: es una ventana aparte, con un solo chat. */
    private static boolean canOpen(String url) {
        return hasBrowser() && WebSites.isWeb(url) && BubbleActivity.instance == null && LaunchActivity.instance != null;
    }

    private static boolean open(String url) {
        final LaunchActivity activity = LaunchActivity.instance;
        if (activity == null || activity.isFinishing()) {
            return false;
        }
        WebPages.getInstance().openLink(url);
        show(activity);
        return true;
    }

    /**
     * Pone a la vista la página abierta. Con la pantalla partida en dos sale en su pestaña, junto al chat. Si no, encima de lo que se
     * estaba viendo, para regresar con «atrás»; de todos modos se queda abierta en la pestaña.
     */
    static void show(LaunchActivity activity) {
        if (PhotoViewer.hasInstance() && PhotoViewer.getInstance().isVisible()) {
            PhotoViewer.getInstance().closePhoto(false, true);
        }
        if (ArticleViewer.hasInstance() && ArticleViewer.getInstance().isVisible()) {
            ArticleViewer.getInstance().close(false, true);
        }
        final WebPages.Screen screen = WebPages.getInstance().getScreen();
        if (activity.isSplit() && MainTabsActivity.showBrowser(activity) || screen != null && screen.getVisibleActivity() != null) {
            return;
        }
        activity.getActionBarLayout().presentFragment(new INavigationLayout.NavigationParams(new BrowserActivity(true)).setCheckPresentFromDelegate(false));
    }
}
