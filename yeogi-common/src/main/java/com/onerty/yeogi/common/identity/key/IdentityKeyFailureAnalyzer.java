package com.onerty.yeogi.common.identity.key;

import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** 키 설정 오류로 시작이 멈출 때 원인과 조치를 안내합니다(NFR6.13). */
public class IdentityKeyFailureAnalyzer extends AbstractFailureAnalyzer<IdentityKeyException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, IdentityKeyException cause) {
        return new FailureAnalysis(
                "Identity signing keys are not usable: " + cause.getMessage(),
                "Set " + SigningKeyLoader.PRIVATE_KEY_FILE_VARIABLE + ", " + SigningKeyLoader.KID_VARIABLE + " and "
                        + SigningKeyLoader.PUBLIC_KEYS_DIR_VARIABLE
                        + ". For local runs, create a throwaway key pair with scripts/identity/dev-keys.sh build/identity-keys.",
                cause);
    }
}
