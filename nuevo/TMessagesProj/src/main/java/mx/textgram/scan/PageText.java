/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.scan;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Arma el texto de una hoja con los renglones que encontró el lector, para que se pueda mandar o corregir sin acomodarlo a mano: une los de un
 * mismo párrafo, deja en un renglón lo que está a la misma altura, como un concepto y su importe, y lee una columna completa antes que la otra.
 * Solo mira en qué lugar está cada uno, así que no depende de Android.
 */
final class PageText {

    /** Un renglón, o un pedazo: lo que está separado por un hueco grande llega aparte. */
    static final class Line {
        final String text;
        final int left;
        final int top;
        final int right;
        final int bottom;
        /** El ancho de su primera palabra: dice si habría cabido en el renglón de arriba. */
        final int firstWord;
        /** El grupo en el que lo puso el lector. */
        final int block;

        Line(String text, int left, int top, int right, int bottom, int firstWord, int block) {
            this.text = text;
            this.left = left;
            this.top = top;
            this.right = right;
            this.bottom = bottom;
            this.firstWord = firstWord;
            this.block = block;
        }

        int height() {
            return bottom - top;
        }

        int middle() {
            return (top + bottom) / 2;
        }
    }

    /** Un renglón más corto no se une al de abajo aunque llegue al margen: así son las listas, las direcciones y las firmas. */
    private static final int MIN_WRAPPED = 32;
    /** Con menos letras por renglón, en promedio, un grupo no es un párrafo sino la columna de una tabla. */
    private static final int MIN_PARAGRAPH = 22;
    private static final String GAP = "  ";

    private PageText() {
    }

    static String compose(List<Line> lines) {
        final StringBuilder result = new StringBuilder();
        compose(lines, result);
        return result.toString().trim();
    }

    private static void compose(List<Line> lines, StringBuilder result) {
        if (lines.isEmpty()) {
            return;
        }
        final int[] columns = findColumns(lines);
        if (columns == null) {
            composeRows(lines, result);
            return;
        }
        final ArrayList<Line> above = new ArrayList<>(), left = new ArrayList<>(), right = new ArrayList<>(), below = new ArrayList<>();
        for (Line line : lines) {
            (line.middle() < columns[1] ? above : line.middle() > columns[2] ? below : (line.left + line.right) / 2 < columns[0] ? left : right).add(line);
        }
        composeRows(above, result);
        for (List<Line> part : Arrays.asList(left, right, below)) {
            if (!part.isEmpty()) {
                separate(result);
                compose(part, result);
            }
        }
    }

    /** Dónde está la división entre dos columnas de texto, desde qué altura y hasta cuál; null si no las hay. */
    private static int[] findColumns(List<Line> lines) {
        final ArrayList<int[]> paragraphs = new ArrayList<>(); // izquierda, arriba, derecha, abajo
        final ArrayList<Integer> seen = new ArrayList<>();
        for (Line line : lines) {
            if (!seen.contains(line.block)) {
                seen.add(line.block);
                final int[] box = getParagraph(lines, line.block);
                if (box != null) {
                    paragraphs.add(box);
                }
            }
        }
        for (int[] a : paragraphs) {
            for (int[] b : paragraphs) {
                final int together = Math.min(a[3], b[3]) - Math.max(a[1], b[1]);
                if (a[2] >= b[0] || together * 2 < Math.min(a[3] - a[1], b[3] - b[1])) {
                    continue;
                }
                final int middle = (a[2] + b[0]) / 2;
                int top = Math.min(a[1], b[1]), bottom = Math.max(a[3], b[3]);
                for (boolean more = true; more; ) { // los demás párrafos de las mismas columnas
                    more = false;
                    for (int[] c : paragraphs) {
                        final boolean aside = c[2] <= middle && c[2] > a[0] || c[0] >= middle && c[0] < b[2];
                        final int height = (c[3] - c[1]) / 2;
                        if (aside && c[1] < bottom + height && c[3] > top - height && (c[1] < top || c[3] > bottom)) {
                            top = Math.min(top, c[1]);
                            bottom = Math.max(bottom, c[3]);
                            more = true;
                        }
                    }
                }
                boolean crossed = false;
                for (Line line : lines) {
                    crossed |= line.middle() >= top && line.middle() <= bottom && line.left < middle && line.right > middle;
                }
                if (!crossed) {
                    return new int[]{middle, top, bottom};
                }
            }
        }
        return null;
    }

