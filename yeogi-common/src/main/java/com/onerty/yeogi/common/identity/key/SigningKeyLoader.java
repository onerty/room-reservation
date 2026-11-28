package com.onerty.yeogi.common.identity.key;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 개인 키 파일 1개와 공개 키 디렉터리({@code <kid>.pem})를 읽어 {@link IdentityKeys}를 만듭니다(BR3.1~BR3.3, security-design 3절).
 *
 * <ul>
 *   <li>개인 키: PKCS#8 PEM({@code BEGIN PRIVATE KEY}), RSA 2048비트 이상</li>
 *   <li>공개 키: 디렉터리의 {@code *.pem}(SPKI {@code BEGIN PUBLIC KEY}), 파일 이름이 kid</li>
 *   <li>발급 kid의 공개 키가 개인 키와 짝이어야 함</li>
 * </ul>
 * 오류 메시지에는 키 내용을 넣지 않습니다(NFR6.2).
 */
public final class SigningKeyLoader {

    public static final String PRIVATE_KEY_FILE_VARIABLE = "IDENTITY_JWT_PRIVATE_KEY_FILE";
    public static final String KID_VARIABLE = "IDENTITY_JWT_KID";
    public static final String PUBLIC_KEYS_DIR_VARIABLE = "IDENTITY_JWT_PUBLIC_KEYS_DIR";

    static final int MIN_KEY_BITS = 2048;
    static final Pattern KID = Pattern.compile("[A-Za-z0-9_.-]{1,64}");

    private SigningKeyLoader() {
    }

    public static IdentityKeys load(String privateKeyFile, String kid, String publicKeysDir) {
        if (isBlank(privateKeyFile)) {
            throw new IdentityKeyException(PRIVATE_KEY_FILE_VARIABLE + " is not set");
        }
        if (isBlank(kid)) {
            throw new IdentityKeyException(KID_VARIABLE + " is not set");
        }
        if (isBlank(publicKeysDir)) {
            throw new IdentityKeyException(PUBLIC_KEYS_DIR_VARIABLE + " is not set");
        }
        if (!KID.matcher(kid).matches()) {
            throw new IdentityKeyException(KID_VARIABLE + " must match " + KID.pattern());
        }
        RSAPrivateKey privateKey = readPrivateKey(Path.of(privateKeyFile));
        Map<String, RSAPublicKey> publicKeys = readPublicKeys(Path.of(publicKeysDir));
        RSAPublicKey signingPublic = publicKeys.get(kid);
        if (signingPublic == null) {
            throw new IdentityKeyException(PUBLIC_KEYS_DIR_VARIABLE + " has no public key " + kid + ".pem for "
                    + KID_VARIABLE);
        }
        if (!pairs(privateKey, signingPublic)) {
            throw new IdentityKeyException(PUBLIC_KEYS_DIR_VARIABLE + "/" + kid + ".pem does not match "
                    + PRIVATE_KEY_FILE_VARIABLE);
        }
        return new IdentityKeys(kid, privateKey, publicKeys);
    }

    private static RSAPrivateKey readPrivateKey(Path file) {
        byte[] der = pemBody(file, "PRIVATE KEY", PRIVATE_KEY_FILE_VARIABLE);
        try {
            if (KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der)) instanceof RSAPrivateKey key) {
                requireSize(key.getModulus().bitLength(), PRIVATE_KEY_FILE_VARIABLE);
                return key;
            }
        } catch (GeneralSecurityException e) {
            // 원인 메시지에 키 일부가 들어갈 수 있어 붙이지 않습니다.
        }
        throw new IdentityKeyException(PRIVATE_KEY_FILE_VARIABLE + " " + file + " is not an RSA PKCS#8 private key");
    }

    private static Map<String, RSAPublicKey> readPublicKeys(Path directory) {
        if (!Files.isDirectory(directory)) {
            throw new IdentityKeyException(PUBLIC_KEYS_DIR_VARIABLE + " " + directory + " is not a directory");
        }
        Map<String, RSAPublicKey> keys = new HashMap<>();
        try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.pem")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                String kid = name.substring(0, name.length() - ".pem".length());
                if (!KID.matcher(kid).matches()) {
                    throw new IdentityKeyException(PUBLIC_KEYS_DIR_VARIABLE + " file name " + name + " is not a valid kid");
                }
                keys.put(kid, readPublicKey(file));
            }
        } catch (IOException e) {
            throw new IdentityKeyException(PUBLIC_KEYS_DIR_VARIABLE + " " + directory + " cannot be read");
        }
        if (keys.isEmpty()) {
            throw new IdentityKeyException(PUBLIC_KEYS_DIR_VARIABLE + " " + directory + " has no *.pem public key");
        }
        return keys;
    }

    private static RSAPublicKey readPublicKey(Path file) {
        byte[] der = pemBody(file, "PUBLIC KEY", PUBLIC_KEYS_DIR_VARIABLE);
        try {
            if (KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der)) instanceof RSAPublicKey key) {
                requireSize(key.getModulus().bitLength(), PUBLIC_KEYS_DIR_VARIABLE + "/" + file.getFileName());
                return key;
            }
        } catch (GeneralSecurityException e) {
            // 원인 메시지는 붙이지 않습니다.
        }
        throw new IdentityKeyException(PUBLIC_KEYS_DIR_VARIABLE + " " + file + " is not an RSA public key");
    }

    private static byte[] pemBody(Path file, String type, String variable) {
        String text;
        try {
            text = Files.readString(file, StandardCharsets.US_ASCII);
        } catch (IOException e) {
            throw new IdentityKeyException(variable + " " + file + " cannot be read");
        }
        String begin = "-----BEGIN " + type + "-----";
        String end = "-----END " + type + "-----";
        int start = text.indexOf(begin);
        int stop = text.indexOf(end);
        if (start < 0 || stop < start) {
            throw new IdentityKeyException(variable + " " + file + " is not a PEM " + type);
        }
        try {
            return Base64.getMimeDecoder().decode(text.substring(start + begin.length(), stop));
        } catch (IllegalArgumentException e) {
            throw new IdentityKeyException(variable + " " + file + " has an invalid PEM body");
        }
    }

    private static void requireSize(int bits, String source) {
        if (bits < MIN_KEY_BITS) {
            throw new IdentityKeyException(source + " is an RSA key of " + bits + " bits; at least " + MIN_KEY_BITS
                    + " are required");
        }
    }

    private static boolean pairs(RSAPrivateKey privateKey, RSAPublicKey publicKey) {
        if (!privateKey.getModulus().equals(publicKey.getModulus())) {
            return false;
        }
        return !(privateKey instanceof RSAPrivateCrtKey crt) || crt.getPublicExponent().equals(publicKey.getPublicExponent());
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }
}
