package com.onerty.yeogi.common.identity.key;

import com.onerty.yeogi.common.identity.TestKeys;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.security.KeyPair;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** 키 적재(BR3.1~BR3.3, NFR6.2, NFR6.6, NFR6.13). DB 없이 실행합니다. */
class SigningKeyLoaderTest {

    @TempDir
    Path dir;

    @Test
    void loadsPrivateKeyAndAllPublicKeys() {
        TestKeys.write(dir, "key-1", 2048);
        TestKeys.writePublic(dir.resolve("public"), "key-0", TestKeys.generate(2048));
        IdentityKeys keys = TestKeys.load(dir, "key-1");
        assertThat(keys.signingKid()).isEqualTo("key-1");
        assertThat(keys.publicKeys()).containsOnlyKeys("key-0", "key-1");
    }

    @Test
    void missingVariablesNameTheVariable() {
        assertThatThrownBy(() -> SigningKeyLoader.load(null, "k", "d"))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("IDENTITY_JWT_PRIVATE_KEY_FILE");
        assertThatThrownBy(() -> SigningKeyLoader.load("f", " ", "d"))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("IDENTITY_JWT_KID");
        assertThatThrownBy(() -> SigningKeyLoader.load("f", "k", ""))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("IDENTITY_JWT_PUBLIC_KEYS_DIR");
    }

    @Test
    void rejectsMissingFileAndNonPem() {
        TestKeys.write(dir, "key-1", 2048);
        assertThatThrownBy(() -> SigningKeyLoader.load(dir.resolve("absent.pem").toString(), "key-1",
                dir.resolve("public").toString()))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("cannot be read");
        TestKeys.writeString(dir.resolve("plain.private.pem"), "not a key");
        assertThatThrownBy(() -> SigningKeyLoader.load(dir.resolve("plain.private.pem").toString(), "key-1",
                dir.resolve("public").toString()))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("not a PEM PRIVATE KEY");
    }

    @Test
    void rejectsSmallKey() {
        TestKeys.write(dir, "small", 1024);
        assertThatThrownBy(() -> TestKeys.load(dir, "small"))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("1024 bits");
    }

    @Test
    void rejectsInvalidKidAndInvalidPublicFileName() {
        TestKeys.write(dir, "key-1", 2048);
        assertThatThrownBy(() -> SigningKeyLoader.load(dir.resolve("key-1.private.pem").toString(), "../x",
                dir.resolve("public").toString()))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("must match");
        TestKeys.writePublic(dir.resolve("public"), "bad kid", TestKeys.generate(2048));
        assertThatThrownBy(() -> TestKeys.load(dir, "key-1"))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("not a valid kid");
    }

    @Test
    void rejectsKeyPairMismatchAndMissingSigningPublicKey() {
        KeyPair pair = TestKeys.generate(2048);
        TestKeys.writePrivate(dir.resolve("key-1.private.pem"), pair);
        TestKeys.writePublic(dir.resolve("public"), "key-1", TestKeys.generate(2048));
        assertThatThrownBy(() -> TestKeys.load(dir, "key-1"))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("does not match");
        TestKeys.writePublic(dir.resolve("public"), "other", pair);
        assertThatThrownBy(() -> SigningKeyLoader.load(dir.resolve("key-1.private.pem").toString(), "key-2",
                dir.resolve("public").toString()))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("no public key key-2.pem");
    }

    @Test
    void emptyPublicDirectoryIsRejected() {
        KeyPair pair = TestKeys.generate(2048);
        TestKeys.writePrivate(dir.resolve("k.private.pem"), pair);
        dir.resolve("public").toFile().mkdirs();
        assertThatThrownBy(() -> TestKeys.load(dir, "k"))
                .isInstanceOf(IdentityKeyException.class).hasMessageContaining("has no *.pem");
    }

    @Test
    void errorMessagesNeverContainKeyMaterial() {
        KeyPair pair = TestKeys.generate(2048);
        String privatePem = TestKeys.pem("PRIVATE KEY", pair.getPrivate().getEncoded());
        TestKeys.writeString(dir.resolve("k.private.pem"), privatePem);
        TestKeys.writePublic(dir.resolve("public"), "k", TestKeys.generate(2048));
        String body = privatePem.lines().skip(1).findFirst().orElseThrow();
        assertThatThrownBy(() -> TestKeys.load(dir, "k")).hasMessageNotContaining(body).hasNoCause();
    }

    @Test
    void failureAnalyzerNamesVariablesAndRemedy() {
        var analysis = new IdentityKeyFailureAnalyzer().analyze(new IdentityKeyException("IDENTITY_JWT_KID is not set"));
        assertThat(analysis.getDescription()).contains("IDENTITY_JWT_KID is not set");
        assertThat(analysis.getAction()).contains("scripts/identity/dev-keys.sh");
    }
}
