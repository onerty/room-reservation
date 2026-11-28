package com.onerty.yeogi.common.identity;

import com.onerty.yeogi.common.identity.key.IdentityKeys;
import com.onerty.yeogi.common.identity.key.SigningKeyLoader;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.NoSuchAlgorithmException;
import java.util.Base64;

/** 테스트용 RSA 키를 실행 중에 만들어 PEM 파일로 씁니다(저장소에 키를 두지 않음, NFR6.2). */
public final class TestKeys {

    private TestKeys() {
    }

    public static KeyPair generate(int bits) {
        try {
            KeyPairGenerator generator = KeyPairGenerator.getInstance("RSA");
            generator.initialize(bits);
            return generator.generateKeyPair();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    public static String pem(String type, byte[] der) {
        return "-----BEGIN " + type + "-----\n" + Base64.getMimeEncoder(64, "\n".getBytes(StandardCharsets.US_ASCII))
                .encodeToString(der) + "\n-----END " + type + "-----\n";
    }

    /** {@code dir/<kid>.private.pem}과 {@code dir/public/<kid>.pem}을 씁니다. */
    public static KeyPair write(Path dir, String kid, int bits) {
        KeyPair pair = generate(bits);
        writePrivate(dir.resolve(kid + ".private.pem"), pair);
        writePublic(dir.resolve("public"), kid, pair);
        return pair;
    }

    public static void writePrivate(Path file, KeyPair pair) {
        writeString(file, pem("PRIVATE KEY", pair.getPrivate().getEncoded()));
    }

    public static void writePublic(Path publicDir, String kid, KeyPair pair) {
        writeString(publicDir.resolve(kid + ".pem"), pem("PUBLIC KEY", pair.getPublic().getEncoded()));
    }

    public static IdentityKeys load(Path dir, String kid) {
        return SigningKeyLoader.load(dir.resolve(kid + ".private.pem").toString(), kid, dir.resolve("public").toString());
    }

    public static void writeString(Path file, String text) {
        try {
            Files.createDirectories(file.getParent());
            Files.writeString(file, text, StandardCharsets.US_ASCII);
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
