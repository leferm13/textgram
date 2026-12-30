/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import static org.telegram.messenger.LocaleController.getString;

import android.annotation.SuppressLint;
import android.app.Activity;
import android.content.Context;
import android.content.MutableContextWrapper;
import android.graphics.Bitmap;
import android.net.http.SslError;
import android.os.Build;
import android.os.Message;
import android.os.SystemClock;
import android.view.ContextThemeWrapper;
import android.view.MotionEvent;
import android.view.View;
import android.webkit.GeolocationPermissions;
import android.webkit.JsPromptResult;
import android.webkit.JsResult;
import android.webkit.PermissionRequest;
import android.webkit.RenderProcessGoneDetail;
import android.webkit.SslErrorHandler;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.annotation.Nullable;
import androidx.webkit.ScriptHandler;
import androidx.webkit.UserAgentMetadata;
import androidx.webkit.WebSettingsCompat;
import androidx.webkit.WebViewCompat;
import androidx.webkit.WebViewFeature;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.R;
import org.telegram.messenger.browser.Browser;
import org.telegram.ui.ActionBar.Theme;

import java.util.Collections;
import java.util.Set;

/**
 * Una página abierta. Lo que se ve lo dibuja el WebView de Android; se crea al mirar la página por primera vez y se puede soltar
 * para ahorrar memoria, porque con la dirección basta para volver a cargarla.
 */
final class WebPage {

    private static final Set<String> EVERYWHERE = Collections.singleton("*");

    private final WebPages pages;

    /** null en una ventana nueva que todavía no dice a dónde va. */
    @Nullable String url;
    String title = "";
    /** Lo que escogió la persona: vista de computadora o de teléfono. null: la que pida el sitio. */
    @Nullable Boolean desktop;

    @Nullable WebView view;
    /** De 0 a 100; en 100 ya cargó. */
    int progress = 100;
    /** Por qué no se ve la página, o null. */
    @Nullable String error;
    /** Cuándo se miró por última vez. */
    long seen;
    /** Los archivos que se están leyendo desde dentro de ella. */
    int downloads;
    /** Todavía no enseña nada. Si solo sirve para descargar un archivo o abrir otra app, se queda así y se cierra. */
    boolean empty = true;
    /** La página que la abrió, para volver a ella. */
    @Nullable WebPage opener;

    private MutableContextWrapper context;
    /** Cómo está puesta la vista ahora. */
    private boolean viewIsDesktop;
    @Nullable private ScriptHandler desktopScript;

    WebPage(WebPages pages, @Nullable String url) {
        this.pages = pages;
        this.url = url;
    }

    String getTitle() {
        return title.isEmpty() || WebSites.isWeb(title) ? WebSites.getLabel(url) : title;
    }

    boolean isDesktop() {
        return isDesktop(url);
    }

    private boolean isDesktop(String address) {
        return desktop != null ? desktop : WebSites.needsDesktop(address);
    }

    // ---------- La vista ----------

    /** La vista de la página, cargada si hacía falta. null si el teléfono no puede mostrar páginas. */
    @Nullable
    WebView getView(Activity activity) {
        if (view != null) {
            setActivity(activity);
            return view;
        }
        try {
            create(activity);
        } catch (Exception e) { // no hay Android System WebView, o se está actualizando
            FileLog.e(e);
            view = null;
            error = getString(R.string.TextGramBrowserMissing);
            return null;
        }
        if (url != null) {
            load(url);
        }
        return view;
    }

    @SuppressLint("SetJavaScriptEnabled")
    private void create(Activity activity) {
        WebPages.allowIcons();
        context = new MutableContextWrapper(null);
        setActivity(activity);
        view = new PageView(context);
        WebData.setProfile(view); // antes que cualquier otra cosa: después ya no se puede

        final WebSettings settings = view.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setAllowFileAccess(false);
        settings.setAllowContentAccess(false);
        settings.setGeolocationEnabled(false);
        settings.setSupportMultipleWindows(true);
        settings.setUseWideViewPort(true);
        settings.setLoadWithOverviewMode(true);
        settings.setBuiltInZoomControls(true);
        settings.setDisplayZoomControls(false);
        if (WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            WebViewCompat.addDocumentStartJavaScript(view, WebScripts.DOWNLOADS, EVERYWHERE);
        }
        viewIsDesktop = !isDesktop();
        setViewDesktop(isDesktop());

        view.setWebViewClient(new Client());
        view.setWebChromeClient(new Chrome());
        view.setDownloadListener((address, userAgent, disposition, mimeType, size) -> WebDownload.start(pages, this, address, disposition, mimeType, size, empty || wasJustTouched()));
        view.setOnLongClickListener(v -> pages.getScreen() != null && pages.getScreen().showPageMenu(this, ((WebView) v).getHitTestResult()));
    }

    /** null cuando esa pantalla se cierra: la página puede vivir más que ella. */
    void setActivity(@Nullable Activity activity) {
        if (context != null) {
            // de este tema saca el sitio si debe verse claro u oscuro
            final int theme = Theme.isCurrentThemeDark() ? android.R.style.Theme_DeviceDefault : android.R.style.Theme_DeviceDefault_Light;
            context.setBaseContext(new ContextThemeWrapper(activity != null ? activity : ApplicationLoader.applicationContext, theme));
        }
    }

