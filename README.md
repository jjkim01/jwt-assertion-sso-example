# JWT Assertion SSO Example

SSO 로그인이 이어지는 과정을 한 단계씩 따라가 볼 수 있게 만든 예제 프로젝트입니다. 회사 포털이 서명한 JWT Assertion을 SSO 서버에서 검증하고, 표준 OIDC로 전자책 서비스에 로그인하는 흐름을 구현했습니다.

**가상 상황**: 어느 회사가 직원 복지로 외부 전자책 서비스를 계약했습니다. 사용자는 회사 복지 포털에 로그인한 상태에서 버튼 하나로 전자책 서비스에 바로 들어가야 하고, 전자책 서비스에 따로 가입하거나 다시 로그인하지 않아야 합니다. 사용자 정보를 가진 고객사의 개발 공수는 줄이고, 필요한 검증은 전자책 서비스 쪽에서 맡는 구조로 설계했습니다.

SSO는 브라우저와 서버 사이를 오가는 과정이 눈에 보이지 않아 어디서 무엇을 검증하는지 파악하기 어렵습니다. 실제 요청과 응답, 쿠키, JWT를 한 단계씩 확인하고 공격 8가지를 직접 보내 볼 수 있는 시연 화면을 함께 만들었습니다.

![시연 화면](docs/images/sso-demo.gif)

가운데는 그 단계에서 사용자 브라우저에 보이는 화면, 오른쪽은 실제로 오간 요청, 응답, 쿠키, JWT입니다.

