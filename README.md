# JWT Assertion SSO Example

JWT Assertion 기반 SSO를 공개 표준에 맞게 직접 구현하고, 로그인이 이어지는 과정을 한 단계씩 따라가 볼 수 있게 만든 예제 프로젝트입니다.

**가상 상황**: 어느 회사가 직원 복지로 외부 전자책 서비스를 계약했습니다. 이 문서와 시연 화면에서는 로그인하는 직원을 사용자라고 부릅니다. 사용자는 회사 복지 포털에 로그인한 상태에서 버튼 하나로 전자책 서비스에 바로 들어가야 하고, 전자책 서비스에 따로 가입하거나 다시 로그인하지 않아야 합니다. 등장하는 회사, 포털, 전자책 서비스는 모두 이 상황을 위해 만든 예시입니다.

사용자 정보를 가진 고객사의 개발 공수는 줄이고, 필요한 검증은 전자책 서비스 쪽에서 공개 표준에 맞게 구현했습니다.

SSO는 브라우저가 여러 서버 사이를 자동으로 오가며 끝나서, 사용자에게는 화면이 몇 번 바뀌는 것으로만 보입니다. 그 사이에 무엇이 오가고 어느 검증이 공격을 막는지 눈으로 확인해 보고 싶어, 실제 요청을 한 단계씩 보내며 보여 주는 시연 화면을 함께 만들었습니다.

![시연 화면](docs/images/sso-demo.gif)

포털 로그인부터 전자책 서비스의 "내 서재"까지 한 바퀴를 이어 붙였습니다. 가운데는 그 단계에서 사용자 브라우저에 보이는 화면, 오른쪽은 실제로 오간 요청, 응답, 쿠키, JWT입니다.

개발 과정과 설계 판단은 블로그 글(작성 예정)에 정리합니다.

## 주요 기술

Java 21, Spring Boot 4, Spring Security 7, Spring Authorization Server, MySQL

## 이름 규칙

이 README에서는 구성 요소를 아래 이름으로 부르며, 각 이름 옆에는 SSO 아키텍처에서 일반적으로 사용하는 역할 명칭을 적었습니다.

- **`company-portal`**: 사용자 계정과 로그인을 관리하는 고객사 포털로, 로그인한 사용자의 정보를 서명된 JWT로 보냅니다. 예제에서는 같은 코드를 설정만 바꿔 company-a, company-b 두 회사로 띄웁니다. (IdP, Identity Provider)
- **`books-sso`**: 고객사 포털이 보낸 JWT를 검증하고 전자책 서비스 로그인으로 이어 주는 중간 인증 서버입니다. (Identity Broker)
- **`books-service`**: 사용자가 실제로 쓰는 전자책 서비스로, `books-sso`를 거쳐 표준 OIDC로 로그인합니다.
- **`sso-demo`**: 로그인 흐름을 단계별로 보여 주는 시연 서비스입니다. 브라우저 역할을 하며 세 서비스에 실제 요청을 보냅니다.

## 주요 구현

