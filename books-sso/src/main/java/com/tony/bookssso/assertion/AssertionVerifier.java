package com.tony.bookssso.assertion;

import com.nimbusds.jwt.JWTParser;
import com.tony.bookssso.BooksSsoProperties;
import com.tony.bookssso.assertion.InvalidAssertionException.Reason;
import com.tony.bookssso.company.CompanyRegistry;
import com.tony.bookssso.company.RegisteredCompany;
import org.springframework.security.oauth2.core.OAuth2TokenValidatorResult;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.BadJwtException;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestOperations;
import org.springframework.web.client.RestTemplate;

import java.text.ParseException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 회사 포털이 보낸 JWT를 검증한다.
 * 서명은 Spring Security의 NimbusJwtDecoder로 확인하고, 이 서비스가 정한 규칙(발급자와 키의 짝, aud, 수명, 필수 클레임)은 여기서 확인한다.
 */
@Component
public class AssertionVerifier {

	/**
	 * company-portal은 60초짜리 JWT를 만든다. 더 길게 만든 JWT는 가로채였을 때 쓸 수 있는 시간이 길어 받지 않는다.
	 */
	static final Duration MAX_LIFETIME = Duration.ofSeconds(60);

	/**
	 * 회사 서버와 시계가 조금 어긋나도 정상 JWT를 거절하지 않을 만큼만 허용한다.
	 */
	static final Duration CLOCK_SKEW = Duration.ofSeconds(10);

	private static final int MAX_CLAIM_LENGTH = 128;

	private final CompanyRegistry companies;

	private final Map<String, JwtDecoder> decodersByCompany;

	private final String audience;

	private final Clock clock;

	public AssertionVerifier(CompanyRegistry companies, BooksSsoProperties properties, Clock clock) {
		this.companies = companies;
		this.audience = properties.assertionAudience();
		this.clock = clock;
		this.decodersByCompany = decoders(companies);
	}

	/**
	 * JWKS는 JWT를 받은 요청 안에서 받아 오므로, 회사 서버가 느려도 오래 붙잡히지 않게 짧게 끊는다.
	 * Spring Security 7.2의 NimbusJwtDecoder는 HTTP 클라이언트로 RestOperations만 받아 제거 예정 경고를 끈다.
	 */
	@SuppressWarnings("removal")
	private static Map<String, JwtDecoder> decoders(CompanyRegistry companies) {
		SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
		requestFactory.setConnectTimeout(Duration.ofSeconds(2));
		requestFactory.setReadTimeout(Duration.ofSeconds(2));
		RestOperations jwksClient = new RestTemplate(requestFactory);
		return companies.all().stream()
				.collect(Collectors.toMap(RegisteredCompany::code, company -> decoder(company, jwksClient)));
	}

	/**
	 * 회사마다 그 회사의 JWKS만 보는 디코더를 따로 둔다. 키는 kid로 고르고, 서명 알고리즘은 RS256만 받는다.
	 * JWKS는 캐시하고, 모르는 kid가 오면 다시 받아 키 교체를 따라간다(Nimbus 기본 동작).
	 */
	@SuppressWarnings("removal")
	private static JwtDecoder decoder(RegisteredCompany company, RestOperations jwksClient) {
		NimbusJwtDecoder decoder = NimbusJwtDecoder.withJwkSetUri(company.jwksUri().toString())
				.jwsAlgorithm(SignatureAlgorithm.RS256)
				.restOperations(jwksClient)
				.build();
		// 디코더에는 서명 확인만 맡긴다. 클레임 규칙은 verify에서 이유를 나눠 확인한다
		decoder.setJwtValidator(jwt -> OAuth2TokenValidatorResult.success());
		return decoder;
	}

	public VerifiedAssertion verify(String assertion) {
		RegisteredCompany company = companies.findByIssuer(issuerBeforeVerification(assertion))
				.orElseThrow(() -> new InvalidAssertionException(Reason.UNREGISTERED_ISSUER, "등록되지 않은 발급자다"));
		Jwt jwt = verifySignature(company, assertion);

		if (!jwt.getAudience().contains(audience)) {
			throw new InvalidAssertionException(Reason.WRONG_AUDIENCE, "aud에 " + audience + "가 없다");
		}
		Instant expiresAt = jwt.getExpiresAt();
		if (expiresAt == null) {
			throw new InvalidAssertionException(Reason.MISSING_CLAIM, "exp가 없다");
		}
		Instant now = clock.instant();
		if (!expiresAt.isAfter(now.minus(CLOCK_SKEW))) {
			throw new InvalidAssertionException(Reason.EXPIRED, "만료된 JWT다");
		}
		if (expiresAt.isAfter(now.plus(MAX_LIFETIME).plus(CLOCK_SKEW))) {
			throw new InvalidAssertionException(Reason.LIFETIME_TOO_LONG, "exp가 " + MAX_LIFETIME.toSeconds() + "초보다 멀다");
		}
		return new VerifiedAssertion(
				company.code(),
				company.issuer(),
				requiredClaim(jwt, "sub"),
				jwt.getClaimAsString("name"),
				requiredClaim(jwt, "nonce"),
				requiredClaim(jwt, "jti"),
				expiresAt);
	}

	/**
	 * 서명을 확인하기 전에 iss를 읽는 것은 어느 회사의 키로 확인할지 고르기 위해서다.
	 * 이 값은 아직 믿을 수 없지만, 고른 회사의 키로 서명이 맞아야만 통과하므로 다른 회사의 iss를 적어도 소용없다.
	 */
	private static String issuerBeforeVerification(String assertion) {
		try {
			String issuer = JWTParser.parse(assertion).getJWTClaimsSet().getIssuer();
			if (issuer == null) {
				throw new InvalidAssertionException(Reason.MISSING_CLAIM, "iss가 없다");
			}
			return issuer;
		}
		catch (ParseException ex) {
			throw new InvalidAssertionException(Reason.MALFORMED, "JWT 형식이 아니다", ex);
		}
	}

	private Jwt verifySignature(RegisteredCompany company, String assertion) {
		try {
			return decodersByCompany.get(company.code()).decode(assertion);
		}
		catch (BadJwtException ex) {
			throw new InvalidAssertionException(Reason.INVALID_SIGNATURE, ex.getMessage(), ex);
		}
		// 그 밖의 JwtException(JWKS를 받지 못함)은 JWT 탓이 아니라 그대로 던져 서버 오류로 남긴다
	}

	private static String requiredClaim(Jwt jwt, String name) {
		Object value = jwt.getClaims().get(name);
		if (!(value instanceof String text) || text.isBlank()) {
			throw new InvalidAssertionException(Reason.MISSING_CLAIM, name + "가 없다");
		}
		if (text.length() > MAX_CLAIM_LENGTH) {
			throw new InvalidAssertionException(Reason.MALFORMED, name + "가 " + MAX_CLAIM_LENGTH + "자보다 길다");
		}
		return text;
	}

}
