/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.pruebas;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FileLoader;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.NotificationsController;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tgnet.tl.TL_stories;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;

/**
 * Solo existe en la versión de prueba (ver pruebas/): una cuenta y unos chats inventados que se escriben en la base de datos
 * de la app, para ver las pantallas en un teléfono virtual sin entrar a Telegram ni usar la cuenta de nadie.
 */
public final class DatosDePrueba {

    private static final long YO = 9000;

    private static TLRPC.TL_messages_dialogs datos = new TLRPC.TL_messages_dialogs();
    private static final ArrayList<TLRPC.Message> conversacion = new ArrayList<>();
    private static int ahora;
    private static int mensaje = 100;

    private DatosDePrueba() {
    }

    /** Antes de que la app lea la cuenta guardada. */
    public static void preparar() {
        try {
            if ("si".equals(leer("debug.feraga.tresrenglones"))) { // como en Ajustes → Chats → Lista de chats
                SharedConfig.useThreeLinesLayout = true;
            }
            if ("alta".equals(leer("debug.feraga.clase"))) {
                SharedConfig.overrideDevicePerformanceClass(SharedConfig.PERFORMANCE_CLASS_HIGH);
            }
            if ("si".equals(leer("debug.feraga.vacia"))) { // como recién instalada
                return;
            }
            final UserConfig config = UserConfig.getInstance(0);
            config.loadConfig();
            if (config.getCurrentUser() == null) {
                crear(config);
            }
            final String cuentas = leer("debug.feraga.cuentas");
            for (int a = 1; cuentas.matches("\\d+") && a < Integer.parseInt(cuentas); a++) {
                UserConfig.getInstance(a).loadConfig();
                if (UserConfig.getInstance(a).getCurrentUser() == null) {
                    crearOtra(a);
                }
            }
            anotarPrimeraCarga();
            AndroidUtilities.runOnUIThread(DatosDePrueba::ponerRecibidos, 2500);
            if ("si".equals(leer("debug.feraga.historias"))) {
                AndroidUtilities.runOnUIThread(DatosDePrueba::ponerHistorias, 2500);
            }
        } catch (Exception e) {
            FileLog.e(e);
            throw new RuntimeException(e);
        }
    }

