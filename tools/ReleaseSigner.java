import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;

/**
 * Single-file Java 21 utility for Ed25519 release key generation and MSI signing.
 * Invoked directly by `tools/sign-release.ps1` with zero external dependencies.
 */
public class ReleaseSigner {

    public static void main(String[] args) throws Exception {
        if (args.length < 1) {
            usageAndExit();
        }
        switch (args[0]) {
            case "keygen" -> {
                if (args.length != 3) usageAndExit();
                keygen(Path.of(args[1]), Path.of(args[2]));
            }
            case "sign" -> {
                if (args.length != 7) usageAndExit();
                sign(
                    Path.of(args[1]),
                    Path.of(args[2]),
                    args[3],
                    args[4],
                    args[5],
                    Path.of(args[6])
                );
            }
            default -> usageAndExit();
        }
    }

    private static void keygen(Path privatePath, Path publicPath) throws Exception {
        KeyPairGenerator kpg = KeyPairGenerator.getInstance("Ed25519");
        KeyPair pair = kpg.generateKeyPair();

        // Sanity-check the freshly generated pair with a test signature.
        byte[] probe = "lumen-ed25519-probe".getBytes(StandardCharsets.UTF_8);
        Signature s = Signature.getInstance("Ed25519");
        s.initSign(pair.getPrivate());
        s.update(probe);
        byte[] sig = s.sign();

        Signature v = Signature.getInstance("Ed25519");
        v.initVerify(pair.getPublic());
        v.update(probe);
        if (!v.verify(sig)) {
            throw new IllegalStateException("Ed25519 self-check failed");
        }

        String privB64 = Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded());
        String pubB64 = Base64.getEncoder().encodeToString(pair.getPublic().getEncoded());

        if (privatePath.getParent() != null) Files.createDirectories(privatePath.getParent());
        if (publicPath.getParent() != null) Files.createDirectories(publicPath.getParent());

        Files.writeString(privatePath, privB64 + "\n", StandardCharsets.UTF_8);
        Files.writeString(publicPath, pubB64 + "\n", StandardCharsets.UTF_8);

        System.out.println("PUBLIC_KEY_BASE64=" + pubB64);
    }

    private static void sign(
        Path privatePath,
        Path msiPath,
        String version,
        String url,
        String notes,
        Path outJsonPath
    ) throws Exception {
        if (!Files.isRegularFile(privatePath)) {
            throw new IllegalArgumentException("Private key not found: " + privatePath);
        }
        if (!Files.isRegularFile(msiPath)) {
            throw new IllegalArgumentException("Installer file not found: " + msiPath);
        }

        String privB64 = Files.readString(privatePath, StandardCharsets.UTF_8).replaceAll("\\s+", "");
        byte[] privDer = Base64.getDecoder().decode(privB64);
        PrivateKey privateKey = KeyFactory.getInstance("Ed25519")
            .generatePrivate(new PKCS8EncodedKeySpec(privDer));

        byte[] payload = Files.readAllBytes(msiPath);

        MessageDigest sha = MessageDigest.getInstance("SHA-256");
        byte[] digest = sha.digest(payload);
        StringBuilder hex = new StringBuilder(digest.length * 2);
        for (byte b : digest) {
            hex.append(String.format("%02x", b));
        }
        String sha256 = hex.toString();

        Signature signer = Signature.getInstance("Ed25519");
        signer.initSign(privateKey);
        signer.update(payload);
        String signatureB64 = Base64.getEncoder().encodeToString(signer.sign());

        long publishedAt = System.currentTimeMillis();
        String json = "{\n"
            + "  \"version\": " + jsonString(version) + ",\n"
            + "  \"notes\": " + jsonString(notes) + ",\n"
            + "  \"url\": " + jsonString(url) + ",\n"
            + "  \"sha256\": " + jsonString(sha256) + ",\n"
            + "  \"size\": " + payload.length + ",\n"
            + "  \"signature\": " + jsonString(signatureB64) + ",\n"
            + "  \"publishedAt\": " + publishedAt + "\n"
            + "}\n";

        if (outJsonPath.getParent() != null) Files.createDirectories(outJsonPath.getParent());
        Files.writeString(outJsonPath, json, StandardCharsets.UTF_8);

        System.out.println("MANIFEST=" + outJsonPath.toAbsolutePath());
        System.out.println("SHA256=" + sha256);
        System.out.println("SIZE=" + payload.length);
    }

    private static String jsonString(String value) {
        StringBuilder sb = new StringBuilder(value.length() + 2);
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format("\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
        return sb.toString();
    }

    private static void usageAndExit() {
        System.err.println("Usage:");
        System.err.println("  java ReleaseSigner.java keygen <privateKeyPath> <publicKeyPath>");
        System.err.println("  java ReleaseSigner.java sign <privateKeyPath> <msiPath> <version> <url> <notes> <outJsonPath>");
        System.exit(2);
    }
}
