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
}
