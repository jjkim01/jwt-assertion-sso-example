# JWT Assertion SSO Example

SSO 로그인이 이어지는 과정을 한 단계씩 따라가 볼 수 있게 만든 예제 프로젝트입니다. 회사 포털이 서명한 JWT Assertion을 SSO 서버에서 확인하고, 표준 OIDC로 전자책 서비스에 로그인하는 흐름을 구현했습니다.

**가상 상황**: 어느 회사가 직원 복지로 외부 전자책 서비스를 계약했습니다. 이 문서와 시연 화면에서는 로그인하는 직원을 사용자라고 부릅니다. 사용자는 회사 복지 포털에 로그인한 상태에서 버튼 하나로 전자책 서비스에 바로 들어가야 하고, 전자책 서비스에 따로 가입하거나 다시 로그인하지 않아야 합니다. 등장하는 회사, 포털, 전자책 서비스는 모두 이 상황을 위해 만든 예시입니다.

사용자 정보를 가진 고객사의 개발 공수를 줄이려고, 필요한 검증은 전자책 서비스 쪽에서 맡도록 했습니다.

SSO는 브라우저가 여러 서버 사이를 자동으로 오가며 끝나서, 사용자에게는 화면이 몇 번 바뀌는 것으로만 보입니다. 그 사이에 무엇이 오가고 어느 검증이 공격을 막는지 볼 수 있게, 실제 요청을 한 단계씩 보내며 보여 주는 시연 화면을 만들었습니다.

![시연 화면](docs/images/sso-demo.gif)

포털 로그인부터 전자책 서비스의 "내 서재"까지 한 바퀴를 이어 붙였습니다. 가운데는 그 단계에서 사용자 브라우저에 보이는 화면, 오른쪽은 실제로 오간 요청, 응답, 쿠키, JWT입니다.

개발 과정과 설계 판단을 정리한 블로그 글은 게시 준비 중입니다.

## 주요 기술

Java 21, Spring Boot 4.2, Spring Security 7.2, Spring Authorization Server, MySQL

## 구성 요소