    private static void crear(UserConfig config) {
        ahora = (int) (System.currentTimeMillis() / 1000);
        final TLRPC.TL_user yo = usuario(YO, "Persona", "De Prueba", false);
        yo.self = true;
        yo.premium = "si".equals(leer("debug.feraga.premium"));

        chat(usuario(9001, "Ana", "Torres", true), "¿Nos vemos a las 6 en el café de siempre?", 2, 4, true, false);
        chat(grupo(8001, "Familia Torres", false), "Mamá: Ya puse el pastel en el horno", 7, 11, true, false);
        chat(usuario(9002, "Luis", "Herrera", true), "Te mandé el contrato firmado en PDF", 0, 19, false, true);
        chat(canal(7001, "Noticias de Morelia"), "Mañana habrá cierre en la avenida Camelinas de 7 a 11 de la mañana", 14, 26, false, false);
        chat(usuario(9003, "Sofía", "Ruiz", true), "Gracias, me sirvió mucho 😊", 0, 41, false, false);
        chat(grupo(8002, "Ventas Bajío", false), "El cliente de León confirmó el pedido", 0, 55, false, false);
        chat(usuario(9004, "Diego", "Luna", true), "Sale, lo reviso y te digo", 0, 73, false, true);
        datos.messages.get(datos.messages.size() - 1).noforwards = true; // protegido: no se puede copiar, reenviar ni guardar
        chat(usuario(9005, "Valeria", "Peña", true), "Foto de la fachada nueva", 1, 95, false, false);
        final TLRPC.TL_channel conTemas = grupo(8003, "Vecinos Calle 5", false);
        conTemas.forum = true; // al tocarlo, la lista se hace angosta y los temas se abren a un lado
        chat(conTemas, "Rosa: ¿Alguien tiene el número del plomero?", 0, 130, false, false);
        chat(canal(7002, "Recetas de la semana"), "Caldo tlalpeño en 40 minutos, paso a paso", 0, 170, false, false);
        chat(usuario(9006, "Carlos", "Méndez", true), "Llego en 10 minutos", 0, 215, false, false);
        chat(grupo(8004, "Fut de los jueves", false), "Beto: Faltan dos para completar", 0, 260, false, false);
        chat(usuario(9007, "Doctora", "Ramírez", false), "Su cita quedó para el lunes a las 9:30", 0, 330, false, false);
        for (int i = 1; i <= 14; i++) {
            chat(usuario(9100 + i, "Contacto", String.valueOf(i), i % 2 == 0), "Mensaje de prueba número " + i, i % 5 == 0 ? i : 0, 400 + i * 190, false, i % 3 == 0);
        }
        if ("si".equals(leer("debug.feraga.muchos"))) { // más de los que la app lee de una vez
            for (int i = 1; i <= 150; i++) {
                chat(usuario(9300 + i, "Viejo", String.valueOf(i), false), "Mensaje viejo número " + i, 0, 10_000 + i * 60, false, false);
            }
        }
        final TLRPC.TL_channel queCobra = grupo(8005, "Asesoría con costo", false); // pide estrellas por cada mensaje
        queCobra.send_paid_messages_stars = 10;
        queCobra.flags2 |= 16384;
        chat(queCobra, "Escribe aquí tu pregunta", 0, 9000, false, false);

        // una conversación con la primera persona
        final String[] textos = {"Hola, ¿ya saliste del trabajo?", "Todavía no, me falta cerrar un reporte", "Va, avísame", "Terminé. ¿Quieres café?", "Sí, y pan", "¿Nos vemos a las 6 en el café de siempre?"};
        for (int i = 0; i < textos.length - 1; i++) {
            conversacion.add(crearMensaje(9001, false, textos[i], 90 - i * 12, i % 2 == 1, 50 + i));
        }
        // una plática entre varios en el grupo de ventas
        final String[] ventas = {"¿Quién visita al cliente de León?", "Yo voy el martes", "Va. Le mando la cotización hoy", "La dirección está aquí"};
        for (int i = 0; i < ventas.length; i++) {
            final TLRPC.Message m = crearMensaje(8002, true, ventas[i], 99 - i * 9, i == 1, 40 + i);
            m.from_id.user_id = new long[]{9004, YO, 9002, 9005}[i];
            if (i == 3) {
                final TLRPC.TL_messageEntityTextUrl enlace = new TLRPC.TL_messageEntityTextUrl();
                enlace.offset = ventas[i].indexOf("aquí");
                enlace.length = 4;
                enlace.url = "https://maps.example/leon";
                m.entities.add(enlace);
                m.flags |= 128;
            }
            conversacion.add(m);
        }
        // un contrato y una foto que mandó la segunda, y dos respaldos que se le mandaron a ella
        conversacion.add(recibido(crearArchivo(9002, "Contrato firmado.pdf", 58, 56), "Aquí va el contrato"));
        conversacion.add(crearFoto(9002, "fachada.jpg", 52, 57));
        conversacion.add(crearMensaje(9002, false, "¿Me pasas tus notas?", 40, false, 58));
        conversacion.add(crearArchivo(9002, "Notas viejas.zip", 36, 60));
        conversacion.add(crearArchivo(9002, "Notas.feraga", 33, 61));

        // enlaces al sitio inventado de sitio.py: uno a la vista, otro detrás de una palabra y un correo
        conversacion.add(conEnlace(crearMensaje(9006, false, "Checa http://localhost:8123/segunda", 230, false, 70), "http://localhost:8123/segunda", new TLRPC.TL_messageEntityUrl()));
        final TLRPC.TL_messageEntityTextUrl aqui = new TLRPC.TL_messageEntityTextUrl();
        aqui.url = "http://127.0.0.1:8123/segunda?de=aqui";
        conversacion.add(conEnlace(crearMensaje(9006, false, "La otra parte está aquí", 228, false, 71), "aquí", aqui));
        conversacion.add(conEnlace(crearMensaje(9006, false, "Escribe a carlos@ejemplo.mx", 226, false, 72), "carlos@ejemplo.mx", new TLRPC.TL_messageEntityEmail()));

        MessagesController.getMainSettings(0).edit().putInt("maxPinnedDialogsCountPremium", 10).apply(); // lo que contesta el servidor; antes de eso la app dice 5
        final MessagesStorage storage = guardar(0, yo);
        storage.putMessages(conversacion, true, true, true, 0, 0, 0);
        storage.getStorageQueue().postRunnable(DatosDePrueba::darPorCompletos);
        carpeta(storage, 2, "Familia", 0, 9001L, -8001L, 9003L);
        carpeta(storage, 3, "Trabajo", 0, 9002L, 9004L, -8002L);
        carpeta(storage, 4, "Grupos", MessagesController.DIALOG_FILTER_FLAG_GROUPS);
        carpeta(storage, 5, "Canales", MessagesController.DIALOG_FILTER_FLAG_CHANNELS);
        carpeta(storage, 6, "No leídos", MessagesController.DIALOG_FILTER_FLAG_ALL_CHATS | MessagesController.DIALOG_FILTER_FLAG_EXCLUDE_READ);
    }

