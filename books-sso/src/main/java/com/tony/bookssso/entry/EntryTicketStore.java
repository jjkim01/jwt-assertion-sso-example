package com.tony.bookssso.entry;

import com.tony.bookssso.BooksSsoProperties;
import com.tony.bookssso.assertion.VerifiedAssertion;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.UriComponentsBuilder;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Optional;

/**
 * 브라우저에 넘기는 1회용 진입 주소. 주소에는 JWT 대신 무작위 티켓만 담는다.
 */
@Repository
public class EntryTicketStore {

	/**
	 * 회사 포털이 응답을 받자마자 브라우저를 보내므로 짧게 둔다.
	 */
	static final Duration LIFETIME = Duration.ofSeconds(60);

	private static final SecureRandom RANDOM = new SecureRandom();

	private final JdbcClient jdbc;

	private final String entryUrl;

	private final Clock clock;

	public EntryTicketStore(JdbcClient jdbc, BooksSsoProperties properties, Clock clock) {
		this.jdbc = jdbc;
		this.entryUrl = properties.entryUrl();
		this.clock = clock;
	}

	/**
	 * @return 티켓을 붙인 진입 주소
	 */
	public String issue(VerifiedAssertion assertion) {
		String ticket = randomToken();
		jdbc.sql("""
				INSERT INTO entry_ticket (ticket_hash, company_code, issuer, subject, name, nonce, expires_at)
				VALUES (?, ?, ?, ?, ?, ?, ?)""")
				.params(hash(ticket), assertion.companyCode(), assertion.issuer(), assertion.subject(),
						assertion.name(), assertion.nonce(), clock.instant().plus(LIFETIME))
				.update();
		return UriComponentsBuilder.fromUriString(entryUrl).queryParam("ticket", ticket).build().toUriString();
	}

	/**
	 * 티켓을 쓴 것으로 표시하고 내용을 꺼낸다. 표시하는 UPDATE 한 번으로 판정해 같은 티켓은 한 번만 통과한다.
	 */
	@Transactional
	public Optional<EntryTicket> consume(String ticket) {
		String ticketHash = hash(ticket);
		Instant now = clock.instant();
		int claimed = jdbc.sql("UPDATE entry_ticket SET used_at = ? WHERE ticket_hash = ? AND used_at IS NULL AND expires_at > ?")
				.params(now, ticketHash, now)
				.update();
		if (claimed == 0) {
			return Optional.empty();
		}
		return jdbc.sql("SELECT company_code, issuer, subject, name, nonce FROM entry_ticket WHERE ticket_hash = ?")
				.param(ticketHash)
				.query((rs, row) -> new EntryTicket(rs.getString("company_code"), rs.getString("issuer"),
						rs.getString("subject"), rs.getString("name"), rs.getString("nonce")))
				.optional();
	}

	public int deleteExpired(Instant now) {
		return jdbc.sql("DELETE FROM entry_ticket WHERE expires_at < ?").param(now).update();
	}

	static String randomToken() {
		byte[] bytes = new byte[32];
		RANDOM.nextBytes(bytes);
		return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
	}

	/**
	 * DB에는 티켓의 해시만 둔다. DB 내용이 새어도 진입 주소를 만들 수 없다.
	 */
	private static String hash(String ticket) {
		try {
			byte[] digest = MessageDigest.getInstance("SHA-256").digest(ticket.getBytes(StandardCharsets.UTF_8));
			return HexFormat.of().formatHex(digest);
		}
		catch (NoSuchAlgorithmException ex) {
			throw new IllegalStateException(ex);
		}
	}

}
