import com.android.apksig.ApkSigner;
import com.android.apksig.ApkVerifier;
import com.android.apksig.apk.ApkFormatException;
import com.android.apksig.util.DataSources;

import java.io.IOException;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyStore;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.cert.X509Certificate;
import java.util.Arrays;
import java.util.HexFormat;
import java.util.List;
import javax.security.auth.DestroyFailedException;

/** No command-line password, external configuration or keystore writes. */
final class PreviewSigner {
    static final String INPUT = "Leaf-1.0.0-preview-unsigned.apk";
    static final String OUTPUT = "Leaf-1.0.0-preview.apk";

    enum Problem {
        MISSING("缺少原始 APK，请重新完整解压签名工具。"),
        CHANGED("原始 APK 校验失败，请重新解压同一份工具包。"),
        EXISTS("同名安装包已存在。请先移走已有文件，再重新签名。"),
        STORE("密钥库打不开，请检查文件和密钥库口令。"),
        CERTIFICATE("证书与拾页预览不匹配。请选择安装旧版时使用的密钥库。"),
        KEY("私钥口令不匹配。若与密钥库口令不同，请勾选单独输入。"),
        SIGN("签名未完成，请检查密钥库和原始安装包。"),
        VERIFY("签名或证书验证失败，未生成安装包。"),
        WRITE("无法写入安装包，请把工具解压到有写入权限的本地文件夹。");

        final String text;
        Problem(String text) { this.text = text; }
    }

    static final class Failure extends Exception {
        final Problem problem;
        Failure(Problem problem) {
            super(problem.text);
            this.problem = problem;
        }
    }

    private static String digest(byte[] data) throws GeneralSecurityException {
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(data));
    }

    private static byte[] checkedApk(Path input) throws Failure {
        try {
            if (!Files.isRegularFile(input)) throw new Failure(Problem.MISSING);
            if (Files.size(input) != SigningPolicy.APK_SIZE) throw new Failure(Problem.CHANGED);
            byte[] apk = Files.readAllBytes(input);
            if (!SigningPolicy.APK_SHA256.equals(digest(apk))) throw new Failure(Problem.CHANGED);
            return apk;
        } catch (IOException | GeneralSecurityException e) {
            throw new Failure(Problem.MISSING);
        }
    }

    private record Identity(PrivateKey key, X509Certificate cert) {}

    private static Identity loadIdentity(Path file, char[] password, char[] keyPassword)
            throws Failure {
        try (InputStream in = Files.newInputStream(file)) {
            KeyStore store = KeyStore.getInstance("PKCS12");
            store.load(in, password);
            var names = store.aliases();
            while (names.hasMoreElements()) {
                String alias = names.nextElement();
                if (!store.isKeyEntry(alias)
                        || !(store.getCertificate(alias) instanceof X509Certificate cert)
                        || !SigningPolicy.CERT_SHA256.equals(digest(cert.getEncoded()))) continue;
                // Only unlock an entry after matching its public certificate.
                try {
                    if (store.getKey(alias, keyPassword) instanceof PrivateKey key)
                        return new Identity(key, cert);
                } catch (GeneralSecurityException e) {
                    throw new Failure(Problem.KEY);
                }
            }
            throw new Failure(Problem.CERTIFICATE);
        } catch (IOException | GeneralSecurityException e) {
            throw new Failure(Problem.STORE);
        }
    }

    // Check the bytes written to disk, including both Android 8 and newer signing schemes.
    static void verify(Path signed) throws Failure {
        try {
            var result = new ApkVerifier.Builder(signed.toFile()).build().verify();
            var certs = result.getSignerCertificates();
            if (!result.isVerified() || !result.isVerifiedUsingV2Scheme()
                    || !result.isVerifiedUsingV3Scheme() || certs.size() != 1
                    || !SigningPolicy.CERT_SHA256.equals(digest(certs.get(0).getEncoded())))
                throw new Failure(Problem.VERIFY);
        } catch (IOException | GeneralSecurityException | ApkFormatException | RuntimeException e) {
            throw new Failure(Problem.VERIFY);
        }
    }

    static Path sign(Path directory, Path p12, char[] password, char[] keyPassword) throws Failure {
        Path output = directory.resolve(OUTPUT);
        byte[] apk;
        Identity identity;
        try {
            if (Files.exists(output, LinkOption.NOFOLLOW_LINKS)) throw new Failure(Problem.EXISTS);
            apk = checkedApk(directory.resolve(INPUT));
            identity = loadIdentity(p12, password, keyPassword);
        } finally {
            Arrays.fill(password, '\0');
            Arrays.fill(keyPassword, '\0');
        }

        Path temp = null;
        try {
            temp = Files.createTempFile(directory, ".leaf-preview-", ".tmp");
            var config = new ApkSigner.SignerConfig.Builder(
                    "Leaf", identity.key(), List.of(identity.cert())).build();
            // Use the exact bytes already checked above. Never reopen a user-replaceable input.
            new ApkSigner.Builder(List.of(config))
                    .setInputApk(DataSources.asDataSource(ByteBuffer.wrap(apk)))
                    .setOutputApk(temp.toFile())
                    .setV1SigningEnabled(false)
                    .setV2SigningEnabled(true)
                    .setV3SigningEnabled(true)
                    .setV4SigningEnabled(false)
                    .setOtherSignersSignaturesPreserved(false)
                    .setAlignmentPreserved(true)
                    .build().sign();
            verify(temp);
            // Do not use REPLACE_EXISTING or ATOMIC_MOVE, which may replace an existing file.
            return Files.move(temp, output);
        } catch (FileAlreadyExistsException e) {
            throw new Failure(Problem.EXISTS);
        } catch (IOException e) {
            throw new Failure(Problem.WRITE);
        } catch (GeneralSecurityException | ApkFormatException | RuntimeException e) {
            throw new Failure(Problem.SIGN);
        } finally {
            if (temp != null) {
                try { Files.deleteIfExists(temp); } catch (IOException ignored) {}
            }
            try { identity.key().destroy(); } catch (DestroyFailedException ignored) {}
        }
    }
}
