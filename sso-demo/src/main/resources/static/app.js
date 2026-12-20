'use strict';

/* 시연 화면. 서버(/api)가 브라우저 역할로 실제 요청을 보내고, 이 화면은 오간 내용을 단계별로 보여 준다. */

const HOSTS = {
  'sso.localhost:9000': 'books-sso', 'books-sso:9000': 'books-sso',
  'books.localhost:8080': 'books-service',
  'company-a.localhost:8081': 'company-a 포털', 'company-b.localhost:8082': 'company-b 포털',
};
const ACTORS = {
  browser: '사용자 브라우저', 'company-a': 'company-a 포털 서버', 'company-b': 'company-b 포털 서버',
  'books-service': 'books-service 서버', attacker: '공격자 서버', 'attacker-browser': '공격자 브라우저',
};
const SERVER_ACTORS = new Set(['company-a', 'company-b', 'books-service', 'attacker']);
const REASONS = { 200: 'OK', 302: 'Found', 400: 'Bad Request', 401: 'Unauthorized', 403: 'Forbidden', 404: 'Not Found', 409: 'Conflict', 500: 'Internal Server Error', 502: 'Bad Gateway' };
/* HTTP를 처음 보는 사람을 위해 상태 코드와 헤더 이름 옆에 붙이는 뜻 */
const STATUS_MEANINGS = {
  200: '성공', 302: '다른 주소로 이동하라', 400: '잘못된 요청이라 거절', 401: '인증이 필요함', 403: '허용하지 않아 거절',
  404: '찾을 수 없음', 409: '지금은 할 수 없음', 500: '서버 오류', 502: '중간 서버 오류',
};
const HEADER_MEANINGS = {
  location: '이동할 주소', 'set-cookie': '브라우저에 쿠키 저장', cookie: '저장된 쿠키를 함께 보냄',
  'content-type': '본문 형식', authorization: '보내는 쪽 인증', host: '받는 서버',
};
const CLAIM_MEANINGS = {
  iss: '발급자', sub: '대상 사용자', aud: '받을 곳', exp: '만료 시각', iat: '발급 시각', nbf: '이때부터 유효', jti: 'JWT 고유 번호',
  nonce: '1회용 값', name: '이름', auth_time: '로그인한 시각', azp: '받는 클라이언트', sid: '로그인 세션 ID', company: '회사',
  kid: '서명 키 ID', alg: '서명 알고리즘', typ: '형식', scope: '허용 범위', client_id: '클라이언트 ID',
};
/* 파라미터를 정한 곳. 표준이 정한 값과 이 예제가 직접 정한 값을 구분해 보인다 */
const PARAM_SOURCES = {
  oauth: { label: 'OAuth 2.0', tip: 'OAuth 2.0 표준(RFC 6749)이 정한 파라미터. 다른 서비스에 권한을 넘겨주는 표준 흐름이다.' },
  oidc: { label: 'OIDC', tip: 'OpenID Connect가 OAuth 2.0에 더한 부분. OAuth 2.0 인가 코드 흐름 위에 openid scope, nonce, ID 토큰을 더하고 ID 토큰을 어떻게 검증할지 정한다.' },
  pkce: { label: 'PKCE', tip: 'PKCE 표준(RFC 7636)이 정한 파라미터. 인가 코드를 가로채도 토큰으로 못 바꾸게 한다.' },
  own: { label: '이 예제', tip: '표준이 아니라 이 예제의 JWT Assertion 진입 흐름이 직접 정한 파라미터.' },
};
const paramSource = (k, oauthPath, val = '') => {
  if (!oauthPath) return 'own';
  // scope 파라미터 자체는 OAuth 2.0이 정했지만, 값 openid가 있어야 OIDC 로그인이 된다
  if (k === 'nonce' || (k === 'scope' && val.split(' ').includes('openid'))) return 'oidc';
  if (k.startsWith('code_challenge')) return 'pkce';
  return 'oauth';
};

/* 표준 출처 표시. OIDC가 OAuth 2.0에 더한 부분은 색을 채워 눈에 띄게 한다 */
const stdTag = (key) => { const src = PARAM_SOURCES[key]; return `<span class="tip src-tag ${key}" tabindex="0" data-tip="${esc(src.tip)}">${esc(src.label)}</span>`; };

/* 브라우저가 지나가는 주소의 쿼리 파라미터 뜻 */
const PARAM_MEANINGS = {
  company: '시작한 회사', nonce: '1회용 값. 쿠키와 맞춰 본다', ticket: '1회용 진입 티켓',
  response_type: 'code면 인가 코드로 받겠다는 뜻', client_id: '요청한 앱', scope: '원하는 정보 범위',
  state: '돌아온 응답이 내 요청의 것인지 확인할 값', redirect_uri: '코드를 돌려받을 주소. 미리 등록한 값과 같아야 한다',
  code_challenge: 'PKCE. code_verifier의 해시', code_challenge_method: 'code_challenge를 만든 해시 방식',
  code: '인가 코드. 서버가 토큰으로 바꾼다', continue: '로그인 뒤 돌아갈 표시',
};

const CHECK_NAMES = {
  unregistered_issuer: '발급자(iss) 검증', invalid_signature: '서명 검증', wrong_audience: 'aud 검증',
  expired: '만료(exp) 검증', lifetime_too_long: '수명 검증', missing_claim: '필수 클레임 검증',
  replayed: 'jti 재사용 검증', malformed: '형식 검증',
};

/* n: README 흐름도의 화살표 번호. 한 단계에서 요청과 응답을 함께 보여 줄 때는 번호 둘을 묶는다.
 * key: 이 단계에서 일어나는 일을 한 문장으로. 단계 화면에서 제목 바로 아래에 크게 보인다. why: 그렇게 하는 이유 */
const STEPS = [
  { id: 'login', n: '1~2', group: '준비', title: '사용자가 포털에 로그인', route: '브라우저 → {portal}', user: true,
    key: '사용자가 회사 포털에 로그인합니다.',
    why: '포털이 사용자를 인증해야 그 사용자의 JWT Assertion을 발급할 수 있습니다. 이 로그인 하나로 바깥 서비스까지 들어가는 것이 목표입니다.' },
  { id: 'start', n: '3~4', group: '1부, books-sso에 로그인', title: '사용자가 전자책 바로가기 클릭', route: '브라우저 → books-sso', user: true,
    key: 'books-sso는 1회용 nonce를 만들어 포털로 가는 주소와 브라우저 쿠키, 두 곳에 똑같이 넣습니다.',
    why: '두 곳에 같은 값을 두면, 나중에 진입 주소를 연 브라우저가 이 흐름을 시작한 그 브라우저인지 맞춰 볼 수 있습니다(9~10단계).' },
  { id: 'issue', n: '5', title: '브라우저가 nonce 들고 포털로 자동 이동', route: '브라우저 → {portal}', part: 'request',
    key: '브라우저가 nonce를 들고 포털로 갑니다.',
    why: '포털은 이 nonce를 JWT에 넣어, 이 Assertion이 어느 로그인 시도를 위한 것인지 묶어 둡니다.' },
  { id: 'assertion', n: '6~7', title: '포털 서버가 JWT 전달', route: '{portal} 서버 → books-sso', s2s: true,
    key: '포털 서버가 서명한 JWT를 books-sso에 직접 보냅니다.',
    why: 'JWT가 브라우저를 거치면 주소, 방문 기록, 확장 프로그램에 남아 가로채일 수 있습니다. 서버끼리 보내 브라우저에는 보이지 않게 합니다.' },
  { id: 'toEntry', n: '8', title: '포털이 진입 주소로 보냄', route: '{portal} → 브라우저', part: 'response',
    key: '브라우저는 토큰이 아니라 1회용 진입 주소만 받습니다.',
    why: '진입 주소는 한 번만, 짧은 시간 안에만 쓸 수 있어 새어 나가도 다른 사람이 쓰기 어렵습니다.' },
  { id: 'enter', n: '9~10', title: '브라우저가 진입 주소 열기', route: '브라우저 → books-sso',
    key: '진입 주소를 연 브라우저가 처음 시작한 그 브라우저인지 확인합니다.',
    why: '남이 받은 진입 주소를 이 브라우저가 열면 남의 계정으로 로그인될 수 있습니다(로그인 CSRF). 쿠키의 nonce가 JWT에 담겨 온 nonce와 맞아야 통과합니다.' },
  { id: 'oidcStart', n: '11~12', group: '2부, books-service에 로그인 (OIDC)', title: '브라우저가 OIDC 로그인 시작 주소로 자동 이동', route: '브라우저 → books-service',
    key: 'books-service가 books-sso에 "이 사람 누구인가요?"를 묻기 시작합니다.',
    why: 'books-sso에 로그인된 것과 books-service에 로그인된 것은 다릅니다. 그래서 books-service는 OIDC로 books-sso에 물어 자기 세션을 만듭니다. OIDC는 OAuth 2.0 인가 코드 흐름 위에 openid scope, nonce, ID 토큰을 더하고, ID 토큰을 어떻게 검증할지 정합니다.' },
  { id: 'authorize', n: '13~14', title: '브라우저가 인가 요청', route: '브라우저 → books-sso',
    key: 'books-sso는 이미 로그인된 사용자에게 바로 인가 코드를 줍니다.',
    why: 'books-sso 세션이 이미 있어 비밀번호를 다시 묻지 않습니다. 이것이 한 번 로그인으로 여러 서비스에 들어가는 SSO입니다.' },
  { id: 'callback', n: '15', title: '브라우저가 인가 코드 전달', route: '브라우저 → books-service', part: 'request',
    key: '브라우저가 인가 코드를 books-service에 넘깁니다.',
    why: 'books-service는 state가 자기가 보낸 값과 같은지 보고, 다른 곳에서 만든 응답을 끼워 넣지 못하게 합니다.' },
  { id: 'token', n: '16~17', title: 'books-service 서버가 토큰 요청', route: 'books-service 서버 → books-sso', s2s: true,
    key: '인가 코드를 토큰으로 바꿉니다.',
    why: '인가 코드는 브라우저 주소에 실려 새어 나갈 수 있습니다. 그래서 books-service만 아는 클라이언트 비밀과 code_verifier가 함께 있어야 토큰을 줍니다.' },
  { id: 'session', n: '18', title: 'books-service가 세션 쿠키 발급', route: 'books-service → 브라우저', part: 'response',
    key: '로그인이 끝났습니다. books-service가 브라우저에 세션 쿠키를 줍니다.',
    why: '실제 서비스에서는 토큰을 서버에 두고 브라우저에는 세션 ID만 줍니다. 이 시연에서는 학습을 위해 예제 토큰을 화면에 보여 줍니다.' },
  { id: 'home', n: '19~20', group: '서비스 이용', title: '브라우저가 서비스 첫 화면 요청', route: '브라우저 → books-service',
    key: '로그인한 사용자로 서비스 첫 화면을 엽니다.',
    why: '이제부터는 세션 쿠키만으로 로그인 상태가 이어집니다. 실제 서비스에서는 이미 동의한 사용자라면 여기서 바로 "내 서재"를 봅니다.' },
  { id: 'consent', n: '21~22', title: '사용자가 약관 동의', route: '브라우저 → books-service', user: true,
    key: '전자책 서비스가 사용자에게 개인정보 처리 동의를 직접 받습니다.',
    why: '회사는 사용자가 누구인지 인증할 수 있지만, 전자책 회사가 개인정보를 처리하는 데 대한 동의는 본인만 할 수 있습니다. 실제 서비스는 처음 한 번만 묻지만, 이 시연은 매번 처음 들어온 것처럼 보이도록 로그인을 마치면 동의를 철회해 둡니다.' },
];
const TOTAL = STEPS[STEPS.length - 1].n.split('~').pop();
const INDEX = Object.fromEntries(STEPS.map((s, i) => [s.id, i]));

/* 브라우저 요청 경로 → 그 요청이 채우는 단계. 단계가 셋이면 [요청, 서버 간 요청, 응답] */
const ROUTES = [
  ['/sso/start', ['start']],
  ['/sso/issue', ['issue', 'assertion', 'toEntry']],
  ['/sso/enter', ['enter']],
  ['/oauth2/authorization/books-sso', ['oidcStart']],
  ['/oauth2/authorize', ['authorize']],
  ['/login/oauth2/code/books-sso', ['callback', 'token', 'session']],
  ['/consent', ['consent']],
  ['/', ['home']],
];

