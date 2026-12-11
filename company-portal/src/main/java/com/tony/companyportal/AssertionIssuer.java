package com.tony.companyportal;

import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/**
 * 로그인한 직원의 신원을 books-sso에 보낼 JWT로 서명한다.
 */
@Component
public class AssertionIssuer {

	/**
	 * JWT는 만들자마자 서버 간 요청 한 번으로 쓰므로 길게 둘 이유가 없다. books-sso도 60초를 넘는 JWT는 받지 않는다.
	 */
	static final Duration LIFETIME = Duration.ofSeconds(60);

	private final JwtEncoder jwtEncoder;

	private final PortalProperties properties;

	private final Clock clock;

	public AssertionIssuer(JwtEncoder jwtEncoder, PortalProperties properties, Clock clock) {
		this.jwtEncoder = jwtEncoder;
		this.properties = properties;
		this.clock = clock;
	}

	public String issue(PortalProperties.Employee employee, String nonce) {
		Instant now = clock.instant();
		JwtClaimsSet claims = JwtClaimsSet.builder()
				.issuer(properties.issuer())
				.subject(employee.id())
				.audience(List.of(properties.booksSso().audience()))
				.issuedAt(now)
				.expiresAt(now.plus(LIFETIME))
				.id(UUID.randomUUID().toString())
				.claim("nonce", nonce)
				.claim("name", employee.name())
				.build();
		JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256)
				.keyId(properties.signingKey().kid())
				.build();
		return jwtEncoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
	}

}
