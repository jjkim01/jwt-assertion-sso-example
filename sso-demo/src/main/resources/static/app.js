'use strict';

/* 시연 화면. 서버(/api)가 브라우저 역할로 실제 요청을 보내고, 이 화면은 오간 내용을 단계별로 보여 준다. */

const HOSTS = {
  'sso.localhost:9000': 'books-sso', 'books-sso:9000': 'books-sso',
  'books.localhost:8080': 'books-service',
  'company-a.localhost:8081': 'company-a 포털', 'company-b.localhost:8082': 'company-b 포털',
};
const ACTORS = {
  browser: '직원 브라우저', 'company-a': 'company-a 포털 서버', 'company-b': 'company-b 포털 서버',
  'books-service': 'books-service 서버', attacker: '공격자 서버', 'attacker-browser': '공격자 브라우저',
};
const SERVER_ACTORS = new Set(['company-a', 'company-b', 'books-service', 'attacker']);
const REASONS = { 200: 'OK', 302: 'Found', 400: 'Bad Request', 401: 'Unauthorized', 403: 'Forbidden', 404: 'Not Found', 409: 'Conflict', 500: 'Internal Server Error', 502: 'Bad Gateway' };
const CHECK_NAMES = {
  unregistered_issuer: '발급자(iss) 확인', invalid_signature: '서명 확인', wrong_audience: 'aud 확인',
  expired: '만료(exp) 확인', lifetime_too_long: '수명 확인', missing_claim: '필수 클레임 확인',
  replayed: 'jti 재사용 확인', malformed: '형식 확인',
};

const STEPS = [
  { id: 'login', group: '준비', title: '포털 로그인', route: '브라우저 → {portal}',
    explain: '직원이 회사 포털에 로그인합니다. 로그인 양식을 받아(GET /login) CSRF 토큰과 사번·비밀번호를 보내고(POST /login), 포털 첫 화면에서 "전자책 바로가기" 주소를 읽습니다. SSO는 여기서부터 시작합니다.' },
  { id: 'start', group: 'JWT Assertion (이 예제가 직접 구현)', title: '로그인 시작', route: '브라우저 → books-sso',
    explain: '직원이 "전자책 바로가기"를 누르면 books-sso의 /sso/start가 열립니다. books-sso는 1회용 nonce를 만들어 브라우저 쿠키(SSO_NONCE)와 포털로 보내는 주소에 같은 값으로 넣습니다. 나중에 진입 주소를 열 때 이 두 값을 맞춰 봅니다.' },
  { id: 'issue', title: 'nonce 들고 포털로', route: '브라우저 → {portal}', part: 'request',
    explain: '브라우저가 nonce를 들고 포털의 /sso/issue로 갑니다. 포털은 세션 쿠키로 로그인한 직원을 알아봅니다. 포털은 이 요청에 바로 응답하지 않고, 먼저 books-sso로 JWT를 보냅니다(다음 단계).' },
  { id: 'assertion', title: 'JWT 전달', route: '{portal} 서버 → books-sso', s2s: true,
    explain: '포털 서버가 직원 정보와 nonce를 담아 RS256으로 서명한 JWT를 books-sso의 /sso/assertion으로 직접 보냅니다. 브라우저는 이 요청을 보지 못합니다. books-sso는 iss로 회사를 찾고 그 회사 JWKS의 키로 서명을 확인한 뒤 aud, exp(60초 이하), 필수 클레임, jti 재사용을 확인하고 1회용 진입 주소를 돌려줍니다.' },
  { id: 'toEntry', title: '진입 주소로 보냄', route: '{portal} → 브라우저', part: 'response',
    explain: '포털이 받은 진입 주소로 브라우저를 보냅니다(302). 주소에는 JWT가 아니라 60초 동안 한 번만 쓸 수 있는 ticket만 들어 있어, 주소창이나 브라우저 기록에 토큰이 남지 않습니다.' },
  { id: 'enter', title: '진입 주소 열기', route: '브라우저 → books-sso',
    explain: 'books-sso가 ticket을 쓴 것으로 표시하고, 브라우저가 보낸 SSO_NONCE 쿠키와 JWT에 담겨 온 nonce를 비교합니다. 같으면 회사와 사번으로 계정을 찾거나 만들고 books-sso 로그인 세션을 만든 뒤, books-service의 로그인 시작 주소로 보냅니다.' },
  { id: 'oidcStart', group: 'OIDC 로그인 (Spring 표준 기능)', title: 'OIDC 로그인 시작', route: '브라우저 → books-service',
    explain: '여기부터는 표준 OIDC 인가 코드 흐름입니다. books-service가 state, nonce, PKCE code_verifier를 자기 세션에 두고 브라우저를 books-sso의 인가 주소로 보냅니다.' },
  { id: 'authorize', title: '인가 요청', route: '브라우저 → books-sso',
    explain: 'books-sso는 앞에서 만든 로그인 세션으로 직원을 알아보고, 로그인 화면 없이 인가 코드를 붙여 books-service로 돌려보냅니다.' },
  { id: 'callback', title: '인가 코드 전달', route: '브라우저 → books-service', part: 'request',
    explain: '브라우저가 인가 코드와 state를 books-service에 전달합니다. books-service는 응답하기 전에 서버 간 요청으로 인가 코드를 토큰으로 바꿉니다(다음 단계).' },
  { id: 'token', title: '토큰 교환', route: 'books-service 서버 → books-sso', s2s: true,
    explain: 'books-service가 클라이언트 인증(Basic)과 code_verifier를 함께 보내 토큰을 받습니다. ID 토큰의 서명은 books-sso의 JWKS로 확인합니다. 토큰은 서버끼리만 오가고 브라우저로 가지 않습니다.' },
  { id: 'session', title: '세션 쿠키 발급', route: 'books-service → 브라우저', part: 'response',
    explain: 'books-service가 로그인을 마치고 새 세션 ID를 쿠키로 줍니다. 받은 토큰은 books-service 서버 세션에만 있고, 브라우저는 HttpOnly 세션 쿠키만 가집니다.' },
  { id: 'home', group: '서비스 이용', title: '서비스 첫 화면', route: '브라우저 → books-service',
    explain: '로그인한 직원으로 첫 화면을 엽니다. 처음 들어온 직원이면 약관 동의 화면으로 보냅니다.' },
  { id: 'consent', title: '약관 동의 (처음 한 번)', route: '브라우저 → books-service',
    explain: '개인정보 처리 동의는 회사가 대신할 수 없어 처음 들어온 직원에게 직접 받습니다. 필수 약관에만 동의하고 계속합니다. 같은 직원으로 다시 들어오면 이 단계는 건너뜁니다.' },
];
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
      { kind: 'replay', title: '같은 JWT 다시 보내기', what: '가로챈 JWT를 그대로 다시 보냅니다.', expect: 'replayed' },
      { kind: 'alg-none', title: '서명 없는 JWT (alg: none)', what: '헤더를 none으로 바꾸고 서명을 뺍니다.', expect: 'invalid_signature' },
      { kind: 'other-company-key', title: '다른 회사 키로 서명', what: 'iss는 그대로 두고 다른 회사의 키로 서명합니다(다른 회사 행세).', expect: 'invalid_signature' },
      { kind: 'wrong-audience', title: '다른 서비스용 JWT', what: 'aud를 다른 서비스 주소로 바꿉니다.', expect: 'wrong_audience' },
      { kind: 'expired', title: '만료된 JWT', what: 'exp를 2분 전으로 바꿉니다.', expect: 'expired' },
      { kind: 'unknown-issuer', title: '등록되지 않은 발급자', what: 'iss를 계약하지 않은 회사로 바꿉니다.', expect: 'unregistered_issuer' },
    ],
  },
  toEntry: {
    intro: '로그인 CSRF: 공격자가 자기 계정으로 받은 진입 주소를 직원이 열게 하면(링크, 이미지 태그 등) 직원 브라우저가 공격자 계정으로 로그인될 수 있습니다. 공격자는 직원이 그 계정에서 하는 일을 보게 됩니다.',
    list: [
      { kind: 'login-csrf', title: '공격자의 진입 주소를 이 브라우저에서 열기', what: '공격자(company-a의 다른 직원)가 흐름을 시작해 진입 주소를 얻고, 그 주소를 이 직원의 브라우저가 엽니다. 진행 중인 흐름이 깨지지 않게 이 브라우저의 쿠키 복사본으로 엽니다.', status: 403, check: 'nonce 확인' },
    ],
  },
  enter: {
    intro: '진입 주소가 브라우저 기록, 로그, 공유한 화면에 남아도 다시 쓸 수 없는지 봅니다.',
    list: [
      { kind: 'reuse-entry', title: '같은 진입 주소 다시 열기', what: '방금 연 진입 주소를 한 번 더 엽니다.', status: 400, check: '1회용 ticket 확인' },
    ],
  },
};

