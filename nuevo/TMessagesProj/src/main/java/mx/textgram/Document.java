/*
 * FERAGA: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram;

import java.util.ArrayList;
import java.util.List;

/**
 * Un texto largo que se lee dentro de la app: «Acerca de FERAGA», la política de privacidad o la licencia.
 *
 * Cada uno es un archivo de assets/feraga/, para corregirlo sin tocar el código. Se escribe con una parte de Markdown, un
 * renglón por párrafo:
 *
 *   ## Título: empieza una tarjeta
 *   Un párrafo, con **negritas** y [enlaces](https://ejemplo.com)
 *   - Un punto de una lista
 *   | Columna | Otra |     la primera fila de una tabla son sus encabezados
 *   > Una advertencia
 *   ~ Letra chica
 */
public final class Document {

    public static final int PARAGRAPH = 0;
    public static final int BULLET = 1;
    public static final int ROW = 2;
    public static final int WARNING = 3;
    public static final int SMALL = 4;

    private Document() {
    }

    /** Lo que se ve junto en una tarjeta. */
    public static final class Section {
        public final String title; // null si no lleva
        public final List<Block> blocks = new ArrayList<>();

        private Section(String title) {
            this.title = title;
        }
    }

    public static final class Block {
        public final int kind;
        public final Text text;
        /** Las demás celdas de una fila. En la pantalla angosta de un teléfono van una debajo de otra, con su encabezado. */
        public final List<Text> cells = new ArrayList<>();

        private Block(int kind, String text) {
            this.kind = kind;
            this.text = new Text(text);
        }
    }

    /** Un texto ya sin las marcas, y dónde van sus negritas y enlaces. */
    public static final class Text {
        public final String text;
        public final List<Span> spans = new ArrayList<>();

        private Text(String source) {
            final StringBuilder out = new StringBuilder(source.length());
            int bold = -1;
            int i = 0;
            while (i < source.length()) {
                if (source.startsWith("**", i)) {
                    if (bold < 0) {
                        bold = out.length();
                    } else {
                        spans.add(new Span(bold, out.length(), null));
                        bold = -1;
                    }
                    i += 2;
                    continue;
                }
                if (source.charAt(i) == '[') {
                    final int middle = source.indexOf(']', i);
                    final int end = middle > 0 && source.startsWith("](", middle) ? source.indexOf(')', middle) : -1;
                    if (end > 0) {
                        final int start = out.length();
                        // Android parte los correos en el punto al cambiar de renglón. Con esta marca invisible los deja enteros
                        out.append(source.substring(i + 1, middle).replace("@", "\u2060@"));
                        spans.add(new Span(start, out.length(), source.substring(middle + 2, end)));
                        i = end + 1;
                        continue;
                    }
                }
                out.append(source.charAt(i++));
            }
            text = out.toString();
        }
    }

    public static final class Span {
        public final int start;
        public final int end;
        public final String url; // null: son negritas

        private Span(int start, int end, String url) {
            this.start = start;
            this.end = end;
            this.url = url;
        }
    }

    public static List<Section> parse(String source) {
        final List<Section> sections = new ArrayList<>();
        Section section = null;
        String[] headers = null;
        for (String raw : source.split("\n")) {
            final String line = raw.trim();
            if (!line.startsWith("|")) {
                headers = null; // aquí termina la tabla, si había una
            }
            if (line.isEmpty()) {
                continue;
            }
            if (line.startsWith("## ")) {
                sections.add(section = new Section(line.substring(3)));
                continue;
            }
            if (section == null) {
                sections.add(section = new Section(null));
            }
            if (line.startsWith("|")) {
                final String[] cells = cells(line);
                if (headers == null) {
                    headers = cells;
                } else if (!line.matches("[|: -]+")) {
                    section.blocks.add(row(headers, cells));
                }
            } else if (line.startsWith("- ")) {
                section.blocks.add(new Block(BULLET, line.substring(2)));
            } else if (line.startsWith("> ")) {
                section.blocks.add(new Block(WARNING, line.substring(2)));
            } else if (line.startsWith("~ ")) {
                section.blocks.add(new Block(SMALL, line.substring(2)));
            } else {
                section.blocks.add(new Block(PARAGRAPH, line));
            }
        }
        return sections;
    }

    private static String[] cells(String line) {
        final String[] cells = line.substring(1, line.length() - (line.length() > 1 && line.endsWith("|") ? 1 : 0)).split("\\|");
        for (int i = 0; i < cells.length; i++) {
            cells[i] = cells[i].trim();
        }
        return cells;
    }

    private static Block row(String[] headers, String[] cells) {
        final Block row = new Block(ROW, cells[0]);
        for (int i = 1; i < cells.length; i++) {
            // con dos columnas, la segunda se entiende sin su encabezado
            row.cells.add(new Text(cells.length > 2 && i < headers.length ? headers[i] + ": " + cells[i] : cells[i]));
        }
        return row;
    }
}