const ATTACKS = {
  assertion: {
    intro: '포털이 보낸 위 JWT를 바탕으로 값을 하나만 바꿔 books-sso에 직접 보냅니다. 바꾼 값 말고는 정상이 되도록 jti와 시각은 새로 넣습니다. 서명이 필요한 경우 시연 서비스가 포털의 서명 키 파일을 읽어 서명합니다(포털이 잘못 만든 JWT를 흉내 냅니다).',
    list: [
      { kind: 'unknown-issuer', title: '등록되지 않은 발급자', what: 'iss를 계약하지 않은 회사로 바꿉니다.', harm: '계약하지 않은 곳이 자기 키로 JWT를 만들어 들어옵니다.', expect: 'unregistered_issuer' },
      { kind: 'alg-none', title: '서명 없는 JWT (alg: none)', what: '헤더를 none으로 바꾸고 서명을 뺍니다.', harm: '키가 없어도 아무나 JWT를 만들어 어떤 사용자로든 로그인합니다.', expect: 'invalid_signature' },
      { kind: 'other-company-key', title: '다른 회사 키로 서명', what: 'iss는 그대로 두고 다른 회사의 키로 서명합니다(다른 회사 사칭).', harm: '한 회사가 다른 회사 사용자인 척하며 그 회사 계정으로 로그인합니다.', expect: 'invalid_signature' },
      { kind: 'wrong-audience', title: '다른 서비스용 JWT', what: 'aud를 다른 서비스 주소로 바꿉니다.', harm: '다른 서비스에 보낸 JWT를 가져와 이 서비스에 로그인합니다.', expect: 'wrong_audience' },
      { kind: 'expired', title: '만료된 JWT', what: 'exp를 2분 전으로 바꿉니다.', harm: '오래전에 새어 나간 JWT도 언제까지나 쓸 수 있습니다.', expect: 'expired' },
      { kind: 'replay', title: '같은 JWT 다시 보내기', what: '가로챈 JWT를 그대로 다시 보냅니다.', harm: 'JWT를 한 번 가로챈 사람이 그 사용자로 몇 번이고 로그인합니다.', expect: 'replayed' },
    ],
  },
  toEntry: {
    intro: '로그인 CSRF: 공격자가 자기 계정으로 받은 진입 주소를 사용자가 열게 하면(링크, 이미지 태그 등) 사용자 브라우저가 공격자 계정으로 로그인될 수 있습니다. 공격자는 사용자가 그 계정에서 하는 일을 보게 됩니다.',
    list: [
      { kind: 'login-csrf', title: '공격자의 진입 주소를 이 브라우저에서 열기', what: '공격자(company-a의 다른 사용자)가 자기 계정으로 받은 진입 주소를 이 사용자의 브라우저가 엽니다.', harm: '사용자가 공격자 계정에 로그인된 줄 모르고 쓰고, 공격자는 그 계정에 남은 기록을 봅니다.', status: 403, check: 'nonce 확인' },
    ],
  },
  enter: {
    intro: '진입 주소가 브라우저 기록, 로그, 공유한 화면에 남아도 다시 쓸 수 없는지 봅니다.',
    list: [
      { kind: 'reuse-entry', title: '같은 진입 주소 다시 열기', what: '방금 연 진입 주소를 한 번 더 엽니다.', harm: '방문 기록이나 화면 공유에 남은 진입 주소로 다른 사람이 그 사용자로 로그인합니다.', status: 400, check: '1회용 ticket 확인' },
    ],
  },
};

const S = { portals: null, portalError: null, run: null, data: {}, failed: null, cur: -1, reached: -1, armed: false, state: 'idle', next: null, busy: false, error: null, attacks: {}, tab: null, practiceOpen: false, lost: false };

