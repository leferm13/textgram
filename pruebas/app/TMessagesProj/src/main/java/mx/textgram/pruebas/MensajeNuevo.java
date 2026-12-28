/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.pruebas;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;

import org.telegram.messenger.ApplicationLoader;

/**
 * Hace como que llega un mensaje por Firebase, que también despierta a la app cuando está cerrada o congelada:
 * am broadcast -n mx.feraga.app/mx.textgram.pruebas.MensajeNuevo --el chat 9001 --es texto Hola
 */
public final class MensajeNuevo extends BroadcastReceiver {

    @Override
    public void onReceive(Context context, Intent intent) {
        ApplicationLoader.postInitApplication();
        DatosDePrueba.llegar(intent.getIntExtra("cuenta", 0), intent.getLongExtra("chat", 9001), intent.getStringExtra("texto"));
    }
}
