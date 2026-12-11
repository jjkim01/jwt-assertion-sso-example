-- 회사 직원과 books-sso 계정의 연결. 직원 ID(subject)는 회사 안에서만 유일하므로 issuer와 묶는다.
-- 이름 같은 개인정보는 두지 않고, 로그인할 때 받은 값을 ID 토큰으로만 넘긴다
CREATE TABLE sso_account (
    id           CHAR(36)     NOT NULL PRIMARY KEY,
    company_code VARCHAR(64)  NOT NULL,
    issuer       VARCHAR(255) NOT NULL,
    subject      VARCHAR(128) NOT NULL,
    created_at   DATETIME(6)  NOT NULL,
    UNIQUE KEY uk_sso_account_issuer_subject (issuer, subject)
);
