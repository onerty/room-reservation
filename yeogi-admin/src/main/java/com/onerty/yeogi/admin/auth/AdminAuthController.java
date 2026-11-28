package com.onerty.yeogi.admin.auth;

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

/** 관리자 로그인(계약 C5, BR1.2). 응답 본문은 계약의 TokenResponse 그대로입니다. */
@RestController
@RequiredArgsConstructor
public class AdminAuthController {

    private final AccountLoginService loginService;

    @PostMapping("/api/v1/admin/auth/login")
    public TokenResponse login(@RequestBody(required = false) LoginRequest request) {
        return loginService.loginAdmin(request);
    }

    /** 빈 본문·형식이 틀린 JSON도 같은 401입니다(NFR6.4). */
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<BaseResponse.error> unreadable(HttpServletRequest request) {
        loginService.recordUnreadableRequest(TokenType.ADMIN);
        ErrorType error = ErrorType.INVALID_CREDENTIALS;
        return ResponseEntity.status(error.getHttpStatus())
                .body(new BaseResponse.error("uri=" + request.getRequestURI(), error));
    }
}
