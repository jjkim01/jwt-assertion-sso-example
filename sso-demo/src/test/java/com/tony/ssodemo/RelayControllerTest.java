package com.tony.ssodemo;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.net.URI;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.web.server.ResponseStatusException;

class RelayControllerTest {

	static final URI BOOKS_SSO = URI.create("http://books-sso:9000");

	@Test
	void forwardsThePathAndQueryToBooksSso() {
		assertEquals(URI.create("http://books-sso:9000/oauth2/token?a=1&b=%2F"),
				RelayController.forwardUri(BOOKS_SSO, "/oauth2/token", "a=1&b=%2F"));
	}

	@ParameterizedTest
	@ValueSource(strings = { "//company-b:8082/.well-known/jwks.json", "/../admin", "/sso/..", "relative", "/a\\b" })
	void refusesPathsThatCouldLeaveBooksSso(String path) {
		assertThrows(ResponseStatusException.class, () -> RelayController.forwardUri(BOOKS_SSO, path, null));
	}

}