const S = { portals: null, portalError: null, run: null, data: {}, failed: null, cur: -1, state: 'idle', next: null, busy: false, error: null, attacks: {}, tab: 'ex', flash: null, practiceOpen: false };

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
  if (!res.ok) throw new Error(body.message || `요청 실패 (${res.status})`);
  return body;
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
  if (S.run) { sessionStorage.setItem('demoRun', S.run.id); sessionStorage.setItem('demoCur', String(S.cur)); }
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
  } catch (e) {
    S.error = e.message;
  }
  S.busy = false;
  save();
  render(true);
}

function reset() {
  S.run = null; S.data = {}; S.failed = null; S.cur = -1; S.state = 'idle'; S.next = null; S.error = null; S.attacks = {}; S.practiceOpen = false;
}

function adopt(view) {
  S.run = { id: view.id, portal: view.portal, employee: view.employee, startUrl: view.hops[0]?.next?.url };
  view.hops.forEach((hop, i) => absorb(hop, i === 0));
}

async function forward() {
  if (S.busy || !S.run) return;
  const j = loadedAfter(S.cur);
  const atConsent = STEPS[S.cur]?.id === 'consent';
  if (j !== -1) { S.cur = j; save(); render(true); return; }
  if (S.state !== 'continue') return;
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
    S.error = e.message;
  }
  S.busy = false;
  save();
  render(true);
}

function back() {
  if (S.busy) return;
  const j = loadedBefore(S.cur);
  if (j !== -1) { S.cur = j; save(); render(true); }
}

function go(i) {
  if (S.busy || !S.data[STEPS[i].id]) return;
  S.cur = i; save(); render(true);
}

