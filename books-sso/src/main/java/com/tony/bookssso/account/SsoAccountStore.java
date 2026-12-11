package com.tony.bookssso.account;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

/**
 * 회사 직원과 books-sso 계정의 연결. 직원 명단을 미리 받지 않고 처음 들어올 때 만든다(JIT 프로비저닝).
 * 직원 ID(sub)는 회사 안에서만 유일하므로 iss와 묶어 찾는다.
 */
@Repository
public class SsoAccountStore {

	private final JdbcClient jdbc;

	private final Clock clock;

	public SsoAccountStore(JdbcClient jdbc, Clock clock) {
		this.jdbc = jdbc;
		this.clock = clock;
	}

	/**
	 * @return 계정 ID
	 */
	public String findOrCreate(String companyCode, String issuer, String subject) {
		return find(issuer, subject).orElseGet(() -> create(companyCode, issuer, subject));
	}

	private String create(String companyCode, String issuer, String subject) {
		String id = UUID.randomUUID().toString();
		try {
			jdbc.sql("INSERT INTO sso_account (id, company_code, issuer, subject, created_at) VALUES (?, ?, ?, ?, ?)")
					.params(id, companyCode, issuer, subject, clock.instant())
					.update();
			return id;
		}
		catch (DuplicateKeyException ex) {
			// 같은 직원의 첫 진입이 동시에 두 번 들어와 다른 요청이 먼저 만들었다
			return find(issuer, subject).orElseThrow();
		}
	}

	private Optional<String> find(String issuer, String subject) {
		return jdbc.sql("SELECT id FROM sso_account WHERE issuer = ? AND subject = ?")
				.params(issuer, subject)
				.query(String.class)
				.optional();
	}

}
