package com.tony.bookssso.assertion;

import java.time.Instant;

/**
 * 서명과 클레임 검증을 모두 통과한 JWT에서 꺼낸 값.
 */
public record VerifiedAssertion(
		String companyCode,
		String issuer,
		String subject,
		String name,
		String nonce,
		String jti,
		Instant expiresAt) {
}
