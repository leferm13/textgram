/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import android.app.Activity;
import android.app.Application;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.Window;
import android.view.WindowManager;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import org.json.JSONException;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.UserConfig;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.Forum.ForumUtilities;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.MainTabsActivity;

import java.util.List;

import mx.textgram.notes.Note;
import mx.textgram.notes.NoteEditActivity;
import mx.textgram.notes.NotesStore;
import mx.textgram.web.BrowserActivity;
import mx.textgram.web.WebPages;

/**
 * Dónde iba la persona, para que regrese ahí aunque el teléfono haya cerrado la app mientras usaba otra.
 *
 * Android devuelve el chat que guarda LaunchActivity, pero solo si cerró la app para liberar memoria. Los ahorradores de batería de
 * varias marcas la detienen por completo: eso se pierde y la app empezaba en la lista de chats. Por eso se anota aparte, junto con lo
 * que LaunchActivity no guarda: la pestaña, la nota abierta y la página que estuviera encima.
 *
 * Solo cuenta si la app se cerró sin que la persona lo pidiera: se olvida al regresar a ella y cuando la quita de las apps recientes.
 * Y se usa una sola vez, para que un chat que hiciera fallar la app no la vuelva a cerrar cada vez que se abre.
 */
public final class LastPlace {

    private static final String KEY = "lastPlace";
    /** Más tarde ya no se viene a seguir con lo mismo. */
    private static final long VALID_FOR = 6 * 60 * 60 * 1000L;

    private LastPlace() {
    }

    private static SharedPreferences getPreferences() {
        return ApplicationLoader.applicationContext.getSharedPreferences("textgram", Context.MODE_PRIVATE);
    }

    /** Se llama una vez, al arrancar la app. */
    public static void watch(Application app) {
        app.registerActivityLifecycleCallbacks(new Application.ActivityLifecycleCallbacks() {
            /* Si el teléfono va lento, a onActivityStopped puede no llegar */
            @Override
            public void onActivityPaused(@NonNull Activity activity) {
                if (activity instanceof LaunchActivity && !activity.isFinishing()) {
                    save((LaunchActivity) activity);
                }
            }

            @Override
            public void onActivityResumed(@NonNull Activity activity) {
                if (activity instanceof LaunchActivity) {
                    forget();
                }
            }

            @Override
            public void onActivityDestroyed(@NonNull Activity activity) {
                if (activity instanceof LaunchActivity && activity.isFinishing()) {
                    forget();
                }
            }

            @Override
            public void onActivityCreated(@NonNull Activity activity, @Nullable Bundle state) {
            }

            @Override
            public void onActivityStarted(@NonNull Activity activity) {
            }

            @Override
            public void onActivityStopped(@NonNull Activity activity) {
            }

            @Override
            public void onActivitySaveInstanceState(@NonNull Activity activity, @NonNull Bundle state) {
            }
        });
    }

    private static void forget() {
        if (getPreferences().contains(KEY)) {
            getPreferences().edit().remove(KEY).apply();
        }
    }

    private static void save(LaunchActivity activity) {
        try {
            final JSONObject place = new JSONObject();
            for (BaseFragment fragment : activity.getOpenFragments()) { // de la de más abajo a la de más arriba
                if (fragment instanceof MainTabsActivity) {
                    place.put("tab", ((MainTabsActivity) fragment).getShownTab());
                } else if (fragment instanceof ChatActivity) {
                    save(place, (ChatActivity) fragment);
                } else if (fragment instanceof NoteEditActivity) {
                    place.put("note", ((NoteEditActivity) fragment).getNoteId());
                } else if (fragment instanceof BrowserActivity) {
                    place.put("page", true);
                }
            }
            place.put("account", UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId());
            place.put("time", System.currentTimeMillis());
            getPreferences().edit().putString(KEY, place.toString()).apply();
        } catch (JSONException e) {
            FileLog.e(e);
        }
    }

