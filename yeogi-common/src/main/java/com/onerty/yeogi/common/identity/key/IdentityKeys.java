package com.onerty.yeogi.common.identity.key;

import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.util.Map;

/**
 * 시작할 때 한 번 읽은 서명 키 묶음(불변). 발급기와 검증기가 같은 객체를 씁니다(logical-components 2절).
 *
 * @param signingKid 발급에 쓰는 kid
 * @param privateKey 발급 개인 키
 * @param publicKeys kid → 공개 키(발급 kid 포함, 교체 중 이전 kid도 있을 수 있음)
 */
public record IdentityKeys(String signingKid, RSAPrivateKey privateKey, Map<String, RSAPublicKey> publicKeys) {

    public IdentityKeys {
        publicKeys = Map.copyOf(publicKeys);
    }
}