async function attack(kind) {
  if (S.busy) return;
  S.attacks[kind] = { busy: true };
  render();
  try {
    S.attacks[kind] = { view: await api('POST', `/api/runs/${S.run.id}/attacks/${kind}`) };
  } catch (e) {
    S.attacks[kind] = { error: e.message };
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
    const status = S.state === 'finished' ? '로그인 완료' : S.state === 'failed' ? '거절되어 멈춤' : `진행 중 · ${S.cur + 1} / ${STEPS.length}단계`;
    html += `<div class="who-run"><b>${esc(S.run.portal)} · ${esc(S.run.employee.id)} ${esc(S.run.employee.name)}</b><br>${status}</div>`;
  } else {
    html += '<div class="who-run"><b>직원을 고르면 시작합니다</b><br>아래 단계를 차례로 지나갑니다.</div>';
  }
  let open = false;
  STEPS.forEach((s, i) => {
    if (s.group) { html += (open ? '</ul>' : '') + `<div class="group">${esc(s.group)}</div><ul class="steps">`; open = true; }
    const d = S.data[s.id];
    let cls = 'todo';
    if (S.failed === s.id) cls = 'failed';
    else if (d) cls = 'done';
    else if (s.id === 'consent' && S.state === 'finished') cls = 'skipped';
    if (i === S.cur) cls += ' current';
    const label = s.id === 'consent' && S.state === 'finished' && !d ? '이미 동의해 건너뜀' : routeText(s);
    const clickable = !!d;
    html += `<li><button type="button" class="step-item ${cls}" data-i="${i}" ${clickable ? '' : 'disabled'} ${i === S.cur ? 'aria-current="step"' : ''}>
      <span class="num">${cls.includes('failed') ? '✕' : i + 1}</span>
      <span><span class="t">${esc(s.title)}${s.s2s ? '<span class="tag-s2s">서버 간</span>' : ''}</span><span class="w">${esc(label)}</span></span></button></li>`;
  });
  html += '</ul><div class="side-legend"><span class="tag-s2s">서버 간</span> 서버끼리 주고받아 브라우저에는 보이지 않는 요청입니다. 시연 서비스가 중계하며 기록합니다.</div>';
  $('#side').innerHTML = html;
  $('#side').querySelectorAll('.step-item').forEach((b) => b.addEventListener('click', () => go(Number(b.dataset.i))));
}

/* ---------- 그리기: 시작 화면 ---------- */
function renderStart() {
  let cards = '';
  if (S.portals) {
    for (const p of S.portals) {
      if (p.error) { cards += `<div class="banner bad">${esc(p.code)} 포털에 연결하지 못했습니다: ${esc(p.error)}</div>`; continue; }
      for (const e of p.employees) {
        cards += `<button type="button" class="emp" data-portal="${esc(p.code)}" data-emp="${esc(e.id)}" ${S.busy ? 'disabled' : ''}>
          <span class="co">${esc(p.code)} 포털 직원</span><span class="nm">${esc(e.name)}</span>
          <span class="mono">사번 ${esc(e.id)} · 비밀번호 ${esc(e.password)}</span><br><span class="go">이 직원으로 로그인 시작 →</span></button>`;
      }
    }
  }
  $('#main').innerHTML = `<section class="intro">
    <h2>직원을 골라 로그인을 시작하세요</h2>
    <p>회사 포털에 로그인한 직원이 "전자책 바로가기"를 눌러 외부 전자책 서비스에 들어가기까지, 브라우저와 서버들이 주고받는 요청을 한 단계씩 따라갑니다.</p>
    <p>고른 직원으로 포털에 로그인하는 데서 시작하고, 이후로는 <b>다음</b> 버튼을 누를 때마다 실제 요청을 하나씩 보냅니다.</p>
    ${S.error ? `<div class="banner bad">${esc(S.error)}</div>` : ''}
    ${S.portalError ? `<div class="banner bad">포털 목록을 받지 못했습니다: ${esc(S.portalError)} <button class="btn" id="retry">다시 시도</button></div>` : ''}
    ${S.portals ? `<div class="pick">${cards}</div>` : (S.portalError ? '' : '<p class="muted">포털에서 직원 목록을 받는 중…</p>')}
    ${S.busy ? '<p class="muted">포털에 로그인하는 중…</p>' : ''}
    <ul class="notes">
      <li>요청과 응답은 이 화면이 꾸민 값이 아니라 세 서비스가 실제로 주고받은 내용입니다.</li>
      <li>같은 사번 E1024라도 company-a와 company-b는 다른 계정이 됩니다. 처음 들어온 직원에게는 약관 동의가 나오고, 다시 들어오면 건너뜁니다.</li>
      <li>JWT 전달, 진입 주소 단계에서는 공격을 직접 보내 어느 검증에서 막히는지 볼 수 있습니다.</li>
    </ul></section>`;
  $('#main').querySelectorAll('.emp').forEach((b) => b.addEventListener('click', () => begin(b.dataset.portal, b.dataset.emp)));
  $('#retry')?.addEventListener('click', loadPortals);
}

/* ---------- 그리기: 요청과 응답 ---------- */
function bodyHtml(text) {
  if (!text) return '';
  // 화면 HTML은 흐름을 따라가는 데 필요 없어 접어 둔다
  if (/^\s*<!DOCTYPE html/i.test(text)) return `<details><summary>HTML 본문 보기</summary><pre class="body">${esc(text)}</pre></details>`;
  let shown = text;
  try { shown = JSON.stringify(JSON.parse(text), null, 2); } catch { /* JSON이 아니면 그대로 */ }
  return `<pre class="body">${esc(shown)}</pre>`;
}

function headersHtml(headers, focus, flash) {
  if (!headers.length) return '';
  const rows = headers.map((h) => {
    const match = (f) => f.h && f.h.toLowerCase() === h.name.toLowerCase() && (!f.has || h.value.includes(f.has));
    const cls = flash && match(flash) ? 'hl flash' : focus.some(match) ? 'hl' : '';
    return `<tr class="${cls}"><td>${esc(h.name)}:</td><td>${esc(h.value)}</td></tr>`;
  }).join('');
  return `<table class="hdrs mono">${rows}</table>`;
}

