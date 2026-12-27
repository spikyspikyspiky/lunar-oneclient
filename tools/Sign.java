import java.nio.file.*;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.Base64;
import java.util.Set;

/**
 * Release signing for the self-updater (src/main/java/lunarviewer/Updater.java). JDK only; run with the source launcher:
 *
 * <pre>
 *   java tools/Sign.java keygen KEY_FILE     # new Ed25519 keypair: private key to KEY_FILE (mode 600), public key printed
 *   java tools/Sign.java sign KEY_FILE JAR   # writes JAR.sig: Base64 Ed25519 signature over the jar's SHA-256
 * </pre>
 *
 * The private key never belongs in a repository. The printed public key goes in {@code Updater.PUBLIC_KEY}.
 */
public final class Sign {
  public static void main(String[] args) throws Exception {
    if (args.length == 2 && args[0].equals("keygen")) keygen(Path.of(args[1]));
    else if (args.length == 3 && args[0].equals("sign")) sign(Path.of(args[1]), Path.of(args[2]));
    else throw new IllegalArgumentException("usage: keygen KEY_FILE | sign KEY_FILE JAR");
  }

  private static void keygen(Path keyFile) throws Exception {
    if (Files.exists(keyFile)) throw new IllegalStateException(keyFile + " exists; refusing to overwrite a release key");
    KeyPair pair = KeyPairGenerator.getInstance("Ed25519").generateKeyPair();
    Files.createDirectories(keyFile.getParent());
    Files.createFile(keyFile, PosixFilePermissions.asFileAttribute(Set.of(
        java.nio.file.attribute.PosixFilePermission.OWNER_READ, java.nio.file.attribute.PosixFilePermission.OWNER_WRITE)));
    Files.writeString(keyFile, Base64.getEncoder().encodeToString(pair.getPrivate().getEncoded()) + "\n");
    System.out.println(Base64.getEncoder().encodeToString(pair.getPublic().getEncoded()));
  }

  private static void sign(Path keyFile, Path jar) throws Exception {
    byte[] pkcs8 = Base64.getDecoder().decode(Files.readString(keyFile).trim());
    PrivateKey key = KeyFactory.getInstance("Ed25519").generatePrivate(new PKCS8EncodedKeySpec(pkcs8));
    Signature signer = Signature.getInstance("Ed25519");
    signer.initSign(key);
    signer.update(MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(jar)));
    Files.writeString(Path.of(jar + ".sig"), Base64.getEncoder().encodeToString(signer.sign()) + "\n");
  }
}
