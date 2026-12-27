/*
 * Ferraga: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Enumeration;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * Las notas de Google Keep, leídas del .zip que entrega Google Takeout. Google no deja que otras apps lean Keep en cuentas
 * personales, así que este archivo es la única forma de traerlas todas.
 *
 * Trae un .json por nota, junto a sus imágenes. Se aceptan en cualquier carpeta: su nombre cambia con el idioma y con lo que
 * se haya pedido. Sin dependencias de Android, para poder probarlo solo.
 */
final class KeepImport {

    /** Lo que trae el archivo. */
    static final class Content {
        final ArrayList<Note> notes = new ArrayList<>();
        /** Las imágenes de cada nota, por su id: dónde están dentro del .zip. */
        final HashMap<Long, ArrayList<String>> images = new HashMap<>();
        int imagesCount;
    }

    /** Un .json de Keep pesa unos cuantos KB. Uno mucho más grande es de otra cosa. */
    private static final int MAX_JSON = 4 * 1024 * 1024;
    private static final int MAX_IMAGE = 48 * 1024 * 1024;
    private static final int MAX_NOTES = 50_000;
    private static final long MAX_TEXT = 100_000_000;

    private KeepImport() {
    }

    /**
     * Lee las notas sin guardar nada. Deja fuera las que están en la papelera y las vacías. Un .json que no sea de Keep se
     * ignora, porque el archivo de Google puede traer datos de otros productos.
     *
     * @param labels la palabra que va antes de las etiquetas de la nota
     */
    static Content read(File file, String labels) throws IOException {
        final Content content = new Content();
        try (ZipFile zip = new ZipFile(file)) {
            final ArrayList<String> names = new ArrayList<>();
            final HashMap<String, String> images = new HashMap<>();
            for (Enumeration<? extends ZipEntry> entries = zip.entries(); entries.hasMoreElements(); ) {
                final ZipEntry entry = entries.nextElement();
                if (entry.isDirectory()) {
                    continue;
                }
                final String name = entry.getName();
                if (name.toLowerCase(Locale.ROOT).endsWith(".json")) {
                    names.add(name);
                } else {
                    images.put(withoutExtension(name), name);
                }
            }
            // siempre en el mismo orden: así una nota recibe el mismo id cada vez que se importa
            Collections.sort(names);
            final HashSet<Long> ids = new HashSet<>();
            long text = 0;
            for (String name : names) {
                final ZipEntry entry = zip.getEntry(name);
                if (entry == null || entry.getSize() > MAX_JSON) {
                    continue;
                }
                final byte[] data = readEntry(zip, entry, MAX_JSON);
                if (data == null) {
                    continue;
                }
                final JSONObject json;
                try {
                    json = new JSONObject(new String(data, StandardCharsets.UTF_8));
                } catch (JSONException e) {
                    continue;
                }
                if (!json.has("isTrashed") || !json.has("userEditedTimestampUsec") || json.optBoolean("isTrashed")) {
                    continue;
                }
                final ArrayList<String> noteImages = findImages(json, name, images);
                final Note note = parse(json, labels);
                if (note.isEmpty() && noteImages.isEmpty()) {
                    continue;
                }
                while (!ids.add(note.id)) {
                    note.id++; // dos notas creadas en el mismo instante
                }
                content.notes.add(note);
                if (!noteImages.isEmpty()) {
                    content.images.put(note.id, noteImages);
                    content.imagesCount += noteImages.size();
                }
                text += note.title.length() + note.body.length();
                if (content.notes.size() > MAX_NOTES || text > MAX_TEXT) {
                    throw new IOException("demasiadas notas");
                }
            }
        } catch (RuntimeException e) {
            throw new IOException(e);
        }
        return content;
    }

    /** Las que faltan en el teléfono o cambiaron en Keep después. Las que se editaron aquí no se tocan. */
    static ArrayList<Note> onlyNew(List<Note> imported, java.util.Map<Long, Long> current) {
        final ArrayList<Note> result = new ArrayList<>();
        for (Note note : imported) {
            final Long updated = current.get(note.id);
            if (updated == null || updated < note.updated) {
                result.add(note);
            }
        }
        return result;
    }