function exchangeHtml(ex, opt = {}) {
  const focus = opt.focus || [];
  const u = new URL(ex.url);
  const server = SERVER_ACTORS.has(ex.actor);
  const target = u.pathname + u.search;
  const reqPart = `<div class="msg"><h4>보낸 요청</h4><div class="line mono">${esc(ex.method)} ${esc(target)} HTTP/1.1</div>
      ${headersHtml(ex.requestHeaders, focus, opt.flash)}${bodyHtml(ex.requestBody)}</div>`;
  const reqCollapsed = `<div class="msg"><details><summary>보낸 요청: ${esc(ex.method)} ${esc(short(target, 70))}</summary>
      <div class="line mono">${esc(ex.method)} ${esc(target)} HTTP/1.1</div>${headersHtml(ex.requestHeaders, focus, opt.flash)}${bodyHtml(ex.requestBody)}</details></div>`;
  const sc = Math.floor(ex.status / 100);
  const resPart = `<div class="msg"><h4>받은 응답</h4><div class="line mono">HTTP/1.1 <span class="status s${sc}">${ex.status}</span> ${esc(REASONS[ex.status] || '')}</div>
      ${headersHtml(ex.responseHeaders, focus, opt.flash)}${bodyHtml(ex.responseBody)}</div>`;
  const resLater = `<div class="msg muted">응답은 ${esc(opt.laterStep || '')} 단계에서 봅니다. 그 사이에 서버 간 요청이 먼저 오갑니다.</div>`;
  return `<div class="ex ${server ? 's2s' : ''}">
    <div class="ex-head"><b>${esc(ACTORS[ex.actor] || ex.actor)}</b><span class="arrow">→</span><b>${esc(hostLabel(ex.url))}</b>
      ${server ? '<span class="tag-s2s">서버 간</span>' : ''}<span class="muted mono">${esc(u.origin)}</span></div>
    ${opt.part === 'response' ? reqCollapsed : reqPart}
    ${opt.part === 'request' ? resLater : resPart}
  </div>`;
}

function claimsText(claims) {
  const times = new Set(['exp', 'iat', 'nbf', 'auth_time']);
  return JSON.stringify(claims, null, 2).split('\n').map((line) => {
    const m = line.match(/^\s*"(\w+)": (\d{9,})/);
    return m && times.has(m[1]) ? `${line}   // ${fmtTime(Number(m[2]))}` : line;
  }).join('\n');
}

function jwtHtml(t) {
  const names = { assertion: '포털이 서명한 JWT (assertion)', id_token: 'ID 토큰 (id_token)', access_token: '액세스 토큰 (access_token)' };
  const life = t.claims.exp && t.claims.iat ? ` · 유효 시간 ${t.claims.exp - t.claims.iat}초` : '';
  return `<div class="jwt"><h4>${esc(names[t.label] || t.label)} 풀어 보기<span class="note">${esc(life)}</span></h4>
    <div class="cols"><div><div class="part">헤더</div><pre class="mono">${esc(JSON.stringify(t.header, null, 2))}</pre></div>
    <div><div class="part">클레임</div><pre class="mono">${esc(claimsText(t.claims))}</pre></div></div>
    <details><summary>원본 문자열 (헤더.클레임.서명, Base64URL)</summary><pre class="body">${esc(t.raw)}</pre></details></div>`;
}

function jarHtml(cookies, prev) {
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
  const body = rows.map(([c, chg]) => `<tr class="${chg}"><td>${esc(cookieHost(c.host))}</td>
      <td class="mono">${esc(c.name)}</td><td class="mono" title="${esc(c.value)}">${esc(short(c.value, 22))}</td><td class="mono">${esc(c.path)}</td>
      <td class="mono">${esc(c.attributes)}</td><td><span class="chg">${label[chg]}</span></td></tr>`).join('');
  return `<div class="jar"><h4>브라우저 쿠키 (이 단계가 끝난 뒤)</h4>
    ${rows.length ? `<table><thead><tr><th>서비스</th><th>이름</th><th>값</th><th>Path</th><th>속성</th><th>변화</th></tr></thead><tbody>${body}</tbody></table>` : '<p class="muted">쿠키가 없습니다.</p>'}
    <p class="muted">쿠키는 호스트마다 따로 저장되고, Path가 맞는 요청에만 실립니다. 토큰은 쿠키에 없습니다.</p></div>`;
}

/* ---------- 단계마다 꼭 읽을 것 ---------- */
/* 한 줄 요약. 단계 화면에서 가장 먼저, 가장 크게 보인다 */
const KEYS = {
  login: '포털 로그인이 SSO의 출발점입니다. 포털이 직원을 알아야 그 직원의 JWT를 서명해 줄 수 있습니다.',
  start: 'books-sso가 1회용 nonce를 만들어, 브라우저 쿠키와 포털로 가는 주소에 같은 값을 넣습니다.',
  issue: '브라우저가 nonce를 들고 포털로 가고, 포털은 세션으로 로그인한 직원을 확인합니다.',
  assertion: '포털 서버가 서명한 JWT를 브라우저를 거치지 않고 books-sso에 직접 보냅니다.',
  toEntry: '브라우저가 받는 것은 토큰이 아니라 60초 동안 한 번만 쓰는 진입 주소뿐입니다.',
  enter: '진입 주소를 연 브라우저가 흐름을 시작한 바로 그 브라우저인지 nonce로 확인합니다.',
  oidcStart: '여기부터는 표준 OIDC입니다. books-service가 books-sso에 로그인을 요청합니다.',
  authorize: 'books-sso는 앞에서 로그인된 직원에게 화면 없이 바로 인가 코드를 줍니다.',
  callback: '인가 코드가 브라우저를 거쳐 books-service로 전달됩니다.',
  token: '인가 코드를 토큰으로 바꾸는 일은 서버끼리만 합니다. 토큰은 브라우저로 가지 않습니다.',
  session: '로그인이 끝났습니다. 브라우저에는 세션 쿠키만 남고, 토큰은 서버에 있습니다.',
  home: '로그인한 직원으로 서비스 첫 화면을 엽니다.',
  consent: '개인정보 처리 동의는 회사가 대신할 수 없어 처음 들어온 직원에게 직접 받습니다.',
};

