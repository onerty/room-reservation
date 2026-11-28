package com.onerty.yeogi.common.exception;

import lombok.AllArgsConstructor;
import lombok.Getter;
import org.springframework.http.HttpStatus;

@Getter
@AllArgsConstructor
public enum ErrorType {

    TERMS_NOT_FOUND("a0001", HttpStatus.NOT_FOUND, "저장된 약관 내역이 없습니다"),
    SMS_AUTH_MISSING_REQUIRED_FIELD("a0002", HttpStatus.BAD_REQUEST, "sms 인증 필수 입력값이 누락되었습니다"),
    SMS_AUTH_FAILED("a0003", HttpStatus.UNAUTHORIZED, "sms 인증에 실패했습니다"),
    INVALID_PASSWORD_FORMAT("a0004", HttpStatus.BAD_REQUEST, "비밀번호 형식이 올바르지 않습니다"),
    INVALID_EMAIL_FORMAT("a0005", HttpStatus.BAD_REQUEST, "이메일 형식이 올바르지 않습니다"),
    DUPLICATE_NICKNAME("a0006", HttpStatus.CONFLICT, "이미 사용 중인 닉네임입니다"),
    DUPLICATE_EMAIL("a0007", HttpStatus.CONFLICT, "이미 사용 중인 이메일입니다"),
    SIGNUP_MISSING_REQUIRED_FIELD("a0008", HttpStatus.BAD_REQUEST, "회원가입 필수 입력값이 누락되었습니다"),
    SIGNUP_INVALID_TERM_ID("a0009", HttpStatus.BAD_REQUEST, "유효하지 않은 약관 ID입니다."),
    SIGNUP_REQUIRED_TERMS_NOT_ACCEPTED("a0010", HttpStatus.BAD_REQUEST, "필수 약관에 동의하지 않았습니다."),

    USER_NOT_FOUND("b0001", HttpStatus.NOT_FOUND, "존재하지 않는 회원입니다"),
    INVALID_PASSWORD("b0002", HttpStatus.UNAUTHORIZED, "비밀번호가 일치하지 않습니다"),
    INVALID_ACCESS_TOKEN("b0003", HttpStatus.UNAUTHORIZED, "유효하지 않은 액세스 토큰입니다"),
    INVALID_REFRESH_TOKEN("b0004", HttpStatus.FORBIDDEN, "유효하지 않은 리프레시 토큰입니다"),
    EXPIRED_ACCESS_TOKEN("b0005", HttpStatus.UNAUTHORIZED, "만료된 액세스 토큰입니다"),
    EXPIRED_REFRESH_TOKEN("b0006", HttpStatus.FORBIDDEN, "만료된 리프레시 토큰입니다"),
    LOGGED_OUT_TOKEN("b0007", HttpStatus.UNAUTHORIZED, "로그아웃된 토큰입니다"),
    INVALID_CREDENTIALS("b0008", HttpStatus.UNAUTHORIZED, "아이디 또는 비밀번호가 올바르지 않습니다"),

    ALREADY_EXIST_TERM("t0001", HttpStatus.CONFLICT, "이미 존재하는 약관입니다."),
    TERM_NOT_FOUND("t0002", HttpStatus.NOT_FOUND, "해당 약관을 찾을 수 없습니다."),
    TERM_MISSING_FIELD("t0003", HttpStatus.BAD_REQUEST, "약관 생성 필수 입력값이 누락되었습니다"),
    INVALID_TERM_TITLE("t0004", HttpStatus.FORBIDDEN, "유효하지 않은 약관 제목입니다."),
    TERM_CONFLICT("t0005", HttpStatus.CONFLICT, "약관 수정 충돌이 발생했습니다"),

    HOST_NOT_FOUND("h0001", HttpStatus.NOT_FOUND, "호스트가 존재하지 않습니다"),