/* ---------- 도우미 ---------- */
const $ = (sel) => document.querySelector(sel);
const esc = (v) => String(v ?? '').replace(/[&<>"']/g, (c) => ({ '&': '&amp;', '<': '&lt;', '>': '&gt;', '"': '&quot;', "'": '&#39;' }[c]));
const hostLabel = (url) => { const u = new URL(url); return HOSTS[u.host] || u.host; };
const cookieHost = (host) => HOSTS[Object.keys(HOSTS).find((h) => h.startsWith(host + ':'))] || host;
const pathOf = (url) => new URL(url).pathname;
const param = (url, name) => { try { return new URL(url).searchParams.get(name); } catch { return null; } };
const short = (v, n = 12) => (v && v.length > n ? v.slice(0, n) + '…' : v ?? '');
const resHeaders = (ex, name) => (ex?.responseHeaders || []).filter((h) => h.name.toLowerCase() === name.toLowerCase()).map((h) => h.value);
const reqHeader = (ex, name) => (ex?.requestHeaders || []).find((h) => h.name.toLowerCase() === name.toLowerCase())?.value ?? null;
const locOf = (ex) => resHeaders(ex, 'Location')[0] || null;
const setCookie = (ex, name) => resHeaders(ex, 'Set-Cookie').find((v) => v.startsWith(name + '=')) || null;
const cookieValue = (header, name) => {
  if (!header) return null;
  for (const part of header.split(';')) { const [k, ...v] = part.trim().split('='); if (k === name) return v.join('='); }
  return null;
};
const portalLabel = () => (S.run ? S.run.portal + ' 포털' : '포털');
const routeText = (step) => step.route.replaceAll('{portal}', portalLabel());
const tokenOf = (id, label) => (S.data[id]?.exchanges || []).flatMap((e) => e.tokens || []).find((t) => t.label === label) || null;
const fmtTime = (sec) => new Date(sec * 1000).toLocaleString('ko-KR', { hour12: false });

async function api(method, path) {
  const res = await fetch(path, { method, headers: { 'Content-Type': 'application/json' } });
  const body = await res.json().catch(() => ({}));
  if (!res.ok) throw Object.assign(new Error(body.message || `요청 실패 (${res.status})`), { status: res.status });
  return body;
}

/* ---------- 용어 풀이 ---------- */
/* 처음 배우는 사람이 막히는 용어. 화면마다 처음 나올 때 점선 밑줄을 긋고, 올리거나 누르면 뜻을 보여 준다 */
const GLOSSARY = {
  'SSO': '한 번 로그인하면 다른 서비스에도 다시 로그인하지 않고 들어가는 방식(Single Sign-On).',
  'JWT': '서명된 JSON 토큰. 내용(클레임)은 누구나 읽을 수 있지만, 서명 덕분에 한 글자라도 고치면 검증에서 걸린다.',
  'JWT Assertion': '"이 사람은 우리 사용자 E1024입니다"처럼 회사가 인증한 사용자의 신원을 담아 서명한 JWT. 이 예제에서는 회사 포털이 서명해 books-sso에 보낸다.',
  'nonce': '한 번만 쓰는 무작위 값. 앞뒤 요청이 같은 흐름에 속하는지 맞춰 볼 때 쓴다.',
  'SSO_NONCE': 'books-sso가 3~4단계에서 브라우저에 심는 nonce 쿠키. 진입 주소(/sso/enter)를 열 때만 실린다. 실제로는 몇 분이면 충분하지만 이 시연은 15분 동안 남긴다.',
  'iss': '발급자(issuer). JWT를 만든 쪽을 가리키는 이름이다. 접속 주소가 아니라 식별용 이름이라 실제 포털 주소(company-a.localhost:8081)와 달라도 된다.',
  'aud': '받을 곳(audience). 이 JWT를 받아야 하는 서비스. 다른 서비스로 가면 거절한다.',
  'exp': '만료 시각(expiration). 이 시각이 지나면 JWT를 받지 않는다.',
  'jti': 'JWT마다 다른 고유 번호(JWT ID). 같은 JWT가 두 번 오면 이 값으로 알아내 거절한다.',
  'sub': '대상 사용자(subject). 이 토큰이 가리키는 사람의 ID.',
  '공개키': '서명을 확인하는 데 쓰는 키. 서명은 짝이 되는 비밀키를 가진 쪽만 만들 수 있다.',
  'JWKS': '공개키 목록을 담은 JSON(JSON Web Key Set). books-sso는 회사마다 이 목록에서 공개키를 받아 서명을 확인한다.',
  '진입 주소': 'books-sso가 JWT를 확인한 뒤 돌려주는 1회용 주소. JWT 대신 이 주소만 브라우저로 간다.',
  'ticket': '진입 주소에 붙는 무작위 값. 정해진 시간 안에 한 번만 쓸 수 있다(실제로는 60초 정도, 이 시연은 10분).',
  'OIDC': 'OpenID Connect. OAuth 2.0 위에 "누가 로그인했는가"를 알려 주는 ID 토큰을 더한 표준 로그인 방식.',
  '인가 코드': '토큰으로 바꿀 수 있는 1회용 코드. 브라우저를 거쳐 전달되므로, 코드만으로는 토큰을 받을 수 없게 PKCE를 함께 쓴다.',
  'state': '로그인을 요청할 때 만들어 세션에 두고, 돌아온 응답에 같은 값이 있는지 보는 값. 남이 만든 응답을 끼워 넣는 것을 막는다.',
  'PKCE': '인가 코드를 가로채도 토큰으로 못 바꾸게 하는 장치. 처음에는 비밀 값(code_verifier)의 해시만 보내고, 토큰을 받을 때 원래 값을 보여 준다.',
  'code_verifier': 'books-service만 아는 무작위 비밀 값. 토큰을 받을 때 함께 보낸다.',
  'code_challenge': 'code_verifier의 해시(SHA-256). 인가 요청 주소에는 이 값만 실린다.',
  'ID 토큰': 'books-sso가 서명해 books-service에 주는 JWT. 누가, 언제 로그인했는지 담는다.',
  'CSRF': '사용자가 모르는 사이 그 사용자의 브라우저로 요청을 보내게 하는 공격(Cross-Site Request Forgery).',
  '로그인 CSRF': '공격자가 피해자의 브라우저를 공격자 계정으로 로그인시키는 공격. 피해자가 그 계정에 올린 자료를 공격자가 보게 된다.',
  '세션': '서버가 로그인 상태를 기억해 두는 저장소. 브라우저는 그 번호(세션 ID)만 쿠키로 가진다.',
  '세션 ID': '서버 세션을 가리키는 번호. 브라우저는 JSESSIONID 쿠키로 이 번호를 보낸다.',
  '세션 고정 방지': '로그인 전 세션 ID를 로그인 뒤에 그대로 쓰지 않고 새로 바꾸는 것. 공격자가 미리 심어 둔 세션 ID를 쓸모없게 만든다.',
  '쿠키': '서버가 브라우저에 저장해 두라고 주는 작은 값. 브라우저는 같은 서버로 요청할 때 함께 보낸다.',
  'Basic 인증': '아이디와 비밀번호를 Authorization 헤더에 담아 보내는 방식. 여기서는 books-service가 books-sso에 등록된 클라이언트 ID와 비밀을 보낸다.',
  '클라이언트': 'books-sso에 미리 등록되어 토큰을 받을 수 있는 서비스. 여기서는 books-service.',
  'CSRF 토큰': '양식마다 서버가 넣어 두는 무작위 값. 다른 사이트가 몰래 만든 양식 제출을 걸러 낸다.',
};
const GLOSS_RE = new RegExp(Object.keys(GLOSSARY).sort((a, b) => b.length - a.length)
  .map((t) => (/^[\w ]+$/.test(t) ? `(?<![\\w])${t}(?![\\w])` : t.replace(/[.*+?^${}()|[\]\\]/g, '\\$&'))).join('|'), 'g');
let glossUsed = new Set();

/* 글을 이스케이프하면서, 화면에서 처음 나온 용어에만 풀이를 단다 */
function gloss(text) {
  let out = ''; let last = 0;
  for (const m of String(text ?? '').matchAll(GLOSS_RE)) {
    out += esc(text.slice(last, m.index));
    const term = m[0];
    if (glossUsed.has(term)) out += esc(term);
    else { glossUsed.add(term); out += `<span class="tip" tabindex="0" data-tip="${esc(GLOSSARY[term])}">${esc(term)}</span>`; }
    last = m.index + term.length;
  }
  return out + esc(String(text ?? '').slice(last));
}

/* 풀이 말풍선 하나를 화면 안쪽에 맞춰 띄운다. 마우스는 올릴 때, 터치와 키보드는 눌러 초점이 갈 때 보인다 */
function setupTips() {
  const box = document.createElement('div');
  box.id = 'tipbox'; box.setAttribute('role', 'tooltip'); box.hidden = true;
  document.body.append(box);
  const show = (el) => {
    box.textContent = el.dataset.tip; box.hidden = false;
    const r = el.getBoundingClientRect(); const w = box.offsetWidth; const h = box.offsetHeight;
    const left = Math.min(Math.max(8, r.left), innerWidth - w - 8);
    const top = r.bottom + 8 + h > innerHeight ? r.top - h - 8 : r.bottom + 8;
    box.style.left = `${left}px`; box.style.top = `${top}px`;
    el.setAttribute('aria-describedby', 'tipbox');
  };
  const hide = (el) => { box.hidden = true; el?.removeAttribute('aria-describedby'); };
  document.addEventListener('mouseover', (e) => { const el = e.target.closest?.('.tip'); if (el) show(el); });
  document.addEventListener('mouseout', (e) => { const el = e.target.closest?.('.tip'); if (el && !el.contains(e.relatedTarget) && document.activeElement !== el) hide(el); });
  document.addEventListener('focusin', (e) => { if (e.target.classList?.contains('tip')) show(e.target); });
  document.addEventListener('focusout', (e) => { if (e.target.classList?.contains('tip')) hide(e.target); });
  // 용어를 눌러도 감싼 항목의 동작(근거 위치로 이동)은 일으키지 않는다
  document.addEventListener('click', (e) => { if (e.target.closest?.('.tip')) e.stopPropagation(); }, true);
  addEventListener('scroll', () => { box.hidden = true; }, true);
}

/* ---------- 상태 ---------- */
function stepFor(path) {
  if (path === '/' && S.data.consent) return ['consent'];
  return (ROUTES.find(([p]) => p === path) || [null, null])[1];
}

function absorb(hop, isLogin) {
  const filled = [];
  const put = (id, ex, part) => {
    const d = S.data[id] || (S.data[id] = { exchanges: [], part: null, cookies: null });
    d.exchanges.push(ex);
    d.part = part || null;
    d.cookies = hop.cookies;
    if (!filled.includes(id)) filled.push(id);
  };
  if (isLogin) {
    hop.browser.forEach((ex) => put('login', ex));
  } else {
    const ex = hop.browser[0];
    const steps = stepFor(pathOf(ex.url)) || ['home'];
    if (steps.length === 3) {
      put(steps[0], ex, 'request');
      hop.serverToServer.forEach((s) => put(steps[1], s));
      put(steps[2], ex, 'response');
    } else {
      put(steps[0], ex);
    }
  }
  S.next = hop.next;
  S.state = hop.state;
  if (hop.state === 'failed') S.failed = filled[filled.length - 1];
  return filled;
}

function loadedAfter(i) {
  for (let j = i + 1; j < STEPS.length; j++) if (S.data[STEPS[j].id]) return j;
  return -1;
}
function loadedBefore(i) {
  for (let j = i - 1; j >= 0; j--) if (S.data[STEPS[j].id]) return j;
  return -1;
}
function pendingStep() {
  if (S.state !== 'continue' || !S.next) return null;
  const steps = stepFor(pathOf(S.next.url));
  return steps ? steps[0] : null;
}

function save() {
  // 한 요청이 여러 단계를 함께 채우므로(5, 6~7, 8단계와 15, 16~17, 18단계), 기록이 있는지가 아니라 실제로 지나온 단계까지를 완료로 본다
  S.reached = Math.max(S.reached, S.cur);
  if (S.run) {
    sessionStorage.setItem('demoRun', S.run.id);
    sessionStorage.setItem('demoCur', String(S.cur));
    sessionStorage.setItem('demoReached', String(S.reached));
  }
}

/* ---------- 동작 ---------- */
async function begin(portal, employee) {
  if (S.busy) return;
  S.busy = true; S.error = null; render();
  try {
    const res = await fetch('/api/runs', { method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify({ portal, employee }) });
    const body = await res.json().catch(() => ({}));
    if (!res.ok) throw new Error(body.message || `요청 실패 (${res.status})`);
    reset();
    adopt(body);
    S.cur = 0;
    // 로그인 요청은 시작할 때 이미 보냈지만, 먼저 입력을 마친 로그인 화면을 보여 주고 "로그인"을 눌러야 결과를 보여 준다
    S.armed = true;
  } catch (e) {
    S.error = e.message;
  }
  S.busy = false;
  save();
  render(true);
}

function reset() {
  S.run = null; S.data = {}; S.failed = null; S.cur = -1; S.reached = -1; S.armed = false; S.state = 'idle'; S.next = null; S.error = null; S.attacks = {}; S.practiceOpen = false; S.lost = false;
}

function adopt(view) {
  S.run = { id: view.id, portal: view.portal, employee: view.employee, startUrl: view.hops[0]?.next?.url };
  view.hops.forEach((hop, i) => absorb(hop, i === 0));
}

async function forward() {
  if (S.busy || !S.run) return;
  if (S.armed) { S.armed = false; render(true); return; }
  const j = loadedAfter(S.cur);
  const atConsent = STEPS[S.cur]?.id === 'consent';
  if (j !== -1) { S.cur = j; save(); render(true); return; }
  if (S.state !== 'continue' || S.lost) return;
  S.busy = true; S.error = null; render();
  try {
    let hop = await api('POST', `/api/runs/${S.run.id}/next`);
    let filled = absorb(hop);
    // 동의를 제출하면 첫 화면으로 가는 리다이렉트까지 이어서 보낸다. 같은 단계(약관 동의) 안의 일이다
    while (atConsent && hop.state === 'continue' && stepFor(pathOf(hop.next.url))?.[0] === 'consent') {
      hop = await api('POST', `/api/runs/${S.run.id}/next`);
      filled = filled.concat(absorb(hop));
    }
    S.cur = INDEX[filled[0]];
  } catch (e) {
    if (e.status === 404) S.lost = true;
    else S.error = e.message;
  }
  S.busy = false;
  save();
  render(true);
}

function back() {
  if (S.busy || S.armed) return;
  const j = loadedBefore(S.cur);
  if (j !== -1) { S.cur = j; save(); render(true); }
}

function go(i) {
  if (S.busy || !S.data[STEPS[i].id] || i > S.reached) return;
  S.cur = i; S.armed = false; save(); render(true);
}

async function attack(kind) {
  if (S.busy) return;
  S.attacks[kind] = { busy: true };
  render();
  try {
    S.attacks[kind] = { view: await api('POST', `/api/runs/${S.run.id}/attacks/${kind}`) };
  } catch (e) {
    if (e.status === 404) { S.lost = true; S.attacks[kind] = {}; } else S.attacks[kind] = { error: e.message };
  }
  render();
}

async function loadPortals() {
  try {
    S.portals = await api('GET', '/api/portals');
    S.portalError = null;
  } catch (e) {
    S.portalError = e.message;
  }
  render();
}

/* ---------- 그리기: 사이드바 ---------- */
function renderSide() {
  let html = '';
  if (S.run) {
    const status = S.state === 'finished' ? '로그인 완료' : S.state === 'failed' ? '거절되어 멈춤' : `진행 중 (${STEPS[S.cur].n} / ${TOTAL}단계)`;
    // 좁은 화면에서는 위 머리글이 스크롤로 사라지므로, 위에 붙는 단계 띠에도 사용자 선택으로 가는 버튼을 둔다
    html += `<div class="who-run"><b>${esc(S.run.portal)}, ${esc(S.run.employee.id)} ${esc(S.run.employee.name)}</b><br>${status}
      <button type="button" class="rail-toggle" data-rail aria-expanded="${document.body.classList.contains('rail-open')}">${document.body.classList.contains('rail-open') ? '닫기' : '전체 단계'}</button>
      <button type="button" class="home-mini" data-home title="처음 화면(사용자 선택)으로 돌아갑니다">처음부터</button></div>`;
  } else {
    html += `<div class="who-run"><b>사용자를 고르면 시작합니다</b><br>아래 단계를 차례로 지나갑니다.
      <button type="button" class="rail-toggle" data-rail aria-expanded="${document.body.classList.contains('rail-open')}">${document.body.classList.contains('rail-open') ? '닫기' : '전체 단계'}</button></div>`;
  }
  let open = false;
  STEPS.forEach((s, i) => {
    if (s.group) { html += (open ? '</ul>' : '') + `<div class="group">${esc(s.group)}</div><ul class="steps">`; open = true; }
    const d = S.data[s.id];
    let cls = 'todo';
    if (S.failed === s.id) cls = 'failed';
    else if (d && i <= S.reached) cls = 'done';
    else if (s.id === 'consent' && S.state === 'finished') cls = 'skipped';
    if (i === S.cur) cls += ' current';
    const label = s.id === 'consent' && S.state === 'finished' && !d ? '이미 동의해 건너뜀' : routeText(s);
    const clickable = !!d && i <= S.reached;
    html += `<li><button type="button" class="step-item ${cls}" data-i="${i}" ${clickable ? '' : 'disabled'} ${i === S.cur ? 'aria-current="step"' : ''}>
      <span class="num">${cls.includes('failed') ? '✕' : s.n}</span>
      <span><span class="t">${esc(s.title)}${s.s2s ? '<span class="tag-s2s">서버 간</span>' : ''}${s.user ? '<span class="tag-user">사용자 행동</span>' : ''}</span><span class="w">${esc(label)}</span></span></button></li>`;
  });
  html += '</ul><div class="side-legend"><span class="tag-user">사용자 행동</span> 사용자가 직접 입력하거나 누르는 단계입니다. 나머지는 브라우저가 알아서 이동합니다.<br><span class="tag-s2s">서버 간</span> 서버끼리 주고받아 브라우저에는 보이지 않는 요청입니다. 시연 서비스가 중계하며 기록합니다.</div>';
  $('#side').innerHTML = html;
  $('#side').querySelectorAll('.step-item').forEach((b) => b.addEventListener('click', () => { closeRail(); go(Number(b.dataset.i)); }));
  $('#side [data-home]')?.addEventListener('click', () => { closeRail(); restart(); });
  $('#side [data-rail]')?.addEventListener('click', () => { document.body.classList.toggle('rail-open'); renderSide(); });
}

/* 좁은 화면에서 서랍처럼 연 단계 목록을 닫는다 */
function closeRail() {
  if (!document.body.classList.contains('rail-open')) return;
  document.body.classList.remove('rail-open');
  renderSide();
}
// 서랍 밖(어두운 배경)을 누르거나 Esc를 누르면 닫는다
// 서랍 안 버튼이 사이드바를 다시 그리면 눌린 요소가 문서에서 빠지므로, 빠진 요소의 클릭은 바깥 클릭으로 보지 않는다
document.addEventListener('click', (e) => {
  if (document.body.classList.contains('rail-open') && e.target.isConnected && !e.target.closest('#side')) closeRail();
});
document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closeRail(); });

/* ---------- 그리기: 시작 화면 ---------- */
/* 단계에 들어가기 전에 보는 한 장짜리 큰 그림: 등장하는 넷과 두 부분 */
function bigPictureHtml() {
  const actor = (name, role) => `<div class="actor"><b>${name}</b><span>${role}</span></div>`;
  return `<figure class="big-picture" aria-label="전체 흐름 요약">
    <div class="actors">
      ${actor('브라우저', '사용자가 쓰는 브라우저. 서버들 사이를 오가며 주소와 쿠키를 나릅니다.')}
      ${actor('회사 포털', '사용자를 아는 곳. 사용자를 인증하고, 그 신원을 담은 JWT Assertion을 서명해 발급합니다.')}
      ${actor('books-sso', '전자책 회사의 인가 서버. Assertion을 검증하고 사용자를 로그인시킵니다.')}
      ${actor('books-service', '전자책 서비스. 회사가 아니라 books-sso에만 "누구인가"를 묻습니다.')}
    </div>
    <ol class="parts">
      <li><div class="part-name">1부, books-sso에 로그인 <small>3~10단계</small></div>
        <div class="lane"><span>회사 포털</span><i>서명한 JWT: "우리 사용자 E1024입니다" →</i><span>books-sso</span></div>
        <p>결과: books-sso에 로그인됩니다. 브라우저는 JWT를 보지 못하고, 1회용 진입 주소만 받습니다.</p></li>
      <li><div class="part-name">2부, books-service에 로그인 <small>OIDC, 11~18단계</small></div>
        <div class="lane"><span>books-service</span><i>"이 사람 누구인가요?" ↔ ID 토큰</i><span>books-sso</span></div>
        <p>결과: books-service에 로그인됩니다. books-sso에 이미 로그인되어 있어 비밀번호를 다시 묻지 않습니다.</p>
        <p>OAuth 2.0 인가 코드 흐름 위에 ${stdTag('oidc')}가 openid scope, nonce, ID 토큰을 더하고, ID 토큰을 어떻게 검증할지 정합니다.</p></li>
    </ol>
    <figcaption>왜 둘로 나누나요? books-service는 회사마다 연동하지 않고 books-sso 하나만 믿습니다. 회사가 늘어도 books-service는 바뀌지 않고, books-sso에 그 회사의 연동 정보(회사 코드, 발급자 이름, 공개키 주소, 서명 요청 주소)를 등록하면 됩니다.</figcaption>
  </figure>`;
}

