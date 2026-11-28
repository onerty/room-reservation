package com.onerty.yeogi.common.identity.key;

/**
 * 서명 키 설정 오류(BR3.1, BR3.2). 메시지에는 변수 이름·경로·이유만 담고 키 내용은 담지 않습니다(NFR6.2).
 * 발급하는 앱은 이 예외로 시작을 멈춥니다(NFR6.13).
 */
public class IdentityKeyException extends IllegalStateException {

    public IdentityKeyException(String message) {
        super(message);
    }
}