    /** El lugar de ese grupo, si es un párrafo: varios renglones largos que casi siempre llegan al margen. */
    private static int[] getParagraph(List<Line> lines, int block) {
        int count = 0, letters = 0;
        final int[] box = {Integer.MAX_VALUE, Integer.MAX_VALUE, Integer.MIN_VALUE, Integer.MIN_VALUE};
        for (Line line : lines) {
            if (line.block == block) {
                count++;
                letters += line.text.length();
                box[0] = Math.min(box[0], line.left);
                box[1] = Math.min(box[1], line.top);
                box[2] = Math.max(box[2], line.right);
                box[3] = Math.max(box[3], line.bottom);
            }
        }
        if (count < 3 || letters < count * MIN_PARAGRAPH) {
            return null;
        }
        int full = 0;
        for (Line line : lines) {
            full += line.block == block && line.right - line.left > (box[2] - box[0]) * 7 / 10 ? 1 : 0;
        }
        return full * 10 >= (count - 1) * 6 ? box : null;
    }

    private static void composeRows(List<Line> lines, StringBuilder result) {
        if (lines.isEmpty()) {
            return;
        }
        final ArrayList<Line> sorted = new ArrayList<>(lines);
        Collections.sort(sorted, (a, b) -> Integer.compare(a.left, b.left));
        final ArrayList<ArrayList<Line>> rows = new ArrayList<>();
        final ArrayList<Integer> heights = new ArrayList<>();
        int margin = 0;
        for (Line line : sorted) {
            heights.add(line.height());
            margin = Math.max(margin, line.right);
            ArrayList<Line> best = null;
            int most = 0;
            for (ArrayList<Line> row : rows) { // se compara con el más cercano: una hoja un poco chueca va subiendo o bajando
                final Line last = row.get(row.size() - 1);
                final int together = Math.min(last.bottom, line.bottom) - Math.max(last.top, line.top);
                if (last.right <= line.left + line.height() / 2 && together * 2 > Math.min(last.height(), line.height()) && together > most) {
                    best = row;
                    most = together;
                }
            }
            if (best == null) {
                rows.add(best = new ArrayList<>());
            }
            best.add(line);
        }
        Collections.sort(rows, (a, b) -> Integer.compare(a.get(0).middle(), b.get(0).middle()));
        Collections.sort(heights);
        final int height = heights.get(heights.size() / 2);
        final ArrayList<Integer> steps = new ArrayList<>();
        for (int i = 1; i < rows.size(); i++) {
            final int step = rows.get(i).get(0).middle() - rows.get(i - 1).get(0).middle();
            if (step < height * 4) {
                steps.add(step);
            }
        }
        Collections.sort(steps);
        final int step = steps.isEmpty() ? height * 2 : steps.get(steps.size() / 3); // casi todos son iguales, y los demás son mayores

        ArrayList<Line> before = null;
        for (ArrayList<Line> row : rows) {
            if (before != null) {
                join(before, row, margin, height, step, result);
            }
            for (int i = 0; i < row.size(); i++) {
                result.append(i > 0 ? GAP : "").append(row.get(i).text.replaceFirst("^([•▪○●])(?=\\S)", "$1 "));
            }
            before = row;
        }
    }

    /**
     * Lo que va entre dos renglones: un espacio si es el mismo párrafo, un salto, o un renglón vacío donde la hoja deja un hueco.
     *
     * @param margin hasta dónde llega el renglón más largo
     * @param step   lo que hay casi siempre de un renglón al siguiente
     */
    private static void join(ArrayList<Line> before, ArrayList<Line> row, int margin, int height, int step, StringBuilder result) {
        final Line a = before.get(before.size() - 1), b = row.get(0);
        final int distance = b.middle() - before.get(0).middle();
        if (distance * 100 > step * 145 && b.top - a.bottom > height / 2 || distance > height * 4) {
            result.append("\n\n");
            return;
        }
        final boolean wrapped = before.size() == 1 && row.size() == 1 && a.text.length() >= MIN_WRAPPED
            && margin - a.right < b.firstWord + height / 3 // la palabra que sigue ya no cabía
            && Math.abs(a.left - b.left) < height * 3 && a.height() * 3 > b.height() * 2 && b.height() * 3 > a.height() * 2 && !startsItem(b.text);
        if (!wrapped) {
            result.append('\n');
            return;
        }
        final int end = result.length() - 1;
        if (result.charAt(end) == '-' && end > 0 && Character.isLetter(result.charAt(end - 1)) && Character.isLowerCase(b.text.charAt(0))) {
            result.setLength(end); // una palabra partida
        } else {
            result.append(' ');
        }
    }

    /** true si empieza como los puntos de una lista: «•», «-», «3.» o «b)». */
    private static boolean startsItem(String text) {
        final char first = text.charAt(0);
        return "•·-–—*▪○●".indexOf(first) >= 0 || text.matches("(\\d{1,2}|[A-Za-z])[.)]\\s.*");
    }

    private static void separate(StringBuilder result) {
        if (result.length() > 0) {
            result.append("\n\n");
        }
    }
}
