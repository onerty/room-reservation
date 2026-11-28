package com.onerty.yeogi.customer.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.util.BaseResponse;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.stereotype.Component;

import java.io.IOException;

/**
 * 인증이 필요한 경로를 인증 없이 호출하면 401을 응답합니다(#19). 토큰이 없거나, 잘못됐거나, 고객 접근 토큰이 아니거나,
 * 토큰의 회원이 없으면 여기로 옵니다. 응답 본문은 {@code GlobalExceptionHandler}와 같은 {@link BaseResponse.error} 형식입니다.
 */
@Component
public class CustomerAuthenticationEntryPoint implements AuthenticationEntryPoint {

    private final ObjectMapper objectMapper;

    public CustomerAuthenticationEntryPoint(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    @Override
    public void commence(HttpServletRequest request, HttpServletResponse response,
                         AuthenticationException authException) throws IOException {
        write(request, response, ErrorType.INVALID_ACCESS_TOKEN);
    }

    /** 오류 응답을 씁니다. 인증 필터의 로그아웃 토큰 거부(#18)도 같은 형식을 씁니다. */
    void write(HttpServletRequest request, HttpServletResponse response, ErrorType errorType) throws IOException {
        response.setStatus(errorType.getHttpStatus().value());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding("UTF-8");
        objectMapper.writeValue(response.getWriter(), new BaseResponse.error("uri=" + request.getRequestURI(), errorType));
    }
}