    private static MessagesStorage guardar(int cuenta, TLRPC.User yo) {
        final UserConfig config = UserConfig.getInstance(cuenta);
        datos.users.add(yo);
        config.setCurrentUser(yo);
        for (int carpeta = 0; carpeta < 2; carpeta++) {
            config.setDialogsLoadOffset(carpeta, Integer.MAX_VALUE, 0, 0, 0, 0, 0); // ya no hay más que pedirle al servidor
            config.setTotalDialogsCount(carpeta, carpeta == 0 ? datos.dialogs.size() : 0);
        }
        config.saveConfig(true);

        final MessagesStorage storage = MessagesStorage.getInstance(cuenta);
        storage.putUsersAndChats(datos.users, datos.chats, true, true);
        storage.putDialogs(datos, 0);
        return storage;
    }

    /** Cómo sale la lista la primera vez, cuando la app solo ha leído una parte de los chats. */
    private static void anotarPrimeraCarga() {
        final NotificationCenter center = NotificationCenter.getInstance(UserConfig.selectedAccount);
        center.addObserver(new NotificationCenter.NotificationCenterDelegate() {
            @Override
            public void didReceivedNotification(int id, int account, Object... args) {
                if (!MessagesController.getInstance(account).getDialogs(0).isEmpty()) {
                    Fijados.anotar("primera", account, null);
                    AndroidUtilities.runOnUIThread(() -> center.removeObserver(this, NotificationCenter.dialogsNeedReload));
                }
            }
        }, NotificationCenter.dialogsNeedReload);
    }

    /** Las demás cuentas, con unos cuantos chats cada una: 9502 es la segunda, 9510 la décima. */
    private static void crearOtra(int cuenta) {
        ahora = (int) (System.currentTimeMillis() / 1000);
        datos = new TLRPC.TL_messages_dialogs();
        final TLRPC.TL_user yo = usuario(9501 + cuenta, "Cuenta", String.valueOf(cuenta + 1), false);
        yo.self = true;
        for (int i = 1; i <= 12; i++) {
            chat(usuario(10_000 + cuenta * 100 + i, "Amiga " + i, "de la " + (cuenta + 1), true), "Hola, cuenta " + (cuenta + 1), i % 4 == 0 ? i : 0, i * 45, i == 1, false);
        }
        UserConfig.getInstance(cuenta).loginTime = ahora - 1000 + cuenta;
        guardar(cuenta, yo);
    }

    private static void carpeta(MessagesStorage storage, int id, String nombre, int que, Long... chats) {
        final MessagesController.DialogFilter filtro = new MessagesController.DialogFilter();
        filtro.id = id;
        filtro.order = id;
        filtro.name = nombre;
        filtro.flags = que;
        filtro.color = -1;
        for (Long chat : chats) {
            filtro.alwaysShow.add(chat);
        }
        storage.saveDialogFilter(filtro, false, true);
    }

    private static TLRPC.TL_user usuario(long id, String nombre, String apellido, boolean contacto) {
        final TLRPC.TL_user user = new TLRPC.TL_user();
        user.id = id;
        user.access_hash = id;
        user.first_name = nombre;
        user.last_name = apellido;
        user.phone = "5200000" + id;
        user.contact = contacto;
        user.photo = new TLRPC.TL_userProfilePhotoEmpty();
        user.status = new TLRPC.TL_userStatusRecently();
        user.flags = 1 | 2 | 4 | 16 | 32 | 64;
        return user;
    }

    private static TLRPC.TL_channel grupo(long id, String nombre, boolean canal) {
        final TLRPC.TL_channel chat = new TLRPC.TL_channel();
        chat.id = id;
        chat.access_hash = id;
        chat.title = nombre;
        chat.megagroup = !canal;
        chat.broadcast = canal;
        chat.photo = new TLRPC.TL_chatPhotoEmpty();
        chat.date = 1_700_000_000;
        chat.participants_count = 24;
        chat.flags = 8192 | 131072;
        if (!canal) {
            chat.default_banned_rights = new TLRPC.TL_chatBannedRights(); // en los grupos todos pueden escribir
            chat.flags |= 262144;
        }
        return chat;
    }

    private static TLRPC.TL_channel canal(long id, String nombre) {
        return grupo(id, nombre, true);
    }