/*
 * 확인 포인트. 문장에는 값을 넣지 않고, 근거가 되는 데이터는 ref로 오른쪽 참고 패널을 가리킨다.
 * ref: { tab: 'ex' | 'jwt' | 'jar', h: 강조할 헤더 이름, has: 헤더 값에 들어 있어야 할 글자 }
 */
function checks(id) {
  const d = S.data[id];
  const ex = d.exchanges[0];
  const out = [];
  const ok = (cond, text, ref, badText) => out.push({ cls: cond ? 'ok' : 'bad', text: cond ? text : (badText || text), ref });
  const info = (text, ref) => out.push({ cls: 'info', text, ref });
  const startEx = S.data.start?.exchanges[0];
  const startNonce = startEx ? param(locOf(startEx), 'nonce') : null;
  const oidcLoc = locOf(S.data.oidcStart?.exchanges[0]) || '';
  switch (id) {
    case 'login': {
      const [form, post] = d.exchanges;
      const before = cookieValue(setCookie(form, 'JSESSIONID'), 'JSESSIONID');
      const after = cookieValue(setCookie(post, 'JSESSIONID'), 'JSESSIONID');
      info('로그인 양식의 CSRF 토큰과 사번·비밀번호를 함께 보냅니다.', { tab: 'ex', h: 'Content-Type' });
      if (before && after) ok(before !== after, '로그인하면 포털 세션 ID가 새 값으로 바뀝니다. 로그인 전 세션 ID를 이어 쓰지 않습니다(세션 고정 방지).', { tab: 'ex', h: 'Set-Cookie', has: 'JSESSIONID' });
      info('포털 첫 화면의 "전자책 바로가기"를 다음 단계에서 엽니다.');
      break;
    }
    case 'start': {
      const nonce = param(locOf(ex), 'nonce');
      const cookie = cookieValue(setCookie(ex, 'SSO_NONCE'), 'SSO_NONCE');
      ok(nonce && nonce === cookie, '포털로 가는 주소의 nonce와 SSO_NONCE 쿠키 값이 같습니다.', { tab: 'ex', h: 'Set-Cookie', has: 'SSO_NONCE' }, 'nonce가 쿠키와 주소에 같이 들어 있지 않습니다.');
      info('이 쿠키는 진입 주소(/sso/enter)를 열 때만 실리고, 페이지 스크립트로는 읽을 수 없습니다.', { tab: 'jar' });
      info('회사 코드로 미리 등록해 둔 포털 주소로만 보냅니다.', { tab: 'ex', h: 'Location' });
      break;
    }
    case 'issue': {
      const cookie = reqHeader(ex, 'Cookie') || '';
      ok(!cookie.includes('SSO_NONCE'), 'SSO_NONCE 쿠키는 이 요청에 실리지 않습니다. books-sso의 쿠키이고 Path도 다르기 때문입니다.', { tab: 'ex', h: 'Cookie' });
      ok(cookie.includes('JSESSIONID'), '포털은 세션 쿠키로 로그인한 직원을 알아봅니다.', { tab: 'ex', h: 'Cookie' });
      info('포털은 응답하기 전에 서버끼리 JWT를 먼저 보냅니다. 다음 단계에서 봅니다.');
      break;
    }
    case 'assertion': {
      const s = d.exchanges.find((e) => e.url.endsWith('/sso/assertion'));
      const t = tokenOf('assertion', 'assertion');
      if (t) {
        ok(t.claims.nonce === startNonce, 'JWT에 담긴 nonce가 2단계에서 만든 값과 같습니다.', { tab: 'jwt' });
        info('books-sso는 iss로 회사를 찾고, 그 회사가 공개한 키로만 서명을 확인합니다.', { tab: 'jwt' });
        ok(t.claims.exp - t.claims.iat <= 60, 'JWT의 유효 시간이 60초 이하입니다. jti는 JWT마다 새 값입니다.', { tab: 'jwt' });
      }
      if (s) {
        const entry = (() => { try { return JSON.parse(s.responseBody).entry_url; } catch { return null; } })();
        ok(s.status === 200 && entry, '검증을 통과해 1회용 진입 주소를 받았습니다.', { tab: 'ex' }, 'books-sso가 JWT를 거절했습니다.');
      }
      break;
    }
    case 'toEntry': {
      const loc = locOf(ex) || '';
      if (ex.status === 302) {
        ok(loc.includes('/sso/enter?ticket='), '브라우저를 books-sso의 진입 주소로 보냅니다. 주소에는 ticket 하나만 붙어 있습니다.', { tab: 'ex', h: 'Location' });
        ok(!loc.includes('eyJ'), 'JWT는 브라우저로 오지 않아, 주소창과 브라우저 기록에 토큰이 남지 않습니다.', { tab: 'ex', h: 'Location' });
      }
      break;
    }
    case 'enter': {
      const cookie = reqHeader(ex, 'Cookie') || '';
      ok(cookie.includes('SSO_NONCE='), '브라우저가 SSO_NONCE 쿠키를 함께 보냅니다.', { tab: 'ex', h: 'Cookie' });
      if (ex.status === 302) ok(!!setCookie(ex, 'JSESSIONID'), 'nonce가 맞아 계정을 찾거나 만들고 books-sso 로그인 세션을 만들었습니다.', { tab: 'ex', h: 'Set-Cookie', has: 'JSESSIONID' });
      ok((setCookie(ex, 'SSO_NONCE') || '').includes('Max-Age=0'), 'SSO_NONCE는 바로 지웁니다. nonce가 맞든 틀리든 다시 쓸 수 없습니다.', { tab: 'ex', h: 'Set-Cookie', has: 'SSO_NONCE' });
      if (ex.status === 302) info('이어서 books-service의 로그인 시작 주소로 보냅니다.', { tab: 'ex', h: 'Location' });
      break;
    }
    case 'oidcStart': {
      const loc = locOf(ex) || '';
      info('state는 돌아온 응답이 내가 보낸 요청의 것인지 확인하는 값입니다(CSRF 방지).', { tab: 'ex', h: 'Location' });
      info('nonce는 ID 토큰에 그대로 담겨 와야 하는 값입니다. 2단계의 nonce와는 다른 값입니다.', { tab: 'ex', h: 'Location' });
      ok(param(loc, 'code_challenge_method') === 'S256', 'PKCE(S256)를 씁니다. 인가 코드를 가로채도 code_verifier 없이는 토큰으로 바꿀 수 없습니다.', { tab: 'ex', h: 'Location' });
      break;
    }
    case 'authorize': {
      const loc = locOf(ex) || '';
      ok(!!param(loc, 'code'), '로그인 화면 없이 바로 인가 코드를 돌려줍니다. 6단계에서 만든 세션으로 직원을 알아봤습니다.', { tab: 'ex', h: 'Location' });
      ok(param(loc, 'state') === param(oidcLoc, 'state'), '돌려받은 state가 앞 단계에서 보낸 값과 같습니다.', { tab: 'ex', h: 'Location' });
      break;
    }
    case 'callback': {
      ok((reqHeader(ex, 'Cookie') || '').includes('JSESSIONID'), 'books-service 세션 쿠키가 함께 갑니다. 이 세션에 state와 code_verifier가 보관되어 있습니다.', { tab: 'ex', h: 'Cookie' });
      info('books-service는 응답하기 전에 서버끼리 토큰을 교환합니다. 다음 단계에서 봅니다.');
      break;
    }
    case 'token': {
      const tok = d.exchanges.find((e) => e.url.includes('/oauth2/token'));
      const jwks = d.exchanges.find((e) => e.url.includes('/oauth2/jwks'));
      if (tok) {
        ok((reqHeader(tok, 'Authorization') || '').startsWith('Basic '), '클라이언트 인증(Basic)으로 등록된 클라이언트만 토큰을 받습니다.', { tab: 'ex', h: 'Authorization' });
        ok((tok.requestBody || '').includes('code_verifier='), 'PKCE code_verifier를 함께 보냅니다.', { tab: 'ex' });
      }
      const idt = tokenOf('token', 'id_token');
      if (idt) {
        ok(idt.claims.nonce === param(oidcLoc, 'nonce'), 'ID 토큰의 nonce가 인가 요청 때 보낸 값과 같습니다.', { tab: 'jwt' });
        info('ID 토큰의 sub는 사번이 아니라 books-sso가 회사·사번 묶음마다 만든 계정 ID입니다.', { tab: 'jwt' });
      }
      info(jwks ? 'books-service가 books-sso의 공개키(JWKS)를 받아 ID 토큰 서명을 확인합니다.' : 'ID 토큰 서명은 앞서 받아 둔 books-sso 공개키로 확인합니다.', { tab: 'ex' });
      break;
    }
    case 'session': {
      const before = cookieValue(reqHeader(ex, 'Cookie'), 'JSESSIONID');
      const after = cookieValue(setCookie(ex, 'JSESSIONID'), 'JSESSIONID');
      if (after) ok(before !== after, '로그인 전 세션 ID를 버리고 새 세션 ID를 줍니다(세션 고정 방지).', { tab: 'ex', h: 'Set-Cookie' });
      ok(!(d.cookies || []).some((c) => c.value.startsWith('eyJ')), '브라우저 쿠키에는 토큰이 없습니다.', { tab: 'jar' });
      break;
    }
    case 'home': {
      if (ex.status === 302) info('처음 들어온 직원이라 약관 동의 화면으로 보냅니다.', { tab: 'ex', h: 'Location' });
      else ok(ex.status === 200, '이미 동의한 직원이라 바로 첫 화면이 열립니다. 약관 동의는 건너뜁니다.', { tab: 'ex' });
      break;
    }
    case 'consent': {
      const post = d.exchanges.find((e) => e.method === 'POST');
      if (post) ok(post.status === 302, '필수 약관에 동의해 회원으로 저장하고 첫 화면으로 갑니다.', { tab: 'ex' });
      else info('필수 약관에만 동의하고 계속합니다.');
      break;
    }
  }
  return out;
}

