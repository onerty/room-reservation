## Review

**Verdict:** READY
**Reviewer:** aidlc-architecture-reviewer-agent
**Date:** 2026-11-28T16:30:52Z
**Iteration:** 1
**Verdict Dictated:** no

### Findings

| ID | Severity | Location | Finding | Required action | Status |
|---|---|---|---|---|---|
| R-01 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/functional-design/entities.md > HostCredential.loginId, AdminUser.loginId (and rules.md > BR4.2) | 이 단계에 배정된 결정이 "컬럼 타입·제약·인덱스"인데 컬럼은 "문자열", "64비트 정수" 같은 논리 타입뿐입니다. VARCHAR 길이, 문자 집합과 콜레이션, DATETIME(6), AUTO_INCREMENT 여부가 없습니다. 특히 loginId는 "대소문자를 구분"한다고 했지만, 기준선 표(V1__baseline.sql)의 기본 콜레이션은 대소문자를 구분하지 않는 utf8mb4_0900_ai_ci입니다. 콜레이션을 정하지 않으면 유일 인덱스가 "Admin"과 "admin"을 같은 값으로 막습니다. 그러면 5절 경계 사례("대소문자만 다름 → 다른 계정")와 어긋나고, 없을 때만 만드는 시드가 중복 키 오류로 시작 실패합니다. host·admin 앱은 ddl-auto=validate라 엔티티와 DDL 타입도 맞아야 합니다. | entities.md에 두 표의 물리 타입을 적습니다. 예: id BIGINT AUTO_INCREMENT, host_id BIGINT(host.host_id와 같은 타입), login_id VARCHAR(64)와 대소문자 구분 콜레이션(utf8mb4_bin 등), password_hash VARCHAR(100), created_at DATETIME(6). 같은 콜레이션을 유일 인덱스에 적용하고, 대소문자 구분 여부에 맞게 BR4.2와 경계 사례를 맞춥니다. | New |
| R-02 | Major | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/functional-design/rules.md > BR3.2, functional-spec.md > 5절 "키 교체" | 키 교체 때 이전 kid 공개 키를 "30분 이상" 두면 된다고 했습니다. 그런데 고객 갱신 토큰은 7일이고 customer 앱이 같은 공개 키 디렉터리로 검증합니다(BR2.4). 이전 키를 30분 뒤에 빼면 아직 유효한 갱신 토큰이 모두 서명 검증에 실패해 고객 전원이 다시 로그인해야 합니다. 이전 키 보존 기간이 접근 토큰(30분)과 갱신 토큰(7일) 중 어느 쪽 기준인지 정해져 있지 않습니다. | 이전 kid 공개 키를 customer 앱에서는 갱신 토큰 수명(7일) 이상 두도록 정하거나, 키 교체 때 갱신 토큰이 무효가 되는 것을 의도된 한계로 적습니다. 정산 서비스(접근 토큰만 검증)는 30분이면 충분하다고 구분해 적습니다. | New |
| R-03 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/functional-design/rules.md > BR4.3, BR5.1 | 호스트 시드는 이미 있는 Host 행(IDENTITY_SEED_HOST_ID)을 전제하고 없으면 시작 실패입니다. 그런데 Host 행을 누가 어떻게 만드는지는 범위 밖(C5)이라고만 되어 있어, 빈 기준선 DB에서 B3 데모와 B6에 쓸 호스트 계정을 만드는 순서가 비어 있습니다. | Host 행이 환경에 미리 있어야 한다는 전제와 없을 때의 동작(시작 실패 메시지)을 명시하고, 데모용 Host 행을 만드는 책임 단위(또는 검증 환경 준비 절차)를 적습니다. | New |
| R-04 | Minor | aidlc/spaces/default/intents/261127-host-settlement-spec/construction/u3-identity-access/functional-design/rules.md > BR3.1, functional-spec.md > WF4 | customer, host, admin 세 앱이 각각 개인 키를 읽는데, 같은 키와 kid를 공유하는지 앱마다 다른 kid를 쓰는지 정해져 있지 않습니다. C4는 개인 키가 IdentityAccess에만 있다고 하고, 정산 서비스 공개 키 디렉터리는 발급 kid 전부를 담아야 합니다. 또 customer만 공개 키 디렉터리를 읽으므로, host·admin이 발급한 토큰의 kid가 customer의 디렉터리에 없어도 시작은 됩니다. | 세 앱이 하나의 키 쌍과 kid를 공유하는지(권장), 앱별로 나누는지를 한 줄로 정하고, 정산 서비스 공개 키 디렉터리에 들어갈 kid 집합을 적습니다. | New |

### Validation Tool Results

| Tool | Result | Interpretation |
|---|---|---|
| 해당 도구 없음 | 직접 확인 | 코드와 비교: 정산 서비스 auth.py는 REFRESH를 typ 목록 밖으로 보고 401(bad_typ)로 거부하고, exp 여유 0초, sub 64자, hostId 양의 정수를 확인합니다. 명세 서술과 일치합니다. 기존 JwtTokenProvider는 HS512, sub=이메일, 접근 토큰 1시간, 갱신 토큰 7일이며 명세의 "변경 전" 서술과 일치합니다. |

### Summary

C4·C5 경계, 토큰 클레임, 로그인 실패 동작, 시드 방식은 계약과 기존 코드에 맞고 구현할 수 있습니다. 다만 배정된 결정인 컬럼 물리 타입과 loginId 콜레이션이 비어 있고, 갱신 토큰 7일과 이전 키 보존 30분이 맞지 않아 두 Major를 고친 뒤 구현하는 편이 안전합니다(Major 2건이라 규칙상 READY).