    /** Los mensajes programados, los comentarios y otras vistas de un chat no se anotan: se regresa al chat desde el que se abrieron. */
    private static void save(JSONObject place, ChatActivity chat) throws JSONException {
        if (chat.getChatMode() != ChatActivity.MODE_DEFAULT || chat.isThreadChat() && !chat.isTopic) {
            return;
        }
        for (String below : new String[]{"user", "chat", "secret", "topic", "note", "page"}) { // lo que quedó debajo de este
            place.remove(below);
        }
        if (chat.getCurrentEncryptedChat() != null) {
            place.put("secret", chat.getCurrentEncryptedChat().id);
        } else if (chat.getCurrentUser() != null) {
            place.put("user", chat.getCurrentUser().id);
        } else if (chat.getCurrentChat() != null) {
            place.put("chat", chat.getCurrentChat().id);
            if (chat.isTopic) {
                place.put("topic", chat.getTopicId());
            }
        }
    }

    /**
     * Se llama al crear la pantalla principal, después de poner las pestañas y, si Android lo guardó, el chat.
     *
     * @param savedBySystem true si Android guardó el estado: entonces quien cerró la app fue el teléfono
     */
    public static void restore(LaunchActivity activity, boolean savedBySystem) {
        if (savedBySystem) {
            keepKeyboardHidden(activity);
        }
        final String text = getPreferences().getString(KEY, null);
        if (text == null) {
            return;
        }
        getPreferences().edit().remove(KEY).commit(); // que quede escrito antes de abrir nada
        try {
            final JSONObject place = new JSONObject(text);
            final long time = place.getLong("time");
            if (place.getLong("account") == UserConfig.getInstance(UserConfig.selectedAccount).getClientUserId()
                && (savedBySystem || isOpenedByPerson(activity.getIntent()) && System.currentTimeMillis() - time < VALID_FOR && !ExitReasons.wasRemovedSince(time))) {
                restore(activity, place);
            }
        } catch (JSONException e) {
            FileLog.e(e);
        }
    }

    /** Desde su ícono o desde las apps recientes. Si llegó por un aviso o un enlace, va a donde este diga. */
    private static boolean isOpenedByPerson(Intent intent) {
        return intent == null || Intent.ACTION_MAIN.equals(intent.getAction()) || (intent.getFlags() & Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) != 0;
    }

    /** Al crear una pantalla que tiene dónde escribir, Android saca el teclado, que taparía medio chat. */
    private static void keepKeyboardHidden(Activity activity) {
        final Window window = activity.getWindow();
        window.getDecorView().post(() -> window.setSoftInputMode(window.getAttributes().softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_ADJUST | WindowManager.LayoutParams.SOFT_INPUT_STATE_HIDDEN));
    }

    private static void restore(LaunchActivity activity, JSONObject place) {
        keepKeyboardHidden(activity);
        final INavigationLayout layout = activity.getActionBarLayout();
        final List<BaseFragment> fragments = activity.getOpenFragments();
        if (fragments.get(0) instanceof MainTabsActivity) {
            ((MainTabsActivity) fragments.get(0)).showTab(place.optInt("tab"));
        }
        if (fragments.size() == 1) { // Android no guardó nada de lo que iba encima
            final ChatActivity chat = getChat(place);
            if (chat != null) {
                layout.addFragmentToStack(chat);
            }
        }
        if (place.has("page") && WebPages.canShowPage()) {
            layout.addFragmentToStack(new BrowserActivity(true)); // si ya cabe junto al chat, ella sola se pasa a su pestaña
        }
        final long noteId = place.optLong("note");
        if (noteId != 0) {
            final int open = activity.getOpenFragments().size();
            NotesStore.getInstance().whenLoaded(() -> {
                final Note note = NotesStore.getInstance().get(noteId);
                if (note != null && !activity.isFinishing() && activity.getOpenFragments().size() == open) { // no se ha ido a otro lado
                    layout.presentFragment(new INavigationLayout.NavigationParams(new NoteEditActivity(note)).setNoAnimation(true));
                }
            });
        }
    }

    @Nullable
    private static ChatActivity getChat(JSONObject place) {
        final Bundle args = new Bundle();
        if (place.has("secret")) {
            args.putInt("enc_id", place.optInt("secret"));
        } else if (place.has("user")) {
            args.putLong("user_id", place.optLong("user"));
        } else if (place.has("chat")) {
            args.putLong("chat_id", place.optLong("chat"));
        } else {
            return null;
        }
        final ChatActivity chat = new ChatActivity(args);
        if (place.has("topic")) {
            ForumUtilities.applyTopic(chat, MessagesStorage.TopicKey.of(-place.optLong("chat"), place.optLong("topic")));
        }
        return chat;
    }
}
