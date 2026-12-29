/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.cloud;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

import mx.textgram.notes.Label;
import mx.textgram.notes.Note;
import mx.textgram.notes.Version;
import mx.textgram.tasks.Task;

/**
 * Qué hay que agregar a este teléfono para recuperar lo de una copia. Nunca quita ni cambia nada de lo que hay: lo que falta regresa, y
 * lo que hoy es distinto llega aparte. Sin dependencias de Android, para poder probarlo solo.
 */
final class Restore {

    final ArrayList<Note> notes = new ArrayList<>();
    final ArrayList<Task> tasks = new ArrayList<>();
    final ArrayList<Label> labels = new ArrayList<>();
    /** Los documentos que hay que bajar, con el nombre que van a tener aquí. */
    final HashMap<String, Snapshot.Doc> docs;

    /** @param mark lo que se agrega al título de lo que llega aparte */
    Restore(Snapshot local, Snapshot copy, DocNames names, String mark) {
        final HashMap<Long, Note> localNotes = new HashMap<>();
        for (Note note : local.notes) {
            localNotes.put(note.id, note);
        }
        final HashMap<Long, Task> localTasks = new HashMap<>();
        for (Task task : local.tasks) {
            localTasks.put(task.id, task);
        }
        for (Note original : copy.notes) {
            final Note mine = localNotes.get(original.id);
            if (mine != null && isSame(original, copy, mine, local)) {
                continue;
            }
            final Note note = original.copy();
            note.base = "";
            if (mine != null) {
                note.id = Note.getCopyId(original.id, original.version);
                if (localNotes.containsKey(note.id)) {
                    continue; // ya se había recuperado
                }
                note.setContent(mark(original.getListTitle(), mark), original.title.trim().isEmpty() ? withoutFirstLine(original.body) : original.body);
                note.version = Version.NONE;
                note.pinned = false;
            }
            note.scans.clear();
            for (Note.Scan scan : original.scans) {
                final Snapshot.Doc doc = copy.docs.get(scan.fileName);
                if (doc != null) {
                    final String known = names.find(doc.hash);
                    note.scans.add(new Note.Scan(known != null ? known : names.reserve(scan.fileName, doc), scan.pages));
                }
            }
            notes.add(note);
        }
        for (Task original : copy.tasks) {
            final Task mine = localTasks.get(original.id);
            if (mine != null && mine.title.equals(original.title) && mine.body.equals(original.body)) {
                continue; // que hoy ya esté hecha o tenga otra fecha no es algo que se haya perdido
            }
            final Task task = original.copy();
            task.base = "";
            if (mine != null) {
                task.id = Note.getCopyId(original.id, original.version);
                if (localTasks.containsKey(task.id)) {
                    continue;
                }
                task.setContent(mark(original.getListTitle(), mark), original.title.trim().isEmpty() ? withoutFirstLine(original.body) : original.body);
                task.setDue(0, Task.REPEAT_NEVER); // que no avise dos veces
                task.version = Version.NONE;
            }
            tasks.add(task);
        }
        for (Label label : copy.labels) {
            labels.add(label.copy());
        }
        docs = new HashMap<>();
        for (Map.Entry<String, Snapshot.Doc> doc : names.added.entrySet()) {
            docs.put(doc.getKey(), doc.getValue());
        }
    }

    boolean isEmpty() {
        return notes.isEmpty() && tasks.isEmpty();
    }

    /** Dicen lo mismo, y la de aquí lleva todos los documentos de la otra. */
    private static boolean isSame(Note original, Snapshot copy, Note mine, Snapshot local) {
        if (!mine.title.equals(original.title) || !mine.body.equals(original.body)) {
            return false;
        }
        for (Note.Scan scan : original.scans) {
            final Snapshot.Doc doc = copy.docs.get(scan.fileName);
            boolean found = doc == null;
            for (Note.Scan other : mine.scans) {
                final Snapshot.Doc localDoc = local.docs.get(other.fileName);
                found |= localDoc != null && doc != null && localDoc.hash.equals(doc.hash);
            }
            if (!found) {
                return false;
            }
        }
        return true;
    }

    private static String mark(String title, String mark) {
        return title.isEmpty() ? mark : title + " · " + mark;
    }

    /** El primer renglón pasó a ser el título. */
    private static String withoutFirstLine(String body) {
        final String text = body.trim();
        final int end = text.indexOf('\n');
        return end < 0 ? "" : text.substring(end + 1);
    }
}
