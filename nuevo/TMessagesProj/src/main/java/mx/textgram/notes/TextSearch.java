/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;

/**
 * Encuentra palabras en un texto sin distinguir mayúsculas ni acentos, y dice en qué lugar del texto original están: al quitar los
 * acentos las letras se recorren. Sin dependencias de Android, para poder probarla sola.
 */
final class TextSearch {

    private final String search;
    /** A qué letra del original corresponde cada letra de {@link #search}. */
    private final int[] places;
    private final int length;

    TextSearch(String text) {
        length = text.length();
        final StringBuilder normalized = new StringBuilder(text.length());
        int[] map = new int[text.length() + 16];
        for (int i = 0; i < text.length(); ) {
            // una letra con lo que lleve encima: hay textos que traen el acento aparte
            int end = i + Character.charCount(text.codePointAt(i));
            while (end < text.length() && text.charAt(end) >= 0x300 && Character.getType(text.charAt(end)) == Character.NON_SPACING_MARK) {
                end++;
            }
            final char first = text.charAt(i);
            final String letter = end == i + 1 && first < 0x80 ? String.valueOf(Character.toLowerCase(first)) : Note.normalize(text.substring(i, end));
            if (normalized.length() + letter.length() >= map.length) {
                map = Arrays.copyOf(map, map.length * 2 + letter.length());
            }
            for (int k = 0; k < letter.length(); k++) {
                map[normalized.length() + k] = i;
            }
            normalized.append(letter);
            i = end;
        }
        map[normalized.length()] = length;
        search = normalized.toString();
        places = map;
    }

    /** Dónde empieza y termina cada una de las que estén, en el texto original, en orden y sin encimarse. */
    ArrayList<int[]> find(String[] words) {
        final ArrayList<int[]> found = new ArrayList<>();
        for (String word : words) {
            for (int from = search.indexOf(word); from >= 0; from = search.indexOf(word, from + word.length())) {
                int end = from + word.length();
                while (end < search.length() && places[end] == places[end - 1]) {
                    end++; // la mitad de una letra
                }
                found.add(new int[]{places[from], places[end]});
            }
        }
        Collections.sort(found, (a, b) -> a[0] != b[0] ? Integer.compare(a[0], b[0]) : Integer.compare(b[1], a[1]));
        for (int i = found.size() - 1; i > 0; i--) {
            if (found.get(i)[0] < found.get(i - 1)[1]) {
                found.get(i - 1)[1] = Math.max(found.get(i - 1)[1], found.get(i)[1]);
                found.remove(i);
            }
        }
        return found;
    }
}