    private static void chat(Object con, String texto, int sinLeer, int minutos, boolean fijado, boolean mio) {
        final boolean persona = con instanceof TLRPC.User;
        final long id = persona ? ((TLRPC.User) con).id : ((TLRPC.Chat) con).id;
        if (persona) {
            datos.users.add((TLRPC.User) con);
        } else {
            datos.chats.add((TLRPC.Chat) con);
        }
        final TLRPC.Message ultimo = crearMensaje(id, !persona, texto, minutos, mio, mensaje += 100);
        datos.messages.add(ultimo);
        final TLRPC.TL_dialog dialogo = new TLRPC.TL_dialog();
        dialogo.id = persona ? id : -id;
        dialogo.peer = ultimo.peer_id;
        dialogo.top_message = ultimo.id;
        dialogo.last_message_date = ultimo.date;
        dialogo.read_inbox_max_id = sinLeer > 0 ? ultimo.id - 1 : ultimo.id;
        dialogo.read_outbox_max_id = ultimo.id;
        dialogo.unread_count = sinLeer;
        dialogo.pinned = fijado;
        dialogo.pinnedNum = fijado ? 1000 - datos.dialogs.size() : 0;
        dialogo.notify_settings = new TLRPC.TL_peerNotifySettings();
        datos.dialogs.add(dialogo);
    }

    private static TLRPC.Message crearMensaje(long id, boolean grupo, String texto, int minutos, boolean mio, int numero) {
        final TLRPC.TL_message m = new TLRPC.TL_message();
        m.id = numero;
        m.date = ahora - minutos * 60;
        m.message = texto;
        m.out = mio;
        if (grupo) {
            m.peer_id = new TLRPC.TL_peerChannel();
            m.peer_id.channel_id = id;
        } else {
            m.peer_id = new TLRPC.TL_peerUser();
            m.peer_id.user_id = id;
        }
        m.from_id = new TLRPC.TL_peerUser();
        m.from_id.user_id = mio ? YO : grupo ? 9001 : id;
        m.media = new TLRPC.TL_messageMediaEmpty();
        m.flags = 256 | 512;
        m.attachPath = "";
        m.dialog_id = grupo ? -id : id;
        return m;
    }

