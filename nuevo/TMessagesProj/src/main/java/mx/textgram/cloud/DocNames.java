/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;

import mx.textgram.notes.NotesBackup;

/** Los nombres que tienen en este teléfono los documentos que llegan de una copia. El que ya está aquí no se baja otra vez. */
final class DocNames implements Merge.Files {

    interface Disk {
        /** true si ya hay un archivo que se llama así. */
        boolean isUsed(String name);
    }

    private final Disk disk;
    private final HashMap<String, String> byHash = new HashMap<>();
    private final HashSet<String> used = new HashSet<>();
    /** Los que no estaban: hay que bajarlos. */
    final HashMap<String, Snapshot.Doc> added = new HashMap<>();

    DocNames(Snapshot local, Disk disk) {
        this.disk = disk;
        for (Map.Entry<String, Snapshot.Doc> doc : local.docs.entrySet()) {
            byHash.put(doc.getValue().hash, doc.getKey());
            used.add(doc.getKey());
        }
    }

    @Override
    public String find(String hash) {
        return byHash.get(hash);
    }

    @Override
    public String reserve(String wanted, Snapshot.Doc doc) {
        final String base = NotesBackup.isSafeName(wanted) ? wanted.substring(0, wanted.length() - 4) : "PDF";
        String name = base + ".pdf";
        for (int n = 2; used.contains(name) || disk.isUsed(name); n++) {
            name = base + " (" + n + ").pdf";
        }
        used.add(name);
        byHash.put(doc.hash, name);
        added.put(name, doc);
        return name;
    }
}