function renderStart() {
  // 회사별로 묶어 보여 준다. 회사가 다르면 포털, JWT 서명 키(iss), books-sso 계정이 모두 따로다
  let groups = '';
  if (S.portals) {
    S.portals.forEach((p, i) => {
      if (p.error) { groups += `<div class="banner bad">${esc(p.code)} 포털에 연결하지 못했습니다: ${esc(p.error)}</div>`; return; }
      const cards = p.employees.map((e) => `<button type="button" class="emp" data-portal="${esc(p.code)}" data-emp="${esc(e.id)}" ${S.busy ? 'disabled' : ''}>
          <span class="nm">${esc(e.name)}</span>
          <span class="mono">사번 ${esc(e.id)}</span><span class="go">이 사용자로 시작 →</span></button>`).join('');
      groups += `<section class="co-group co${i % 4}"><div class="co-head"><span class="co-name">${esc(p.code)}</span>
          <span class="co-desc">포털 ${esc(new URL(p.url).host)}에서 이 회사의 키로 JWT를 서명합니다</span></div><div class="pick">${cards}</div></section>`;
    });
  }
  // 바로 시작할 수 있도록 사용자 선택을 위에 두고, 큰 그림과 참고 설명은 아래로 내린다
  $('#main').innerHTML = `<section class="intro">
    <h2>회사 포털에서 전자책 서비스로, 다시 로그인하지 않고 들어가기</h2>
    <p class="scenario-line">사용자가 직접 하는 일은 셋뿐입니다. <b>① 포털에 로그인</b> → <b>② "전자책 바로가기" 클릭</b> → <b>③ 약관 동의</b>. 나머지는 브라우저가 알아서 이동하며 일어납니다.</p>
    <p>사용자를 고르면 사번과 비밀번호를 넣은 포털 로그인 화면에서 시작합니다. 아래 버튼을 누를 때마다 실제로 오간 요청과 응답을 한 단계씩 따라갈 수 있습니다.</p>
    ${S.error ? `<div class="banner bad">${esc(S.error)}</div>` : ''}
    ${S.portalError ? `<div class="banner bad">포털 목록을 받지 못했습니다: ${esc(S.portalError)} <button class="btn" id="retry">다시 시도</button></div>` : ''}
    ${S.portals ? groups : (S.portalError ? '' : '<p class="muted">포털에서 사용자 목록을 받는 중…</p>')}
    ${S.busy ? '<p class="muted">포털에 로그인하는 중…</p>' : ''}
    <h2 class="more-title">시작하기 전에 알아 두면 좋은 것</h2>
    ${bigPictureHtml()}
    <ul class="notes">
      <li>이 시연은 로컬에서 실행하는 학습용 예제입니다. 실제 계정이나 운영 키는 사용하지 마세요.</li>
      <li>회사를 바꿔도 로그인 흐름은 같습니다. 달라지는 것은 사용자가 로그인하는 포털, JWT의 발급자(iss)와 서명 키, 그리고 books-sso 계정입니다. 그래서 사번이 같은 E1024라도 company-a와 company-b는 다른 계정이 됩니다.</li>
      <li>요청과 응답은 이 화면이 꾸민 값이 아니라 세 서비스가 실제로 주고받은 내용입니다.</li>
      <li>JWT 전달, 진입 주소 단계에서는 공격을 직접 보내 어느 검증에서 막히는지 볼 수 있습니다.</li>
    </ul></section>`;
  $('#main').querySelectorAll('.emp').forEach((b) => b.addEventListener('click', () => begin(b.dataset.portal, b.dataset.emp)));
  $('#retry')?.addEventListener('click', loadPortals);
}

/* ---------- 그리기: 요청과 응답 ---------- */
/*
 * 번호 표시. 가운데 "볼 곳" 항목의 번호를 오른쪽 데이터의 근거 위치에 같은 번호로 붙인다.
 * mk: [{ n, ref }] 목록. dim이 참이면 번호가 없는 줄을 흐리게 해 번호 붙은 줄로 눈이 가게 한다.
 */
const asList = (v) => (v == null ? [] : Array.isArray(v) ? v : [v]);
const badges = (ns) => [...new Set(ns)].map((n) => `<span class="mk" data-mk="${n}">${n}</span>`).join('');
const sideOk = (ref, side) => !ref.side || ref.side === side;
const FORM = /^[\w.%-]+=[^\s&]*(&[\w.%-]+=[^\s&]*)*$/;

/* 주소의 쿼리나 폼 본문을 이름=값 한 줄씩 나눈다. 긴 값 사이에서 볼 값을 찾기 쉽게 하려는 것이다 */
function paramsHtml(query, mk, key, dim) {
  const rows = [...new URLSearchParams(query)].map(([k, v]) => {
    const ns = mk.filter(({ ref }) => asList(ref[key]).includes(k)).map((m) => m.n);
    return `<div class="p ${ns.length ? 'hl' : dim ? 'dim' : ''}">${badges(ns)}<span class="k">${esc(k)}</span>=<span class="v">${esc(v)}</span></div>`;
  }).join('');
  return `<div class="params mono">${rows}</div>`;
}

function bodyHtml(text, side, mk = [], dim = false) {
  if (!text) return '';
  // 화면 HTML은 흐름을 따라가는 데 필요 없어 접어 둔다
  if (/^\s*<!DOCTYPE html/i.test(text)) return `<details class="${dim ? 'dim' : ''}"><summary>HTML 본문 보기</summary><pre class="body">${esc(text)}</pre></details>`;
  const own = mk.filter(({ ref }) => sideOk(ref, side) && !ref.h);
  if (FORM.test(text.trim())) return `<div class="form-body"><div class="part-label">본문 (양식으로 보낸 값)</div>${paramsHtml(text.trim(), own, 'param', dim)}</div>`;
  let shown = text;
  try { shown = JSON.stringify(JSON.parse(text), null, 2); } catch { /* JSON이 아니면 그대로 */ }
  const ns = own.filter(({ ref }) => ref.body).map((m) => m.n);
  return `<div class="json-body ${ns.length ? 'hl' : dim ? 'dim' : ''}">${badges(ns)}<pre class="body">${esc(shown)}</pre></div>`;
}

function headersHtml(headers, side, mk = [], dim = false) {
  if (!headers.length) return '';
  const rows = headers.map((h) => {
    const on = mk.filter(({ ref }) => sideOk(ref, side) && ref.h && ref.h.toLowerCase() === h.name.toLowerCase() && (!ref.has || h.value.includes(ref.has)));
    const q = h.value.indexOf('?');
    const value = h.name.toLowerCase() === 'location' && q !== -1
      ? esc(h.value.slice(0, q)) + paramsHtml(h.value.slice(q + 1), on, 'param', dim)
      : esc(h.value);
    const ns = on.filter(({ ref }) => !ref.param).map((m) => m.n);
    const meaning = HEADER_MEANINGS[h.name.toLowerCase()];
    return `<tr class="${ns.length ? 'hl' : on.length ? '' : dim ? 'dim' : ''}"><td>${badges(ns)}${esc(h.name)}:${meaning ? `<span class="meaning">${esc(meaning)}</span>` : ''}</td><td>${value}</td></tr>`;
  }).join('');
  return `<table class="hdrs mono">${rows}</table>`;
}

const exMarks = (mk, ex) => mk.filter(({ ref }) => (ref.tab || 'ex') === 'ex' && (!ref.method || ref.method === ex.method) && (!ref.url || ex.url.includes(ref.url)));

function exchangeHtml(ex, opt = {}) {
  const mk = exMarks(opt.mk || [], ex);
  const dim = !!opt.dim;
  const u = new URL(ex.url);
  const server = SERVER_ACTORS.has(ex.actor);
  const query = mk.filter(({ ref }) => ref.query);
  const reqLine = `<div class="line mono">${esc(ex.method)} ${esc(u.pathname)}${u.search && !query.length ? esc(u.search) : ''} HTTP/1.1</div>
      ${u.search && query.length ? paramsHtml(u.search.slice(1), query, 'query', dim) : ''}`;
  const reqBody = `${reqLine}${headersHtml(ex.requestHeaders, 'req', mk, dim)}${bodyHtml(ex.requestBody, 'req', mk, dim)}`;
  const reqPart = `<div class="msg"><h4>보낸 요청</h4>${reqBody}</div>`;
  const reqMarked = mk.some(({ ref }) => ref.side === 'req' || ref.query);
  const reqCollapsed = `<div class="msg"><details ${reqMarked ? 'open' : ''}><summary>보낸 요청: ${esc(ex.method)} ${esc(short(u.pathname + u.search, 70))}</summary>${reqBody}</details></div>`;
  const sc = Math.floor(ex.status / 100);
  const st = mk.filter(({ ref }) => ref.status).map((m) => m.n);
  const resPart = `<div class="msg"><h4>받은 응답</h4><div class="line mono ${st.length ? 'hl' : ''}">${badges(st)}HTTP/1.1 <span class="status s${sc}">${ex.status}</span> ${esc(REASONS[ex.status] || '')}${STATUS_MEANINGS[ex.status] ? `<span class="meaning inline">${esc(STATUS_MEANINGS[ex.status])}</span>` : ''}</div>
      ${headersHtml(ex.responseHeaders, 'res', mk, dim)}${bodyHtml(ex.responseBody, 'res', mk, dim)}</div>`;
  const resLater = `<div class="msg muted">응답은 ${esc(opt.laterStep || '')} 단계에서 봅니다. 그 사이에 서버 간 요청이 먼저 오갑니다.</div>`;
  return `<div class="ex ${server ? 's2s' : ''}">
    <div class="ex-head"><b>${esc(ACTORS[ex.actor] || ex.actor)}</b><span class="arrow">→</span><b>${esc(hostLabel(ex.url))}</b>
      ${server ? '<span class="tag-s2s">서버 간</span>' : ''}<span class="muted mono">${esc(u.origin)}</span></div>
    ${opt.part === 'response' ? reqCollapsed : reqPart}
    ${opt.part === 'request' ? resLater : resPart}
  </div>`;
}

function claimsHtml(claims, mk, dim) {
  const times = new Set(['exp', 'iat', 'nbf', 'auth_time']);
  return JSON.stringify(claims, null, 2).split('\n').map((line) => {
    const key = line.match(/^\s*"(\w+)":/)?.[1];
    const m = line.match(/^\s*"(\w+)": (\d{9,})/);
    const note = [CLAIM_MEANINGS[key], m && times.has(m[1]) ? fmtTime(Number(m[2])) : null].filter(Boolean).join(', ');
    const text = note ? `${line}   // ${note}` : line;
    const ns = key ? mk.filter(({ ref }) => asList(ref.claim).includes(key)).map((x) => x.n) : [];
    return `<span class="ln ${ns.length ? 'hl' : dim && key ? 'dim' : ''}">${esc(text)}${badges(ns)}</span>`;
  }).join('\n');
}

function jwtHtml(t, mk = [], dim = false) {
  const own = mk.filter(({ ref }) => ref.tab === 'jwt' && (!ref.label || ref.label === t.label));
  const names = { assertion: '포털이 서명한 JWT (assertion)', id_token: 'ID 토큰 (id_token)', access_token: '액세스 토큰 (access_token)' };
  // ID 토큰은 OIDC가 더한 것, 액세스 토큰은 OAuth 2.0이 정한 것
  const std = { id_token: 'oidc', access_token: 'oauth' }[t.label];
  const life = t.claims.exp && t.claims.iat ? `, 유효 시간 ${t.claims.exp - t.claims.iat}초` : '';
  // 클레임이 아니라 토큰 전체를 짚는 확인 항목은 제목에 번호를 단다
  const whole = own.filter(({ ref }) => !ref.claim).map((x) => x.n);
  return `<div class="jwt${std === 'oidc' ? ' oidc' : ''}"><h4>${badges(whole)}${esc(names[t.label] || t.label)} 풀어 보기<span class="note">${esc(life)}</span>${std ? ` ${stdTag(std)}` : ''}</h4>
    <div class="cols"><div><div class="part">헤더</div><pre class="mono">${claimsHtml(t.header, [], dim && own.length)}</pre></div>
    <div><div class="part">클레임</div><pre class="mono">${claimsHtml(t.claims, own, dim && own.length)}</pre></div></div>
    <details><summary>원본 문자열 (헤더.클레임.서명, Base64URL)</summary><pre class="body">${esc(t.raw)}</pre></details></div>`;
}

function jarHtml(cookies, prev, mk = [], dim = false) {
  const own = mk.filter(({ ref }) => ref.tab === 'jar');
  const rowMarked = own.some(({ ref }) => ref.cookie);
  const key = (c) => `${c.host}|${c.name}|${c.path}`;
  const before = new Map((prev || []).map((c) => [key(c), c]));
  const now = new Map(cookies.map((c) => [key(c), c]));
  const rows = [];
  for (const c of cookies) {
    const p = before.get(key(c));
    const chg = !prev ? '' : !p ? 'added' : p.value !== c.value ? 'changed' : '';
    rows.push([c, chg]);
  }
  if (prev) for (const c of prev) if (!now.has(key(c))) rows.push([c, 'removed']);
  rows.sort((a, b) => a[0].host.localeCompare(b[0].host));
  const label = { added: '새로 생김', changed: '값 바뀜', removed: '지워짐', '': '' };
  const body = rows.map(([c, chg]) => {
    const ns = own.filter(({ ref }) => ref.cookie === c.name).map((m) => m.n);
    const cls = [chg, ns.length ? 'hl' : dim && rowMarked ? 'dim' : ''].join(' ');
    return `<tr class="${cls}"><td>${badges(ns)}${esc(cookieHost(c.host))}</td>
      <td class="mono">${esc(c.name)}</td><td class="mono" title="${esc(c.value)}">${esc(short(c.value, 22))}</td><td class="mono">${esc(c.path)}</td>
      <td class="mono">${esc(c.attributes)}</td><td><span class="chg">${label[chg]}</span></td></tr>`;
  }).join('');
  const headNs = own.filter(({ ref }) => !ref.cookie).map((m) => m.n);
  return `<div class="jar"><h4>${badges(headNs)}브라우저 쿠키 (이 단계가 끝난 뒤)</h4>
    ${rows.length ? `<table><thead><tr><th>서비스</th><th>이름</th><th>값</th><th>Path</th><th>속성</th><th>변화</th></tr></thead><tbody>${body}</tbody></table>` : '<p class="muted">쿠키가 없습니다.</p>'}
    <p class="muted">쿠키는 호스트마다 따로 저장되고, Path가 맞는 요청에만 실립니다. 토큰은 쿠키에 없습니다.</p></div>`;
}

