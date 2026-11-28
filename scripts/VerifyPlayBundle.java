import java.io.InputStream;
import java.io.OutputStream;
import java.security.MessageDigest;
import java.security.cert.X509Certificate;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.Locale;
import java.util.jar.JarFile;
import javax.naming.ldap.LdapName;

/** Verifies every bundle payload entry against the specified Play upload certificate. */
class VerifyPlayBundle {
    public static void main(String[] args) throws Exception {
        var payloadEntries = new HashSet<String>();
        var seenEntries = new HashSet<String>();
        try (var bundle = new JarFile(args[0], true)) {
            var entries = bundle.entries();
            while (entries.hasMoreElements()) {
                var entry = entries.nextElement();
                if (!seenEntries.add(entry.getName())) {
                    throw new SecurityException("Duplicate bundle entry: " + entry.getName());
                }
                if (entry.isDirectory() || isSignatureMetadata(entry.getName())) {
                    continue;
                }
                try (InputStream input = bundle.getInputStream(entry)) {
                    // JarFile populates the entry's verified signers after the stream reaches EOF.
                    input.transferTo(OutputStream.nullOutputStream());
                }
                var signers = entry.getCodeSigners();
                if (signers == null || signers.length != 1) {
                    throw new SecurityException("Expected one signer for " + entry.getName());
                }
                var leaf = (X509Certificate) signers[0].getSignerCertPath().getCertificates().get(0);
                leaf.checkValidity();
                var fingerprint = HexFormat.of().withUpperCase().formatHex(
                    MessageDigest.getInstance("SHA-256").digest(leaf.getEncoded())
                );
                if (!fingerprint.equals(args[1])) {
                    throw new SecurityException("Unexpected upload certificate for " + entry.getName());
                }
                var subject = new LdapName(leaf.getSubjectX500Principal().getName());
                if (subject.getRdns().stream().anyMatch(attribute ->
                    attribute.getType().equalsIgnoreCase("CN") && attribute.getValue().equals("Android Debug")
                )) {
                    throw new SecurityException("The Android debug certificate cannot sign a Play upload.");
                }
                payloadEntries.add(entry.getName());
            }
        }
        if (!payloadEntries.contains("BundleConfig.pb") || !payloadEntries.contains("base/manifest/AndroidManifest.xml")) {
            throw new IllegalArgumentException("The input is missing the Android App Bundle configuration or base manifest.");
        }
        System.out.println("Verified upload certificate SHA-256 " + args[1]);
        System.out.println("Verified " + payloadEntries.size() + " signed bundle entries.");
    }

    private static boolean isSignatureMetadata(String name) {
        var upperName = name.toUpperCase(Locale.ROOT);
        if (!upperName.startsWith("META-INF/")) {
            return false;
        }
        var basename = upperName.substring("META-INF/".length());
        return !basename.contains("/") && (basename.equals("MANIFEST.MF") || basename.startsWith("SIG-")
            || basename.endsWith(".SF") || basename.endsWith(".RSA") || basename.endsWith(".DSA")
            || basename.endsWith(".EC"));
    }
}