괄호 안은 SSO 아키텍처와 OIDC에서 일반적으로 쓰는 역할 이름이고, [OpenID Foundation의 설명](https://openid.net/foundation/how-connect-works/)을 따랐습니다.

- **`company-portal`**: 사용자 계정과 로그인을 관리하는 고객사 포털로, 로그인한 사용자의 정보를 서명된 JWT로 보냅니다. 예제에서는 같은 코드를 설정만 바꿔 company-a, company-b 두 회사로 띄웁니다. (IdP, Identity Provider)
- **`books-sso`**: 고객사 포털이 보낸 JWT를 검증하고 전자책 서비스 로그인으로 이어 주는 전자책 회사의 인가 서버입니다. `books-service`에는 ID 토큰을 발급합니다. (OP, OpenID Provider)
- **`books-service`**: 사용자가 실제로 쓰는 전자책 서비스로, `books-sso`를 거쳐 표준 OIDC로 로그인합니다. (RP, Relying Party)
- **`sso-demo`**: 로그인 흐름을 단계별로 보여 주는 시연 서비스입니다. 사용자 브라우저를 대신해 세 서비스에 실제 요청을 보냅니다.

## 코드 구조

Gradle 멀티 모듈로 한 저장소에 Spring Boot 앱 네 개를 두고, Docker Compose로 포트를 나눠 한 번에 띄웁니다. `company-portal`은 회사별로 하나씩 두 번 띄웁니다. 앱끼리는 코드를 공유하지 않고 HTTP로만 통신합니다.

코드는 컨트롤러, 저장소 같은 계층이 아니라 JWT 검증, 진입 주소 발급 같은 동작별로 묶었습니다. `books-sso`는 `assertion`, `entry`, `account`, `company`, `config` 다섯 패키지로 나뉘고, 나머지 세 모듈은 패키지 하나에 클래스를 모두 둡니다.

## 주요 구현

회사 포털이 보내는 JWT의 형식과 검증 규칙은 OAuth 2.0의 확장 표준인 [JWT Bearer 방식](https://www.rfc-editor.org/rfc/rfc7523)을 참고했습니다. JWT를 받아 1회용 진입 주소를 발급하고 브라우저를 로그인시키는 부분은 이 예제에서 정한 흐름입니다. 어떤 발급자를 신뢰할지, JWT의 `sub`를 어느 사용자와 연결할지는 서비스마다 다르므로 `books-sso`에서 정했습니다. 서명 검증과 OIDC 로그인은 Spring 기능을 그대로 씁니다.

- **서명 검증된 JWT 기반 신원 확인**: 사용자가 누구인지는 서명 검증을 통과한 JWT의 `iss`(발급한 회사)와 `sub`(사용자 ID)를 묶어 판단합니다. 서명 알고리즘은 `RS256`만 받아, 헤더의 알고리즘을 바꿔(`alg: none` 등) 검증을 피하려는 JWT를 거부합니다.
- **`aud`, `exp`, `jti` 검증으로 오용과 재전송 차단**: `aud`(이 JWT를 받을 곳), `exp`(만료 시각), `jti`(JWT마다 다른 고유 값)를 검증합니다. 다른 곳으로 가야 할 JWT, 만료된 JWT, 만료 시각이 60초보다 먼 JWT, 이미 한 번 쓴 JWT는 거부합니다. 만료 시각 판단에는 서버 간 시계 오차 10초를 허용합니다.
- **발급자와 서명 키 바인딩**: JWT의 `iss`(발급한 회사)로 회사를 찾고, 그 회사에 등록된 공개키로만 서명을 검증합니다. 그래서 한 회사가 다른 회사 이름으로 JWT를 보내도 통과하지 못합니다.
- **`nonce`로 로그인 CSRF 방지**: 로그인 CSRF는 공격자가 다른 사람의 브라우저를 공격자 계정으로 로그인시키는 공격입니다. `books-sso`가 흐름을 시작할 때 브라우저에 일회용 값(`nonce`)을 심고, 진입 주소를 열 때 JWT에 담겨 온 값과 같은지 확인합니다.
- **서버 간 토큰 전달**: 고객사가 서명한 JWT와 2부에서 받는 ID 토큰, 액세스 토큰은 서버끼리만 주고받고, 브라우저에는 한 번만 쓸 수 있는 진입 주소만 넘깁니다. 그래서 토큰이 주소창이나 브라우저 기록에 남지 않습니다. 받은 토큰은 `books-service` 서버에만 두고, 브라우저와는 HttpOnly 세션 쿠키를 쓰는 세션 기반 로그인으로 이어집니다. 다만 학습용 시연에서는 `sso-demo`가 기록한 예제 토큰을 시연 화면에서 볼 수 있습니다.
- **표준 OIDC 로그인**: `books-service`는 OAuth 2.0 인가 코드 흐름(PKCE 포함) 위에 OIDC가 더한 `openid` scope, `nonce`, ID 토큰으로 로그인합니다. ID 토큰의 서명, `iss`, `aud`, `exp`, `nonce`는 Spring Security가 [OIDC Core](https://openid.net/specs/openid-connect-core-1_0.html#IDTokenValidation) 규칙대로 검증하고, 함께 받은 액세스 토큰은 로그인에 쓰지 않습니다. 시연 화면에서는 OIDC가 OAuth 2.0에 더한 부분을 같은 색으로 강조합니다.
- **최초 로그인 시 자동 계정 생성(JIT 프로비저닝)**: 사용자 명단을 미리 받지 않고, 사용자가 처음 들어올 때 `iss`와 `sub`를 묶어 계정을 만듭니다. 개인정보 처리 동의는 회사가 대신할 수 없어서, 이때 `books-service`가 사용자에게 약관과 마케팅 동의를 한 번 받습니다.

이 검증들이 실제로 공격을 막는지는 시연 화면의 "포털 서버가 JWT 전달", "포털이 진입 주소로 보냄", "브라우저가 진입 주소 열기" 단계에서 공격 8가지를 보내 확인할 수 있습니다.

![공격 실습 화면](docs/images/attack.png)

서명을 뺀 JWT(`alg: none`)를 보내 `books-sso`가 서명 검증에서 거절한 화면입니다.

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

실선은 요청, 점선은 응답이고 번호는 일어나는 순서입니다. 시연 화면에서는 단계마다 흐름도의 어느 부분인지 알 수 있게 이 번호를 함께 적습니다(예: 브라우저가 진입 주소 열기는 9~10).

`company-portal`이 `/sso/assertion`으로 보내는 JWT의 내용(클레임)은 아래와 같습니다. 발급 시각 `iat`도 들어가지만 `books-sso`는 이 값을 보지 않아 뺐습니다.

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

`sub`에는 바뀌지 않는 사용자 ID를, `exp`에는 60초 이내의 만료 시각을, `jti`에는 JWT마다 새로운 값을 넣습니다.

서버 간 요청(6~7, 16~17단계)은 시연 화면에 보이도록 `sso-demo`를 거쳐 `books-sso`로 갑니다. 중계는 필요한 요청 헤더와 본문을 전달하고, 응답 상태와 본문을 돌려줍니다.

## 고객사 연동 방법

예제의 `company-portal`이 아래 내용을 구현한 고객사 포털입니다. 주소와 값은 예제 기준입니다.

**계약할 때 주고받는 값**

| 값 | 설명 | 예제 |
| :--- | :--- | :--- |
| 회사 코드 | 전자책 서비스가 고객사마다 정해 주는 이름 | `company-a` |
| 발급자 이름 | 고객사가 정해 알려 주는 고정된 이름. JWT의 `iss`에 넣습니다 | `https://company-a.example` |
| 공개키 주소 | 고객사가 서명 검증용 공개키를 올려 두는 주소. 전자책 서비스가 이 주소에서 공개키를 받아 JWT 서명을 검증합니다 | `http://company-a.localhost:8081/.well-known/jwks.json` |
| 서명 요청 주소 | 바로가기 버튼을 누른 사용자가 되돌아오는 고객사 포털 주소. 여기서 사용자 정보를 JWT로 서명해 전자책 서비스에 보냅니다 | `http://company-a.localhost:8081/sso/issue` |

**구현할 것**

1. **서명 키 공개**: RSA 키 쌍을 만들고, 공개키를 [JWKS](https://www.rfc-editor.org/rfc/rfc7517)(공개키 목록을 담는 JSON 형식)로 공개키 주소에 올립니다. 각 키에는 키 ID(`kid`)를 붙이고, 개인키는 고객사 서버에만 둡니다. 키를 바꿀 때는 새 키를 기존 키와 함께 올려 둡니다. 이 예제는 학습용 시연을 위해 예제 키를 `sso-demo`에도 읽기 전용으로 연결합니다.
2. **바로가기 버튼**: 포털의 "전자책 바로가기" 버튼을 `http://sso.localhost:9000/sso/start?company=company-a`(마지막 값은 회사 코드)로 연결합니다.
3. **서명 요청 처리**: 버튼을 누른 사용자는 서명 요청 주소로 `?nonce=<임의 문자열>`을 붙여 되돌아옵니다. 이 요청을 받으면 아래 순서로 처리합니다.
   1. 포털에 로그인한 사용자인지 확인합니다. 로그인하지 않았다면 로그인시킨 뒤 이어 갑니다.
   2. 아래 내용으로 JWT를 만들어 개인키로 서명합니다. 서명 방식은 `RS256`, JWT 헤더의 `kid`에는 서명한 키의 ID를 넣습니다.
   3. 서버에서 `http://sso.localhost:9000/sso/assertion`으로 `assertion=<JWT>`를 form 형식(`application/x-www-form-urlencoded`)으로 POST합니다.
   4. 응답 `{"entry_url": "..."}`의 주소로 사용자를 리다이렉트합니다. 이 주소는 한 번만, 60초 안에만 쓸 수 있으므로 바로 보냅니다(이 예제는 시연을 위해 10분).

   | JWT 항목 | 넣을 값 |
   | :--- | :--- |
   | `iss` | 발급자 이름 |
   | `sub` | 사용자 ID. 사번처럼 바뀌지 않는 값 |
   | `aud` | `http://sso.localhost:9000/sso/assertion` |
   | `exp` | 만료 시각. 지금부터 60초 이내 (초 단위 Unix 시각) |
   | `jti` | JWT마다 새로 만든 고유 값 (예: UUID) |
   | `nonce` | 서명 요청 주소로 받은 `nonce` 그대로 |
   | `name` | 사용자 이름 (선택) |

   JWT가 거절되면 `400` 응답 `{"error": "invalid_grant", "error_description": "expired"}`의 `error_description`에서 이유를 확인합니다. 이유는 `malformed`(JWT 형식이 아니거나 값이 128자보다 긺), `unregistered_issuer`, `invalid_signature`, `wrong_audience`, `expired`, `lifetime_too_long`, `missing_claim`, `replayed` 중 하나입니다.

## 실행 방법

실행 중인 Docker Engine과 Docker Compose 2.23.1 이상이 필요합니다. `compose.yaml`에서 쓰는 [`configs.content` 설정](https://docs.docker.com/reference/compose-file/configs/)이 이 버전부터 지원됩니다. Java 21은 Docker 이미지에 들어 있어 호스트에 따로 설치하지 않아도 됩니다. 처음 빌드할 때는 이미지와 의존성을 내려받을 인터넷 연결도 필요합니다.

호스트의 3306, 8000, 8080, 8081, 8082, 9000 포트가 다른 서비스에서 쓰이지 않는지 확인한 뒤, 저장소 루트에서 실행합니다.

```bash
docker compose up -d --build
```

앱이 모두 시작되고 http://demo.localhost:8000 에 직원 목록이 보이면 사용자를 고르고 시작합니다. 아래 버튼을 누를 때마다 실제로 오간 요청과 응답을 한 단계씩 따라갈 수 있습니다. 사용자가 직접 하는 일은 포털 로그인, "전자책 바로가기" 클릭, 약관 동의 셋뿐입니다. 마지막에 선택한 사용자의 "내 서재" 화면과 "로그인 완료" 표시가 나오면 정상적으로 끝난 것입니다.

| 서비스 | 브라우저 접속 주소 |
| :--- | :--- |
| 단계별 시연 | http://demo.localhost:8000 |
| Company A 포털 | http://company-a.localhost:8081 |
| Company B 포털 | http://company-b.localhost:8082 |
| SSO 서버 | http://sso.localhost:9000 |
| 전자책 서비스 | http://books.localhost:8080 |

포털 화면에서 직접 시작하려면 해당 포털 첫 화면의 테스트 계정 안내로 로그인하고 "전자책 바로가기"를 누릅니다. `books-sso`에는 로그인 화면이 없으므로 포털의 바로가기로 들어갑니다.

실제 서비스는 약관 동의를 처음 한 번만 받지만, 시연은 완료한 사용자의 동의를 철회해 상태를 초기화합니다. 그래서 같은 사용자로 다시 시연해도 동의 화면이 나옵니다. 다만 포털에서 직접 로그인해 이미 약관에 동의한 사용자라면 첫 시연에서는 동의 화면을 건너뜁니다.

## 테스트

아래 Gradle 명령을 로컬에서 실행하려면 Java 21과 실행 중인 Docker가 필요합니다.

```bash
./gradlew test                # 단위, 통합 테스트 (Testcontainers로 MySQL을 띄우므로 Docker가 필요합니다)
./gradlew :sso-demo:e2eTest   # docker compose로 띄워 둔 전체 스택에서 끝에서 끝까지
```

E2E 테스트는 `docker compose up -d --build`로 스택을 먼저 띄운 뒤 돌립니다. 진입 주소가 실제로 만료되기를 기다리는 테스트 하나는 시연 설정의 10분을 그대로 기다려야 해서, `-Pe2e.slow=true`를 줄 때만 돌립니다.

E2E 테스트는 사용자마다 끝까지 로그인되는지, 공격 8가지가 각각 정해진 검증에서 막히는지, 시연 화면에 적힌 시간 규칙이 서버 동작과 같은지 확인합니다.

## 참고

- RFC 6749 The OAuth 2.0 Authorization Framework
- RFC 7636 Proof Key for Code Exchange (PKCE)
- OpenID Connect Core 1.0
- RFC 7517 JSON Web Key (JWK)
- RFC 7519 JSON Web Token
- RFC 7523 JWT Profile for OAuth 2.0 Client Authentication and Authorization Grants
- RFC 8725 JSON Web Token Best Current Practices
