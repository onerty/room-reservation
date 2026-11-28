package com.onerty.yeogi.host.auth;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.identity.login.AccountLoginService;
import com.onerty.yeogi.common.identity.login.LoginRequest;
import com.onerty.yeogi.common.identity.login.TokenResponse;
import com.onerty.yeogi.common.identity.token.TokenType;
import com.onerty.yeogi.common.util.BaseResponse;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/** 호스트 로그인(계약 C5, BR1.1). 응답 본문은 계약의 TokenResponse 그대로입니다. */
@RestController
@RequiredArgsConstructor
public class HostAuthController {

    private final AccountLoginService loginService;

    @PostMapping("/api/v1/host/auth/login")
    public TokenResponse login(@RequestBody(required = false) LoginRequest request) {
        return loginService.loginHost(request);
    }

    /** 빈 본문·형식이 틀린 JSON도 같은 401입니다(NFR6.4). 처리기가 던진 예외는 공통 처리기로 가지 않아 직접 응답합니다. */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<BaseResponse.error> unreadable(HttpServletRequest request) {
        loginService.recordUnreadableRequest(TokenType.HOST);
        ErrorType error = ErrorType.INVALID_CREDENTIALS;
        return ResponseEntity.status(error.getHttpStatus())
                .body(new BaseResponse.error("uri=" + request.getRequestURI(), error));
    }
}
