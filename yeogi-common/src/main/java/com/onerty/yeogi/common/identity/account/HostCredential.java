package com.onerty.yeogi.common.identity.account;

import com.onerty.yeogi.common.user.Host;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.FetchType;
import jakarta.persistence.ForeignKey;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.OneToOne;
import jakarta.persistence.Table;
import jakarta.persistence.UniqueConstraint;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;

import java.time.LocalDateTime;

/**
 * 호스트 로그인 자격 증명(U3, FR11.1). 호스트 한 명에 하나입니다(BR4.3).
 * 컬럼 정의와 제약 이름은 Flyway V4와 같습니다.
 */
@Entity
@Table(name = "host_credential", uniqueConstraints = {
        @UniqueConstraint(name = "uk_host_credential_host", columnNames = "host_id"),
        @UniqueConstraint(name = "uk_host_credential_login_id", columnNames = "login_id")})
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class HostCredential {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @OneToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "host_id", nullable = false, foreignKey = @ForeignKey(name = "fk_host_credential_host"))
    private Host host;

    @Column(name = "login_id", nullable = false,
            columnDefinition = "varchar(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin")
    private String loginId;

    @Column(name = "password_hash", nullable = false, length = 100)
    private String passwordHash;

    /** UTC(DB 세션 시간대 UTC, ADR-015). */
    @Column(name = "created_at", nullable = false)
    private LocalDateTime createdAt;

    public HostCredential(Host host, String loginId, String passwordHash, LocalDateTime createdAt) {
        this.host = host;
        this.loginId = loginId;
        this.passwordHash = passwordHash;
        this.createdAt = createdAt;
    }

    /** 토큰의 hostId(host.host_id). 지연 로딩 프록시를 초기화하지 않고 식별자만 읽습니다. */
    public Long hostId() {
        return host.getId();
    }
}
