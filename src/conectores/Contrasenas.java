package conectores;

import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;

/** Protege las contraseñas almacenadas usando bibliotecas incluidas en Java. */
final class Contrasenas {
    private static final int ITERACIONES = 600_000;
    private static final SecureRandom ALEATORIO = new SecureRandom();

    private Contrasenas() {}

    static String proteger(String contrasena) throws GeneralSecurityException {
        // La sal cambia para cada cuenta, aunque dos personas elijan la misma clave.
        byte[] sal = new byte[16];
        ALEATORIO.nextBytes(sal);
        return Base64.getEncoder().encodeToString(sal) + ":"
                + Base64.getEncoder().encodeToString(calcular(contrasena, sal));
    }

    static boolean coincide(String contrasena, String almacenada) throws GeneralSecurityException {
        String[] partes = almacenada.split(":", -1);
        if (partes.length != 2) return false;
        try {
            byte[] sal = Base64.getDecoder().decode(partes[0]);
            byte[] hash = Base64.getDecoder().decode(partes[1]);
            return MessageDigest.isEqual(hash, calcular(contrasena, sal));
        } catch (IllegalArgumentException datoInvalido) {
            return false;
        }
    }

    private static byte[] calcular(String contrasena, byte[] sal) throws GeneralSecurityException {
        PBEKeySpec datos = new PBEKeySpec(contrasena.toCharArray(), sal, ITERACIONES, 256);
        try {
            return SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(datos).getEncoded();
        } finally {
            datos.clearPassword();
        }
    }
}
