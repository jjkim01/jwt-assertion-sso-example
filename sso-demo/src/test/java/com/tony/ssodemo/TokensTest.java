package com.tony.ssodemo;

import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import org.junit.jupiter.api.Test;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class TokensTest {

	private final String jwt = new PlainJWT(new JWTClaimsSet.Builder().subject("E1024").build()).serialize();

	@Test
	void findsAssertionInFormBody() {
		String form = "assertion=" + URLEncoder.encode(jwt, StandardCharsets.UTF_8);

		assertThat(Tokens.find(form, null)).singleElement().satisfies(token -> {
			assertThat(token.label()).isEqualTo("assertion");
			assertThat(token.claims()).containsEntry("sub", "E1024");
		});
	}

	@Test
	void findsTokensInTokenResponse() {
		String response = "{\"access_token\":\"" + jwt + "\",\"token_type\":\"Bearer\",\"id_token\":\"" + jwt + "\"}";

		assertThat(Tokens.find(null, response)).extracting(Tokens.Decoded::label)
				.containsExactly("access_token", "id_token");
	}

	@Test
	void ignoresValuesThatAreNotJwt() {
		assertThat(Tokens.find("assertion=not-a-jwt", "{\"access_token\":\"opaque\"}")).isEmpty();
	}

}