    /** Una imagen del .zip, o null si falta o no es razonable. */
    static byte[] readImage(ZipFile zip, String name) throws IOException {
        final ZipEntry entry = zip.getEntry(name);
        return entry == null || entry.getSize() > MAX_IMAGE ? null : readEntry(zip, entry, MAX_IMAGE);
    }

    private static Note parse(JSONObject json, String labels) {
        final Note note = new Note();
        final long updated = json.optLong("userEditedTimestampUsec");
        final long created = json.optLong("createdTimestampUsec", updated);
        note.id = Note.getImportedId(created > 0 ? created : updated);
        note.created = created / 1000;
        note.updated = Math.max(1, updated / 1000);
        note.pinned = json.optBoolean("isPinned");

        final StringBuilder body = new StringBuilder(json.optString("textContent"));
        final JSONArray list = json.optJSONArray("listContent");
        for (int i = 0; list != null && i < list.length(); i++) {
            final JSONObject item = list.optJSONObject(i);
            if (item != null) {
                newLine(body).append(item.optBoolean("isChecked") ? "☑ " : "☐ ").append(item.optString("text"));
            }
        }
        // los enlaces guardados desde el navegador vienen aparte del texto
        final JSONArray links = json.optJSONArray("annotations");
        for (int i = 0; links != null && i < links.length(); i++) {
            final JSONObject link = links.optJSONObject(i);
            final String url = link == null ? "" : link.optString("url");
            if (!url.isEmpty() && body.indexOf(url) < 0) {
                newLine(body).append(url);
            }
        }
        final StringBuilder names = new StringBuilder();
        final JSONArray noteLabels = json.optJSONArray("labels");
        for (int i = 0; noteLabels != null && i < noteLabels.length(); i++) {
            final JSONObject label = noteLabels.optJSONObject(i);
            final String name = label == null ? "" : label.optString("name").trim();
            if (!name.isEmpty()) {
                names.append(names.length() == 0 ? "" : ", ").append(name);
            }
        }
        if (names.length() > 0) {
            if (body.length() > 0) {
                newLine(body).append('\n');
            }
            body.append(labels).append(": ").append(names);
        }
        note.setContent(clean(json.optString("title")).replace('\n', ' '), clean(body.toString()));
        return note;
    }

    private static ArrayList<String> findImages(JSONObject json, String jsonName, HashMap<String, String> images) {
        final ArrayList<String> result = new ArrayList<>();
        final JSONArray attachments = json.optJSONArray("attachments");
        final String folder = jsonName.substring(0, jsonName.lastIndexOf('/') + 1);
        for (int i = 0; attachments != null && i < attachments.length(); i++) {
            final JSONObject attachment = attachments.optJSONObject(i);
            if (attachment == null || !attachment.optString("mimetype").startsWith("image/")) {
                continue;
            }
            // Google a veces anota .jpeg y guarda el archivo como .jpg: se busca sin contar la extensión
            final String entry = images.get(withoutExtension(folder + attachment.optString("filePath")));
            if (entry != null && !result.contains(entry)) {
                result.add(entry);
            }
        }
        return result;
    }

    private static StringBuilder newLine(StringBuilder text) {
        if (text.length() > 0 && text.charAt(text.length() - 1) != '\n') {
            text.append('\n');
        }
        return text;
    }

    private static String clean(String text) {
        return text.replace("\r\n", "\n").replace('\r', '\n');
    }

    private static String withoutExtension(String name) {
        final int dot = name.lastIndexOf('.');
        return dot > name.lastIndexOf('/') ? name.substring(0, dot) : name;
    }

    /** null si pasa del límite: el tamaño que declara el .zip puede no ser cierto. */
    private static byte[] readEntry(ZipFile zip, ZipEntry entry, int limit) throws IOException {
        try (InputStream in = zip.getInputStream(entry)) {
            final ByteArrayOutputStream out = new ByteArrayOutputStream((int) Math.max(1024, Math.min(limit, entry.getSize())));
            final byte[] buffer = new byte[64 * 1024];
            for (int read; (read = in.read(buffer)) != -1; ) {
                if (out.size() + read > limit) {
                    return null;
                }
                out.write(buffer, 0, read);
            }
            return out.toByteArray();
        }
    }
}