/* ---------- 단계마다 꼭 읽을 것 ---------- */
/*
 * 이 단계에서 볼 곳. 문장에는 값을 넣지 않고, at으로 근거가 되는 위치를 가리킨다. 위치마다 같은 번호가 붙는다.
 * at: { tab: 'ex'(기본) | 'jwt' | 'jar', side: 'req' | 'res', method, url,
 *       h: 헤더 이름, has: 헤더 값에 들어 있어야 할 글자, param: Location 쿼리나 폼 본문의 이름,
 *       query: 요청 주소의 쿼리 이름, body: 본문 전체, status: 상태 줄, label: 토큰 종류, claim, cookie }
 * cls: ok와 info는 그대로 보여 주고, bad(실제 값이 설명과 다름)만 따로 표시한다.
 */
function checks(id) {
  const d = S.data[id];
  const ex = d.exchanges[0];
  const out = [];
  const ok = (cond, text, at, badText) => out.push({ cls: cond ? 'ok' : 'bad', text: cond ? text : (badText || text), at: asList(at) });
  const info = (text, at) => out.push({ cls: 'info', text, at: asList(at) });
  const oidcItem = () => { out[out.length - 1].std = 'oidc'; }; // 바로 앞 항목이 OIDC가 더한 규칙임을 표시
  const startEx = S.data.start?.exchanges[0];
  const startNonce = startEx ? param(locOf(startEx), 'nonce') : null;
  const oidcLoc = locOf(S.data.oidcStart?.exchanges[0]) || '';
  switch (id) {
    case 'login': {
      const [form, post] = d.exchanges;
      const before = cookieValue(setCookie(form, 'JSESSIONID'), 'JSESSIONID');
      const after = cookieValue(setCookie(post, 'JSESSIONID'), 'JSESSIONID');
      if (before) info('로그인 화면을 열 때 CSRF 토큰을 보관하려고 세션이 먼저 생깁니다.', { side: 'res', method: 'GET', url: '/login', h: 'Set-Cookie', has: 'JSESSIONID' });
      info('사번, 비밀번호와 CSRF 토큰을 보냅니다.', { side: 'req', method: 'POST', param: ['username', 'password', '_csrf'] });
      if (before && after) ok(before !== after, '로그인하면 그 세션 ID를 새 값으로 바꿉니다. (세션 고정 방지)', { side: 'res', method: 'POST', h: 'Set-Cookie', has: 'JSESSIONID' });
      break;
    }
    case 'start': {
      const nonce = param(locOf(ex), 'nonce');
      const cookie = cookieValue(setCookie(ex, 'SSO_NONCE'), 'SSO_NONCE');
      info('company 값으로 미리 등록된 포털 주소를 찾아 그곳으로만 보냅니다.', [{ side: 'req', query: 'company' }, { h: 'Location' }]);
      ok(nonce && nonce === cookie, '포털로 가는 주소와 쿠키에 같은 nonce가 들어갑니다.',
        [{ h: 'Location', param: 'nonce' }, { side: 'res', h: 'Set-Cookie', has: 'SSO_NONCE' }], 'nonce가 쿠키와 주소에 같이 들어 있지 않습니다.');
      info('이 쿠키는 진입 주소를 열 때만 실리고, 스크립트로 읽을 수 없습니다.', { side: 'res', h: 'Set-Cookie', has: 'SSO_NONCE' });
      break;
    }
    case 'issue': {
      const cookie = reqHeader(ex, 'Cookie') || '';
      ok(param(ex.url, 'nonce') === startNonce, '주소에 nonce가 실려 있습니다.', { query: 'nonce' });
      ok(cookie.includes('JSESSIONID') && !cookie.includes('SSO_NONCE'), '포털은 세션 쿠키로 사용자를 알아봅니다. SSO_NONCE 쿠키는 가지 않습니다.', { side: 'req', h: 'Cookie' });
      break;
    }
    case 'assertion': {
      const s = d.exchanges.find((e) => e.url.endsWith('/sso/assertion'));
      const t = tokenOf('assertion', 'assertion');
      if (t) {
        // books-sso가 확인하는 순서대로: iss와 서명 → aud → exp → jti 재사용 → nonce 보관
        info('iss로 회사를 찾고, 그 회사 공개키로만 서명을 확인합니다.', { tab: 'jwt', claim: 'iss' });
        info('aud가 books-sso의 이 주소여야 합니다.', { tab: 'jwt', claim: 'aud' });
        // books-sso는 iat를 보지 않고, 받은 시각 기준으로 exp가 60초(시계 오차 10초 허용) 안인지만 본다
        const received = timeOf(s);
        ok(!received || t.claims.exp * 1000 - received <= 70_000, 'exp는 JWT를 받은 시각부터 60초 이내여야 합니다. 서버 간 시계 오차는 10초까지 허용합니다.', { tab: 'jwt', claim: 'exp' });
        info('jti가 이미 쓴 값이면 거절합니다. 포털은 JWT마다 새 값을 넣습니다.', { tab: 'jwt', claim: 'jti' });
        ok(t.claims.nonce === startNonce, 'nonce는 3~4단계에서 만든 값과 같습니다. 9~10단계에서 쿠키와 맞춰 보려고 보관합니다.', { tab: 'jwt', claim: 'nonce' });
      }
      if (s) {
        const entry = (() => { try { return JSON.parse(s.responseBody).entry_url; } catch { return null; } })();
        ok(s.status === 200 && entry, '검증을 통과하면 1회용 진입 주소를 돌려받습니다.', { side: 'res', body: true }, 'books-sso가 JWT를 거절했습니다.');
      }
      break;
    }
    case 'toEntry': {
      const loc = locOf(ex) || '';
      if (ex.status === 302) {
        ok(!loc.includes('eyJ'), 'JWT는 주소창에도, 브라우저 기록에도 남지 않습니다.', { h: 'Location' });
        ok(loc.includes('/sso/enter?ticket='), '주소에는 ticket 하나만 붙고, 한 번만 쓸 수 있습니다.', { h: 'Location', param: 'ticket' });
      }
      break;
    }
    case 'enter': {
      const cookie = reqHeader(ex, 'Cookie') || '';
      info('ticket을 쓴 것으로 처리하고, 6~7단계에서 보관한 JWT 내용을 꺼냅니다.', { query: 'ticket' });
      ok(cookie.includes('SSO_NONCE='), '보내온 SSO_NONCE 쿠키를 JWT의 nonce와 비교합니다.', { side: 'req', h: 'Cookie' });
      ok((setCookie(ex, 'SSO_NONCE') || '').includes('Max-Age=0'), 'SSO_NONCE는 결과와 상관없이 바로 지워 다시 쓸 수 없습니다.', { side: 'res', h: 'Set-Cookie', has: 'SSO_NONCE' });
      if (ex.status === 302) ok(!!setCookie(ex, 'JSESSIONID'), '같으면 books-sso 로그인 세션을 만듭니다.', { side: 'res', h: 'Set-Cookie', has: 'JSESSIONID' });
      break;
    }
    case 'oidcStart': {
      const loc = locOf(ex) || '';
      // 각 값의 뜻은 사용자 시점 아래의 주소 풀이 표에 있으므로, 여기서는 근거 위치만 짚는다
      ok(param(loc, 'code_challenge_method') === 'S256', 'state, nonce, code_challenge를 주소에 실어 books-sso로 보냅니다. 각 값의 뜻은 위 표에 있습니다.',
        { h: 'Location', param: ['state', 'nonce', 'code_challenge', 'code_challenge_method'] });
      if (setCookie(ex, 'JSESSIONID')) info('state와 code_verifier는 books-service 세션에 보관합니다. 그래서 여기서 세션이 생깁니다.', { side: 'res', h: 'Set-Cookie', has: 'JSESSIONID' });
      break;
    }
    case 'authorize': {
      const loc = locOf(ex) || '';
      ok(!!param(loc, 'code'), '로그인 화면 없이 code를 돌려줍니다.', { h: 'Location', param: 'code' });
      ok(param(loc, 'state') === param(oidcLoc, 'state'), 'state는 보낸 값 그대로 돌아옵니다.', { h: 'Location', param: 'state' });
      break;
    }
    case 'callback': {
      info('주소에 code와 state가 실려 있습니다.', { query: ['code', 'state'] });
      ok((reqHeader(ex, 'Cookie') || '').includes('JSESSIONID'), '세션 쿠키도 함께 갑니다. 이 세션에 state와 code_verifier가 있습니다.', { side: 'req', h: 'Cookie' });
      break;
    }
    case 'token': {
      const tok = d.exchanges.find((e) => e.url.includes('/oauth2/token'));
      if (tok) {
        ok((reqHeader(tok, 'Authorization') || '').startsWith('Basic '), '등록된 클라이언트임을 Basic 인증으로 밝힙니다.', { h: 'Authorization' });
        ok((tok.requestBody || '').includes('code_verifier='), 'code와 code_verifier를 함께 보냅니다.', { side: 'req', param: ['code', 'code_verifier'] });
      }
      const idt = tokenOf('token', 'id_token');
      if (idt) {
        info('토큰 응답에는 액세스 토큰(OAuth 2.0, 무엇을 할 수 있나)과 ID 토큰(OIDC, 누구인가)이 함께 옵니다. books-service는 로그인에 ID 토큰만 씁니다.', { tab: 'jwt', label: 'id_token' });
        oidcItem();
        info('books-service는 ID 토큰의 서명과 iss, aud, exp를 OIDC 규칙대로 확인한 뒤에만 로그인시킵니다.', { tab: 'jwt', label: 'id_token', claim: ['iss', 'aud', 'exp'] });
        oidcItem();
        ok(idt.claims.nonce === param(oidcLoc, 'nonce'), 'ID 토큰의 nonce가 11~12단계 값과 같습니다.', { tab: 'jwt', label: 'id_token', claim: 'nonce' });
        oidcItem();
        info(`ID 토큰의 sub에는 사번 대신 books-sso가 회사와 사번 쌍마다 만든 계정 ID가 들어갑니다. 그래서 다른 회사에 같은 사번(${S.run.employee.id})이 있어도 다른 계정이 됩니다.`, { tab: 'jwt', label: 'id_token', claim: 'sub' });
      }
      break;
    }
    case 'session': {
      const before = cookieValue(reqHeader(ex, 'Cookie'), 'JSESSIONID');
      const after = cookieValue(setCookie(ex, 'JSESSIONID'), 'JSESSIONID');
      if (after) ok(before !== after, '세션 ID를 새로 줍니다. (세션 고정 방지)', { side: 'res', h: 'Set-Cookie' });
      ok(!(d.cookies || []).some((c) => c.value.startsWith('eyJ')), '쿠키에 토큰은 없습니다.', { tab: 'jar' });
      break;
    }
    case 'home': {
      if (ex.status === 302) info('동의 기록이 없는 사용자라 약관 동의로 보냅니다.', { h: 'Location' });
      else ok(ex.status === 200, '이미 동의한 사용자라 바로 열립니다.', { status: true });
      break;
    }
    case 'consent': {
      const post = d.exchanges.find((e) => e.method === 'POST');
      if (post) ok(post.status === 302, '필수 약관에 동의하면 전자책 서비스가 회원으로 저장하고, 전자책 서비스 첫 화면("내 서재")으로 보냅니다.', [{ method: 'POST', side: 'req', param: 'terms' }, { method: 'POST', status: true }]);
      else info('동의 화면을 받았습니다. 필수 약관에만 동의하고 계속합니다.', { method: 'GET', status: true });
      break;
    }
  }
  let n = 0;
  out.forEach((c) => { if (c.at.length) c.n = ++n; });
  return out;
}

const markList = (items) => items.flatMap((c) => (c.n ? c.at.map((ref) => ({ n: c.n, ref })) : []));

