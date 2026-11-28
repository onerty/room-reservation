package com.onerty.yeogi.admin.auth;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.nimbusds.jwt.SignedJWT;
import com.onerty.yeogi.common.identity.account.AdminUser;
import com.onerty.yeogi.common.identity.account.AdminUserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;

/** 관리자 로그인 API(계약 C5, BR1.2, BR1.3). 실제 MySQL 검증 스키마가 필요합니다. */
@SpringBootTest
@AutoConfigureMockMvc
class AdminAuthControllerTest {

    private static final String PATH = "/api/v1/admin/auth/login";
    private static final String PASSWORD = "admin-password-1";

    @Autowired
    private MockMvc mvc;
    @Autowired
    private AdminUserRepository admins;
    @Autowired
    private PasswordEncoder passwordEncoder;
    @Autowired
    private ObjectMapper objectMapper;

    private AdminUser admin;

    @BeforeEach
    void createAdmin() {
        admin = admins.saveAndFlush(new AdminUser("Admin." + UUID.randomUUID().toString().substring(0, 8),
                passwordEncoder.encode(PASSWORD), LocalDateTime.now(ZoneOffset.UTC)));
    }

    private MvcResult login(String id, String password) throws Exception {
        return mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON)
                .content(objectMapper.writeValueAsString(Map.of("loginId", id, "password", password)))).andReturn();
    }

    @Test
    void successReturnsAdminTokenWithoutHostId() throws Exception {
        MvcResult result = login(admin.getLoginId(), PASSWORD);
        assertThat(result.getResponse().getStatus()).isEqualTo(200);
        JsonNode body = objectMapper.readTree(result.getResponse().getContentAsString());
        var claims = SignedJWT.parse(body.get("accessToken").asText()).getJWTClaimsSet();
        assertThat(claims.getStringClaim("typ")).isEqualTo("ADMIN");
        assertThat(claims.getSubject()).isEqualTo(admin.getId().toString());
        assertThat(claims.getClaims()).doesNotContainKey("hostId");
        assertThat(body.get("expiresIn").asLong()).isEqualTo(1800);
    }

    @Test
    void wrongPasswordAndDifferentCaseAre401() throws Exception {
        assertThat(login(admin.getLoginId(), "wrong-password").getResponse().getStatus()).isEqualTo(401);
        assertThat(login(admin.getLoginId().toLowerCase(), PASSWORD).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void malformedBodyIs401NotServerError() throws Exception {
        MvcResult result = mvc.perform(post(PATH).contentType(MediaType.APPLICATION_JSON).content("[")).andReturn();
        assertThat(result.getResponse().getStatus()).isEqualTo(401);
        assertThat(objectMapper.readTree(result.getResponse().getContentAsString()).get("meta").get("code").asText())
                .isEqualTo("b0008");
    }
}
