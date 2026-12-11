package com.tony.companyportal;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.net.URI;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class AssertionIssuerTest {

	private static final Instant NOW = Instant.parse("2026-12-11T00:00:00Z");

	private final RSAKey key = generateKey();

	private final PortalProperties.Employee employee = new PortalProperties.Employee("E1024", "password", "홍길동");

	private final AssertionIssuer issuer = new AssertionIssuer(
			new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(key))),
			properties(),
			Clock.fixed(NOW, ZoneOffset.UTC));

	@Test
	void signsTheEmployeeIdentityForBooksSsoWithTheNonce() throws Exception {
		Jwt jwt = decodeWithPublicKey(issuer.issue(employee, "nonce-from-books-sso"));

		assertEquals("https://company-a.example", jwt.getClaimAsString("iss"));
		assertEquals("E1024", jwt.getSubject());
		assertEquals(List.of("http://sso.localhost:9000/sso/assertion"), jwt.getAudience());
		assertEquals("nonce-from-books-sso", jwt.getClaimAsString("nonce"));
		assertEquals("홍길동", jwt.getClaimAsString("name"));
		assertEquals("RS256", jwt.getHeaders().get("alg"));
		assertEquals("company-a-2026-12", jwt.getHeaders().get("kid"));
	}

	@Test
	void expiresWithinSixtySeconds() throws Exception {
		Jwt jwt = decodeWithPublicKey(issuer.issue(employee, "nonce-from-books-sso"));

		assertEquals(NOW.plusSeconds(60), jwt.getExpiresAt());
	}

	@Test
	void givesEveryJwtANewJti() throws Exception {
		Jwt first = decodeWithPublicKey(issuer.issue(employee, "nonce-from-books-sso"));
		Jwt second = decodeWithPublicKey(issuer.issue(employee, "nonce-from-books-sso"));

		assertNotEquals(first.getId(), second.getId());
	}

	private Jwt decodeWithPublicKey(String token) throws Exception {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withPublicKey(key.toRSAPublicKey()).build();
		// 만료 검사는 시스템 시각 기준이라, 고정 시각으로 만든 JWT의 서명과 내용만 확인한다
		decoder.setJwtValidator(jwt -> OAuth2TokenValidatorResult.success());
		return decoder.decode(token);
	}

	private static PortalProperties properties() {
		return new PortalProperties("company-a", "Company A 복지 포털", "https://company-a.example",
				new PortalProperties.SigningKey(Path.of("unused"), "company-a-2026-12"),
				new PortalProperties.BooksSso(URI.create("http://sso.localhost:9000"), URI.create("http://localhost:9000")),
				List.of());
	}

	private static RSAKey generateKey() {
		try {
			return new RSAKeyGenerator(2048).keyID("company-a-2026-12").generate();
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

}
