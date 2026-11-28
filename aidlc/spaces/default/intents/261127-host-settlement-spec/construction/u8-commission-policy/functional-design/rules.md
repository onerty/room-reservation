# U8 비즈니스 규칙: 수수료율 정책 (u8-commission-policy)

> 근거 문서: `inception/requirements-analysis/requirements.md`(FR11.2, FR12, FR13.1, FR23.2, NFR2, NFR5, NFR6), `inception/domain-design/components.md`(CommissionPolicy), `inception/contract-design/contract-summary.md`(C4 토큰 계약, C7 정산 관리 API와 공통 규칙, C9 모듈 인터페이스, 4절 시각 규칙), `inception/units-generation/unit-of-work.md`(U8 책임·경계)
>
> 프로젝트 원칙(project.md Corrections)에 따라 바꾸기 쉬운 세부 사항은 질문 없이 기본값으로 정하고, 근거를 `rationale`에 남겼습니다.

```yaml
rules:
  # ---------- BR1: 수수료율 값 ----------
  - id: BR1.1
    statement: 수수료율 입력은 소수점 둘째 자리까지의 십진 문자열이어야 합니다.
    category: validation
    applies_to: 수수료율 버전 등록 요청의 rate
    trigger: 등록 요청 수신
    logic: >
      IF rate가 문자열이 아니거나 패턴 ^\d{1,2}(\.\d{1,2})?$ 에 맞지 않으면
      THEN 요청을 거부합니다. 숫자(JSON number)로 보낸 값도 거부합니다.
    violation: "400 VALIDATION_ERROR, 저장하지 않음"
    source: FR12.1
    rationale: 계약 C7의 rate 패턴과 "문자열로 주고받는다"는 공통 규칙을 그대로 따릅니다. 숫자를 받으면 부동소수점을 거칠 수 있습니다(NFR2).
  - id: BR1.2
    statement: 수수료율은 0% 이상 100% 미만입니다.
    category: constraint
    applies_to: CommissionRateVersion.rateBasisPoints
    trigger: 등록 요청 수신
    logic: IF 변환한 값이 0 미만이거나 9999(99.99%)를 넘으면 THEN 거부합니다.
    violation: "400 VALIDATION_ERROR"
    source: FR12.1
    rationale: BR1.1 패턴이 이미 0.00~99.99만 허용하지만, 저장 직전 불변식으로 한 번 더 둡니다.
  - id: BR1.3
    statement: 수수료율은 0.01% 단위 정수로 변환해 저장·전달하며, 변환과 비교에 부동소수점을 쓰지 않습니다.
    category: calculation
    applies_to: CommissionRate 값 객체
    trigger: 입력 변환, 저장, 조회 응답, 모듈 인터페이스 반환
    logic: >
      입력 "a.bc"는 a × 100 + bc (소수부가 한 자리면 0을 채움)로 바꿉니다.
      출력은 basisPoints를 100으로 나눈 몫과 나머지로 "몫.나머지(2자리)"를 만듭니다.
    violation: 해당 없음(구현 불변식). 단위 테스트로 검증합니다.
    source: FR12.1
    rationale: NFR2(정수 계산)와 FR15.1의 원 미만 버림을 U10이 정수 연산으로 처리할 수 있게 합니다.

  # ---------- BR2: 버전 등록 ----------
  - id: BR2.1
    statement: 수수료율 변경은 새 버전 추가로만 하며, 버전을 수정하거나 삭제하는 경로를 두지 않습니다.
    category: policy
    applies_to: CommissionRateVersion
    trigger: 모든 쓰기 요청
    logic: >
      쓰기는 등록(추가) 하나뿐입니다. 수정·삭제 API와 내부 함수를 만들지 않습니다.
      아직 적용 전인 버전도 수정·삭제하지 않습니다.
    violation: "해당 경로 없음(정의되지 않은 메서드는 405)"
    source: FR12.2
    rationale: >
      FR12.3은 적용 시작된 버전만 금지하지만, NFR5가 수수료율 버전의 보존을 요구하고 계약 C7에도 수정·삭제 경로가 없습니다.
      적용 전 버전의 정정 기능은 이번 범위에 넣지 않습니다(알려진 한계, functional-spec 5절).
  - id: BR2.2
    statement: 버전이 하나 이상 있으면, 새 버전의 적용 시작 시각은 등록 시각보다 늦어야 합니다.
    category: constraint
    applies_to: 등록 요청의 effectiveFrom
    trigger: 등록 요청 처리(BR2.5의 직렬화 안에서 판단)
    logic: >
      IF 기존 버전이 1개 이상 있고 effectiveFrom <= 등록 시각(createdAt)
      THEN 거부합니다.
    violation: "409 COMMISSION_RATE_ALREADY_EFFECTIVE (계약 C7의 '이미 적용 시작된 시각과 겹침')"
    source: FR12.3
    rationale: >
      과거 시각의 버전을 추가하면 이미 지나간 시각의 유효 수수료율이 바뀝니다. 이는 FR12.3(적용 시작 버전 불변)과
      FR13.1(결제 시점에 고정한 수수료율과 그 시각의 유효 수수료율이 같아야 함)을 깨뜨립니다.
      등록 시각 이후만 허용하면, 이미 조회·고정된 시각(<= 현재)의 결과는 바뀌지 않습니다.
  - id: BR2.3
    statement: 버전이 하나도 없을 때 등록하는 첫 버전은 적용 시작 시각에 제한이 없습니다(과거 시각 허용).
    category: policy
    applies_to: 첫 번째 등록 요청의 effectiveFrom
    trigger: 기존 버전 0개인 상태의 등록 요청
    logic: IF 기존 버전이 0개 THEN BR2.2를 적용하지 않습니다.
    violation: 해당 없음
    source: FR12.1
    rationale: >
      초기 반영 대상은 운영 시작 전에 결제된 예약입니다(FR23.2). 이 예약들의 결제 시각에도 유효 수수료율이 있어야
      U9가 수수료율을 고정할 수 있으므로, 첫 버전은 과거 시각으로 등록할 수 있어야 합니다.
      버전이 없을 때는 조회가 항상 실패하므로(BR3.2) 어떤 거래에도 수수료율이 고정되지 않았고, 소급해도 바뀌는 값이 없습니다.
  - id: BR2.4
    statement: 적용 시작 시각은 버전마다 달라야 합니다.
    category: constraint
    applies_to: CommissionRateVersion.effectiveFrom
    trigger: 등록 요청 처리
    logic: IF 같은 effectiveFrom(UTC 초 단위 비교)의 버전이 이미 있으면 THEN 거부합니다.
    violation: "409 COMMISSION_RATE_DUPLICATE_EFFECTIVE_FROM"
    source: FR12.2
    rationale: 같은 시각에 버전이 둘이면 그 시각의 유효 수수료율이 정해지지 않습니다. 저장소의 유일 제약으로도 막습니다.
  - id: BR2.5
    statement: 등록 요청은 서로 직렬화해 처리합니다.
    category: constraint
    applies_to: 수수료율 버전 등록
    trigger: 동시에 들어온 등록 요청
    logic: >
      기존 버전 수 확인(BR2.3), 시각 검증(BR2.2), 중복 검증(BR2.4), 저장을 다른 등록 요청과 겹치지 않게 한 단위로 처리합니다.
      나중에 처리된 요청은 앞선 요청이 저장한 버전을 보고 판단합니다.
    violation: 나중 요청이 BR2.2 또는 BR2.4에 걸리면 해당 409
    source: FR12.3
    rationale: >
      버전이 없을 때 두 요청이 동시에 "첫 버전"으로 판단하면 과거 시각 버전이 둘 생길 수 있습니다.
      직렬화 방법(잠금 대상과 방식)은 NFR Design에서 정합니다.
  - id: BR2.6
    statement: 적용 시작 시각은 시간대가 표시된 ISO 8601 값만 받고, UTC 초 단위로 정규화해 저장합니다.
    category: validation
    applies_to: 등록 요청의 effectiveFrom
    trigger: 등록 요청 수신
    logic: >
      IF 시간대 표기(Z 또는 +hh:mm)가 없거나 1초 미만 값(소수 초)이 0이 아니면 THEN 거부합니다.
      ELSE UTC로 바꿔 저장하고, 응답에서는 Z 접미사로 표기합니다.
    violation: "400 VALIDATION_ERROR"
    source: FR12.1
    rationale: >
      계약 4절과 ADR-015는 시각을 UTC로 저장하고 Z로 표기하도록 정했습니다. 시간대 없는 값은 KST인지 UTC인지 알 수 없어
      적용 시작이 9시간 어긋날 수 있습니다. 소수 초를 버리면 관리자가 보낸 값과 다른 시각이 저장되므로 거부합니다.
  - id: BR2.7
    statement: 등록자와 등록 시각을 버전과 함께 남깁니다.
    category: policy
    applies_to: CommissionRateVersion.createdBy, createdAt
    trigger: 등록 성공
    logic: createdBy는 토큰의 sub, createdAt은 서비스가 정한 등록 시각(UTC)입니다. 요청 본문의 값은 쓰지 않습니다.
    violation: 해당 없음
    source: FR12.1
    rationale: NFR5(보존)와 감사 추적을 위해 누가 언제 바꿨는지 남깁니다. 요청 본문에 등록자를 받지 않는 것은 C6의 "본문 userId가 아니라 토큰 sub" 원칙과 같습니다.

  # ---------- BR3: 유효 수수료율 조회 ----------
  - id: BR3.1
    statement: 시각 t의 유효 수수료율은 effectiveFrom <= t 인 버전 중 effectiveFrom이 가장 늦은 버전입니다.
    category: calculation
    applies_to: effective_rate_at(at) (C9)
    trigger: U9의 결제 시점 수수료율 고정, 관리자 목록 조회의 현재 버전 표시
    logic: >
      t는 시간대가 있는 시각이어야 하며 UTC로 비교합니다. 경계는 포함입니다(t == effectiveFrom이면 그 버전).
      결과로 RateVersion(versionId, rate, effectiveFrom)을 돌려줍니다.
    violation: 시간대 없는 t는 호출 오류(프로그래밍 오류)로 즉시 실패합니다.
    source: FR12.2
    rationale: components.md CommissionPolicy의 조회 규칙과 FR12.2 예시(10월 1일 10%, 11월 1일 12%일 때 10월 15일은 10%)를 그대로 옮겼습니다.
  - id: BR3.2
    statement: 시각 t에 유효한 버전이 없으면 값을 추정하지 않고 실패를 알립니다.
    category: policy
    applies_to: effective_rate_at(at) (C9)
    trigger: 버전이 없거나 t가 첫 버전의 effectiveFrom보다 이른 경우
    logic: IF effectiveFrom <= t 인 버전이 없으면 THEN NoEffectiveRate 오류를 냅니다. 0%나 가장 가까운 버전으로 대신하지 않습니다.
    violation: "NoEffectiveRate (호출한 U9가 처리, 예: 보류 후 재시도)"
    source: FR12.2
    rationale: 계약 C9가 "없으면 예외"로 정했습니다. 임의 값으로 고정하면 금액이 틀린 채 확정될 수 있습니다. 호출 쪽 처리는 U9 Functional Design이 정합니다.

  # ---------- BR4: 접근 통제 (정산 서비스 공통 골격) ----------
  - id: BR4.1
    statement: 수수료율 버전 등록과 목록 조회는 관리자만 할 수 있습니다.
    category: authorization
    applies_to: "POST, GET /api/v1/admin/commission-rates"
    trigger: 요청 수신(토큰 검증 후)
    logic: IF 토큰의 typ가 ADMIN이 아니면 THEN 거부합니다.
    violation: "403 FORBIDDEN"
    source: FR11.2
    rationale: FR11.2가 수수료율 설정을 관리자 기능으로 정했고, 계약 C4는 typ 불일치를 403으로 정했습니다.
  - id: BR4.2
    statement: 정산 서비스의 모든 API는 토큰 계약(C4)으로 요청자를 검증합니다.
    category: authorization
    applies_to: 정산 서비스 공통 인증 의존성 (U9~U11도 사용)
    trigger: 모든 API 요청
    logic: >
      IF Bearer 토큰이 없거나, RS256 서명이 맞지 않거나, kid에 맞는 공개 키가 없거나, iss가 yeogi-identity가 아니거나,
      exp가 지났거나, 필수 클레임(sub, typ, iat, exp, jti)이 없거나, typ가 HOST인데 hostId가 없으면 THEN 거부합니다.
      공개 키는 환경 변수나 파일로 주입받고, kid별로 여러 개를 함께 둘 수 있습니다.
    violation: "401 UNAUTHORIZED (응답에 실패 사유 세부를 넣지 않음)"
    source: FR11.2
    rationale: >
      계약 C4의 검증 규칙과 키 배포 방식을 따릅니다. 정산 서비스는 IdentityAccess를 런타임에 호출하지 않고 블랙리스트도 보지 않습니다(ADR-005, C4 토큰 폐기).
      HOST의 정산서 귀속 확인(FR11.3)은 U10에서 이 의존성 위에 추가합니다.
  - id: BR4.3
    statement: 정산 서비스의 오류 응답은 계약 C7의 Error 형식(code, message)을 따릅니다.
    category: policy
    applies_to: 정산 서비스 공통 오류 처리
    trigger: 검증 실패, 인증·권한 실패, 충돌, 처리되지 않은 오류
    logic: >
      400 VALIDATION_ERROR, 401 UNAUTHORIZED, 403 FORBIDDEN, 409 규칙별 code, 500 INTERNAL_ERROR로 응답합니다.
      500 응답에는 내부 정보(스택, SQL)를 넣지 않고 서버 로그에만 남깁니다.
    violation: 해당 없음
    source: FR12.1
    rationale: >
      C7 공통 규칙("오류 응답은 Error 스키마")을 U8이 처음 만드는 골격에 넣습니다. 입력 검증 오류를 프레임워크 기본(422)이 아니라 400으로 통일해
      U9~U11이 같은 형식을 씁니다. API 공통 규칙의 소유자는 U10이므로 U10이 바꿀 수 있습니다(C7 Owner).
```

