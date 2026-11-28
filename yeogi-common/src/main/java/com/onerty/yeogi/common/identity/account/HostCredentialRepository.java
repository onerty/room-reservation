package com.onerty.yeogi.common.identity.account;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface HostCredentialRepository extends JpaRepository<HostCredential, Long> {

    /** 대소문자를 구분해 찾습니다(컬럼 콜레이션 utf8mb4_bin). */
    Optional<HostCredential> findByLoginId(String loginId);

    Optional<HostCredential> findByHostId(Long hostId);
}
