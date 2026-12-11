package com.tony.bookssso.assertion;

import com.tony.bookssso.assertion.InvalidAssertionException.Reason;
import com.tony.bookssso.entry.EntryTicketStore;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 회사 포털이 서버 간 요청으로 JWT를 보내는 곳. 검증을 통과하면 브라우저에 넘길 1회용 진입 주소를 돌려준다.
 */
@RestController
class AssertionController {

	private static final Logger log = LoggerFactory.getLogger(AssertionController.class);

	private final AssertionVerifier verifier;

	private final UsedAssertionStore usedAssertions;

	private final EntryTicketStore entryTickets;

	AssertionController(AssertionVerifier verifier, UsedAssertionStore usedAssertions, EntryTicketStore entryTickets) {
		this.verifier = verifier;
		this.usedAssertions = usedAssertions;
		this.entryTickets = entryTickets;
	}

	@PostMapping("/sso/assertion")
	Map<String, String> exchange(@RequestParam String assertion) {
		VerifiedAssertion verified = verifier.verify(assertion);
		// 서명이 맞는 JWT만 기록한다. 서명이 틀린 JWT의 jti로 정상 JWT를 미리 막는 일을 피한다
		if (!usedAssertions.markUsed(verified.issuer(), verified.jti(), verified.expiresAt())) {
			throw new InvalidAssertionException(Reason.REPLAYED, "이미 쓴 jti다");
		}
		return Map.of("entry_url", entryTickets.issue(verified));
	}

	/**
	 * 응답 형식은 OAuth 2.0 토큰 엔드포인트의 오류 응답(RFC 6749 5.2)을 따른다.
	 */
	@ExceptionHandler(InvalidAssertionException.class)
	ResponseEntity<Map<String, String>> rejected(InvalidAssertionException ex) {
		log.warn("[ASSERTION] rejected reason={} detail={}", ex.reason().code(), ex.getMessage());
		return ResponseEntity.status(HttpStatus.BAD_REQUEST)
				.body(Map.of("error", "invalid_grant", "error_description", ex.reason().code()));
	}

}
