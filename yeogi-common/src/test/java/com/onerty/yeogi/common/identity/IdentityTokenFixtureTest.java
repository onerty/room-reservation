package com.onerty.yeogi.common.identity;

import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * 교차 검증용 고정 파일(cicd-pipeline 3절). Java 발급기가 만든 토큰과 공개 키를 루트 {@code build/identity-token-fixture/}에
 * 씁니다. 정산 서비스 pytest({@code test_identity_token_contract.py})가 U8 검증기로 이 토큰을 검증합니다.
 * 키는 실행 중에 만들고, 개인 키는 고정 파일에 남기지 않습니다.
 */
class IdentityTokenFixtureTest {

    static final long HOST_ID = 7;

    @Test
    void writesTokensIssuedByJavaForTheSettlementService() throws IOException {
        Path root = Path.of(System.getProperty("user.dir")).getParent().resolve("build/identity-token-fixture");
        Path keys = Files.createTempDirectory("identity-fixture-keys");
        TestKeys.write(keys, "fixture-1", 2048);
        TokenIssuer issuer = new TokenIssuer(TestKeys.load(keys, "fixture-1"), Clock.systemUTC());

        Files.createDirectories(root.resolve("public"));
        Files.copy(keys.resolve("public/fixture-1.pem"), root.resolve("public/fixture-1.pem"),
                java.nio.file.StandardCopyOption.REPLACE_EXISTING);
        Files.writeString(root.resolve("host.jwt"), issuer.issueAccess(TokenType.HOST, 12, HOST_ID));
        Files.writeString(root.resolve("customer.jwt"), issuer.issueAccess(TokenType.CUSTOMER, 42, null));
        Files.writeString(root.resolve("refresh.jwt"), issuer.issueRefresh(42));

        assertThat(root.resolve("host.jwt")).isNotEmptyFile();
        try (var files = Files.list(root)) {
            assertThat(files.map(path -> path.getFileName().toString())).noneMatch(name -> name.contains("private"));
        }
    }
}
