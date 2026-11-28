package com.onerty.yeogi.common.term;


import com.onerty.yeogi.common.util.BaseEntity;
import jakarta.persistence.*;
import lombok.*;


@Entity
// (title, version) 고유 제약(#72, V6). 이름은 마이그레이션과 같아야 verify.sh의 Hibernate 기준 스키마 비교가 통과합니다.
@Table(name = "terms", uniqueConstraints = @UniqueConstraint(name = "uk_terms_title_version", columnNames = {"title", "version"}))
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class Term extends BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long termId;

    private String title;
    private boolean isRequired;

    @Column(columnDefinition = "TEXT")
    private String content;
    private Integer version;
    
    @Version
    private Integer jpaVersion;
}