const FOCUS = {
  login: [{ h: 'Set-Cookie', has: 'JSESSIONID' }],
  start: [{ h: 'Set-Cookie', has: 'SSO_NONCE' }, { h: 'Location' }],
  issue: [{ h: 'Cookie' }],
  toEntry: [{ h: 'Location' }],
  enter: [{ h: 'Cookie' }, { h: 'Set-Cookie' }, { h: 'Location' }],
  oidcStart: [{ h: 'Location' }],
  authorize: [{ h: 'Location' }],
  callback: [{ h: 'Cookie' }],
  token: [{ h: 'Authorization' }],
  session: [{ h: 'Set-Cookie' }, { h: 'Location' }],
  home: [{ h: 'Location' }],
};

/* ---------- 공격 ---------- */
function verdict(def, view) {
  const r = view.result;
  if (def.expect) {
    let reason = null;
    try { reason = JSON.parse(r.responseBody).error_description; } catch { /* 본문이 JSON이 아님 */ }
    if (r.status === 400 && reason === def.expect) return `<div class="banner ok">막혔습니다: <b>${esc(CHECK_NAMES[reason] || reason)}</b>에서 거절했습니다 (400 invalid_grant, error_description=${esc(reason)}).</div>`;
    if (r.status === 400) return `<div class="banner ok">막혔습니다: ${esc(CHECK_NAMES[reason] || reason)} (예상한 ${esc(CHECK_NAMES[def.expect])}보다 먼저 걸렸습니다).</div>`;
    return `<div class="banner bad">거절되지 않았습니다 (HTTP ${r.status}).</div>`;
  }
  if (r.status === def.status) return `<div class="banner ok">막혔습니다: <b>${esc(def.check)}</b>에서 거절했습니다 (HTTP ${r.status}: ${esc(r.responseBody)}).</div>`;
  return `<div class="banner bad">예상과 다른 응답입니다 (HTTP ${r.status}).</div>`;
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
      const detail = [...st.view.preparation.map((e) => exchangeHtml(e)), exchangeHtml(r, { focus: [{ h: 'Set-Cookie' }] }),
        ...(r.tokens || []).map(jwtHtml)].join('');
      const count = st.view.preparation.length ? `공격자가 준비한 요청 ${st.view.preparation.length}개와 공격 요청·응답` : '보낸 요청·응답과 JWT';
      result = `<div class="verdict">${verdict(def, st.view)}${changedHtml(r)}<details class="raw"><summary>참고: ${count}</summary>${detail}</details></div>`;
    }
    return `<div class="attack"><div class="attack-row"><div class="what"><b>${esc(def.title)}</b><span>${esc(def.what)}</span></div>
      <button type="button" class="btn" data-attack="${def.kind}" ${st.busy ? 'disabled' : ''}>${st.busy ? '보내는 중…' : st.view ? '다시 보내기' : '보내 보기'}</button></div>${result}</div>`;
  }).join('');
  return `<details class="practice" ${S.practiceOpen ? 'open' : ''}><summary><span class="eyebrow">선택 실습</span>
      <b>이 단계에서 공격해 보기</b><span class="count">${tried} / ${box.list.length} 시도</span></summary>
    <p>${esc(box.intro)}</p>${items}</details>`;
}

