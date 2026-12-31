/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.web;

import android.app.Activity;
import android.app.Application;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebIconDatabase;
import android.webkit.WebView;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.web.WebMetadataCache;

import java.util.ArrayList;

import mx.textgram.premium.FeatureGate;
import mx.textgram.premium.PlanCatalog;

/**
 * Las páginas abiertas en la pestaña del navegador y los accesos guardados.
 *
 * Viven aquí y no en la pantalla, que se vuelve a crear al cambiar de cuenta o de tema: por eso una página sigue abierta, con su
 * sesión iniciada, aunque la persona se vaya a sus chats. Si Android cierra la app, al volver se recuerda cuáles eran y cada una se
 * carga otra vez cuando se mira. Son las mismas para todas las cuentas de Telegram.
 */
public final class WebPages {

    /** La pantalla que las muestra. */
    interface Screen {
        /** null si ahora no se ve: a una página que quedó en otra pestaña no se le deja abrir avisos ni pedir nada. */
        @Nullable Activity getVisibleActivity();

        /** Cambió el título, la dirección, el avance o el error de una página. */
        void onPageChanged(WebPage page);

        /** Se abrió, se cerró o se escogió otra. */
        void onPagesChanged();

        boolean showPageMenu(WebPage page, WebView.HitTestResult target);

        void showVideo(View video, WebChromeClient.CustomViewCallback callback);

        void hideVideo();
    }

    static final class Shortcut {
        final String url;
        final String name;

        Shortcut(String url, String name) {
            this.url = url;
            this.name = name;
        }
    }

    /** Las que se quedan cargadas a la vez. Las demás se vuelven a cargar cuando se miran. */
    private static final int MAX_LOADED = 3;
    private static final int MAX_OPEN = 20;

    private static final String KEY_PAGES = "pages";
    private static final String KEY_CURRENT = "current";
    private static final String KEY_SHORTCUTS = "shortcuts";
    private static final String KEY_USED = "used";

    private static final ArrayList<Runnable> counterListeners = new ArrayList<>();
    private static int counter;

    private static WebPages instance;

    public static WebPages getInstance() {
        if (instance == null) {
            instance = new WebPages();
        }
        return instance;
    }

    final WebPrompts prompts = new WebPrompts();
    /** De la última que se abrió a la primera. */
    private final ArrayList<WebPage> pages = new ArrayList<>();
    private final ArrayList<Shortcut> shortcuts = new ArrayList<>();
    /** La que se está viendo; null si se ve el inicio del navegador. */
    @Nullable private WebPage current;
    @Nullable private Screen screen;
    private boolean saveScheduled;
    private final Runnable saver = this::save;

