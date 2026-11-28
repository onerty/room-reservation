package com.onerty.yeogi.common.exception;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.head;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #57 405(c0002, Allow)·415(c0003, Accept)·404(c0004) 처리. WARN 로그, 고정 메시지. #49의 400과 500은 그대로. */
@ExtendWith(OutputCaptureExtension.class)
class GlobalExceptionHandlerClientErrorTest {

    @RestController
    static class ProbeController {
        @GetMapping("/probe/item")
        String read() {
            return "read";
        }

        @PostMapping(path = "/probe/item", consumes = MediaType.APPLICATION_JSON_VALUE)
        String create(@RequestBody Map<String, Object> body) {
            return "created " + body.size();
        }

        @GetMapping("/probe/missing-resource")
        String missingResource() throws NoResourceFoundException {
            throw new NoResourceFoundException(HttpMethod.GET, "probe/static.css");
        }

        @GetMapping("/probe/missing-handler")
        String missingHandler() throws NoHandlerFoundException {
            throw new NoHandlerFoundException("GET", "/probe/none", new HttpHeaders());
        }

        @GetMapping("/probe/boom")
        String boom() {
            throw new IllegalStateException("boom");
        }
    }

    private MockMvc mvc;

    @BeforeEach
    void setUp() {
        mvc = MockMvcBuilders.standaloneSetup(new ProbeController())
                .setControllerAdvice(new GlobalExceptionHandler()).build();
    }

    private static ResultActions assertError(ResultActions result, int status, String code) throws Exception {
        return result.andExpect(status().is(status))
                .andExpect(jsonPath("$.statusCode").value(status))
                .andExpect(jsonPath("$.meta.code").value(code));
    }

    @Test
    void supportedMethodAndMediaTypeStillWork() throws Exception {
        mvc.perform(get("/probe/item")).andExpect(status().isOk());
        mvc.perform(head("/probe/item")).andExpect(status().isOk()); // GET 매핑은 HEAD도 받음(경계)
        mvc.perform(post("/probe/item").contentType(MediaType.APPLICATION_JSON).content("{\"a\":1}"))
                .andExpect(status().isOk());
        mvc.perform(post("/probe/item").contentType("application/json;charset=UTF-8").content("{}"))
                .andExpect(status().isOk()); // 매개변수가 붙은 JSON(경계)
    }

    @Test
    void unsupportedMethodIs405WithAllowHeader() throws Exception {
        assertError(mvc.perform(delete("/probe/item")), 405, "c0002")
                .andExpect(jsonPath("$.message").value("지원하지 않는 요청 메서드입니다"))
                .andExpect(header().string(HttpHeaders.ALLOW, org.hamcrest.Matchers.allOf(
                        org.hamcrest.Matchers.containsString("GET"), org.hamcrest.Matchers.containsString("POST"))));
        assertError(mvc.perform(put("/probe/item").contentType(MediaType.APPLICATION_JSON).content("{}")), 405, "c0002");
    }

    @Test
    void unsupportedMediaTypeIs415WithAcceptHeader() throws Exception {
        assertError(mvc.perform(post("/probe/item").contentType(MediaType.TEXT_PLAIN).content("a=1")), 415, "c0003")
                .andExpect(jsonPath("$.message").value("지원하지 않는 콘텐츠 형식입니다"))
                .andExpect(header().string(HttpHeaders.ACCEPT, org.hamcrest.Matchers.containsString("application/json")));
        assertError(mvc.perform(post("/probe/item").contentType(MediaType.APPLICATION_XML).content("<a/>")), 415, "c0003");
        assertError(mvc.perform(post("/probe/item").content("{}")), 415, "c0003"); // Content-Type 없음
    }

    @Test
    void missingResourceOrHandlerIs404() throws Exception {
        assertError(mvc.perform(get("/probe/missing-resource")), 404, "c0004")
                .andExpect(jsonPath("$.message").value("요청한 경로를 찾을 수 없습니다"));
        assertError(mvc.perform(get("/probe/missing-handler")), 404, "c0004");
    }

    @Test
    void formatErrorAndServerErrorKeepTheirHandling() throws Exception {
        assertError(mvc.perform(post("/probe/item").contentType(MediaType.APPLICATION_JSON).content("{\"a\":")), 400, "c0001");
        assertError(mvc.perform(get("/probe/boom")), 500, "common");
    }

    @Test
    void clientErrorsAreWarnWithFixedMessage(CapturedOutput output) throws Exception {
        String body = mvc.perform(post("/probe/item").contentType("text/x-injected-value").content("x"))
                .andExpect(status().isUnsupportedMediaType()).andReturn().getResponse().getContentAsString();
        assertThat(body).doesNotContain("x-injected-value");
        mvc.perform(delete("/probe/item")).andExpect(status().isMethodNotAllowed());
        assertThat(output).contains("WARN").contains("[ClientRequest]").doesNotContain("[Unhandled Exception]");
    }
}