/* ---------- 그리기: 단계 화면 ---------- */
function navHtml() {
  const prev = loadedBefore(S.cur);
  const j = loadedAfter(S.cur);
  const id = STEPS[S.cur].id;
  let label = null;
  let hint = '';
  if (j !== -1) label = `다음: ${STEPS[j].title}`;
  else if (S.state === 'continue') {
    if (id === 'consent' && S.next?.method === 'POST') { label = '약관에 동의하고 계속'; hint = '동의 양식을 제출합니다'; }
    else { const p = pendingStep(); label = `다음: ${p ? STEPS[INDEX[p]].title : '다음 요청'}`; hint = `${hostLabel(S.next.url)}에 실제 요청을 보냅니다`; }
  }
  return `<div class="nav">
    ${label ? `<button type="button" class="btn primary" data-nav="next" ${S.busy ? 'disabled' : ''}>${S.busy ? '요청 보내는 중…' : esc(label) + ' →'}</button>` : ''}
    <button type="button" class="btn" data-nav="back" ${prev === -1 || S.busy ? 'disabled' : ''}>← 이전</button>
    <span class="hint">${hint && !S.busy ? esc(hint) + ' · ' : ''}<kbd>←</kbd> <kbd>→</kbd> 키로도 움직입니다</span></div>`;
}

function routeHtml(step) {
  const [from, to] = routeText(step).split(' → ');
  return `<div class="route"><span class="node">${esc(from)}</span><span class="arrow">→</span><span class="node">${esc(to)}</span>
    ${step.s2s ? '<span class="tag-s2s">서버 간 · 브라우저에 안 보임</span>' : ''}</div>`;
}

