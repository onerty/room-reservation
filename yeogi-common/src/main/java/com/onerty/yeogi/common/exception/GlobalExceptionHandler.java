package com.onerty.yeogi.common.exception;

import com.onerty.yeogi.common.util.BaseResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.TypeMismatchException;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.web.bind.MissingRequestHeaderException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;

import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

import static com.onerty.yeogi.common.exception.ErrorType.INTERNAL_SERVER_ERROR;
import static com.onerty.yeogi.common.exception.ErrorType.INVALID_REQUEST_FORMAT;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(YeogiException.class)
    public ResponseEntity<BaseResponse.error> handleYeogiException(YeogiException ex, WebRequest request) {

        ErrorType errorType = ex.getErrorType();
        Map<String, Object> parameters = ex.getParameters() != null ? ex.getParameters() : new HashMap<>();
        Consumer<String> logger = ex.getLogConsumer();

        String errorMessage = String.format("[YeogiException] Type: %s | Message: %s | Parameters: %s\nStackTrace:\n%s",
                errorType, ex.getMessage(), parameters, getStackTraceAsString(ex));

        logger.accept(errorMessage);

        BaseResponse.error errorResponse = new BaseResponse.error(
                request.getDescription(false),
                errorType
        );

        return ResponseEntity.status(errorType.getHttpStatus().value()).body(errorResponse);
    }

    /**
     * 요청 형식 오류는 400(c0001)입니다(#49): 경로·쿼리 값의 타입 불일치(숫자 아닌 id, 날짜 형식 오류), 객체 바인딩 실패,
     * 필수 쿼리 파라미터·헤더 누락, 읽을 수 없는 본문(형식이 깨진 JSON). 클라이언트 오류라 스택 없이 WARN으로 남깁니다.
     * 입력값은 응답에 되돌려 주지 않습니다. 컨트롤러에 따로 둔 처리기(호스트·관리자 로그인의 401)가 먼저 적용됩니다.
     */
    @ExceptionHandler({TypeMismatchException.class, BindException.class, MissingServletRequestParameterException.class,
            MissingRequestHeaderException.class, HttpMessageNotReadableException.class})
    public ResponseEntity<BaseResponse.error> handleRequestFormatException(Exception ex, WebRequest request) {
        log.warn("[RequestFormat] Path: {} | {}: {}", request.getDescription(false), ex.getClass().getSimpleName(),
                ex.getMessage());

        BaseResponse.error errorResponse = new BaseResponse.error(request.getDescription(false), INVALID_REQUEST_FORMAT);
        return ResponseEntity.status(INVALID_REQUEST_FORMAT.getHttpStatus().value()).body(errorResponse);
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<BaseResponse.error> handleGenericException(Exception ex, WebRequest request) {

        Map<String, Object> parameters = new HashMap<>();

        String errorMessage = String.format("[Unhandled Exception] Path: %s | Message: %s\nStackTrace:\n%s",
                request.getDescription(false), ex.getMessage(), getStackTraceAsString(ex));

        log.error(errorMessage);

        BaseResponse.error errorResponse = new BaseResponse.error(
                request.getDescription(false),
                INTERNAL_SERVER_ERROR
        );

        return ResponseEntity.status(500).body(errorResponse);
    }

    private String getStackTraceAsString(Throwable throwable) {
        StringBuilder sb = new StringBuilder();
        for (StackTraceElement element : throwable.getStackTrace()) {
            sb.append("\tat ").append(element).append("\n");
        }
        return sb.toString();
    }
}