    boolean belongsTo(Activity activity) {
        return context != null && AndroidUtilities.findActivity(context) == activity;
    }

    private void setViewDesktop(boolean value) {
        if (viewIsDesktop == value) {
            return;
        }
        viewIsDesktop = value;
        final WebSettings settings = view.getSettings();
        settings.setUserAgentString(WebSites.getUserAgent(WebSettings.getDefaultUserAgent(ApplicationLoader.applicationContext), value, AndroidUtilities.isTablet()));
        if (WebViewFeature.isFeatureSupported(WebViewFeature.USER_AGENT_METADATA)) {
            WebSettingsCompat.setUserAgentMetadata(settings, new UserAgentMetadata.Builder(WebSettingsCompat.getUserAgentMetadata(settings))
                .setMobile(!value && !AndroidUtilities.isTablet())
                .setPlatform(value ? "Linux" : "Android")
                .build());
        }
        if (desktopScript != null) {
            desktopScript.remove();
            desktopScript = null;
        }
        if (value && WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
            desktopScript = WebViewCompat.addDocumentStartJavaScript(view, WebScripts.DESKTOP, EVERYWHERE);
        }
    }

    void load(String address) {
        url = address;
        error = null;
        if (view != null) {
            view.stopLoading();
            setViewDesktop(isDesktop());
            view.loadUrl(address);
        }
        pages.onPageChanged(this);
    }

    void reload() {
        if (view != null && error == null) {
            view.reload();
        } else if (url != null) {
            load(url);
        }
    }

    boolean canGoBack() {
        return view != null && view.canGoBack();
    }

    boolean goBack() {
        if (!canGoBack()) {
            return false;
        }
        error = null;
        view.goBack();
        pages.onPageChanged(this);
        return true;
    }

    /** Suelta la vista. La página sigue en la lista y se vuelve a cargar cuando se mire. */
    void release() {
        if (view == null) {
            return;
        }
        final WebView old = view;
        view = null;
        desktopScript = null;
        progress = 100;
        AndroidUtilities.removeFromParent(old);
        old.destroy();
        context = null;
    }

    /** Con false, si al teléfono le falta memoria, Android puede cerrar el proceso que dibuja las páginas antes que la app. */
    void setImportant(boolean value) {
        if (view != null && Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            view.setRendererPriorityPolicy(value ? WebView.RENDERER_PRIORITY_IMPORTANT : WebView.RENDERER_PRIORITY_WAIVED, !value);
        }
    }

    /** true si la persona acaba de tocar la página: lo que esta pida es por eso. */
    boolean wasJustTouched() {
        return wasTouched(5_000);
    }

    boolean wasTouched(int within) {
        return view instanceof PageView && SystemClock.elapsedRealtime() - ((PageView) view).touched < within;
    }

    private static class PageView extends WebView {

        private long touched = -1_000_000;

        PageView(Context context) {
            super(context);
        }

        @SuppressLint("ClickableViewAccessibility")
        @Override
        public boolean onTouchEvent(MotionEvent event) {
            touched = SystemClock.elapsedRealtime();
            return super.onTouchEvent(event);
        }
    }

    // ---------- A dónde va ----------

    /** Devuelve true si la página no debe ir ahí por su cuenta. */
    private boolean navigate(String target, boolean mainFrame, boolean gesture) {
        final boolean web = WebSites.isWeb(target);
        if (target.startsWith("about:") || target.startsWith("blob:") || target.startsWith("data:")) {
            return false;
        }
        if (!mainFrame) {
            return !web;
        }
        if (web && !(gesture && Browser.isInternalUrl(target, null))) {
            // WebView pide la primera dirección de una ventana nueva sin los ajustes de la vista, así que se pide otra vez
            if (url == null || isDesktop(target) != viewIsDesktop) {
                later(() -> load(target));
                return true;
            }
            return false;
        }
        final Activity activity = pages.getActivity(this);
        if (gesture && activity != null) {
            final String fallback = WebPrompts.openOutside(activity, target);
            if (fallback != null) {
                later(() -> load(fallback));
                return true;
            }
        }
        if (empty) {
            later(() -> pages.close(this));
        }
        return true;
    }

    /** Cuando WebView termine lo que está haciendo: si a media pregunta se le pide otra dirección, o se le quita la vista, cierra la app. */
    private static void later(Runnable action) {
        AndroidUtilities.runOnUIThread(action);
    }

    private class Client extends WebViewClient {

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
            return navigate(request.getUrl().toString(), request.isForMainFrame(), empty || request.hasGesture() || request.isRedirect() && wasJustTouched());
        }

        @Override
        public boolean shouldOverrideUrlLoading(WebView view, String address) { // en Android 6
            return navigate(address, true, empty || wasJustTouched());
        }

