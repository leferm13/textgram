package mx.textgram.notes;

import java.io.*;
import java.util.*;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** [temporal] El cifrado del respaldo con lo que trae cada Android, sin la app: se corre con app_process. */
public class PruebaAndroid {
    static int bien, mal;
    static void es(String que, boolean ok) { if (ok) bien++; else { mal++; System.out.println("FALLA: " + que); } }
    static final BackupCrypto.KeyDerivation RAPIDA = new BackupCrypto.KeyDerivation() { public boolean derive(byte[] p, byte[] s, byte[] k, int n) { try { Mac m = Mac.getInstance("HmacSHA256"); m.init(new SecretKeySpec(p.length == 0 ? new byte[1] : p, "x")); m.update(s); System.arraycopy(m.doFinal(), 0, k, 0, 32); return true; } catch (Exception e) { throw new RuntimeException(e); } } };
    static final BackupCrypto.KeyDerivation VERDADERA = new BackupCrypto.KeyDerivation() { public boolean derive(byte[] p, byte[] s, byte[] k, int n) { try { Mac m = Mac.getInstance("HmacSHA512"); m.init(new SecretKeySpec(p, "x")); m.update(s); byte[] u = m.doFinal(new byte[]{0, 0, 0, 1}), t = u.clone(); for (int i = 1; i < n; i++) { u = m.doFinal(u); for (int j = 0; j < 64; j++) t[j] ^= u[j]; } System.arraycopy(t, 0, k, 0, 32); return true; } catch (Exception e) { throw new RuntimeException(e); } } };
    static byte[] cerrar(byte[] d, String c, BackupCrypto.KeyDerivation k) throws IOException { ByteArrayOutputStream b = new ByteArrayOutputStream(); OutputStream o = BackupCrypto.encrypt(b, c, k); for (int i = 0; i < d.length; i += 5000) o.write(d, i, Math.min(5000, d.length - i)); o.close(); return b.toByteArray(); }
    static String como(byte[] d, String c, byte[] esperado) { ByteArrayOutputStream b = new ByteArrayOutputStream(); try { BackupCrypto.decrypt(new ByteArrayInputStream(d), b, c, RAPIDA); return Arrays.equals(b.toByteArray(), esperado) ? "ok" : "MAL"; } catch (BackupCrypto.WrongPasswordException e) { return b.size() == 0 ? "clave" : "MAL: escribió antes de saber"; } catch (IOException e) { return "roto"; } catch (Throwable e) { return "excepción " + e; } }

    public static void main(String[] a) throws Exception {
        int B = 65536;
        for (int n : new int[]{0, 1, 16, 17, B - 1, B, B + 1, 2 * B, 2 * B + 1, 700_001}) { byte[] d = new byte[n]; new Random(n).nextBytes(d); byte[] c = cerrar(d, "una clave", RAPIDA); es("ida y vuelta " + n, como(c, "una clave", d).equals("ok")); es("otra clave " + n, como(c, "otra clave", d).equals("clave")); }
        byte[] d = new byte[200_000]; new Random(5).nextBytes(d); byte[] c = cerrar(d, "Contraseña ñandú 1", RAPIDA);
        es("acento en dos letras", como(c, "Contrasen\u0303a n\u0303andu\u0301 1 ", d).equals("ok"));
        for (int i : new int[]{12, 27, 28, 43}) { byte[] x = c.clone(); x[i] ^= 1; String q = como(x, "Contraseña ñandú 1", d); es("cambiado " + i + ": " + q, q.equals("clave")); }
        for (int i : new int[]{0, 7, 44, 5000, 44 + B + 15, 44 + B + 16, c.length - 1}) { byte[] x = c.clone(); x[i] ^= 1; String q = como(x, "Contraseña ñandú 1", d); es("cambiado " + i + ": " + q, q.equals("roto")); }
        for (int i : new int[]{0, 8, 43, 44, 50, 59, 60, 61, 44 + B + 16, 44 + 2 * (B + 16), c.length - 1}) { String q = como(Arrays.copyOf(c, i), "Contraseña ñandú 1", d); es("cortado " + i + ": " + q, q.equals("roto")); }
        long t = System.nanoTime();
        FileOutputStream f = new FileOutputStream(a[0]); OutputStream o = BackupCrypto.encrypt(f, "Contraseña ñandú 1", VERDADERA); o.write(d); o.close();
        System.out.println("Android " + a[1] + ": bien " + bien + ", mal " + mal + "; clave de verdad en " + (System.nanoTime() - t) / 1000000 + " ms");
        es("se reconoce", BackupCrypto.isEncrypted(new File(a[0])));
        FileOutputStream g = new FileOutputStream(a[0] + ".claro"); g.write(d); g.close();
        System.exit(mal > 0 ? 1 : 0);
    }
}
