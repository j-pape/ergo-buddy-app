import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.Key;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Properties;

/**
 * Opens the signing key exactly the way the Gradle build does: keystore.properties read with java.util.Properties.load(InputStream), then the keystore
 * opened with storePassword and the key with keyPassword. Prints the SHA-256 of the certificate (lower case hex, no colons). Exit code 1 and a message on stderr when anything does not work. Run: java CheckKeystore.java <folder>
 */
public class CheckKeystore {
    public static void main(String[] args) throws Exception {
        try {
            Path dir = Path.of(args[0]);
            Properties p = new Properties();
            try (InputStream in = Files.newInputStream(dir.resolve("keystore.properties"))) { p.load(in); }
            String file = need(p, "storeFile"), storePassword = need(p, "storePassword"), alias = need(p, "keyAlias"), keyPassword = need(p, "keyPassword");
            KeyStore ks = KeyStore.getInstance("PKCS12");
            try (InputStream in = Files.newInputStream(dir.resolve(file))) { ks.load(in, storePassword.toCharArray()); }
            Key key = ks.getKey(alias, keyPassword.toCharArray());
            if (key == null) throw new IllegalStateException("no key under alias " + alias);
            byte[] der = ks.getCertificate(alias).getEncoded();
            System.out.println(HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(der)));
        } catch (Exception e) {
            System.err.println("The key cannot be opened with keystore.properties: " + e);
            System.exit(1);
        }
    }

    private static String need(Properties p, String name) {
        String v = p.getProperty(name);
        if (v == null || v.isEmpty()) throw new IllegalStateException(name + " is missing in keystore.properties");
        return v;
    }
}
