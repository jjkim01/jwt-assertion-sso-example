-- 한 번 받은 JWT. 같은 jti가 다시 오면 재전송으로 보고 거절한다
CREATE TABLE used_assertion (
    issuer     VARCHAR(255) NOT NULL,
    jti        VARCHAR(128) NOT NULL,
    expires_at DATETIME(6)  NOT NULL,
    PRIMARY KEY (issuer, jti),
    INDEX idx_used_assertion_expires_at (expires_at)
);

-- 1회용 진입 주소. 브라우저에는 티켓만 넘기고 검증한 JWT의 내용은 여기 둔다
CREATE TABLE entry_ticket (
    ticket_hash  CHAR(64)     NOT NULL PRIMARY KEY,
    company_code VARCHAR(64)  NOT NULL,
    issuer       VARCHAR(255) NOT NULL,
    subject      VARCHAR(128) NOT NULL,
    name         VARCHAR(128) NULL,
    nonce        VARCHAR(128) NOT NULL,
    expires_at   DATETIME(6)  NOT NULL,
    used_at      DATETIME(6)  NULL,
    INDEX idx_entry_ticket_expires_at (expires_at)
);