Spring Authorization Server는 OAuth 2.0과 OIDC의 기본 흐름을 제공하지만, 외부에서 서명한 JWT를 받아 로그인으로 이어 주는 [jwt-bearer 방식](https://www.rfc-editor.org/rfc/rfc7523)은 기본으로 제공하지 않습니다. 어떤 발급자를 신뢰할지, JWT의 `sub`를 어느 사용자와 연결할지는 서비스마다 다르기 때문에, 이 검증은 `books-sso`에서 직접 구현했습니다. 회사 구분과 진입 주소도 함께 구현했고, 서명 검증과 OIDC 로그인은 Spring 기능을 그대로 씁니다.

- **서명 검증된 JWT 기반 신원 확인**: 사용자가 누구인지는 서명 검증을 통과한 JWT의 `sub`(사용자 ID)로만 판단합니다. 서명 알고리즘은 미리 정한 것만 받아, 알고리즘을 바꿔 검증을 피하려는 JWT를 거부합니다.
- **`aud`, `exp`, `jti` 검증으로 오용과 재전송 차단**: `aud`(이 JWT를 받을 곳), `exp`(만료 시각), `jti`(JWT마다 다른 고유 값)를 확인합니다. 다른 곳으로 가야 할 JWT, 만료된 JWT, 이미 한 번 쓴 JWT는 거부합니다.
- **발급자와 서명 키 바인딩**: JWT의 `iss`(발급한 회사)로 회사를 찾고, 그 회사에 등록된 공개키로만 서명을 확인합니다. 그래서 한 회사가 다른 회사 이름으로 JWT를 보내도 통과하지 못합니다.
- **`nonce`로 로그인 CSRF 방지**: 로그인 CSRF는 공격자가 다른 사람의 브라우저를 공격자 계정으로 로그인시키는 공격입니다. `books-sso`가 흐름을 시작할 때 브라우저에 일회용 값(`nonce`)을 심고, 진입 주소를 열 때 JWT에 담겨 온 값과 같은지 확인합니다.
- **서버 간 토큰 교환**: JWT와 액세스 토큰은 서버끼리만 주고받고, 브라우저에는 한 번만 쓸 수 있는 진입 주소만 넘깁니다. 그래서 토큰이 주소창이나 브라우저 기록에 남지 않습니다. 받은 토큰은 `books-service` 서버에만 두고, 브라우저와는 HttpOnly 세션 쿠키를 쓰는 세션 기반 로그인으로 이어집니다.
- **표준 OIDC 로그인**: `books-service`는 OAuth 2.0 인가 코드 흐름(PKCE 포함) 위에 OIDC가 더한 `openid` scope, `nonce`, ID 토큰으로 로그인합니다. ID 토큰의 서명, `iss`, `aud`, `exp`, `nonce`는 Spring Security가 [OIDC Core](https://openid.net/specs/openid-connect-core-1_0.html#IDTokenValidation) 규칙대로 확인하고, 함께 받은 액세스 토큰은 로그인에 쓰지 않습니다.
- **최초 로그인 시 자동 계정 생성(JIT 프로비저닝)**: 사용자 명단을 미리 받지 않고, 사용자가 처음 들어올 때 `iss`와 `sub`를 묶어 계정을 만듭니다. 개인정보 처리 동의는 회사가 대신할 수 없어서, 이때 `books-service`가 사용자에게 약관과 마케팅 동의를 한 번 받습니다.

## 아키텍처

```mermaid
sequenceDiagram
  participant U as 사용자 브라우저
  participant P as IdP<br/>company-portal
  participant S as Identity Broker<br/>books-sso
  participant B as 서비스<br/>books-service
  U->>P: 1. 포털 로그인
  rect rgba(31, 95, 214, 0.08)
  Note over U,B: 1부 · 회사가 사용자를 보증 (JWT Assertion, 직접 구현)
  U->>S: 2. 바로가기 클릭 (/sso/start)
  S-->>U: 2. nonce를 쿠키에 심고 company-portal로 보냄
  U->>P: 3. nonce를 들고 company-portal의 /sso/issue로 이동
  P->>S: 4. 서명한 JWT를 /sso/assertion으로 전송 (서버 간)
  S-->>P: 4. 1회용 진입 주소 응답
  P-->>U: 5. 진입 주소로 보냄
  U->>S: 6. 진입 주소 열기 (쿠키의 nonce와 JWT의 nonce 대조)
  S-->>U: 6. books-sso에 로그인하고 books-service로 보냄
  end
  rect rgba(11, 122, 111, 0.08)
  Note over U,B: 2부 · 전자책 서비스에 로그인 (OAuth 2.0 인가 코드 흐름 + OIDC, Spring 기능)
  U->>B: 7. 로그인 시작
  B-->>U: 7. state, nonce, PKCE 값을 담아 books-sso로 보냄
  U->>S: 8. 인가 요청 (이미 로그인되어 화면 없이 인가 코드 발급)
  S-->>U: 8. 인가 코드를 담아 books-service로 보냄
  U->>B: 9. 인가 코드 전달
  B->>S: 10. 인가 코드를 ID 토큰과 액세스 토큰으로 교환 (서버 간)
  B-->>U: 11. 세션 쿠키 발급
  end
  U->>B: 12. 서비스 첫 화면 (처음 온 사용자는 13. 약관 동의)
```

번호는 [시연 화면](#시연-화면)의 단계 번호와 같습니다. 같은 번호의 두 화살표는 한 단계의 요청과 응답입니다.

`company-portal`이 `/sso/assertion`으로 보내는 JWT는 아래와 같습니다.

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

단계마다 실제로 오가는 요청, 응답, 쿠키, JWT와 공격마다 어느 검증에서 막히는지는 [시연 화면](#시연-화면)에서 직접 진행하며 확인할 수 있습니다.

## 연동하는 고객사가 할 일

`company-portal` 쪽에서 준비할 것은 아래 세 가지입니다. 예제의 `company-portal`은 이 과정을 이미 구현해 두었습니다.

1. RSA 키 쌍을 만들고 공개키를 JWKS 주소로 공개합니다. 형식은 OIDC 공급자들이 서명 공개키를 공개할 때 쓰는 것과 같은 [RFC 7517](https://www.rfc-editor.org/rfc/rfc7517) JWK Set입니다. 예제에서는 `http://company-a.localhost:8081/.well-known/jwks.json`이 아래처럼 응답합니다.

   ```jsonc
   {
     "keys": [
       {
         "kty": "RSA",               // 키 종류. RSA 외에 EC, OKP 등
         "kid": "company-a-2026-12", // 키 식별자, JWT 헤더의 kid와 맞춤
         "use": "sig",               // sig는 서명 검증용, enc는 암호화용
         "alg": "RS256",             // 서명 알고리즘. RS256 외에 ES256, EdDSA 등
         "n": "...",                 // RSA 공개키 모듈러스
         "e": "AQAB"                 // RSA 공개 지수, AQAB는 65537을 Base64URL로 적은 값(사실상 표준값)
       }
     ]
   }
   ```

   키를 바꿀 때는 새 키를 `keys` 배열에 함께 올려 두면, `books-sso`가 `kid`로 맞는 키를 골라 검증합니다.

2. "전자책 바로가기" 버튼을 `http://sso.localhost:9000/sso/start?company=<회사 코드>`로 연결합니다.
3. `/sso/issue`에서 `nonce`를 받으면 위 예시와 같은 JWT를 서명해 보내고, 응답으로 받은 진입 주소로 사용자를 보냅니다. JWT가 거절되면 `400`과 함께 OAuth 2.0 오류 형식([RFC 6749 5.2](https://www.rfc-editor.org/rfc/rfc6749#section-5.2))의 `{"error": "invalid_grant", "error_description": "expired"}`처럼 거절 이유를 받습니다.

브라우저가 여는 `/sso/start`와 `/sso/enter`의 거절은 Problem Details 형식([RFC 9457](https://www.rfc-editor.org/rfc/rfc9457), `application/problem+json`)으로, `detail`에 사용자가 읽을 문구를, `code`에 거절 이유를 담습니다.

진입 주소는 한 번만, 짧은 시간 안에만 쓸 수 있습니다. 실제 브라우저는 응답을 받자마자 넘어가므로 기본값은 진입 주소 60초, `SSO_NONCE` 쿠키 5분으로 짧게 두어 새어 나간 주소나 값이 쓰일 틈을 줄입니다. 이 예제는 시연 화면에서 단계마다 멈춰 설명을 읽으므로 `books-sso.entry.ticket-lifetime=10m`, `books-sso.entry.nonce-lifetime=15m`로 늘려 두었습니다.

## 시작하기

### 미리 설치할 것

- Docker Desktop (Docker Compose v2.23 이상). 애플리케이션은 컨테이너 안에서 빌드하므로 JDK는 없어도 됩니다.
- Chrome, Edge, Firefox 중 하나. 이 브라우저들은 `*.localhost` 주소를 127.0.0.1로 풀어 줍니다. 풀리지 않는 브라우저에서는 아래 표의 브라우저 주소 이름들을 `/etc/hosts`에 127.0.0.1로 추가합니다.
- 비어 있는 포트: 3306, 8000, 8080, 8081, 8082, 9000. 로컬에 MySQL이 3306으로 떠 있으면 먼저 멈춥니다.

### 실행

```bash
git clone <저장소 주소>
cd jwt-assertion-sso-example
docker compose up -d --build
```

처음 빌드할 때는 이미지와 의존성을 받느라 몇 분 걸립니다. 컨테이너가 뜬 뒤에도 애플리케이션이 준비되기까지 10~20초가 더 걸립니다.

### 시연 화면

http://demo.localhost:8000 을 열고 사용자를 고르면, 사번과 비밀번호를 넣은 포털 로그인 화면에서 시작합니다. 아래 버튼을 누를 때마다 실제 요청이 하나씩 오가고, 왼쪽 단계 목록에 현재 위치가 표시됩니다.

- **사용자 시점**: 단계마다 사용자 브라우저에 보이는 화면과 주소를 보여 줍니다. 사용자가 직접 하는 일은 포털 로그인, "전자책 바로가기" 클릭, 약관 동의 셋뿐입니다. 이 세 단계에서는 아래 버튼도 화면 속 버튼과 같은 이름과 색으로 바뀌고, 나머지 단계는 브라우저가 자동으로 이동합니다.
- **근거 데이터**: 오른쪽에 그 단계에서 실제로 오간 요청, 응답, 쿠키, JWT를 보여 주고, 가운데 확인 항목과 같은 번호로 근거가 있는 줄을 짚습니다. 상태 코드, 헤더, JWT 클레임 옆에는 짧은 뜻이 붙어 있습니다.
- **주소 풀이**: 브라우저가 지나가는 긴 주소를 파라미터별로 풀고, 각 파라미터를 OAuth 2.0, OIDC, PKCE 표준이 정했는지 이 예제가 정했는지 표시합니다. OIDC가 OAuth 2.0에 더한 부분(`openid` scope, `nonce`, ID 토큰과 그 검증)은 주소 풀이, 확인 항목, JWT 탭에서 같은 색으로 강조해 두 표준의 경계가 보이게 했습니다.
- **공격 실습**: "JWT 전달", "진입 주소로 보냄", "진입 주소 열기" 단계에서 공격 8가지(등록되지 않은 발급자, 서명 없는 JWT, 다른 회사 키, 다른 서비스용 JWT, 만료, 재전송, 로그인 CSRF, 진입 주소 재사용)를 직접 보내 어느 검증에서 막히는지 봅니다. 거절 응답은 서버가 보낸 그대로 보여 줍니다.

![공격 실습 화면](docs/images/attack.png)

"JWT 전달" 단계에서 서명을 뺀 JWT(`alg: none`)를 보낸 화면입니다. `books-sso`가 서명 확인에서 거절했고, 오른쪽에는 포털이 실제로 서명한 JWT가 확인 항목 번호와 함께 보입니다.

실제 서비스는 약관 동의를 처음 한 번만 받지만, 시연은 매번 처음 들어온 것처럼 보이도록 로그인을 마치면 동의를 철회해 둡니다.

시연 화면 없이 브라우저로 직접 들어가 보려면 http://company-a.localhost:8081 에서 `E1024` / `password`로 로그인하고 "전자책 바로가기"를 누릅니다. 처음 들어온 사용자에게는 약관 동의 화면이 나오고, 서비스 첫 화면의 "동의 철회"로 동의를 거둘 수 있습니다. 테스트 사용자는 포털 첫 화면에 표시되고, company-b 포털(http://company-b.localhost:8082)도 같은 방법으로 들어갑니다.

### 종료

```bash
docker compose down      # 컨테이너를 멈추고 지웁니다. 데이터베이스와 포털 서명 키는 남습니다
docker compose down -v   # 데이터베이스와 포털 서명 키까지 지워 처음 상태로 되돌립니다
```

### 주소

| 구성 요소 | 브라우저 주소 | Docker Compose 안 주소 |
| :--- | :--- | :--- |
| `sso-demo` (시연 화면) | http://demo.localhost:8000 | `http://sso-demo:8000` |
| `company-portal` (company-a) | http://company-a.localhost:8081 | `http://company-a:8081` |
| `company-portal` (company-b) | http://company-b.localhost:8082 | `http://company-b:8082` |
| `books-sso` | http://sso.localhost:9000 | `http://books-sso:9000` |
| `books-service` | http://books.localhost:8080 | `http://books-service:8080` |
| MySQL | `127.0.0.1:3306` | `mysql:3306` |

- 브라우저가 쓰는 주소와 서버끼리 쓰는 주소를 나눴습니다. 진입 주소, JWT의 `aud`, OIDC issuer는 브라우저 주소를 쓰고, JWT 전송, JWKS 조회, 토큰 교환은 Compose 안에서 서비스 이름으로 접속합니다.
- 서버 간 요청(JWT 전달, 토큰 교환)은 시연 화면에 보이도록 `sso-demo`의 중계 주소를 거쳐 `books-sso`로 갑니다. 중계는 요청과 응답을 바꾸지 않습니다. 시연 서비스가 브라우저 주소로 각 서비스에 닿도록 Compose 네트워크에 `*.localhost` 별칭을 붙였습니다.
- `books-sso`는 회사 코드, `iss`, JWKS 주소를 한 묶음으로 등록합니다. `iss`는 `https://company-a.example`처럼 회사를 가리키는 이름이라 고정하고, JWKS 주소는 `books-sso`가 실제로 접속하는 주소(Compose 안에서는 `http://company-a:8081/.well-known/jwks.json`)를 씁니다.
- 쿠키는 포트를 구분하지 않아, 모두 `localhost`로 띄우면 세 서비스의 세션 쿠키가 서로 덮어씁니다. 그래서 서비스마다 `*.localhost` 이름을 따로 줬습니다.

### 개발할 때 (앱은 직접 실행)

```bash
docker compose up --wait mysql
./gradlew :books-sso:bootRun
./gradlew :books-service:bootRun
./gradlew :company-portal:bootRun --args='--spring.profiles.active=company-a'
./gradlew :company-portal:bootRun --args='--spring.profiles.active=company-b'
```

JDK 21이 필요합니다. `bootRun` 명령은 터미널을 하나씩 열어 실행합니다. 서버끼리는 `localhost`와 각 포트로 접속합니다. 시연 서비스는 Compose 네트워크 별칭에 기대므로 Compose로만 띄웁니다.

## 테스트

```bash
./gradlew test   # JDK 21이 필요하고, Testcontainers로 MySQL을 띄우므로 Docker도 필요합니다
```

알고리즘 변조, 등록되지 않은 회사, 다른 서비스용 JWT, 만료, 재사용, 다른 회사 행세, 로그인 CSRF가 각각 막히는지 확인하는 테스트와, 처음 들어온 사용자의 자동 가입과 동의 흐름을 확인하는 테스트로 나뉩니다.

전체 스택을 띄운 상태에서 시연 API로 끝에서 끝까지 확인하는 테스트는 따로 돌립니다.

```bash
docker compose up -d --build
./gradlew :sso-demo:e2eTest                    # 1분 안쪽
./gradlew :sso-demo:e2eTest -Pe2e.slow=true    # 진입 주소 만료를 실제로 기다리는 테스트까지, 10분 넘게
```

사용자마다 끝까지 로그인되는지, 같은 사번이라도 회사가 다르면 다른 계정이 되는지, 같은 사용자로 다시 들어와도 매번 약관 동의가 나오는지, 동시에 여러 시연을 진행해도 서버 간 기록이 섞이지 않는지, 공격 8가지가 각각 정해진 검증에서 막히는지 확인합니다. 시연 화면에 적힌 시간 규칙(시연용 진입 주소 10분, SSO_NONCE 쿠키 15분, JWT 만료)이 서버의 실제 동작과 같은지도 확인해, 서버를 바꾸고 화면 설명을 그대로 두면 이 테스트가 실패합니다. 다른 주소에 띄웠다면 `-Pe2e.baseUrl=http://...`로 지정합니다.

## 참고

- RFC 6749 The OAuth 2.0 Authorization Framework
- RFC 7636 Proof Key for Code Exchange (PKCE)
- OpenID Connect Core 1.0
- RFC 7519 JSON Web Token
- RFC 7523 JWT Profile for OAuth 2.0 Client Authentication and Authorization Grants
- RFC 8725 JSON Web Token Best Current Practices
- NIST SP 800-63C-4 Digital Identity Guidelines: Federation and Assertions (2025년 7월)
