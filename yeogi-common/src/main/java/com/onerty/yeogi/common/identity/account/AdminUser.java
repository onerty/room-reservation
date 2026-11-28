package com.onerty.yeogi.common.identity.account;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 관리자 계정(U3, FR11.2). 컬럼 정의와 제약 이름은 Flyway V4와 같습니다(Hibernate 기준 스키마 비교, ddl-auto=validate).
 * {@code loginId}는 대소문자를 구분합니다({@code utf8mb4_bin}, BR4.2). 비밀번호는 BCrypt 해시만 저장합니다(BR4.1).
 */
@Entity
@Table(name = "admin_user",
        uniqueConstraints = @UniqueConstraint(name = "uk_admin_user_login_id", columnNames = "login_id"))
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class AdminUser {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "login_id", nullable = false,
            columnDefinition = "varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin")
    private String loginId;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    /** UTC(DB 세션 시간대 UTC, ADR-015). */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public AdminUser(String loginId, String passwordHash, LocalDateTime createdAt) {
        this.loginId = loginId;
        this.passwordHash = passwordHash;
        this.createdAt = createdAt;
    }
}
