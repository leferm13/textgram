/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import java.util.Map;
import java.util.TreeMap;

/**
 * Qué cambios incluye una copia de una nota, una tarea o una etiqueta. Cada teléfono cuenta los suyos: «a1b2c3d4:5 e5f6a7b8:2 @1767…»
 * lleva cinco cambios de uno y dos del otro, y el último fue en ese momento. Al comparar dos copias se sabe si una ya incluye a la
 * otra o si se cambió en los dos lados sin que ninguno supiera del otro. El reloj solo desempata: el de un teléfono puede estar mal.
 *
 * No cambia nunca: cada operación devuelve una nueva. Sin dependencias de Android, para poder probarla sola.
 */
public final class Version {

    /** Cómo es esta copia comparada con otra. */
    public enum Order {
        SAME,
        /** Incluye todo lo de la otra y algo más. */
        NEWER,
        OLDER,
        /** Cada una tiene algo que a la otra le falta. */
        APART
    }

    public static final Version NONE = new Version(new TreeMap<>(), 0);

    private final TreeMap<String, Integer> changes;
    /** Cuándo fue el último cambio, en milisegundos. */
    public final long time;

    private Version(TreeMap<String, Integer> changes, long time) {
        this.changes = changes;
        this.time = time;
    }

    public boolean isNone() {
        return changes.isEmpty();
    }

    /** La que sigue, después de un cambio hecho en ese teléfono. */
    public Version next(String device, long now) {
        final TreeMap<String, Integer> result = new TreeMap<>(changes);
        final Integer before = result.get(device);
        result.put(device, before == null ? 1 : before + 1);
        return new Version(result, Math.max(now, time + 1));
    }

    /** La de una copia que ya junta los cambios de las dos. */
    public Version join(Version other) {
        final TreeMap<String, Integer> result = new TreeMap<>(changes);
        for (Map.Entry<String, Integer> entry : other.changes.entrySet()) {
            final Integer mine = result.get(entry.getKey());
            if (mine == null || mine < entry.getValue()) {
                result.put(entry.getKey(), entry.getValue());
            }
        }
        return new Version(result, Math.max(time, other.time));
    }

    public Order compare(Version other) {
        final boolean more = hasMoreThan(other);
        final boolean less = other.hasMoreThan(this);
        return more && less ? Order.APART : more ? Order.NEWER : less ? Order.OLDER : Order.SAME;
    }

    private boolean hasMoreThan(Version other) {
        for (Map.Entry<String, Integer> entry : changes.entrySet()) {
            final Integer theirs = other.changes.get(entry.getKey());
            if (theirs == null || theirs < entry.getValue()) {
                return true;
            }
        }
        return false;
    }

    /** Lo que no se entienda se ignora: una copia sin versión pierde contra cualquiera que la tenga. */
    public static Version parse(String text) {
        if (text == null || text.isEmpty()) {
            return NONE;
        }
        final TreeMap<String, Integer> changes = new TreeMap<>();
        long time = 0;
        for (String part : text.split(" ")) {
            try {
                if (part.startsWith("@")) {
                    time = Math.max(0, Long.parseLong(part.substring(1)));
                    continue;
                }
                final int colon = part.indexOf(':');
                final int count = colon <= 0 ? 0 : Integer.parseInt(part.substring(colon + 1));
                if (count > 0) {
                    changes.put(part.substring(0, colon), count);
                }
            } catch (NumberFormatException ignore) {
                // dato dañado
            }
        }
        return changes.isEmpty() ? NONE : new Version(changes, time);
    }

    /** Vacío si nunca se ha contado un cambio. */
    @Override
    public String toString() {
        if (changes.isEmpty()) {
            return "";
        }
        final StringBuilder text = new StringBuilder();
        for (Map.Entry<String, Integer> entry : changes.entrySet()) {
            text.append(entry.getKey()).append(':').append(entry.getValue()).append(' ');
        }
        return text.append('@').append(time).toString();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Version && ((Version) other).time == time && ((Version) other).changes.equals(changes);
    }

    @Override
    public int hashCode() {
        return changes.hashCode() * 31 + Long.hashCode(time);
    }
}
