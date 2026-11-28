package com.onerty.yeogi.customer;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.allOf;
import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #57 고객 앱(보안 필터 포함 실제 컨텍스트)에서 405·415·없는 경로 404. #19의 인증(401)·#49의 400은 그대로.
 * 실제 MySQL 검증 스키마와 Redis가 필요합니다.
 */
@SpringBootTest
@AutoConfigureMockMvc
class CustomerClientErrorTest {

    @Autowired
    private MockMvc mvc;

    private static ResultActions assertError(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status)).andExpect(jsonPath("$.meta.code").value(code));
    }

    @Test
    void unsupportedMethodIs405WithAllowHeader() throws Exception {
        assertError(mvc.perform(put("/api/users/v1/auth/token")), 405, "c0002")
                .andExpect(header().string(HttpHeaders.ALLOW, allOf(containsString("POST"), containsString("PATCH"),
                        containsString("DELETE"))));
        assertError(mvc.perform(delete("/api/rooms/page")), 405, "c0002")
                .andExpect(header().string(HttpHeaders.ALLOW, containsString("GET")));
        assertError(mvc.perform(post("/api/users/v1/auth/me")), 405, "c0002"); // 인증은 GET에만 요구(#19)
    }

    @Test
    void unsupportedMediaTypeIs415() throws Exception {
        assertError(mvc.perform(post("/api/users/v1/auth/token").contentType(MediaType.TEXT_PLAIN).content("a")),
                415, "c0003").andExpect(header().string(HttpHeaders.ACCEPT, containsString("application/json")));
        assertError(mvc.perform(post("/api/users/signup").contentType(MediaType.APPLICATION_FORM_URLENCODED)
                .content("email=a")), 415, "c0003");
    }

    @Test
    void unknownApiPathIs404() throws Exception {
        assertError(mvc.perform(get("/api/users/v1/unknown")), 404, "c0004");
        assertError(mvc.perform(get("/api/rooms/1/rooms/extra")), 404, "c0004");
        assertError(mvc.perform(get("/api/nothing-here")), 404, "c0004");
    }

    @Test
    void pathOutsideApiStillRequiresAuthenticationFirst() throws Exception {
        // /api/** 밖은 #19 보안 설정(anyRequest().authenticated())이 컨트롤러보다 먼저 401로 막습니다(바꾸지 않음).
        assertError(mvc.perform(get("/no-such-page")), 401, "b0003");
    }

    @Test
    void existingHandlingIsUnchanged() throws Exception {
        assertError(mvc.perform(get("/api/users/v1/auth/me")), 401, "b0003"); // #19
        assertError(mvc.perform(post("/api/users/v1/auth/token").contentType(MediaType.APPLICATION_JSON).content("{")),
                400, "c0001"); // #49
        assertError(mvc.perform(get("/api/rooms/page?location=seoul")), 400, "r0005"); // #50
        mvc.perform(get("/api/rooms/page?location=nowhere&checkIn=2030-01-01&checkOut=2030-01-02&guestCount=1"))
                .andExpect(status().isOk());
    }
}
