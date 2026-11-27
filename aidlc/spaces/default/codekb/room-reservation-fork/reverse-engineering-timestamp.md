# Reverse Engineering Timestamp

## Run Record

- Date: 2026-11-27
- Commit: c4eed6a5705aa4492f3bc385736e539bbc4810df
- 범위: 전체 저장소 스캔(Full), 깊이 Standard, 최초 스캔(NO_STORE)
- 인텐트: 호스트 정산 기능 추가를 위한 기존 예약·결제·취소·배치 분석
- 실행 여부: 빌드·테스트·애플리케이션은 실행하지 않았고 코드만 읽었다.
- 제외한 폴더: 루트 및 각 모듈의 `build/`, `.gradle/`, `.git/`, `gradle/wrapper/gradle-wrapper.jar`, AI-DLC 설치물

## Scope of Analysis

```yaml
scope_version: 1
kind: full
intent: host-settlement-spec
fingerprint: f90a3ffa07b2b41ff4b1ba5a20a361690d41ca7a
analyzed:
  paths:
    - ./
  components:
    - common-domain
    - common-exception-response
    - common-aop
    - customer-reservation
    - customer-payment
    - customer-room-search
    - customer-distributed-lock
    - customer-auth-security
    - customer-user-term
    - host-accommodation
    - admin-term
    - batch-reservation-expire
    - batch-room-generation
shallow:
  paths:
    - README.md
    - HELP.md
    - .vscode/
    - gradlew
    - gradlew.bat
```
