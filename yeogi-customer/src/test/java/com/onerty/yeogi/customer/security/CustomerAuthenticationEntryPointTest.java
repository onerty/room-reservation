package com.onerty.yeogi.customer.security;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.identity.key.IdentityKeys;
import com.onerty.yeogi.common.identity.token.TokenIssuer;
import com.onerty.yeogi.common.identity.token.TokenType;
import com.onerty.yeogi.common.user.User;
import com.onerty.yeogi.customer.user.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/**
 * #19 인증이 필요한 경로(현재 인증 주체를 읽는 {@code GET /api/users/v1/auth/me})의 401 응답과 공개 경로 유지(기준선 CA2).
 * 실제 MySQL 검증 스키마와 Redis가 필요합니다. 테스트가 만든 Redis 키만 지웁니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CustomerAuthenticationEntryPointTest {

    private static final String ME = "/api/users/v1/auth/me";
    private static final String TOKEN = "/api/users/v1/auth/token";
    private static final String PASSWORD = "Passw0rd!";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private UserRepository users;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ObjectMapper objectMapper;
    @Autowired
    private TokenIssuer issuer;
    @Autowired
    private IdentityKeys keys;
    @Autowired
    private StringRedisTemplate redis;

    private final List<String> createdKeys = new ArrayList<>();
    private User user;

    @BeforeEach
    void createUser() {
        user = users.saveAndFlush(User.builder().userType(0).nickname("e" + UUID.randomUUID().toString().substring(0, 6))
                .userIdentifier(UUID.randomUUID() + "@entry.test").userPassword(passwordEncoder.encode(PASSWORD)).build());
        createdKeys.add("logout:refresh:" + user.getUserId());
    }

    @AfterEach
    void cleanRedis() {
        redis.delete(createdKeys);
    }

    private MvcResult perform(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request).andReturn();
    }

    private MvcResult me(String authorization) throws Exception {
        var request = get(ME);
        if (authorization != null) {
            request.header("Authorization", authorization);
        }
        return perform(request);
    }

    private void assertUnauthorized(MvcResult result, String code) throws Exception {
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(result.getResponse().getContentType()).startsWith(MediaType.APPLICATION_JSON_VALUE);
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        assertThat(body.get("statusCode").asInt()).isEqualTo(401);
        assertThat(body.get("meta").get("code").asText()).isEqualTo(code);
        assertThat(body.get("url").asText()).isEqualTo("uri=" + ME);
    }

    private String customerAccessToken() {
        return issuer.issueAccess(TokenType.CUSTOMER, user.getUserId(), null);
    }

    @Test
    void meWithValidCustomerTokenReturns200() throws Exception {
        MvcResult result = me("Bearer " + customerAccessToken());
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        assertThat(result.getResponse().getContentAsString()).contains(user.getUserIdentifier());
    }

    @Test
    void meWithoutTokenReturns401() throws Exception {
        assertUnauthorized(me(null), "b0003");
    }

    @Test
    void meWithMalformedOrNonBearerHeaderReturns401() throws Exception {
        assertUnauthorized(me("Bearer not-a-jwt"), "b0003");
        assertUnauthorized(me("Bearer "), "b0003");
        assertUnauthorized(me(customerAccessToken()), "b0003"); // Bearer 접두어 없음
        assertUnauthorized(me("Basic dXNlcjpwdw=="), "b0003");
    }

    @Test
    void meWithNonCustomerAccessTokenReturns401() throws Exception {
        assertUnauthorized(me("Bearer " + issuer.issueRefresh(user.getUserId())), "b0003");
        assertUnauthorized(me("Bearer " + issuer.issueAccess(TokenType.HOST, user.getUserId(), 1L)), "b0003");
        assertUnauthorized(me("Bearer " + issuer.issueAccess(TokenType.ADMIN, user.getUserId(), null)), "b0003");
    }

    @Test
    void meWithExpiredTokenReturns401() throws Exception {
        Clock past = Clock.fixed(Instant.now().minus(TokenIssuer.ACCESS_TOKEN_LIFETIME).minusSeconds(120), ZoneOffset.UTC);
        String expired = new TokenIssuer(keys, past).issueAccess(TokenType.CUSTOMER, user.getUserId(), null);
        assertUnauthorized(me("Bearer " + expired), "b0003");
    }

    @Test
    void meWithTokenOfMissingUserReturns401() throws Exception {
        long missing = user.getUserId() + 1_000_000L;
        assertThat(users.findById(missing)).isEmpty();
        assertUnauthorized(me("Bearer " + issuer.issueAccess(TokenType.CUSTOMER, missing, null)), "b0003");
    }

    @Test
    void meWithLoggedOutTokenKeepsLoggedOutCode() throws Exception {
        String at = customerAccessToken();
        createdKeys.add(at);
        assertThat(perform(delete(TOKEN).header("Authorization", "Bearer " + at)).getResponse().getStatus()).isEqualTo(200);
        assertUnauthorized(me("Bearer " + at), "b0007");
    }

    @Test
    void publicFlowsStayOpenWithoutToken() throws Exception {
        LocalDate checkIn = LocalDate.now().plusDays(1);
        String search = "?location=nowhere-" + UUID.randomUUID() + "&checkIn=" + checkIn + "&checkOut=" + checkIn.plusDays(1)
                + "&guestCount=2";
        assertThat(perform(get("/api/rooms/page" + search)).getResponse().getStatus()).isEqualTo(200);
        assertThat(perform(get("/api/rooms/scroll" + search)).getResponse().getStatus()).isEqualTo(200);

        // 로그인·토큰 갱신·가입은 토큰 없이 각자의 결과(401 진입점이 아님)를 냅니다.
        MvcResult login = perform(post(TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("email", user.getUserIdentifier(), "password", PASSWORD))));
        assertThat(login.getResponse().getStatus()).isEqualTo(200);
        createdKeys.add(objectMapper.readTree(login.getResponse().getContentAsString()).get("data").get("accessToken").asText());
        assertThat(perform(patch(TOKEN).contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + issuer.issueRefresh(user.getUserId()) + "\"}")).getResponse().getStatus())
                .isEqualTo(200);
        assertThat(perform(post("/api/users/signup").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .getResponse().getStatus()).isEqualTo(400);
        assertNotEntryPoint(perform(get("/api/users/v1/terms/agree")));
        assertNotEntryPoint(perform(get("/api/users/v1/nicknames-recommendation")));
    }

    @Test
    void publicFlowsIgnoreInvalidToken() throws Exception {
        LocalDate checkIn = LocalDate.now().plusDays(1);
        assertThat(perform(get("/api/rooms/page?location=x&checkIn=" + checkIn + "&checkOut=" + checkIn.plusDays(1)
                + "&guestCount=1").header("Authorization", "Bearer not-a-jwt")).getResponse().getStatus()).isEqualTo(200);
        assertNotEntryPoint(perform(get("/api/users/v1/terms/agree").header("Authorization", "Bearer not-a-jwt")));
    }

    private void assertNotEntryPoint(MvcResult result) throws Exception {
        assertThat(result.getResponse().getStatus()).isNotEqualTo(401).isNotEqualTo(403).isLessThan(500);
    }
}
