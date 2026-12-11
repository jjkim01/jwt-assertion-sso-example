-- 약관에 동의한 직원. 동의 전에는 행을 만들지 않는다. 이름은 두지 않고 로그인할 때 ID 토큰에서 읽는다
CREATE TABLE member (
    id               BIGINT      NOT NULL AUTO_INCREMENT PRIMARY KEY,
    sso_subject      CHAR(36)    NOT NULL,
    company_code     VARCHAR(64) NOT NULL,
    terms_agreed_at  DATETIME(6) NOT NULL,
    marketing_agreed BOOLEAN     NOT NULL,
    created_at       DATETIME(6) NOT NULL,
    UNIQUE KEY uk_member_sso_subject (sso_subject)
);