    /** Que esos chats se abran con lo que hay en el teléfono, sin pedirle al servidor los mensajes que podrían faltar. */
    private static void darPorCompletos() {
        try {
            for (String tabla : new String[]{"messages_holes", "media_holes_v2"}) {
                MessagesStorage.getInstance(0).getDatabase().executeFast("DELETE FROM " + tabla + " WHERE uid IN (9001, 9002, 9003, 9004, 9006, -8002, -8005)").stepThis().dispose();
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Un archivo mandado a alguien. El recorrido lo pone en esa carpeta antes de tocarlo. */
    private static TLRPC.Message crearArchivo(long para, String nombre, int minutos, int numero) {
        final TLRPC.Message m = crearMensaje(para, false, "", minutos, true, numero);
        final TLRPC.TL_documentAttributeFilename atributo = new TLRPC.TL_documentAttributeFilename();
        atributo.file_name = nombre;
        final TLRPC.TL_document documento = new TLRPC.TL_document();
        documento.id = numero;
        documento.access_hash = numero;
        documento.file_reference = new byte[0];
        documento.date = m.date;
        documento.mime_type = nombre.endsWith(".pdf") ? "application/pdf" : "application/octet-stream";
        documento.size = 2048;
        documento.attributes.add(atributo);
        final TLRPC.TL_messageMediaDocument media = new TLRPC.TL_messageMediaDocument();
        media.flags |= 1;
        media.document = documento;
        m.media = media;
        m.attachPath = new File(ApplicationLoader.applicationContext.getFilesDir(), "recibidos/" + nombre).getAbsolutePath();
        return m;
    }

    private static TLRPC.Message conEnlace(TLRPC.Message m, String parte, TLRPC.MessageEntity enlace) {
        enlace.offset = m.message.indexOf(parte);
        enlace.length = parte.length();
        m.entities.add(enlace);
        m.flags |= 128;
        return m;
    }

    /** El mismo mensaje, pero mandado por la otra persona y con un texto. */
    private static TLRPC.Message recibido(TLRPC.Message m, String texto) {
        m.out = false;
        m.from_id.user_id = m.peer_id.user_id;
        m.message = texto;
        return m;
    }

    private static TLRPC.Message crearFoto(long de, String nombre, int minutos, int numero) {
        final TLRPC.Message m = crearMensaje(de, false, "", minutos, false, numero);
        final TLRPC.TL_photoSize medida = new TLRPC.TL_photoSize();
        medida.type = "x";
        medida.w = 800;
        medida.h = 600;
        medida.size = 40_000;
        medida.location = new TLRPC.TL_fileLocationToBeDeprecated();
        medida.location.volume_id = -numero;
        medida.location.local_id = medida.type.charAt(0); // así la reconstruye la app al leerla de su base de datos
        final TLRPC.TL_photo foto = new TLRPC.TL_photo();
        foto.id = numero;
        foto.access_hash = numero;
        foto.file_reference = new byte[0];
        foto.date = m.date;
        foto.dc_id = 2;
        foto.sizes.add(medida);
        final TLRPC.TL_messageMediaPhoto media = new TLRPC.TL_messageMediaPhoto();
        media.flags |= 1;
        media.photo = foto;
        m.media = media;
        m.attachPath = new File(ApplicationLoader.applicationContext.getFilesDir(), "recibidos/" + nombre).getAbsolutePath();
        return m;
    }

    /** El contrato y la foto que mandó Luis, donde la app deja lo que ya se descargó. El recorrido los pone antes en «recibidos». */
    private static void ponerRecibidos() {
        try {
            for (TLRPC.Message m : new TLRPC.Message[]{recibido(crearArchivo(9002, "Contrato firmado.pdf", 58, 56), ""), crearFoto(9002, "fachada.jpg", 52, 57)}) {
                final File origen = new File(m.attachPath);
                m.attachPath = "";
                final File destino = FileLoader.getInstance(0).getPathToMessage(m);
                if (origen.isFile() && !destino.isFile()) {
                    AndroidUtilities.copyFile(origen, destino);
                }
            }
        } catch (Exception e) {
            FileLog.e(e);
        }
    }

    /** Un mensaje nuevo, como los que llegan por Firebase (ver MensajeNuevo). */
    static void llegar(int cuenta, long chat, String texto) {
        ahora = (int) (System.currentTimeMillis() / 1000);
        final TLRPC.Message m = crearMensaje(Math.abs(chat), chat < 0, texto, 0, false, 1_000_000 + (int) (System.currentTimeMillis() / 100 % 100_000_000));
        m.unread = true;
        final ArrayList<MessageObject> nuevos = new ArrayList<>();
        nuevos.add(new MessageObject(cuenta, m, true, true));
        NotificationsController.getInstance(cuenta).processNewMessages(nuevos, true, true, null);
    }

    private static void ponerHistorias() {
        final int t = (int) (System.currentTimeMillis() / 1000);
        for (int i = 1; i <= 5; i++) {
            final TL_stories.TL_storyItem historia = new TL_stories.TL_storyItem();
            historia.id = i;
            historia.date = t - 600 * i;
            historia.expire_date = t + 80_000;
            historia.media = new TLRPC.TL_messageMediaEmpty();
            final TL_stories.TL_updateStory aviso = new TL_stories.TL_updateStory();
            aviso.peer = new TLRPC.TL_peerUser();
            aviso.peer.user_id = 9000 + i;
            aviso.story = historia;
            MessagesStorage.getInstance(0).getStorageQueue().postRunnable(() -> MessagesController.getInstance(0).getStoriesController().processUpdate(aviso));
        }
    }

    /** El último orden de los chats fijados que se le habría mandado a Telegram. */
    static volatile ArrayList<Long> ordenMandado;

    /** Lo que está por salir a la red. Aquí no hay, así que solo se anota. */
    public static void peticion(TLObject que) {
        if (que instanceof TLRPC.TL_messages_reorderPinnedDialogs) {
            final ArrayList<Long> orden = new ArrayList<>();
            for (TLRPC.InputDialogPeer con : ((TLRPC.TL_messages_reorderPinnedDialogs) que).order) {
                final TLRPC.InputPeer quien = ((TLRPC.TL_inputDialogPeer) con).peer;
                orden.add(quien.user_id != 0 ? quien.user_id : quien.chat_id != 0 ? -quien.chat_id : -quien.channel_id);
            }
            ordenMandado = orden;
        }
    }

    /** Lo que el recorrido pide con «adb shell setprop». */
    private static String leer(String propiedad) {
        try (BufferedReader r = new BufferedReader(new InputStreamReader(Runtime.getRuntime().exec(new String[]{"getprop", propiedad}).getInputStream()))) {
            final String valor = r.readLine();
            return valor == null ? "" : valor.trim();
        } catch (Exception e) {
            return "";
        }
    }
}