function renderStep() {
  const step = STEPS[S.cur];
  const groupOf = (i) => { for (let k = i; k >= 0; k--) if (STEPS[k].group) return STEPS[k].group; return ''; };
  const finished = S.state === 'finished' && loadedAfter(S.cur) === -1;
  const failedHere = S.failed === step.id;
  const items = checks(step.id);
  const checkItems = items.map((c, i) => `<li class="${c.cls}"><span class="txt">${esc(c.text)}</span>
      ${c.ref ? `<button type="button" class="evidence" data-ref="${i}" title="오른쪽 참고 자료에서 근거를 강조합니다">근거 보기</button>` : ''}</li>`).join('');

  $('#main').innerHTML = `
    <div class="step-head">
      <div class="pos">${S.cur + 1} / ${STEPS.length}단계 · ${esc(groupOf(S.cur))}</div>
      <h2>${esc(step.title)}</h2>
      ${routeHtml(step)}
    </div>
    ${S.error ? `<div class="banner bad">${esc(S.error)}</div>` : ''}
    ${failedHere ? '<div class="banner bad">흐름이 여기서 멈췄습니다. 서버가 요청을 거절했습니다. 위의 "처음부터"로 다시 시작할 수 있습니다.</div>' : ''}
    ${finished ? `<div class="done-box"><h3>로그인 완료</h3><p>${esc(S.run.employee.name)}님이 books-service 첫 화면에 들어왔습니다. 브라우저에는 세션 쿠키만 있고, 토큰은 서버에만 있습니다.</p>
      <button type="button" class="btn primary" data-again="same">${S.data.consent ? '같은 직원으로 한 번 더 (약관 동의가 건너뛰어지는지 보기)' : '같은 직원으로 한 번 더'}</button>
      <button type="button" class="btn" data-again="other">다른 직원 고르기</button></div>` : ''}
    <section class="lead">
      <p class="key">${esc(KEYS[step.id])}</p>
      <p class="explain">${esc(step.explain)}</p>
    </section>
    ${checkItems ? `<section class="points"><h3>확인 포인트</h3><ul class="checks">${checkItems}</ul></section>` : ''}
    ${navHtml()}
    ${attacksHtml(step.id)}`;

  $('#main').querySelectorAll('[data-nav]').forEach((b) => b.addEventListener('click', () => (b.dataset.nav === 'next' ? forward() : back())));
  $('#main').querySelectorAll('[data-attack]').forEach((b) => b.addEventListener('click', () => attack(b.dataset.attack)));
  $('#main').querySelectorAll('[data-ref]').forEach((b) => b.addEventListener('click', () => showEvidence(items[Number(b.dataset.ref)].ref)));
  $('#main').querySelector('.practice')?.addEventListener('toggle', (e) => { S.practiceOpen = e.target.open; });
  $('#main').querySelectorAll('[data-again]').forEach((b) => b.addEventListener('click', () => {
    if (b.dataset.again === 'same') begin(S.run.portal, S.run.employee.id);
    else restart();
  }));
  renderRef();
}

/* 참고 자료: 이 단계에서 실제로 오간 데이터. 탭으로 나눠 필요한 것만 펼쳐 본다 */
function renderRef() {
  const step = STEPS[S.cur];
  const d = S.data[step.id];
  const laterStep = step.part === 'request' ? STEPS[S.cur + 2] : null;
  const prevIdx = loadedBefore(S.cur);
  const prevCookies = prevIdx === -1 ? null : S.data[STEPS[prevIdx].id].cookies;
  const tokens = d.exchanges.flatMap((e) => e.tokens || []);
  const changes = (() => {
    if (!d.cookies || !prevCookies) return (d.cookies || []).length;
    const key = (c) => `${c.host}|${c.name}|${c.path}|${c.value}`;
    const a = new Set(prevCookies.map(key)); const b = new Set(d.cookies.map(key));
    return [...b].filter((k) => !a.has(k)).length + [...a].filter((k) => !b.has(k)).length;
  })();
  if (S.tab === 'jwt' && !tokens.length) S.tab = 'ex';
  const tab = (id, label, count, hide) => (hide ? '' : `<button type="button" role="tab" class="tab ${S.tab === id ? 'on' : ''}" data-tab="${id}" aria-selected="${S.tab === id}">${label}<span class="n">${count}</span></button>`);
  let body = '';
  if (S.tab === 'ex') {
    body = d.exchanges.map((ex) => exchangeHtml(ex, {
      part: SERVER_ACTORS.has(ex.actor) ? null : d.part,
      focus: FOCUS[step.id] || [],
      flash: S.flash?.tab === 'ex' ? S.flash : null,
      laterStep: laterStep ? `${S.cur + 3}. ${laterStep.title}` : '',
    })).join('');
  } else if (S.tab === 'jwt') {
    body = tokens.map(jwtHtml).join('');
  } else {
    body = d.cookies ? jarHtml(d.cookies, prevCookies) : '<p class="muted">쿠키 기록이 없습니다.</p>';
  }
  $('#ref').innerHTML = `
    <div class="ref-head"><span class="eyebrow">참고 자료</span><h3>이 단계에서 실제로 오간 데이터</h3>
      <p>꼭 읽을 필요는 없습니다. 확인 포인트의 "근거 보기"를 누르면 해당 줄을 강조합니다.</p></div>
    <div class="tabs" role="tablist">
      ${tab('ex', '요청·응답', d.exchanges.length)}${tab('jwt', 'JWT', tokens.length, !tokens.length)}${tab('jar', '쿠키 변화', changes)}
    </div>
    <div class="tab-body">${body}</div>`;
  $('#ref').querySelectorAll('[data-tab]').forEach((b) => b.addEventListener('click', () => { S.tab = b.dataset.tab; S.flash = null; renderRef(); }));
}

function showEvidence(ref) {
  S.tab = ref.tab;
  S.flash = ref;
  renderRef();
  const target = $('#ref .flash') || $('#ref .tab-body');
  target.classList.add('pulse');
  target.scrollIntoView({ block: 'center', behavior: 'smooth' });
}

function render(moved) {
  renderSide();
  if (moved) { S.tab = 'ex'; S.flash = null; }
  const stepping = S.cur !== -1 && S.run;
  document.body.classList.toggle('stepping', !!stepping);
  if (stepping) renderStep(); else { renderStart(); $('#ref').innerHTML = ''; }
  $('#restart').hidden = !S.run;
  if (moved) {
    // 좁은 화면에서는 위에 붙은 단계 띠 바로 아래로 본문 처음을 맞춘다
    const narrow = window.innerWidth <= 900;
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

/* 새로고침해도 진행 중인 시연을 이어서 보여 준다 */
(async function init() {
  const id = sessionStorage.getItem('demoRun');
  if (id) {
    try {
      adopt(await api('GET', `/api/runs/${id}`));
      const cur = Number(sessionStorage.getItem('demoCur'));
      S.cur = S.data[STEPS[cur]?.id] ? cur : 0;
    } catch {
      reset();
      sessionStorage.removeItem('demoRun');
    }
  }
  render();
  if (!S.run) loadPortals();
}());
