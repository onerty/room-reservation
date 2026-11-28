package com.onerty.yeogi.customer.user.dto;

import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.util.Checkable;
import org.springframework.util.StringUtils;

public record VerifyCertificationRequest(
        String phoneNumber,
        String certificationNumber
) implements Checkable {

    /** 전화번호·인증번호가 없거나 공백뿐이면 400(a0002)입니다(#48). */
    @Override
    public void check() {
        if (!StringUtils.hasText(phoneNumber) || !StringUtils.hasText(certificationNumber)) {
            throw new YeogiException(ErrorType.SMS_AUTH_MISSING_REQUIRED_FIELD);
        }
    }
}