    private WebPages() {
        load();
        WebMetadataCache.getInstance().load();
        ((Application) ApplicationLoader.applicationContext).registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
                for (WebPage page : pages) {
                    if (page.belongsTo(activity)) {
                        page.setActivity(null);
                    }
                }
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
                if (hasLoaded()) { // Android puede cerrar la app en cualquier momento
                    save();
                    WebData.flush();
                }
                setImportant(activity, false);
            }

            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
                setImportant(activity, true);
            }

            private void setImportant(Activity activity, boolean value) {
                if (activity instanceof LaunchActivity) {
                    for (WebPage page : pages) {
                        page.setImportant(value);
                    }
                }
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
            }

            @Override
            public void onActivityPaused(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) {
            }
        });
    }

    // ---------- La pantalla ----------

    void setScreen(Screen screen) {
        this.screen = screen;
    }

    void removeScreen(Screen screen) {
        if (this.screen == screen) {
            this.screen = null;
        }
    }

    @Nullable
    Screen getScreen() {
        return screen;
    }

    /** Para enseñarle algo a la persona a nombre de esa página; null si no la está viendo. */
    @Nullable
    Activity getActivity(WebPage page) {
        return screen == null || page != current ? null : screen.getVisibleActivity();
    }

    // ---------- Las páginas ----------

    ArrayList<WebPage> getPages() {
        return pages;
    }

    @Nullable
    WebPage getCurrent() {
        return current;
    }

    /** Si hay una página para enseñarla encima de otra pantalla. */
    public static boolean canShowPage() {
        return FeatureGate.isOpen(PlanCatalog.Feature.BROWSER) && getInstance().current != null;
    }

    /** true si hay algo guardado en este teléfono: páginas, o lo que dejaron los sitios. */
    public static boolean hasData() {
        final SharedPreferences preferences = WebData.getPreferences();
        return preferences.getBoolean(KEY_USED, preferences.getString(KEY_PAGES, "").length() > 2);
    }

    /** Suelta las páginas sin olvidar cuáles eran: se cargan otra vez si se vuelven a ver. */
    static void sleep() {
        if (instance != null) {
            for (WebPage page : instance.pages) {
                page.release();
            }
            instance.save();
            instance.checkCounter();
        }
    }

    void open(String url) {
        add(new WebPage(this, url));
    }

    /** Un acceso regresa a su página si ya estaba abierta. */
    void open(Shortcut shortcut) {
        for (WebPage page : pages) {
            if (WebSites.getHost(page.url).equals(WebSites.getHost(shortcut.url))) {
                show(page);
                return;
            }
        }
        open(shortcut.url);
    }

    /** Un enlace regresa a su página si ya estaba abierta. */
    void openLink(String url) {
        for (WebPage page : pages) {
            if (url.equals(page.url)) {
                show(page);
                if (page.error != null) {
                    page.load(url);
                }
                return;
            }
        }
        open(url);
    }

    /** Una ventana que pidió otra página: ella misma dirá a dónde va. */
    WebPage openWindow(WebPage opener) {
        final WebPage page = new WebPage(this, null);
        page.opener = opener;
        add(page);
        return page;
    }

    private void add(WebPage page) {
        WebData.getPreferences().edit().putBoolean(KEY_USED, true).apply();
        pages.add(0, page);
        if (pages.size() > MAX_OPEN) {
            WebPage oldest = null;
            for (WebPage other : pages) {
                if (other != page && other != page.opener && (oldest == null || goesFirst(other, oldest))) {
                    oldest = other;
                }
            }
            pages.remove(oldest);
            oldest.release();
        }
        show(page);
    }

    void show(@Nullable WebPage page) {
        current = page;
        if (page != null) {
            page.seen = System.currentTimeMillis();
        }
        releaseOldest();
        save();
        if (screen != null) {
            screen.onPagesChanged();
        }
    }

    void close(WebPage page) {
        if (!pages.remove(page)) {
            return;
        }
        if (current == page) {
            current = pages.contains(page.opener) ? page.opener : null;
        }
        final Screen screen = this.screen;
        if (screen != null) {
            screen.onPagesChanged(); // que primero la quite de la pantalla
        }
        page.release();
        save();
        checkCounter();
    }

    /** Primero se va la que lleva más tiempo sin mirarse. Las de los accesos, como WhatsApp Web, al final: se espera que sigan ahí. */
    private boolean goesFirst(WebPage page, WebPage other) {
        final boolean kept = hasShortcut(page);
        return kept != hasShortcut(other) ? !kept : page.seen <= other.seen;
    }

    private boolean hasShortcut(WebPage page) {
        for (Shortcut shortcut : shortcuts) {
            if (WebSites.getHost(shortcut.url).equals(WebSites.getHost(page.url))) {
                return true;
            }
        }
        return false;
    }

    private void releaseOldest() {
        while (true) {
            int loaded = current != null && current.view == null ? 1 : 0; // la que está por cargarse
            WebPage oldest = null;
            for (WebPage page : pages) {
                if (page.view != null) {
                    loaded++;
                    if (page != current && page.downloads == 0 && (oldest == null || goesFirst(page, oldest))) {
                        oldest = page;
                    }
                }
            }
            if (loaded <= MAX_LOADED || oldest == null) {
                return;
            }
            oldest.release();
        }
    }

    private boolean hasLoaded() {
        for (WebPage page : pages) {
            if (page.view != null) {
                return true;
            }
        }
        return false;
    }

    void onPageChanged(WebPage page) {
        if (!saveScheduled) { // hay páginas que cambian su título a cada rato
            saveScheduled = true;
            AndroidUtilities.runOnUIThread(saver, 2000);
        }
        checkCounter();
        if (screen != null) {
            screen.onPageChanged(page);
        }
    }

    /** Android cerró el proceso que dibuja las páginas: la que se está viendo se carga de nuevo. */
    void onPageLost(WebPage page) {
        checkCounter();
        if (screen != null && page == current) {
            screen.onPagesChanged();
        }
    }

    void onThemeChanged(@Nullable Activity activity) {
        for (WebPage page : pages) {
            if (page.view != null) {
                page.setActivity(activity);
            }
        }
    }

    // ---------- Lo que está sin leer ----------

    /** La barra de pestañas muestra cuánto hay sin leer en las páginas abiertas. */
    public static void addCounterListener(Runnable listener) {
        counterListeners.add(listener);
    }

    public static void removeCounterListener(Runnable listener) {
        counterListeners.remove(listener);
    }

    /** La suma de lo que cada página dice en su título. */
    public static int getCounter() {
        return counter;
    }

    private void checkCounter() {
        int sum = 0;
        for (WebPage page : pages) {
            if (page.view != null) {
                sum += WebSites.getCounter(page.title);
            }
        }
        if (counter != sum) {
            counter = sum;
            for (Runnable listener : counterListeners) {
                listener.run();
            }
        }
    }

    // ---------- Íconos ----------

    /** Sin esto WebView no baja los íconos de los sitios. */
    @SuppressWarnings("deprecation")
    static void allowIcons() {
        try {
            WebIconDatabase.getInstance().open(ApplicationLoader.getFilesDirFixed().getAbsolutePath());
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    void setIcon(String url, @Nullable Bitmap icon) {
        final String host = WebSites.getHost(url);
        if (icon == null || host.isEmpty()) {
            return;
        }
        final WebMetadataCache.WebMetadata known = getMetadata(host);
        if (known != null && known.favicon != null && known.favicon.getWidth() >= icon.getWidth()) {
            return;
        }
        final WebMetadataCache.WebMetadata metadata = new WebMetadataCache.WebMetadata();
        metadata.domain = host;
        metadata.favicon = icon;
        WebMetadataCache.getInstance().save(metadata);
        if (screen != null) {
            screen.onPagesChanged();
        }
    }

    @Nullable
    static Bitmap getIcon(String url) {
        final WebMetadataCache.WebMetadata metadata = getMetadata(WebSites.getHost(url));
        return metadata == null ? null : metadata.favicon;
    }

    private static WebMetadataCache.WebMetadata getMetadata(String host) {
        return WebMetadataCache.getInstance().get(host);
    }

    // ---------- Accesos ----------

    ArrayList<Shortcut> getShortcuts() {
        return shortcuts;
    }

    @Nullable
    Shortcut findShortcut(String url) {
        for (Shortcut shortcut : shortcuts) {
            if (shortcut.url.equals(url)) {
                return shortcut;
            }
        }
        return null;
    }

    void addShortcut(String url, String name) {
        shortcuts.add(new Shortcut(url, name));
        save();
    }

    void removeShortcut(Shortcut shortcut) {
        shortcuts.remove(shortcut);
        save();
        if (screen != null) {
            screen.onPagesChanged();
        }
    }

    // ---------- Lo que se recuerda ----------

    private void load() {
        final SharedPreferences preferences = WebData.getPreferences();
        try {
            final JSONArray list = new JSONArray(preferences.getString(KEY_PAGES, "[]"));
            for (int a = 0; a < list.length(); a++) {
                final JSONObject object = list.getJSONObject(a);
                final WebPage page = new WebPage(this, object.getString("url"));
                page.title = object.optString("title");
                page.seen = object.optLong("seen");
                page.desktop = object.has("desktop") ? object.getBoolean("desktop") : null;
                pages.add(page);
            }
            final int index = preferences.getInt(KEY_CURRENT, -1);
            current = index >= 0 && index < pages.size() ? pages.get(index) : null;

            if (preferences.contains(KEY_SHORTCUTS)) {
                final JSONArray saved = new JSONArray(preferences.getString(KEY_SHORTCUTS, "[]"));
                for (int a = 0; a < saved.length(); a++) {
                    final JSONObject object = saved.getJSONObject(a);
                    shortcuts.add(new Shortcut(object.getString("url"), object.getString("name")));
                }
            } else {
                shortcuts.add(new Shortcut(WebSites.WHATSAPP, "WhatsApp Web"));
            }
        } catch (JSONException e) {
            FileLog.e(e);
        }
    }

    private void save() {
        AndroidUtilities.cancelRunOnUIThread(saver);
        saveScheduled = false;
        try {
            final JSONArray list = new JSONArray();
            int index = -1;
            for (WebPage page : pages) {
                if (!WebSites.isWeb(page.url)) {
                    continue;
                }
                if (page == current) {
                    index = list.length();
                }
                final JSONObject object = new JSONObject().put("url", page.url).put("title", page.title).put("seen", page.seen);
                if (page.desktop != null) {
                    object.put("desktop", page.desktop.booleanValue());
                }
                list.put(object);
            }
            final JSONArray saved = new JSONArray();
            for (Shortcut shortcut : shortcuts) {
                saved.put(new JSONObject().put("url", shortcut.url).put("name", shortcut.name));
            }
            WebData.getPreferences().edit()
                .putString(KEY_PAGES, list.toString())
                .putInt(KEY_CURRENT, index)
                .putString(KEY_SHORTCUTS, saved.toString())
                .apply();
        } catch (JSONException e) {
            FileLog.e(e);
        }
    }

    /** Cierra todas las páginas y borra lo que los sitios guardaron. Los accesos se quedan. */
    void clear(Activity activity, Runnable done) {
        final WebPage last = pages.isEmpty() ? new WebPage(this, null) : pages.get(0);
        final ArrayList<WebPage> closed = new ArrayList<>(pages);
        pages.clear();
        current = null;
        if (screen != null) {
            screen.onPagesChanged();
        }
        for (WebPage page : closed) {
            if (page != last) {
                page.release();
            }
        }
        save();
        checkCounter();
        WebPrompts.forgetPermissions();
        WebData.getPreferences().edit().putBoolean(KEY_USED, false).apply();
        if (last.view == null) {
            last.url = null; // solo se necesita la vista
        }
        final WebView view = last.getView(activity);
        if (view == null) {
            last.release();
            done.run();
            return;
        }
        view.stopLoading();
        WebData.clear(view, () -> AndroidUtilities.runOnUIThread(() -> {
            last.release();
            done.run();
        }));
    }
}
