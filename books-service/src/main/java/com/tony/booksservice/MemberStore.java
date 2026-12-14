package com.tony.booksservice;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Optional;

@Repository
public class MemberStore {

	private final JdbcClient jdbc;

	public MemberStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	public Optional<Member> findBySsoSubject(String ssoSubject) {
		return jdbc.sql("""
				SELECT id, sso_subject, company_code, terms_agreed_at, marketing_agreed
				FROM member WHERE sso_subject = ?""")
				.param(ssoSubject)
				.query((rs, row) -> new Member(rs.getLong("id"), rs.getString("sso_subject"), rs.getString("company_code"),
						rs.getTimestamp("terms_agreed_at").toInstant(), rs.getBoolean("marketing_agreed")))
				.optional();
	}

	/**
	 * 같은 직원이 동의 화면을 두 번 제출해도 회원은 하나만 남는다.
	 */
	public void createIfAbsent(String ssoSubject, String companyCode, boolean marketingAgreed, Instant agreedAt) {
		try {
			jdbc.sql("""
					INSERT INTO member (sso_subject, company_code, terms_agreed_at, marketing_agreed, created_at)
					VALUES (?, ?, ?, ?, ?)""")
					.params(ssoSubject, companyCode, agreedAt, marketingAgreed, agreedAt)
					.update();
		}
		catch (DuplicateKeyException ex) {
			// 먼저 제출한 동의를 그대로 둔다
		}
	}

	/**
	 * 동의를 철회하면 회원 정보를 지운다. 다음에 들어오면 처음 온 직원처럼 동의를 다시 받는다.
	 */
	public void deleteBySsoSubject(String ssoSubject) {
		jdbc.sql("DELETE FROM member WHERE sso_subject = ?").param(ssoSubject).update();
	}

}