        @Override
        public void onPageStarted(WebView view, String address, Bitmap icon) {
            if (WebSites.isWeb(address)) {
                url = address;
            }
            if (!address.startsWith("about:")) {
                empty = false;
            }
            error = null;
            progress = 0;
            if (!WebViewFeature.isFeatureSupported(WebViewFeature.DOCUMENT_START_SCRIPT)) {
                view.evaluateJavascript(WebScripts.DOWNLOADS, null);
                if (viewIsDesktop) {
                    view.evaluateJavascript(WebScripts.DESKTOP, null);
                }
            }
            pages.onPageChanged(WebPage.this);
        }

        @Override
        public void doUpdateVisitedHistory(WebView view, String address, boolean isReload) {
            if (WebSites.isWeb(address) && !address.equals(url)) {
                url = address;
                pages.onPageChanged(WebPage.this);
            }
        }

        @Override
        public void onPageFinished(WebView view, String address) {
            progress = 100;
            pages.onPageChanged(WebPage.this);
        }

        @Override
        public void onReceivedError(WebView view, WebResourceRequest request, WebResourceError reason) {
            if (request.isForMainFrame()) {
                setError(getString(R.string.TextGramBrowserErrorText) + "\n\n" + reason.getDescription());
            }
        }

        @Override
        public void onReceivedSslError(WebView view, SslErrorHandler handler, SslError reason) {
            handler.cancel();
            if (WebSites.getHost(reason.getUrl()).equals(WebSites.getHost(url))) {
                setError(getString(R.string.TextGramBrowserNotSafe));
            }
        }

        @Override
        public boolean onRenderProcessGone(WebView view, RenderProcessGoneDetail detail) {
            // Android cerró el proceso que dibuja las páginas: esta vista ya no sirve, pero la app sigue
            final boolean crashed = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && detail != null && detail.didCrash();
            release();
            if (crashed) {
                error = getString(R.string.TextGramBrowserCrashed);
            }
            pages.onPageLost(WebPage.this);
            return true;
        }
    }

    private void setError(String text) {
        error = text;
        progress = 100;
        pages.onPageChanged(this);
    }

    private class Chrome extends WebChromeClient {

        @Override
        public void onProgressChanged(WebView view, int newProgress) {
            progress = newProgress;
            pages.onPageChanged(WebPage.this);
        }

        @Override
        public void onReceivedTitle(WebView view, String newTitle) {
            if (error == null && newTitle != null && !newTitle.equals(title) && !newTitle.startsWith("about:")) {
                title = newTitle;
                pages.onPageChanged(WebPage.this);
            }
        }

        @Override
        public void onReceivedIcon(WebView view, Bitmap icon) {
            pages.setIcon(url, icon);
        }

        @Override
        public boolean onCreateWindow(WebView view, boolean isDialog, boolean isUserGesture, Message resultMsg) {
            final Activity activity = pages.getActivity(WebPage.this);
            if (!isUserGesture || activity == null) {
                return false; // una página no puede llenar el navegador de ventanas
            }
            final WebPage page = pages.openWindow(WebPage.this);
            final WebView window = page.getView(activity);
            if (window == null) {
                pages.close(page);
                return false;
            }
            ((WebView.WebViewTransport) resultMsg.obj).setWebView(window);
            resultMsg.sendToTarget();
            return true;
        }

        @Override
        public void onCloseWindow(WebView window) {
            later(() -> pages.close(WebPage.this));
        }

        @Override
        public boolean onShowFileChooser(WebView view, ValueCallback<android.net.Uri[]> callback, FileChooserParams params) {
            return pages.prompts.chooseFiles(pages.getActivity(WebPage.this), callback, params);
        }

        @Override
        public void onPermissionRequest(PermissionRequest request) {
            pages.prompts.askPermission(pages.getActivity(WebPage.this), request);
        }

        @Override
        public void onPermissionRequestCanceled(PermissionRequest request) {
            pages.prompts.cancelPermission(request);
        }

        @Override
        public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
            callback.invoke(origin, false, false);
        }

        @Override
        public boolean onJsAlert(WebView view, String address, String message, JsResult result) {
            return pages.prompts.showDialog(pages.getActivity(WebPage.this), address, message, false, null, result);
        }

        @Override
        public boolean onJsConfirm(WebView view, String address, String message, JsResult result) {
            return pages.prompts.showDialog(pages.getActivity(WebPage.this), address, message, true, null, result);
        }

        @Override
        public boolean onJsPrompt(WebView view, String address, String message, String defaultValue, JsPromptResult result) {
            return pages.prompts.showDialog(pages.getActivity(WebPage.this), address, message, true, defaultValue == null ? "" : defaultValue, result);
        }

        @Override
        public boolean onJsBeforeUnload(WebView view, String address, String message, JsResult result) {
            result.confirm();
            return true;
        }

        @Override
        public void onShowCustomView(View video, CustomViewCallback callback) {
            if (pages.getScreen() == null) {
                callback.onCustomViewHidden();
            } else {
                pages.getScreen().showVideo(video, callback);
            }
        }

        @Override
        public void onHideCustomView() {
            if (pages.getScreen() != null) {
                pages.getScreen().hideVideo();
            }
        }
    }
}
