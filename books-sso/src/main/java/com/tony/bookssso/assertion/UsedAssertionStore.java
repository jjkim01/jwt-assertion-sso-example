package com.tony.bookssso.assertion;

import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

import java.time.Instant;

/**
 * 한 번 받은 JWT의 jti를 만료 시각까지 기록한다. jti는 회사마다 따로 만들므로 iss와 묶어 기록한다.
 */
@Repository
public class UsedAssertionStore {

	private final JdbcClient jdbc;

	public UsedAssertionStore(JdbcClient jdbc) {
		this.jdbc = jdbc;
	}

	/**
	 * 기본키 중복으로 판정해, 같은 JWT가 동시에 두 번 들어와도 하나만 통과한다.
	 *
	 * @return 처음 쓰는 jti면 true
	 */
	public boolean markUsed(String issuer, String jti, Instant expiresAt) {
		try {
			jdbc.sql("INSERT INTO used_assertion (issuer, jti, expires_at) VALUES (?, ?, ?)")
					.params(issuer, jti, expiresAt)
					.update();
			return true;
		}
		catch (DuplicateKeyException ex) {
			return false;
		}
	}

	/**
	 * exp 검사는 시계 오차만큼 늦게 만료로 보므로, 그 시간까지 지난 jti 기록만 지운다. 더 일찍 지우면 아직 받아 주는
	 * JWT를 다시 쓸 수 있다.
	 */
	public int deleteExpired(Instant now) {
		return jdbc.sql("DELETE FROM used_assertion WHERE expires_at < ?")
				.param(now.minus(AssertionVerifier.CLOCK_SKEW))
				.update();
	}

}
