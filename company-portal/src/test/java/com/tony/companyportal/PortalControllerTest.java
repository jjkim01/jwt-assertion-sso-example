package com.tony.companyportal;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.restclient.test.autoconfigure.AutoConfigureMockRestServiceServer;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReference;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.user;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = "company-portal.signing-key.path=build/tmp/test-keys/company-a.json")
@AutoConfigureMockMvc
@AutoConfigureMockRestServiceServer
class PortalControllerTest {

	private static final String NONCE = "b81fQ2xkZ3VvY2F0aW9uLW5vbmNl";

	private static final String ENTRY_URL = "http://sso.localhost:9000/sso/enter?ticket=one-time-ticket";

	@Autowired
	MockMvc mvc;

	@Autowired
	MockRestServiceServer booksSso;

	@Autowired
	RSAKey signingKey;

	@Test
	void publishesOnlyThePublicSigningKey() throws Exception {
		String body = mvc.perform(get("/.well-known/jwks.json"))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();

		Map<String, Object> key = JWKSet.parse(body).getKeys().getFirst().toJSONObject();
		assertEquals("RSA", key.get("kty"));
		assertEquals("company-a-2026-12", key.get("kid"));
		assertEquals("sig", key.get("use"));
		assertEquals("RS256", key.get("alg"));
		for (String privatePart : List.of("d", "p", "q", "dp", "dq", "qi")) {
			assertFalse(key.containsKey(privatePart), privatePart);
		}
	}

	@Test
	void sendsTheSignedJwtServerToServerAndRedirectsTheEmployeeToTheEntryUrl() throws Exception {
		AtomicReference<String> sentAssertion = new AtomicReference<>();
		booksSso.expect(requestTo("http://localhost:9000/sso/assertion"))
				.andExpect(method(HttpMethod.POST))
				.andExpect(request -> sentAssertion.set(formValue(request.getBody().toString(), "assertion")))
				.andRespond(withSuccess("{\"entry_url\":\"" + ENTRY_URL + "\"}", MediaType.APPLICATION_JSON));

		mvc.perform(get("/sso/issue").param("nonce", NONCE).with(user("E1024")))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl(ENTRY_URL));

		booksSso.verify();
		Jwt jwt = NimbusJwtDecoder.withPublicKey(signingKey.toRSAPublicKey()).build().decode(sentAssertion.get());
		assertEquals("E1024", jwt.getSubject());
		assertEquals(NONCE, jwt.getClaimAsString("nonce"));
	}

	@Test
	void showsTheTestEmployeesOnTheFirstPage() throws Exception {
		mvc.perform(get("/"))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("Company A 복지 포털")))
				.andExpect(content().string(containsString("홍길동")));
	}

	@Test
	void asksForLoginBeforeIssuing() throws Exception {
		mvc.perform(get("/sso/issue").param("nonce", NONCE))
				.andExpect(status().is3xxRedirection())
				.andExpect(redirectedUrl("/login"));
	}

	@Test
	void rejectsANonceThatBooksSsoCouldNotHaveMade() throws Exception {
		mvc.perform(get("/sso/issue").param("nonce", "<script>").with(user("E1024")))
				.andExpect(status().isBadRequest())
				.andExpect(content().string("nonce 형식이 올바르지 않습니다"));
	}

	@Test
	void showsAnErrorWhenBooksSsoRejectsTheJwt() throws Exception {
		booksSso.expect(requestTo("http://localhost:9000/sso/assertion"))
				.andRespond(withStatus(HttpStatus.BAD_REQUEST));

		mvc.perform(get("/sso/issue").param("nonce", NONCE).with(user("E1024")))
				.andExpect(status().isBadGateway())
				.andExpect(content().string("전자책 서비스에 연결하지 못했습니다"));
	}

	@Test
	void doesNotFollowAnAddressOtherThanTheBooksSsoEntryUrl() throws Exception {
		booksSso.expect(requestTo("http://localhost:9000/sso/assertion"))
				.andRespond(withSuccess("{\"entry_url\":\"https://elsewhere.example/\"}", MediaType.APPLICATION_JSON));

		mvc.perform(get("/sso/issue").param("nonce", NONCE).with(user("E1024")))
				.andExpect(status().isBadGateway());
	}

	private static String formValue(String form, String name) {
		String encoded = UriComponentsBuilder.newInstance().query(form).build().getQueryParams().getFirst(name);
		return URLDecoder.decode(encoded, StandardCharsets.UTF_8);
	}

}
