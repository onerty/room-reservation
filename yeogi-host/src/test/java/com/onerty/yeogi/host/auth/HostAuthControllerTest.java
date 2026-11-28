package com.onerty.yeogi.host.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.SignedJWT;
import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import com.onerty.yeogi.common.identity.account.HostCredentialRepository;
import com.onerty.yeogi.common.identity.seed.IdentitySeeder;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.Clock;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 호스트 로그인 API(계약 C5, BR1.1, BR1.3, NFR6.4, NFR6.9). 실제 MySQL 검증 스키마가 필요합니다. */
@SpringBootTest
@AutoConfigureMockMvc
class HostAuthControllerTest {

    private static final String PATH = "/api/v1/host/auth/login";
    private static final String PASSWORD = "host-password-1";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private HostCredentialRepository hosts;
    @Autowired
    private AdminUserRepository admins;
    @Autowired
    private EntityManager entityManager;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private PlatformTransactionManager transactionManager;
    @Autowired
    private ObjectMapper objectMapper;

    private String loginId;
    private long hostId;

    @BeforeEach
    void createHostCredential() {
        hostId = ThreadLocalRandom.current().nextLong(1_000_000_000L, 9_000_000_000L);
        loginId = "host." + UUID.randomUUID().toString().substring(0, 8);
        jdbc.update("INSERT INTO host (host_id) VALUES (?)", hostId);
        Map<String, String> env = Map.of(IdentitySeeder.HOST_ID, Long.toString(hostId),
                IdentitySeeder.HOST_LOGIN_ID, loginId, IdentitySeeder.HOST_PASSWORD, PASSWORD);
        assertThat(new IdentitySeeder(IdentitySeeder.AccountType.HOST, env::get, hosts, admins, entityManager,
                passwordEncoder, transactionManager, Clock.systemUTC()).seed()).isTrue();
    }

    private MvcResult login(String body) throws Exception {
        var request = post(PATH).contentType(MediaType.APPLICATION_JSON);
        if (body != null) {
            request.content(body);
        }
        return mvc.perform(request).andReturn();
    }

    private String json(String id, String password) throws Exception {
        return objectMapper.writeValueAsString(Map.of("loginId", id, "password", password));
    }

    @Test
    void successReturnsContractBodyAndHostToken() throws Exception {
        long started = System.nanoTime();
        MvcResult result = login(json(loginId, PASSWORD));
        long millis = (System.nanoTime() - started) / 1_000_000;
        System.out.println("[perf] host login success: " + millis + "ms (target 1000ms, limit 10000ms)");
        assertThat(millis).isLessThan(10_000);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("expiresIn").asLong()).isEqualTo(1800);
        var claims = SignedJWT.parse(body.get("accessToken").asText()).getJWTClaimsSet();
        assertThat(claims.getStringClaim("typ")).isEqualTo("HOST");
        assertThat(claims.getClaim("hostId")).isEqualTo(hostId);
        Long credentialId = jdbc.queryForObject("SELECT id FROM host_credential WHERE login_id = ?", Long.class, loginId);
        assertThat(claims.getSubject()).isEqualTo(Long.toString(credentialId));
    }

    @Test
    void everyFailureIsTheSame401() throws Exception {
        String expected = null;
        long started = System.nanoTime();
        String[] bodies = {json(loginId, "wrong-password"), json("nobody.here", PASSWORD), json(loginId.toUpperCase(), PASSWORD),
                json(loginId, "a".repeat(73)), "{}", "{not json", null, "{\"loginId\": 1, \"password\": []}"};
        for (String body : bodies) {
            MvcResult result = login(body);
            assertThat(result.getResponse().getStatus()).as(String.valueOf(body)).isEqualTo(401);
            JsonNode error = objectMapper.readTree(result.getResponse().getContentAsString());
            String summary = error.get("message").asText() + "|" + error.get("meta").get("code").asText();
            if (expected == null) {
                expected = summary;
            }
            assertThat(summary).isEqualTo(expected);
        }
        long millis = (System.nanoTime() - started) / 1_000_000 / bodies.length;
        System.out.println("[perf] host login failure (avg): " + millis + "ms (target 1000ms, limit 10000ms)");
        assertThat(millis).isLessThan(10_000);
        assertThat(expected).isEqualTo("아이디 또는 비밀번호가 올바르지 않습니다|b0008");
    }
}