    ROOM_TYPE_NOT_FOUND("r0001", HttpStatus.NOT_FOUND, "존재하지 않는 RoomType입니다."),
    ROOM_STOCK_NOT_FOUND("r0002", HttpStatus.NOT_FOUND, "해당 날짜에 대한 재고가 없습니다."),
    ACCOMMODATION_HOST_NOT_FOUND("r0006", HttpStatus.CONFLICT, "숙소의 호스트 정보가 없어 예약할 수 없습니다"),
    ROOM_STOCK_EMPTY("r0003", HttpStatus.CONFLICT, "재고가 부족합니다."),
    ROOM_SEARCH_INVALID_CONDITION("r0005", HttpStatus.BAD_REQUEST, "객실 조회 조건이 올바르지 않습니다."),
    RESERVATION_USER_MISMATCH("r0007", HttpStatus.FORBIDDEN, "다른 회원의 예약은 만들 수 없습니다"),
    RESERVATION_INVALID_CONDITION("r0008", HttpStatus.BAD_REQUEST, "예약 조건이 올바르지 않습니다."),
    ROOM_CAPACITY_EXCEEDED("r0009", HttpStatus.BAD_REQUEST, "예약 인원이 객실 정원을 넘습니다."),
    RESERVATION_PAST_CHECK_IN("r0010", HttpStatus.BAD_REQUEST, "지난 날짜는 체크인으로 예약할 수 없습니다."),

    RESERVATION_NOT_FOUND("r0001", HttpStatus.NOT_FOUND, "존재하지 않는 예약입니다."),
    RESERVATION_ALREADY_PAID("r0002", HttpStatus.CONFLICT, "이미 결제 처리된 예약입니다."),
    RESERVATION_AMOUNT_MISMATCH("r0003", HttpStatus.BAD_REQUEST, "결제 금액이 일치하지 않습니다."),
    RESERVATION_NOT_PAYABLE("r0004", HttpStatus.BAD_REQUEST, "결제 완료된 예약만 취소할 수 있습니다."),

    PAYMENT_NOT_FOUND_OR_ALREADY_CANCELED("p0001", HttpStatus.BAD_REQUEST, "결제 정보가 없거나 이미 취소된 결제입니다."),
    PAYMENT_RESERVATION_FORBIDDEN("p0002", HttpStatus.FORBIDDEN, "다른 회원의 예약은 결제하거나 취소할 수 없습니다"),
    PAYMENT_PENDING_REVIEW("p0003", HttpStatus.CONFLICT, "확인 중인 이전 결제가 있어 결제할 수 없습니다"),
    STOCK_NOT_FOUND("s0001", HttpStatus.NOT_FOUND, "재고 정보가 없습니다."),

    LOCK_ACQUISITION_FAILED("l0001", HttpStatus.CONFLICT, "락을 획득하지 못했습니다."),
    LOCK_INTERRUPTED("l0002", HttpStatus.INTERNAL_SERVER_ERROR, "락 대기 중 인터럽트가 발생했습니다."),
    CONCURRENT_RESERVATION_CONFLICT("l0003",  HttpStatus.CONFLICT, "이미 결제된 예약입니다"),
    INVALID_REQUEST_FORMAT("c0001", HttpStatus.BAD_REQUEST, "요청 형식이 올바르지 않습니다"),
    METHOD_NOT_ALLOWED("c0002", HttpStatus.METHOD_NOT_ALLOWED, "지원하지 않는 요청 메서드입니다"),
    UNSUPPORTED_MEDIA_TYPE("c0003", HttpStatus.UNSUPPORTED_MEDIA_TYPE, "지원하지 않는 콘텐츠 형식입니다"),
    RESOURCE_NOT_FOUND("c0004", HttpStatus.NOT_FOUND, "요청한 경로를 찾을 수 없습니다"),
    INTERNAL_SERVER_ERROR("common", HttpStatus.INTERNAL_SERVER_ERROR, "서버 내부 오류");

    private String code;
    private HttpStatus httpStatus;
    private String message;
}