개발 과정과 설계 판단은 블로그 글 [**SSO 처리 흐름을 한 단계씩 보면서 이해하는 도구 만들기 (feat. JWT Assertion, OIDC)**](https://velog.io/@jjkim/SSO-%EC%B2%98%EB%A6%AC-%ED%9D%90%EB%A6%84%EC%9D%84-%ED%95%9C-%EB%8B%A8%EA%B3%84%EC%94%A9-%EB%B3%B4%EB%A9%B4%EC%84%9C-%EC%9D%B4%ED%95%B4%ED%95%98%EB%8A%94-%EB%8F%84%EA%B5%AC-%EB%A7%8C%EB%93%A4%EA%B8%B0-feat.-JWT-Assertion-OIDC)에 정리했습니다.

## 주요 기술

Java 21, Spring Boot 4.2, Spring Security 7.2, Spring Authorization Server, MySQL

## 구성 요소

괄호 안은 SSO 아키텍처와 OIDC에서 쓰는 역할 이름이며, [OpenID Foundation의 설명](https://openid.net/foundation/how-connect-works/)을 따랐습니다.

- **`company-portal` (IdP)**: 사용자 계정과 로그인을 관리하는 고객사 포털입니다. 같은 코드를 설정만 바꿔 `company-a`, `company-b` 두 회사로 띄웁니다.
- **`books-sso` (OP)**: 포털이 보낸 JWT를 검증하고 전자책 서비스에 ID 토큰을 발급하는 인가 서버입니다.
- **`books-service` (RP)**: 사용자가 실제로 쓰는 전자책 서비스로, `books-sso`를 거쳐 표준 OIDC로 로그인합니다.
- **`sso-demo`**: 사용자 브라우저를 대신해 세 서비스에 실제 요청을 보내고 단계별 흐름을 보여 주는 시연 서비스입니다.

## 코드 구조

Gradle 멀티 모듈로 Spring Boot 앱 4개를 두고 Docker Compose로 한 번에 띄웁니다. 앱끼리는 코드를 공유하지 않고 HTTP로만 통신합니다.

코드는 계층이 아니라 동작별로 묶었습니다. `books-sso`는 `assertion`, `entry`, `account`, `company`, `config` 다섯 패키지로 나뉘고, 나머지 세 모듈은 단일 패키지로 구성했습니다.

## 주요 구현

포털이 보내는 JWT 검증은 [JWT Bearer 방식](https://www.rfc-editor.org/rfc/rfc7523)을 참고했고, 브라우저를 1회용 진입 주소로 연결하는 흐름은 예제에 맞게 직접 설계했습니다. 서명 검증과 OIDC 로그인은 Spring 기능을 그대로 씁니다.

| 검증 항목 | 구현 방식 | 막는 위협 |
| :--- | :--- | :--- |
| 발급자 및 서명 | `iss`로 회사를 찾고 등록된 공개키와 `RS256`만 허용 | 미등록 발급자, `alg: none` 변조, 타사 키 서명 |
| 대상 및 수명 | `aud` 일치 확인, `exp` 60초 이내 제한(시계 오차 10초 허용) | 타 서비스용 JWT 오용, 오래된 JWT 재사용 |
| 재전송 차단 | 서명 통과 후 `iss`와 `jti`를 기본키로 저장 | 가로챈 JWT 재전송 |
| 로그인 CSRF 방지 | 흐름 시작 시 `SSO_NONCE` 쿠키 저장 후 진입 시 JWT의 `nonce`와 대조 | 공격자 계정으로 강제 로그인 |
| 1회용 진입 주소 | JWT 대신 32바이트 난수 티켓의 SHA-256 해시만 DB 저장, 단일 `UPDATE`로 1회 사용 | URL 및 브라우저 기록을 통한 토큰 노출, 동시 재사용 |

- **서버 간 토큰 전달**: 포털의 JWT와 2부의 ID 토큰, 액세스 토큰은 서버끼리만 주고받고 브라우저에는 HttpOnly 세션 쿠키만 남깁니다.
- **표준 OIDC 로그인**: `books-service`는 OAuth 2.0 인가 코드 흐름(PKCE 포함)에 `openid` scope, `nonce`, ID 토큰 검증을 더해 로그인합니다. 시연 화면에서는 OIDC가 추가하는 부분을 같은 색으로 구분해 보여 줍니다.
- **JIT 프로비저닝**: 사용자 명단을 미리 받지 않고 최초 진입 시 `iss`와 `sub`를 묶어 계정을 생성하며, 이때 전자책 서비스가 약관 동의를 직접 받습니다.

시연 화면의 "포털 서버가 JWT 전달", "포털이 진입 주소로 보냄", "브라우저가 진입 주소 열기" 단계에서 공격 8가지를 직접 보내 어느 검증에서 막히는지 확인할 수 있습니다.

![공격 실습 화면](docs/images/attack.png)

## 아키텍처

```mermaid
sequenceDiagram
  participant U as 사용자 브라우저
  participant P as IdP<br/>company-portal
  participant S as OP<br/>books-sso
  participant B as RP<br/>books-service
  U->>P: 1. 사용자가 포털에 로그인
  P-->>U: 2. 포털이 첫 화면을 보여 줌 (전자책 바로가기 버튼)
  rect rgba(31, 95, 214, 0.08)
  Note over U,B: 1부. books-sso에 로그인 (회사 포털이 서명한 JWT를 books-sso가 검증)
  U->>S: 3. 사용자가 전자책 바로가기 클릭 (/sso/start)
  S-->>U: 4. books-sso가 nonce를 쿠키에 심고 포털로 보냄
  U->>P: 5. 브라우저가 nonce를 들고 포털 /sso/issue로 자동 이동
  P->>S: 6. 포털 서버가 서명한 JWT를 /sso/assertion으로 전송 (서버 간)
  S-->>P: 7. books-sso가 1회용 진입 주소를 응답 (서버 간)
  P-->>U: 8. 포털이 브라우저를 진입 주소로 보냄
  U->>S: 9. 브라우저가 진입 주소를 자동으로 엶 (쿠키와 JWT의 nonce 대조)
  S-->>U: 10. books-sso가 로그인 처리 후 books-service로 보냄
  end
  rect rgba(11, 122, 111, 0.08)
  Note over U,B: 2부. books-service에 로그인 (books-sso가 발급한 ID 토큰을 books-service가 검증, OIDC)
  U->>B: 11. 브라우저가 books-service 로그인 시작 주소로 자동 이동
  B-->>U: 12. books-service가 state, nonce, PKCE 값을 담아 books-sso로 보냄
  U->>S: 13. 브라우저가 인가 요청 (이미 로그인되어 화면 없이 인가 코드 발급)
  S-->>U: 14. books-sso가 인가 코드를 담아 books-service로 보냄
  U->>B: 15. 브라우저가 인가 코드를 자동으로 전달
  B->>S: 16. books-service 서버가 인가 코드로 토큰 요청 (서버 간)
  S-->>B: 17. books-sso가 ID 토큰과 액세스 토큰을 응답 (서버 간)
  B-->>U: 18. books-service가 세션 쿠키를 심고 첫 화면으로 보냄
  end
  U->>B: 19. 브라우저가 첫 화면을 자동으로 요청
  B-->>U: 20. books-service가 처음 온 사용자를 약관 동의 화면으로 보냄
  U->>B: 21. 사용자가 약관에 동의
  B-->>U: 22. books-service가 내 서재 화면으로 보냄
```

실선은 요청, 점선은 응답이며 시연 화면의 단계 번호도 이 흐름도와 같습니다. 서버 간 요청(6~7, 16~17단계)은 화면에 표시하기 위해 `sso-demo` 중계를 거쳐 `books-sso`로 전달됩니다.

## 고객사 연동 방법

예제의 `company-portal`은 아래 세 가지를 구현합니다.

1. RSA 키 쌍을 만들고 공개키를 [JWKS](https://www.rfc-editor.org/rfc/rfc7517) 형식으로 공개합니다.
2. "전자책 바로가기" 버튼을 `http://sso.localhost:9000/sso/start?company=<회사 코드>`로 연결합니다.
3. 사용자가 `nonce`를 들고 돌아오면 JWT를 `RS256`으로 서명해 서버에서 `/sso/assertion`으로 보내고, 받은 진입 주소로 리다이렉트합니다.

<details>
<summary>고객사 연동 상세 명세 (계약 항목, JWT 클레임, 오류 코드)</summary>

**계약할 때 주고받는 값**

| 값 | 설명 | 예제 |
| :--- | :--- | :--- |
| 회사 코드 | 전자책 서비스가 고객사마다 정해 주는 이름 | `company-a` |
| 발급자 이름 | JWT의 `iss`에 넣는 고정된 이름 | `https://company-a.example` |
| 공개키 주소 | 서명 검증용 JWKS 공개 주소 | `http://company-a.localhost:8081/.well-known/jwks.json` |
| 서명 요청 주소 | 바로가기 버튼을 누른 사용자가 되돌아오는 포털 주소 | `http://company-a.localhost:8081/sso/issue` |

**JWT 클레임 규격**

| JWT 항목 | 넣을 값 |
| :--- | :--- |
| `iss` | 발급자 이름 |
| `sub` | 사용자 ID (사번처럼 바뀌지 않는 값) |
| `aud` | `http://sso.localhost:9000/sso/assertion` |
| `exp` | 만료 시각 (발급 후 60초 이내, 초 단위 Unix 시각) |
| `jti` | JWT마다 새로 만든 고유 값 (예: UUID) |
| `nonce` | 서명 요청 주소로 받은 `nonce` 그대로 |
| `name` | 사용자 이름 (선택) |

`sub`, `nonce`, `jti`는 128자 이하로 제한합니다. JWT 서명 시 헤더에 키 ID(`kid`)를 넣고, 개인키는 고객사 서버에만 보관합니다.

```json
{
  "iss": "https://company-a.example",
  "sub": "E1024",
  "aud": "http://sso.localhost:9000/sso/assertion",
  "exp": 1765400060,
  "jti": "5f0c2e1a-...",
  "nonce": "b81f...",
  "name": "홍길동"
}
```

`/sso/assertion` 요청은 `application/x-www-form-urlencoded` 형식으로 `assertion=<JWT>`를 POST합니다. 거절 시 `400` 응답의 `error_description`으로 원인을 확인합니다(`malformed`, `unregistered_issuer`, `invalid_signature`, `wrong_audience`, `expired`, `lifetime_too_long`, `missing_claim`, `replayed`).

</details>

## 실행 방법

Docker Engine과 Docker Compose 2.23.1 이상([`configs.content` 지원](https://docs.docker.com/reference/compose-file/configs/))이 필요합니다. 호스트의 3306, 8000, 8080, 8081, 8082, 9000 포트가 비어 있는지 확인한 뒤 저장소 루트에서 실행합니다.

```bash
docker compose up -d --build
```

http://demo.localhost:8000 에서 사용자를 선택하면 시작할 수 있습니다. 직접 조작하는 단계는 포털 로그인, "전자책 바로가기" 클릭, 약관 동의 세 번뿐이며 마지막에 "내 서재"와 "로그인 완료"가 뜨면 정상 완료입니다.

| 서비스 | 브라우저 접속 주소 |
| :--- | :--- |
| 단계별 시연 | http://demo.localhost:8000 |
| Company A 포털 | http://company-a.localhost:8081 |
| Company B 포털 | http://company-b.localhost:8082 |
| SSO 서버 | http://sso.localhost:9000 |
| 전자책 서비스 | http://books.localhost:8080 |

- 시연을 마친 사용자는 다음 시연을 위해 약관 동의 상태가 자동으로 초기화됩니다. (포털에서 직접 접속해 이미 동의한 계정은 첫 시연에서 동의 화면을 건너뜁니다.)
- 학습용 시연 편의를 위해 진입 주소 유효 시간은 10분, `SSO_NONCE` 쿠키 유효 시간은 15분으로 설정되어 있으며 시연 화면에서 예제 토큰을 확인할 수 있습니다.

## 테스트

아래 Gradle 테스트를 실행하려면 Java 21과 실행 중인 Docker가 필요합니다.

```bash
./gradlew test                # 단위, 통합 테스트 (Testcontainers MySQL 사용)
./gradlew :sso-demo:e2eTest   # docker compose 스택 대상 E2E 테스트
```

E2E 테스트는 로그인 전체 흐름, 공격 8가지 차단, 화면에 표시된 시간 규칙과 서버 동작의 일치 여부를 검증합니다. 진입 주소 만료(10분)를 실제로 기다리는 테스트 1건은 `-Pe2e.slow=true` 옵션을 줄 때만 실행됩니다.

## 참고

- RFC 6749 The OAuth 2.0 Authorization Framework
- RFC 7517 JSON Web Key (JWK)
- RFC 7519 JSON Web Token (JWT)
- RFC 7523 JWT Profile for OAuth 2.0 Client Authentication and Authorization Grants
- RFC 7636 Proof Key for Code Exchange (PKCE)
- RFC 9457 Problem Details for HTTP APIs
- OpenID Connect Core 1.0
- OpenID Foundation, How OpenID Connect Works