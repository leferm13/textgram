/*
 * Ferraga: app no oficial basada en el código de Telegram para Android.
 * Licencia GNU GPL v2 o posterior, igual que el proyecto original (ver LICENSE).
 */
package mx.textgram.notes;

import java.io.Closeable;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Locale;

/**
 * Junta fotos JPEG en un PDF, una por página, tal como están: sin volver a comprimirlas ni perder calidad.
 * Sin dependencias de Android, para poder probarlo solo.
 */
final class ImagesPdf implements Closeable {

    /** El ancho de una hoja A4, en puntos. El alto sale de la proporción de la foto. */
    private static final float PAGE_WIDTH = 595;
    private static final float MAX_PAGE_HEIGHT = 14_000;

    private final OutputStream out;
    /** Dónde empieza cada objeto del archivo; el primero es el objeto 1. */
    private final ArrayList<Long> offsets = new ArrayList<>();
    private final ArrayList<Integer> pages = new ArrayList<>();
    private long position;

    ImagesPdf(OutputStream out) throws IOException {
        this.out = out;
        offsets.add(0L); // 1: el catálogo, que se escribe al final
        offsets.add(0L); // 2: la lista de páginas, también
        write("%PDF-1.4\n%\u00e2\u00e3\u00cf\u00d3\n");
    }

    int getPages() {
        return pages.size();
    }

    /**
     * Agrega una foto.
     *
     * @param rotation cuántos grados hay que girarla a la derecha para verla derecha: 0, 90, 180 o 270
     * @return false si no es un JPEG que un PDF pueda llevar
     */
    boolean add(byte[] jpeg, int rotation) throws IOException {
        final int[] size = readSize(jpeg);
        if (size == null) {
            return false;
        }
        final int width = size[0], height = size[1], colors = size[2];
        float w = PAGE_WIDTH, h = PAGE_WIDTH * height / width;
        if (h > MAX_PAGE_HEIGHT) {
            w = w * MAX_PAGE_HEIGHT / h;
            h = MAX_PAGE_HEIGHT;
        }
        final String colorSpace = colors == 1 ? "/DeviceGray" : colors == 4 ? "/DeviceCMYK" : "/DeviceRGB";

        final int image = beginObject();
        write("<</Type/XObject/Subtype/Image/Width " + width + "/Height " + height + "/ColorSpace" + colorSpace + "/BitsPerComponent 8"
            + (colors == 4 ? "/Decode[1 0 1 0 1 0 1 0]" : "") + "/Filter/DCTDecode/Length " + jpeg.length + ">>\nstream\n");
        out.write(jpeg);
        position += jpeg.length;
        write("\nendstream\nendobj\n");

        final int drawing = beginObject();
        final String commands = String.format(Locale.US, "q %.2f 0 0 %.2f 0 0 cm /F Do Q", w, h);
        write("<</Length " + commands.length() + ">>\nstream\n" + commands + "\nendstream\nendobj\n");

        final int page = beginObject();
        write(String.format(Locale.US, "<</Type/Page/Parent 2 0 R/MediaBox[0 0 %.2f %.2f]/Rotate %d/Resources<</XObject<</F %d 0 R>>>>/Contents %d 0 R>>\nendobj\n", w, h, ((rotation % 360) + 360) % 360, image, drawing));
        pages.add(page);
        return true;
    }

    @Override
    public void close() throws IOException {
        final StringBuilder kids = new StringBuilder();
        for (int page : pages) {
            kids.append(page).append(" 0 R ");
        }
        offsets.set(0, position);
        write("1 0 obj\n<</Type/Catalog/Pages 2 0 R>>\nendobj\n");
        offsets.set(1, position);
        write("2 0 obj\n<</Type/Pages/Count " + pages.size() + "/Kids[" + kids.toString().trim() + "]>>\nendobj\n");
        final long table = position;
        final StringBuilder xref = new StringBuilder("xref\n0 ").append(offsets.size() + 1).append("\n0000000000 65535 f \n");
        for (long offset : offsets) {
            xref.append(String.format(Locale.US, "%010d 00000 n \n", offset));
        }
        write(xref + "trailer\n<</Size " + (offsets.size() + 1) + "/Root 1 0 R>>\nstartxref\n" + table + "\n%%EOF\n");
        out.close();
    }

    private int beginObject() throws IOException {
        offsets.add(position);
        final int number = offsets.size();
        write(number + " 0 obj\n");
        return number;
    }

    private void write(String text) throws IOException {
        final byte[] data = text.getBytes(StandardCharsets.ISO_8859_1);
        out.write(data);
        position += data.length;
    }

    /** Ancho, alto y número de colores según el propio JPEG; null si no lo es o está dañado. */
    static int[] readSize(byte[] jpeg) {
        if (jpeg == null || jpeg.length < 4 || (jpeg[0] & 0xFF) != 0xFF || (jpeg[1] & 0xFF) != 0xD8) {
            return null;
        }
        int i = 2;
        while (i + 9 < jpeg.length) {
            if ((jpeg[i] & 0xFF) != 0xFF) {
                return null;
            }
            final int marker = jpeg[i + 1] & 0xFF;
            if (marker == 0xFF) {
                i++; // relleno entre secciones
                continue;
            }
            if (marker == 0x01 || marker >= 0xD0 && marker <= 0xD7) {
                i += 2;
                continue;
            }
            final int length = (jpeg[i + 2] & 0xFF) << 8 | jpeg[i + 3] & 0xFF;
            // las secciones C0 a CF describen la imagen, menos C4, C8 y CC
            if (marker >= 0xC0 && marker <= 0xCF && marker != 0xC4 && marker != 0xC8 && marker != 0xCC) {
                final int height = (jpeg[i + 5] & 0xFF) << 8 | jpeg[i + 6] & 0xFF;
                final int width = (jpeg[i + 7] & 0xFF) << 8 | jpeg[i + 8] & 0xFF;
                final int colors = jpeg[i + 9] & 0xFF;
                final boolean valid = width > 0 && height > 0 && (jpeg[i + 4] & 0xFF) == 8 && (colors == 1 || colors == 3 || colors == 4);
                return valid ? new int[]{width, height, colors} : null;
            }
            if (length < 2 || marker == 0xDA || marker == 0xD9) {
                return null;
            }
            i += 2 + length;
        }
        return null;
    }
}