/* ---------- 공격 ---------- */
function verdict(def, view) {
  const r = view.result;
  const body = parseJson(r.responseBody);
  let ok, where;
  if (def.expect) {
    // books-sso는 JWT 검증 실패를 OAuth 2.0 오류 형식(RFC 6749 5.2)으로 돌려준다
    const reason = body?.error_description;
    ok = r.status === 400 && reason != null;
    where = reason === def.expect ? `<b>${esc(CHECK_NAMES[reason] || reason)}</b>에서 거절했습니다.`
      : `${esc(CHECK_NAMES[reason] || reason)}에서 거절했습니다. 예상한 ${esc(CHECK_NAMES[def.expect])}보다 먼저 걸렸습니다.`;
  } else {
    // 브라우저가 여는 주소의 거절은 Problem Details 형식(RFC 9457)이다
    ok = r.status === def.status;
    where = `<b>${esc(def.check)}</b>에서 거절했습니다.`;
  }
  if (!ok) return `<div class="banner bad"><b>공격이 막히지 않았습니다.</b> 예상과 다른 응답입니다 (HTTP ${r.status}).</div>`;
  return `<div class="banner blocked"><div class="blocked-head"><span class="blocked-tag">거절됨, 공격 실패</span>${where}</div>${responseText(r)}</div>`;
}

/* 서버가 돌려준 응답을 상태 줄, 형식, 본문(JSON은 들여쓰기) 그대로 보여 준다 */
function responseText(ex) {
  const type = resHeaders(ex, 'Content-Type')[0] || '';
  const json = parseJson(ex.responseBody);
  const body = json ? JSON.stringify(json, null, 2) : (ex.responseBody || '');
  return `<pre class="resp-text mono">HTTP/1.1 ${ex.status} ${REASONS[ex.status] || ''}\n${type ? `Content-Type: ${esc(type)}\n` : ''}\n${esc(body)}</pre>`;
}

function parseJson(text) {
  try { return JSON.parse(text); } catch { return null; }
}

/* 거절 응답에서 사람이 읽을 문구. Problem Details는 detail, OAuth 오류는 error_description에 있다 */
function refusalText(text) {
  const json = parseJson(text);
  return json ? (json.detail || json.error_description || json.error || text) : text;
}

/* 공격 JWT가 포털이 보낸 JWT와 어디가 다른지. jti와 시각은 매번 새로 넣으므로 만료 공격이 아니면 빼고 본다 */
function changedHtml(r) {
  const sent = (r.tokens || [])[0];
  const original = tokenOf('assertion', 'assertion');
  if (!sent || !original) return '';
  const skip = new Set(['jti', 'iat']);
  const diffs = [];
  for (const k of new Set([...Object.keys(original.header), ...Object.keys(sent.header)])) {
    if (JSON.stringify(original.header[k]) !== JSON.stringify(sent.header[k])) diffs.push(`헤더 <code>${esc(k)}</code>: ${esc(original.header[k] ?? '없음')} → <code>${esc(sent.header[k] ?? '없음')}</code>`);
  }
  for (const k of Object.keys(sent.claims)) {
    if (skip.has(k) || JSON.stringify(original.claims[k]) === JSON.stringify(sent.claims[k])) continue;
    if (k === 'exp' && sent.claims.exp - original.claims.exp < 120 && sent.claims.exp > Date.now() / 1000) continue;
    const v = k === 'exp' ? `${fmtTime(sent.claims.exp)} (이미 지남)` : sent.claims[k];
    diffs.push(`<code>${esc(k)}</code> → <code>${esc(v)}</code>`);
  }
  if (r.tokens[0].raw === original.raw) diffs.push('포털이 보낸 JWT와 글자 하나까지 같습니다 (jti도 같음)');
  if (!sent.raw.split('.')[2]) diffs.push('서명 부분이 비어 있습니다');
  return diffs.length ? `<p class="changed">보낸 JWT에서 바꾼 것: ${diffs.join(', ')}</p>` : '';
}

function attacksHtml(id) {
  const box = ATTACKS[id];
  if (!box || S.failed) return '';
  if (id === 'enter' && !S.data.enter?.exchanges.some((e) => e.status === 302)) return '';
  const tried = box.list.filter((def) => S.attacks[def.kind]?.view).length;
  const items = box.list.map((def) => {
    const st = S.attacks[def.kind] || {};
    let result = '';
    if (st.error) result = `<div class="banner bad">${esc(st.error)}</div>`;
    if (st.view) {
      const r = st.view.result;
      const detail = [...st.view.preparation.map((e) => exchangeHtml(e)), exchangeHtml(r),
        ...(r.tokens || []).map((t) => jwtHtml(t))].join('');
      const count = st.view.preparation.length ? `공격자가 준비한 요청 ${st.view.preparation.length}개와 공격 요청과 응답` : '보낸 요청, 응답, JWT';
      result = `<div class="verdict">${verdict(def, st.view)}${changedHtml(r)}<details class="raw"><summary>참고: ${count}</summary>${detail}</details></div>`;
    }
    return `<div class="attack"><div class="attack-row"><div class="what"><b>${gloss(def.title)}</b><span>${gloss(def.what)}</span><span class="harm">통과하면: ${gloss(def.harm)}</span></div>
      <button type="button" class="btn${st.view ? '' : ' tonal'}" data-attack="${def.kind}" ${st.busy ? 'disabled' : ''}>${st.busy ? '보내는 중…' : st.view ? '다시 보내기' : '보내 보기'}</button></div>${result}</div>`;
  }).join('');
  return `<details class="practice" ${S.practiceOpen ? 'open' : ''}><summary><span class="eyebrow">선택 실습</span>
      <b>이 단계에서 공격해 보기</b><span class="count">${tried} / ${box.list.length} 시도</span></summary>
    <p>${gloss(box.intro)}</p>${items}</details>`;
}

/* ---------- 사용자 시점 ---------- */
/*
 * 단계마다 사용자가 실제로 보고 하는 일을 브라우저 모양으로 보여 준다. 화면은 그 단계에서 실제로 받은 HTML이고,
 * 스크립트와 이동을 막은 iframe에 그린다. mark는 사용자가 다음에 누를 곳에 테두리를 그린다.
 */
const SCENES = {
  login: { actArmed: '포털 로그인 화면에 사번과 비밀번호를 넣었습니다. 아래 "로그인"을 누르면 이 화면의 로그인 버튼을 누른 것처럼 실제 로그인 요청을 보냅니다.',
    act: '로그인되어 포털 첫 화면이 보입니다. 아래 "전자책 바로가기"를 누르면 이 화면의 같은 버튼을 누른 것처럼 다음 요청을 보냅니다.',
    markArmed: 'form button[type="submit"]', mark: 'a[href*="/sso/start"]' },
  start: { act: '"전자책 바로가기"를 눌렀습니다. 이 버튼은 포털 안의 페이지가 아니라, 회사가 전자책 서비스와 계약할 때 받아 둔 books-sso 주소로 연결됩니다.',
    show: 'login', mark: 'a[href*="/sso/start"]' },
  issue: { act: '사용자는 아무것도 누르지 않습니다. 브라우저가 응답을 따라 포털로 자동 이동합니다.' },
  assertion: { act: '사용자 화면은 그대로이고, 브라우저는 포털의 응답을 기다립니다. 그사이 포털 서버가 books-sso와 직접 주고받습니다.' },
  toEntry: { act: '포털이 응답하자 브라우저가 진입 주소로 자동 이동합니다.' },
  enter: { act: 'books-sso가 확인을 마치고 브라우저를 전자책 서비스로 보냅니다. 사용자에게는 화면이 잠깐 넘어가는 것으로만 보입니다.' },
  oidcStart: { act: '자동 이동이 이어집니다. 전자책 서비스는 사용자를 books-sso로 보내 누구인지 묻습니다.' },
  authorize: { act: '자동 이동이 이어집니다. books-sso에 이미 로그인되어 있어 로그인 화면이 나오지 않습니다.' },
  callback: { act: '브라우저가 인가 코드를 들고 전자책 서비스로 자동 이동합니다.' },
  token: { act: '사용자 화면은 그대로이고, 브라우저는 전자책 서비스의 응답을 기다립니다. 그사이 전자책 서비스 서버가 books-sso에서 토큰을 받습니다.' },
  session: { act: '응답이 오면 브라우저가 전자책 서비스 첫 화면으로 이동합니다.' },
  home: { act: '전자책 서비스의 "내 서재"가 보입니다. "전자책 바로가기"를 누른 뒤로 사용자가 따로 한 일은 없습니다.',
    actRedirect: '동의 기록이 없어 "내 서재" 대신 약관 동의 화면으로 넘어갑니다. 바로가기를 누른 뒤로 사용자가 따로 한 일은 없습니다.' },
  consent: { actArmed: '약관 동의 화면이 보입니다. 아래 "동의하고 시작하기"를 누르면 필수 약관에 체크하고 이 화면의 같은 버튼을 누른 것처럼 동의를 보냅니다.',
    act: '필수 약관에 동의해 "내 서재"가 보입니다. 바로가기를 누른 뒤로 사용자가 한 일은 이 동의뿐입니다.',
    markArmed: 'button[type="submit"]' },
};

const isHtml = (ex) => ex && ex.status === 200 && (resHeaders(ex, 'Content-Type')[0] || '').includes('text/html') && ex.responseBody;

/* 단계에서 사용자 브라우저의 주소창과 화면 */
function sceneView(id) {
  const step = STEPS[INDEX[id]];
  const scene = SCENES[id] || {};
  const browserEx = (sid) => (S.data[sid]?.exchanges || []).filter((e) => e.actor === 'browser');
  const shown = browserEx(scene.show || id);
  const last = shown[shown.length - 1];
  if (step.s2s) {
    const req = browserEx(STEPS[INDEX[id] - 1].id)[0];
    return { url: req?.url, wait: true };
  }
  if (step.part === 'request') return { url: last?.url, wait: true };
  // "로그인"을 누르기 전에는 사번과 비밀번호를 넣은 로그인 화면을, 누른 뒤에는 로그인한 포털 첫 화면을 보여 준다
  if (id === 'login' && S.armed) {
    const form = shown.find((e) => isHtml(e) && /\/login$/.test(new URL(e.url).pathname));
    const sent = new URLSearchParams(shown.find((e) => e.method === 'POST')?.requestBody || '');
    if (!form) return {};
    const doc = new DOMParser().parseFromString(form.responseBody, 'text/html');
    for (const name of ['username', 'password']) doc.querySelector(`input[name="${name}"]`)?.setAttribute('value', sent.get(name) || '');
    doc.querySelector('[autofocus]')?.removeAttribute('autofocus');
    return { url: form.url, html: '<!DOCTYPE html>' + doc.documentElement.outerHTML, mark: scene.markArmed, armed: true };
  }
  if (scene.show) {
    const page = shown.filter(isHtml).pop();
    return { url: page?.url, html: page?.responseBody, opened: browserEx(id)[0]?.url, mark: scene.mark };
  }
  // 동의를 보내기 전에는 동의 화면을, 보낸 뒤에는 동의를 마치고 보이는 "내 서재"를 보여 준다
  if (id === 'consent') {
    const page = shown.filter(isHtml).pop();
    const before = !shown.some((e) => e.method === 'POST');
    return { url: page?.url, html: page?.responseBody, mark: before ? scene.markArmed : null, armed: before };
  }
  if (!last) return {};
  if (last.status >= 400) return { url: last.url, text: refusalText(last.responseBody), failed: true };
  if (isHtml(last)) return { url: last.url, html: last.responseBody, mark: scene.mark };
  const loc = locOf(last);
  return { url: last.url, redirect: loc ? new URL(loc, last.url).href : null };
}

/* 표시된 곳이 링크면 그 주소. 브라우저가 링크에 마우스를 올릴 때 아래에 보여 주는 주소와 같다 */
function linkTarget(v) {
  if (v.opened) return v.opened;
  if (!v.html || !v.mark) return null;
  const a = new DOMParser().parseFromString(v.html, 'text/html').querySelector(v.mark);
  return a?.getAttribute('href') && a.tagName === 'A' ? new URL(a.getAttribute('href'), v.url).href : null;
}

/*
 * 미리보기는 실제 서비스 화면이라 링크와 버튼이 살아 있다. 미리보기는 지난 장면을 보여 주는 그림이고 진행은 아래
 * "다음" 버튼으로만 하므로, 미리보기 안의 클릭과 양식 제출은 모두 막는다.
 */
