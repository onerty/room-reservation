package com.onerty.yeogi.common.exception;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import static org.assertj.core.api.Assertions.assertThat;

class ErrorTypeTest {

    @Test
    void roomSearchInvalidConditionIsBadRequest() {
        ErrorType type = ErrorType.ROOM_SEARCH_INVALID_CONDITION;

        assertThat(type.getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(type.getCode()).isEqualTo("r0005");
        assertThat(type.getMessage()).isNotBlank();
    }

    @Test
    void invalidRequestFormatIsBadRequestWithUniqueCode() {
        ErrorType type = ErrorType.INVALID_REQUEST_FORMAT;

        assertThat(type.getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(type.getCode()).isEqualTo("c0001");
        assertThat(java.util.Arrays.stream(ErrorType.values()).filter(t -> t.getCode().equals("c0001"))).hasSize(1);
    }

    @Test
    void clientRequestErrorTypesUseTheirHttpStatusAndUniqueCodes() {
        assertThat(ErrorType.METHOD_NOT_ALLOWED.getHttpStatus()).isEqualTo(HttpStatus.METHOD_NOT_ALLOWED);
        assertThat(ErrorType.UNSUPPORTED_MEDIA_TYPE.getHttpStatus()).isEqualTo(HttpStatus.UNSUPPORTED_MEDIA_TYPE);
        assertThat(ErrorType.RESOURCE_NOT_FOUND.getHttpStatus()).isEqualTo(HttpStatus.NOT_FOUND);
        for (String code : java.util.List.of("c0001", "c0002", "c0003", "c0004")) {
            assertThat(java.util.Arrays.stream(ErrorType.values()).filter(t -> t.getCode().equals(code))).hasSize(1);
        }
    }

    @Test
    void reservationUserMismatchIsForbiddenWithUniqueCode() {
        ErrorType type = ErrorType.RESERVATION_USER_MISMATCH;

        assertThat(type.getHttpStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(type.getCode()).isEqualTo("r0007");
        assertThat(java.util.Arrays.stream(ErrorType.values()).filter(t -> t.getCode().equals("r0007"))).hasSize(1);
    }

    @Test
    void reservationInvalidConditionIsBadRequestWithUniqueCode() {
        ErrorType type = ErrorType.RESERVATION_INVALID_CONDITION;

        assertThat(type.getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(type.getCode()).isEqualTo("r0008");
        assertThat(java.util.Arrays.stream(ErrorType.values()).filter(t -> t.getCode().equals("r0008"))).hasSize(1);
    }

    @Test
    void roomCapacityExceededIsBadRequestWithUniqueCode() {
        ErrorType type = ErrorType.ROOM_CAPACITY_EXCEEDED;

        assertThat(type.getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(type.getCode()).isEqualTo("r0009");
        assertThat(java.util.Arrays.stream(ErrorType.values()).filter(t -> t.getCode().equals("r0009"))).hasSize(1);
    }

    @Test
    void reservationPastCheckInIsBadRequestWithUniqueCode() {
        ErrorType type = ErrorType.RESERVATION_PAST_CHECK_IN;

        assertThat(type.getHttpStatus()).isEqualTo(HttpStatus.BAD_REQUEST);
        assertThat(type.getCode()).isEqualTo("r0010");
        assertThat(java.util.Arrays.stream(ErrorType.values()).filter(t -> t.getCode().equals("r0010"))).hasSize(1);
    }

    @Test
    void paymentErrorTypesUseU5StatusAndUniqueCodes() {
        assertThat(ErrorType.PAYMENT_RESERVATION_FORBIDDEN.getHttpStatus()).isEqualTo(HttpStatus.FORBIDDEN);
        assertThat(ErrorType.PAYMENT_RESERVATION_FORBIDDEN.getCode()).isEqualTo("p0002");
        assertThat(ErrorType.PAYMENT_PENDING_REVIEW.getHttpStatus()).isEqualTo(HttpStatus.CONFLICT);
        assertThat(ErrorType.PAYMENT_PENDING_REVIEW.getCode()).isEqualTo("p0003");
        for (String code : java.util.List.of("p0002", "p0003")) {
            assertThat(java.util.Arrays.stream(ErrorType.values()).filter(t -> t.getCode().equals(code))).hasSize(1);
        }
    }
}
