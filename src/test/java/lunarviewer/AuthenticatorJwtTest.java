package lunarviewer;

import java.nio.charset.StandardCharsets;
import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;

/** The authenticator's success message: a plain JWT, or one sealed with AES-128-GCM under the shared secret. */
public final class AuthenticatorJwtTest {
  private static void check(boolean value, String message) {
    if (!value) throw new AssertionError(message);
  }

  public static void main(String[] args) throws Exception {
    byte[] secret = "0123456789abcdef".getBytes(StandardCharsets.US_ASCII);
    check(Backend.successJwt(Proto.parse(Proto.write().text(1, "a.b.c").build()), secret).equals("a.b.c"), "plain JWT");

    byte[] iv = "twelve bytes".getBytes(StandardCharsets.US_ASCII);
    Cipher gcm = Cipher.getInstance("AES/GCM/NoPadding");
    gcm.init(Cipher.ENCRYPT_MODE, new SecretKeySpec(secret, "AES"), new GCMParameterSpec(128, iv));
    byte[] body = gcm.doFinal("x.y.z".getBytes(StandardCharsets.UTF_8));
    byte[] sealed = new byte[iv.length + body.length];
    System.arraycopy(iv, 0, sealed, 0, iv.length);
    System.arraycopy(body, 0, sealed, iv.length, body.length);
    check(Backend.successJwt(Proto.parse(Proto.write().bytes(2, sealed).build()), secret).equals("x.y.z"), "encrypted JWT");

    sealed[sealed.length - 1] ^= 1;
    try {
      Backend.successJwt(Proto.parse(Proto.write().bytes(2, sealed).build()), secret);
      throw new AssertionError("tampered JWT accepted");
    } catch (javax.crypto.AEADBadTagException expected) {
    }
    // The reconnect JWT is reused only until its exp (seconds).
    java.util.Base64.Encoder url = java.util.Base64.getUrlEncoder().withoutPadding();
    String reconnect = url.encodeToString("{}".getBytes()) + "." + url.encodeToString("{\"exp\":2000}".getBytes()) + ".sig";
    if (!Backend.unexpired(reconnect, 1_999_999) || Backend.unexpired(reconnect, 2_000_000) || Backend.unexpired("garbage", 0))
      throw new AssertionError("reconnect JWT expiry");
    // Lunar's EncryptionFail reasons for a failed Mojang join.
    if (!Backend.encryptionFailure(new com.mojang.authlib.exceptions.InvalidCredentialsException()).equals("Invalid Session (InvalidCredentialsException)")
        || !Backend.encryptionFailure(new java.io.IOException()).equals("Internal Error (IOException)"))
      throw new AssertionError("EncryptionFail reason");
    // The build data Lunar's game reads for its handshake and CDN User-Agent.
    ClientVersion.Build build = ClientVersion.parseBuild("gitBranch=master\ngitHash=abc1234\nfullGitHash=abc\nlunarVersion=2.30.1-3000\n"
        + "uiBranch=mc-multiver:master\nuiGitHash=def\n");
    if (build == null || !build.version().equals("2.30.1-3000") || !build.gitHash().equals("abc1234") || !build.uiGitHash().equals("def")
        || ClientVersion.parseBuild("gitBranch=master") != null)
      throw new AssertionError("build data");
    System.out.println("AuthenticatorJwtTest passed: plain and AES-GCM sealed JWTs, reconnect JWT expiry, EncryptionFail reasons, build data");
  }
}