function wireScenes() {
  $('#main').querySelectorAll('iframe.shot[data-scene]').forEach((frame) => {
    const id = frame.dataset.scene;
    const wire = () => {
      const doc = frame.contentDocument;
      if (!doc || doc.__wired) return;
      doc.__wired = true;
      const block = (e) => { e.preventDefault(); e.stopPropagation(); };
      for (const type of ['click', 'submit', 'mousedown', 'keydown']) doc.addEventListener(type, block, true);
      const mark = frame.dataset.mark;
      // 아래 버튼이 미리보기 속 버튼을 누르는 것과 같은 일을 할 때는, 그 버튼과 같은 색으로 칠한다
      const press = $('#main [data-nav="next"][data-press]');
      const pressed = mark && press && doc.querySelector(mark);
      if (pressed) {
        const color = frame.contentWindow.getComputedStyle(pressed).backgroundColor;
        if (color && !/rgba\(.*, 0\)$|transparent/.test(color)) { press.style.background = color; press.style.borderColor = color; }
      }
      // 표시된 곳이 미리보기 아래로 잘리면, 그곳이 아래쪽에 보일 만큼만 스크롤한다
      // scrollIntoView는 iframe을 감싼 상자까지 스크롤하므로, iframe 문서의 스크롤 위치만 직접 옮긴다
      const target = mark && doc.querySelector(mark);
      if (target && doc.scrollingElement) {
        const bottom = target.getBoundingClientRect().bottom + doc.scrollingElement.scrollTop;
        doc.scrollingElement.scrollTop = Math.max(0, bottom - frame.clientHeight * 0.8);
      }
    };
    frame.addEventListener('load', wire);
    if (frame.contentDocument?.readyState === 'complete') wire();
  });
}

/*
 * 미리보기는 사용자가 실제로 보는 모습 그대로 두고, 긴 주소는 그 아래에 따로 풀어 보인다.
 * 사용자에게는 주소창이 잠깐 바뀌는 것으로만 보이는 값이다.
 */
function urlPartsHtml(url, title) {
  if (!url) return '';
  const u = new URL(url);
  const params = [...u.searchParams];
  if (!params.length) return '';
  // books-sso의 /oauth2/ 아래 주소와 그 응답을 받는 books-service 주소는 표준 OAuth 2.0과 OIDC 흐름이다
  const oauthPath = u.pathname.startsWith('/oauth2/') || u.pathname.startsWith('/login/oauth2/');
  // 같은 nonce라도 OIDC 인가 요청의 nonce는 쿠키가 아니라 ID 토큰과 맞춰 보는 값이다
  const meaning = (k) => (k === 'nonce' && oauthPath ? 'ID 토큰에 그대로 돌아와야 하는 1회용 값' : PARAM_MEANINGS[k] || '');
  const rows = params.map(([k, val]) => {
    const src = paramSource(k, oauthPath, val);
    const m = k === 'scope' && src === 'oidc' ? '원하는 정보 범위. openid가 있어야 OIDC 로그인이 된다 (scope 자체는 OAuth 2.0)' : meaning(k);
    return `<tr class="${src === 'oidc' ? 'oidc' : ''}"><th class="mono">${esc(k)}</th><td class="mono">${esc(val)}</td><td>${esc(m)}</td><td class="src">${stdTag(src)}</td></tr>`;
  }).join('');
  const kind = !oauthPath ? '이 예제가 정한 파라미터'
    : u.pathname.endsWith('/authorize') ? 'OIDC 인가 요청, OAuth 2.0 파라미터에 OIDC가 더한 값은 색으로 표시'
      : 'OAuth 2.0 인가 응답, 표준이 정한 파라미터';
  return `<details class="url-parts" open><summary>${esc(title)} <span class="muted">(${esc(kind)})</span></summary>
    <p class="muted url-line">GET ${esc(u.host + u.pathname)}, 파라미터 ${params.length}개</p>
    <table>${rows}</table><p class="muted">사용자에게는 주소창이 잠깐 바뀌는 것으로만 보이는 값입니다.</p></details>`;
}

/* 앞 단계 미리보기에서 이미 풀어 보인 주소인지. 같은 표를 단계마다 되풀이하지 않는다 */
function shownBefore(id, url) {
  const i = INDEX[id];
  if (STEPS[i].s2s) return true;
  const prev = i > 0 && S.data[STEPS[i - 1].id] ? sceneView(STEPS[i - 1].id) : null;
  return !!prev && prev.redirect === url;
}

function sceneHtml(id) {
  const scene = SCENES[id];
  if (!scene || !S.data[id]) return '';
  const v = sceneView(id);
  const redirected = id === 'home' && v.redirect;
  const act = v.failed ? '서버가 요청을 거절해, 사용자 브라우저에는 아래 거절 문구만 보이고 흐름이 멈춥니다. 실제 사용자도 이 화면을 보게 됩니다.'
    : redirected ? scene.actRedirect : v.armed ? scene.actArmed : scene.act;
  let view;
  if (v.html) {
    // 스크립트는 막고(allow-scripts 없음) 같은 출처만 허용해, 이 화면이 iframe 안의 클릭을 받아 막을 수 있게 한다
    const cursor = '<style>* { cursor: default !important; }</style>';
    view = `<div class="shot-wrap"><iframe class="shot" sandbox="allow-same-origin" tabindex="-1" title="사용자 브라우저에 보이는 화면" data-scene="${id}" data-mark="${esc(v.mark || '')}" srcdoc="${esc(v.html + cursor)}"></iframe></div>
      ${linkTarget(v) ? `<div class="status-bar"><span>${v.opened ? '누른 버튼이 연 주소' : '누르면 이동할 주소'}</span><code>${esc(linkTarget(v))}</code></div>` : ''}`;
  } else if (v.failed) {
    view = `<div class="blank bad">${esc(v.text || '요청이 거절되었습니다.')}</div>`;
  } else if (v.wait) {
    view = '<div class="blank"><span class="spin" aria-hidden="true"></span>응답을 기다리는 중입니다. 화면은 바뀌지 않습니다.</div>';
  } else if (v.redirect) {
    view = `<div class="blank">화면 없이 바로 다음 주소로 넘어갑니다.<br><span class="mono">→ ${esc(v.redirect)}</span></div>`;
  } else view = '';
  return `<section class="scene${STEPS[INDEX[id]].user ? ' user' : ''}" aria-label="사용자 시점">
    <div class="scene-act"><span class="who">${STEPS[INDEX[id]].user ? '사용자가 하는 일' : '사용자에게 보이는 것'}</span>${gloss(act)}</div>
    <div class="bwin"><div class="bar"><span class="dots"><i></i><i></i><i></i></span><span class="addr mono">${esc(v.url || '')}</span></div>${view}</div>
    ${urlPartsHtml(v.redirect || (v.wait && !shownBefore(id, v.url) ? v.url : null), v.redirect ? '넘어갈 주소 풀어 보기' : '지금 주소 풀어 보기')}
  </section>`;
}

/* ---------- 그리기: 단계 화면 ---------- */
function navHtml() {
  const prev = loadedBefore(S.cur);
  const j = loadedAfter(S.cur);
  const id = STEPS[S.cur].id;
  let label = null;
  let hint = '';
  // 사용자가 화면의 버튼을 누르는 단계에서는, 아래 버튼 이름을 미리보기 속 그 버튼과 똑같이 한다
  let press = false;
  const nextId = j !== -1 ? STEPS[j].id : pendingStep();
  if (S.armed) { label = '로그인'; press = true; hint = '사번과 비밀번호를 포털에 보냅니다'; }
  else if (id === 'consent' && j === -1 && S.next?.method === 'POST' && S.state === 'continue' && !S.lost) { label = '동의하고 시작하기'; press = true; hint = '필수 약관 동의를 전자책 서비스에 보냅니다'; }
  else if (nextId === 'start' && (j !== -1 || (S.state === 'continue' && !S.lost))) { label = '전자책 바로가기'; press = true; hint = j === -1 ? `${hostLabel(S.next.url)}에 실제 요청을 보냅니다` : ''; }
  else if (j !== -1) label = `다음: ${STEPS[j].title}`;
  else if (S.state === 'continue' && !S.lost) {
    label = `다음: ${nextId ? STEPS[INDEX[nextId]].title : '다음 요청'}`; hint = `${hostLabel(S.next.url)}에 실제 요청을 보냅니다`;
  }
  return `<div class="nav">
    ${label ? `<button type="button" class="btn primary" data-nav="next" ${press ? 'data-press' : ''} ${S.busy ? 'disabled' : ''}>${S.busy ? '요청 보내는 중…' : esc(label) + (press ? '' : ' →')}</button>` : ''}
    <button type="button" class="btn" data-nav="back" ${prev === -1 || S.busy || S.armed ? 'disabled' : ''}>← 이전</button>
    <button type="button" class="btn ref-open-btn" data-ref-open>근거 데이터</button>
    ${hint && !S.busy ? `<span class="hint">${esc(hint)}</span>` : ''}</div>`;
}

function routeHtml(step) {
  const [from, to] = routeText(step).split(' → ');
  return `<div class="route"><span class="node">${esc(from)}</span><span class="arrow">→</span><span class="node">${esc(to)}</span>
    ${step.s2s ? '<span class="tag-s2s">서버 간, 브라우저에 안 보임</span>' : ''}</div>`;
}

/* "state: 설명 (용어)"처럼 쓴 문장에서 앞의 이름은 굵게, 끝의 괄호 용어는 작은 꼬리표로 보여 준다 */
function pointHtml(text) {
  const m = text.match(/^(?:([\w_]+): )?(.*?)(?: \(([^)]+)\))?$/);
  return `${m[1] ? `<b class="term">${gloss(m[1])}</b> ` : ''}${gloss(m[2])}${m[3] ? ` <span class="tag">${gloss(m[3])}</span>` : ''}`;
}

/* ---------- 거절 이유와 남은 시간 ---------- */
/*
 * 진입 주소(ticket)와 SSO_NONCE 쿠키의 유효 시간. books-sso의 books-sso.entry 설정과 같아야 한다.
 * 실제 브라우저는 1초도 안 걸려 지나가므로 실제 서비스는 60초, 5분처럼 짧게 두지만, 시연은 단계마다 멈춰 설명을 읽으므로 길게 둔다
 */
const TICKET_SEC = 600;
const NONCE_SEC = 900;
const mmss = (sec) => `${Math.floor(sec / 60)}분 ${String(sec % 60).padStart(2, '0')}초`;
const timeOf = (ex) => (ex?.receivedAt ? new Date(ex.receivedAt).getTime() : null);
const ticketIssuedAt = () => timeOf(S.data.assertion?.exchanges.find((e) => e.url.endsWith('/sso/assertion')));

/* 단계에서 보여 줄 항목. 거절되어 멈춘 단계면 확인 항목 대신 거절 이유를 보여 준다 */
function stepItems() {
  const id = STEPS[S.cur].id;
  return S.failed === id ? failureItems(id) : checks(id);
}

function failureItems(id) {
  const d = S.data[id];
  const ex = d.exchanges[d.exchanges.length - 1];
  const at = timeOf(ex);
  const secs = (from) => (from && at ? Math.round((at - from) / 1000) : null);
  const out = [];
  const add = (text, refs = []) => out.push({ cls: out.length ? 'info' : 'fail', text, at: refs });
  add(`서버 응답: ${ex.status} "${short((refusalText(ex.responseBody) || '').trim(), 60)}"`, [{ side: 'res', status: true }, { side: 'res', body: true }]);
  if (id === 'enter' && ex.status === 400) {
    const s = secs(ticketIssuedAt());
    if (s != null && s > TICKET_SEC) {
      add(`진입 주소는 발급 후 ${TICKET_SEC / 60}분 안에만 열 수 있습니다. 이번에는 ${mmss(s)} 뒤에 열어 만료됐습니다.`);
      add('실제 브라우저는 포털 응답을 받자마자 열어 1초도 걸리지 않습니다. 시연에서 단계 사이에 머문 시간 때문에 생긴 일입니다.');
    } else {
      add('이미 한 번 쓴 진입 주소입니다. 진입 주소는 한 번만 쓸 수 있습니다.');
    }
  } else if (id === 'enter' && ex.status === 403) {
    const s = secs(timeOf(S.data.start?.exchanges[0]));
    if (s != null && s > NONCE_SEC) add(`SSO_NONCE 쿠키는 ${NONCE_SEC / 60}분 동안만 남습니다. 3~4단계에서 받고 ${mmss(s)}가 지나 쿠키가 사라졌습니다.`);
    else add('이 브라우저의 SSO_NONCE 쿠키가 JWT에 담긴 nonce와 다릅니다.', [{ side: 'req', h: 'Cookie' }]);
  } else {
    add('응답 본문에 서버가 밝힌 거절 이유가 있습니다.');
  }
  let n = 0;
  out.forEach((c) => { if (c.at.length) c.n = ++n; });
  return out;
}

/* 진입 주소를 받은 뒤 열기 전까지(6~8단계) 남은 시간을 보여 준다 */
function timerHtml(step) {
  if (!['assertion', 'toEntry'].includes(step.id) || S.data.enter || S.state !== 'continue' || !ticketIssuedAt()) return '';
  return '<p class="timer" id="timer"></p>';
}