## 규칙 요약

| ID | 분류 | 규칙 | 위반 시 | 근거 |
|---|---|---|---|---|
| BR1.1 | validation | rate는 소수점 둘째 자리까지의 문자열 | 400 | FR12.1, C7 |
| BR1.2 | constraint | 0% 이상 100% 미만 | 400 | FR12.1 |
| BR1.3 | calculation | 0.01% 단위 정수로 저장·전달, 부동소수점 없음 | - | FR12.1, NFR2 |
| BR2.1 | policy | 추가만 허용, 수정·삭제 경로 없음 | 경로 없음 | FR12.2, FR12.3, NFR5 |
| BR2.2 | constraint | 버전이 있으면 effectiveFrom > 등록 시각 | 409 | FR12.3, FR13.1 |
| BR2.3 | policy | 첫 버전은 과거 시각 허용 | - | FR12.1, FR23.2 |
| BR2.4 | constraint | effectiveFrom 유일 | 409 | FR12.2 |
| BR2.5 | constraint | 등록 요청 직렬화 | 409(나중 요청) | FR12.3 |
| BR2.6 | validation | 시간대 있는 ISO 8601, UTC 초 단위 | 400 | FR12.1, ADR-015 |
| BR2.7 | policy | 등록자(sub)와 등록 시각 기록 | - | FR12.1, NFR5 |
| BR3.1 | calculation | effectiveFrom <= t 중 가장 늦은 버전 | - | FR12.2 |
| BR3.2 | policy | 유효 버전 없으면 NoEffectiveRate | 호출 쪽 처리 | FR12.2, C9 |
| BR4.1 | authorization | 관리자만 등록·조회 | 403 | FR11.2 |
| BR4.2 | authorization | 모든 API에 토큰 계약 검증 | 401 | FR11.2, C4 |
| BR4.3 | policy | Error 형식(code, message) 통일 | - | C7 |