let timerId = null;
function startTimer() {
  clearInterval(timerId);
  const el = $('#timer');
  if (!el) return;
  const tick = () => {
    const left = TICKET_SEC - Math.floor((Date.now() - ticketIssuedAt()) / 1000);
    el.classList.toggle('over', left <= 0);
    el.innerHTML = left > 0
      ? `<b>진입 주소 남은 시간 ${mmss(left)}</b>. 9~10단계(브라우저가 진입 주소 열기)까지 가야 합니다.
        <span class="timer-note">실제 서비스는 60초 정도로 짧게 두어 새어 나간 주소가 쓰일 틈을 줄입니다.<br>이 시연은 설명을 읽을 수 있게 ${TICKET_SEC / 60}분으로 늘려 두었습니다.</span>`
      : '진입 주소가 만료됐습니다. 이대로 9~10단계로 가면 거절되는 것을 볼 수 있습니다.';
    if (left <= 0) clearInterval(timerId);
  };
  tick();
  timerId = setInterval(tick, 1000);
}

function renderStep() {
  glossUsed = new Set();
  const step = STEPS[S.cur];
  const groupOf = (i) => { for (let k = i; k >= 0; k--) if (STEPS[k].group) return STEPS[k].group; return ''; };
  const finished = S.state === 'finished' && loadedAfter(S.cur) === -1;
  const failedHere = S.failed === step.id;
  const items = stepItems();
  // 정상 흐름에서는 늘 맞으므로 표시하지 않고, 실제 값이 예상과 다를 때만 알린다
  const pill = { bad: '<span class="pill bad" title="실제로 오간 값이 이 설명과 다릅니다">✕ 예상과 다름</span>' };
  const checkItems = items.map((c) => (c.n
    ? `<li class="${c.cls}${c.std ? ` ${c.std}` : ''}" data-mk="${c.n}" tabindex="0" role="button"><span class="mk">${c.n}</span><span class="txt">${pointHtml(c.text)}${c.std ? ` ${stdTag(c.std)}` : ''}</span>${pill[c.cls] || ''}</li>`
    : `<li class="${c.cls}"><span class="mk none"></span><span class="txt">${pointHtml(c.text)}</span>${pill[c.cls] || ''}</li>`)).join('');

  $('#main').innerHTML = `
    <div class="step-head">
      <div class="pos">${step.n} / ${TOTAL}단계, ${esc(groupOf(S.cur))}</div>
      <h2>${esc(step.title)}</h2>
      ${routeHtml(step)}
    </div>
    ${S.error ? `<div class="banner bad">${esc(S.error)}</div>` : ''}
    ${S.lost ? `<div class="banner bad fail-box"><b>서버에 이 시연 기록이 없습니다.</b> 진행 기록은 시연 서비스의 메모리에만 있어, 서비스가 다시 시작되면 사라집니다. 지금까지 본 화면은 남아 있지만 다음 요청은 보낼 수 없습니다.
      <div class="again"><button type="button" class="btn primary" data-again="same">같은 사용자로 다시 시작</button>
      <button type="button" class="btn" data-again="other">처음부터</button></div></div>` : ''}
    ${failedHere ? `<div class="banner bad fail-box"><b>흐름이 여기서 멈췄습니다.</b> 서버가 요청을 거절했습니다. 거절 이유는 아래에 있습니다.
      <div class="again"><button type="button" class="btn primary" data-again="same">같은 사용자로 다시 시작</button>
      <button type="button" class="btn" data-again="other">처음부터</button></div></div>` : ''}
    ${sceneHtml(step.id)}
    <p class="key">${gloss(step.key)}</p>
    ${step.why ? `<p class="why"><b>왜?</b> ${gloss(step.why)}</p>` : ''}
    ${timerHtml(step)}
    ${checkItems && !S.armed ? `<ol class="checks">${checkItems}</ol>` : ''}
    ${finished ? `<div class="done-box"><h3>로그인 완료</h3><p>${esc(S.run.employee.name)}님이 전자책 서비스 "내 서재"에 들어왔습니다. 실제 서비스에서는 토큰을 서버에만 두지만, 이 시연에서는 예제 토큰을 화면에서 볼 수 있습니다.</p>
      <button type="button" class="btn" data-again="same">같은 사용자로 다시 해 보기</button>
      <button type="button" class="btn" data-again="other">다른 사용자로 해 보기</button></div>` : ''}
    ${navHtml()}
    ${attacksHtml(step.id)}`;

  $('#main').querySelectorAll('[data-nav]').forEach((b) => b.addEventListener('click', () => (b.dataset.nav === 'next' ? forward() : back())));
  $('#main [data-ref-open]')?.addEventListener('click', openRef);
  wireScenes();
  $('#main').querySelectorAll('[data-attack]').forEach((b) => b.addEventListener('click', () => attack(b.dataset.attack)));
  $('#main').querySelectorAll('.checks [data-mk]').forEach((li) => {
    const n = Number(li.dataset.mk);
    li.addEventListener('mouseenter', () => light(n, true));
    li.addEventListener('mouseleave', () => light(n, false));
    li.addEventListener('focus', () => light(n, true));
    li.addEventListener('blur', () => light(n, false));
    li.addEventListener('click', () => goToMark(items, n));
    li.addEventListener('keydown', (e) => { if (e.key === 'Enter' || e.key === ' ') { e.preventDefault(); goToMark(items, n); } });
  });
  $('#main').querySelector('.practice')?.addEventListener('toggle', (e) => { S.practiceOpen = e.target.open; });
  $('#main').querySelectorAll('[data-again]').forEach((b) => b.addEventListener('click', () => {
    if (b.dataset.again === 'same') begin(S.run.portal, S.run.employee.id);
    else restart();
  }));
  renderRef(items);
  startTimer();
}

/* 참고 자료: 이 단계에서 실제로 오간 데이터. 가운데 "볼 곳"의 번호를 근거 위치에 붙이고, 나머지 줄은 흐리게 한다 */
function renderRef(items = stepItems()) {
  const step = STEPS[S.cur];
  if (S.armed) {
    $('#ref').innerHTML = `<div class="ref-head"><button type="button" class="ref-close" data-ref-close>닫기</button><span class="eyebrow">근거 데이터</span><h3>이 단계에서 실제로 오간 데이터</h3>
      <p>"로그인"을 누르면 포털과 주고받은 요청과 응답이 여기에 보입니다.</p></div>`;
    $('#ref [data-ref-close]').addEventListener('click', closeRef);
    return;
  }
  const d = S.data[step.id];
  const mk = markList(items);
  const laterStep = step.part === 'request' ? STEPS[S.cur + 2] : null;
  const prevIdx = loadedBefore(S.cur);
  const prevCookies = prevIdx === -1 ? null : S.data[STEPS[prevIdx].id].cookies;
  const tokens = d.exchanges.flatMap((e) => e.tokens || []);
  const tabOf = (ref) => ref.tab || 'ex';
  if (!S.tab) S.tab = mk.length ? tabOf(mk[0].ref) : 'ex';
  if (S.tab === 'jwt' && !tokens.length) S.tab = 'ex';
  const tab = (id, label, hide) => (hide ? '' : `<button type="button" role="tab" class="tab ${S.tab === id ? 'on' : ''}" data-tab="${id}" aria-selected="${S.tab === id}">${label}${badges(mk.filter((m) => tabOf(m.ref) === id).map((m) => m.n))}</button>`);
  let body = '';
  if (S.tab === 'ex') {
    body = d.exchanges.map((ex) => exchangeHtml(ex, {
      part: SERVER_ACTORS.has(ex.actor) ? null : d.part, mk, dim: true,
      laterStep: laterStep ? `${S.cur + 3}. ${laterStep.title}` : '',
    })).join('');
  } else if (S.tab === 'jwt') {
    // 로그인에 쓰는 ID 토큰을 액세스 토큰보다 먼저 보인다
    const order = { assertion: 0, id_token: 1, access_token: 2 };
    body = [...tokens].sort((a, b) => (order[a.label] ?? 9) - (order[b.label] ?? 9)).map((t) => jwtHtml(t, mk, true)).join('');
  } else {
    body = d.cookies ? jarHtml(d.cookies, prevCookies, mk, true) : '<p class="muted">쿠키 기록이 없습니다.</p>';
  }
  $('#ref').innerHTML = `
    <div class="ref-head"><button type="button" class="ref-close" data-ref-close>닫기</button><span class="eyebrow">근거 데이터</span><h3>이 단계에서 실제로 오간 데이터</h3>
      <p>번호가 붙은 곳만 보면 됩니다. 흐린 줄은 함께 오간 나머지 내용입니다. 탭 옆 번호는 그 탭에 있는 근거입니다.</p></div>
    <div class="tabs" role="tablist">
      ${tab('ex', '요청과 응답')}${tab('jwt', 'JWT', !tokens.length)}${tab('jar', '쿠키')}
    </div>
    <div class="tab-body">${body}</div>`;
  $('#ref').querySelectorAll('[data-tab]').forEach((b) => b.addEventListener('click', () => { S.tab = b.dataset.tab; renderRef(); }));
  $('#ref [data-ref-close]').addEventListener('click', closeRef);
}

/* 같은 번호가 붙은 곳(가운데 항목과 데이터 위치)을 함께 밝힌다 */
function light(n, on) {
  document.querySelectorAll(`[data-mk="${n}"]`).forEach((el) => el.classList.toggle('lit', on));
}

/* 좁은 폭에서 오른쪽 서랍으로 바뀐 근거 데이터를 열고 닫는다 */
const refIsDrawer = () => window.matchMedia('(max-width: 1000px)').matches;
function openRef() { document.body.classList.add('ref-open'); }
function closeRef() { document.body.classList.remove('ref-open'); }
document.addEventListener('click', (e) => {
  if (!document.body.classList.contains('ref-open') || !e.target.isConnected) return;
  if (!e.target.closest('#ref, [data-ref-open], .checks li[data-mk]')) closeRef();
});
document.addEventListener('keydown', (e) => { if (e.key === 'Escape') closeRef(); });

function goToMark(items, n) {
  if (refIsDrawer()) openRef();
  const item = items.find((c) => c.n === n);
  const tab = item.at[0].tab || 'ex';
  if (S.tab !== tab) { S.tab = tab; renderRef(items); }
  light(n, true);
  const target = $(`#ref .tab-body .mk[data-mk="${n}"]`);
  if (!target) return;
  const row = target.closest('tr, .p, .ln, .json-body, .line, h4') || target;
  row.classList.remove('pulse');
  void row.offsetWidth;
  row.classList.add('pulse');
  row.scrollIntoView({ block: 'center', behavior: 'smooth' });
}

function render(moved) {
  renderSide();
  // 공격 실습은 단계마다 고르는 것이라, 다른 단계로 가면 접힌 상태로 돌아간다
  if (moved) { S.tab = null; S.practiceOpen = false; closeRef(); }
  const stepping = S.cur !== -1 && S.run;
  document.body.classList.toggle('stepping', !!stepping);
  if (stepping) renderStep(); else { renderStart(); $('#ref').innerHTML = ''; }
  $('#restart').hidden = !S.run;
  if (moved) {
    // 좁은 화면에서는 위에 붙은 단계 띠 바로 아래로 본문 처음을 맞춘다
    const narrow = window.innerWidth <= 760;
    window.scrollTo({ top: narrow && S.cur >= 0 ? $('#main').offsetTop - $('#side').offsetHeight - 8 : 0 });
    $('#ref').scrollTop = 0;
    $('#main').focus({ preventScroll: true });
    const cur = $('#side .current');
    if (cur && !narrow) cur.scrollIntoView({ block: 'nearest' });
  }
}

function restart() {
  reset();
  sessionStorage.removeItem('demoRun');
  sessionStorage.removeItem('demoCur');
  sessionStorage.removeItem('demoReached');
  render(true);
  loadPortals();
}

document.addEventListener('keydown', (e) => {
  if (e.target.closest('input, textarea, select') || e.altKey || e.metaKey || e.ctrlKey) return;
  if (!S.run || S.cur === -1) return;
  if (e.key === 'ArrowRight') { e.preventDefault(); forward(); }
  if (e.key === 'ArrowLeft') { e.preventDefault(); back(); }
});
$('#restart').addEventListener('click', restart);
setupTips();

/* 새로고침해도 진행 중인 시연을 이어서 보여 준다 */
(async function init() {
  const id = sessionStorage.getItem('demoRun');
  if (id) {
    try {
      adopt(await api('GET', `/api/runs/${id}`));
      const cur = Number(sessionStorage.getItem('demoCur'));
      S.cur = S.data[STEPS[cur]?.id] ? cur : 0;
      S.reached = Math.max(S.cur, Number(sessionStorage.getItem('demoReached')) || 0);
    } catch {
      reset();
      sessionStorage.removeItem('demoRun');
    }
  }
  render();
  // 진행 중에 새로고침해도 받아 둔다. 완료 화면의 계정 비교가 사번이 같은 다른 회사 사용자를 찾는 데 쓴다
  loadPortals();
}());
