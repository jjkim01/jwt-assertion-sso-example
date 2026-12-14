package com.tony.bookssso;

import com.jayway.jsonpath.JsonPath;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.JWTParser;
import com.tony.bookssso.account.SsoPrincipal;
import com.tony.bookssso.support.IntegrationTest;
import com.tony.bookssso.support.TestCompanies.Assertion;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.util.List;

import static com.tony.bookssso.support.TestCompanies.COMPANY_B_ISSUER;
import static com.tony.bookssso.support.TestCompanies.COMPANY_B_KEY;
import static com.tony.bookssso.support.TestCompanies.companyAEmployee;
import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.httpBasic;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 브라우저가 지나가는 흐름: /sso/start에서 nonce를 받고, 회사 포털이 보낸 JWT로 진입 주소를 연 뒤, books-service가 OIDC로 로그인한다.
 */
class EntryFlowTest extends IntegrationTest {

	private static final String REDIRECT_URI = "http://books.localhost:8080/login/oauth2/code/books-sso";

	/**
	 * Spring Authorization Server 7은 authorization_code에 PKCE를 기본으로 요구한다(RFC 7636 부록 B의 예시 값).
	 */
	private static final String CODE_VERIFIER = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk";

	private static final String CODE_CHALLENGE = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM";

	@Autowired
	MockMvc mvc;

	@Test
	void startPlantsANonceInTheBrowserAndSendsItToTheCompanyPortal() throws Exception {
		MockHttpServletResponse response = mvc.perform(get("/sso/start").param("company", "company-a"))
				.andExpect(status().isFound())
				.andReturn().getResponse();

		String location = response.getRedirectedUrl();
		assertTrue(location.startsWith("http://company-a.localhost:8081/sso/issue?nonce="), location);
		String nonce = UriComponentsBuilder.fromUriString(location).build().getQueryParams().getFirst("nonce");
		Cookie cookie = response.getCookie("SSO_NONCE");
		assertEquals(nonce, cookie.getValue());
		assertTrue(cookie.isHttpOnly());
		assertEquals("/sso/enter", cookie.getPath());
	}

	@Test
	void startRejectsAnUnregisteredCompany() throws Exception {
		mvc.perform(get("/sso/start").param("company", "unknown"))
				.andExpect(status().isNotFound())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.detail").value("등록되지 않은 회사입니다"))
				.andExpect(jsonPath("$.code").value("unknown_company"));
	}

	@Test
	void entryLogsTheEmployeeInWhenTheBrowserHoldsTheSameNonce() throws Exception {
		Assertion assertion = companyAEmployee().subject("E-login");
		String entryUrl = entryUrlFor(assertion);

		MvcResult result = mvc.perform(get(entryUrl).cookie(new Cookie("SSO_NONCE", assertion.nonce())))
				.andExpect(status().isFound())
				.andExpect(redirectedUrl("http://books.localhost:8080/oauth2/authorization/books-sso"))
				.andReturn();

		SsoPrincipal principal = loggedIn(result);
		assertEquals("company-a", principal.companyCode());
		assertEquals("홍길동", principal.name());
	}

	@Test
	void entryUrlWorksOnlyOnce() throws Exception {
		Assertion assertion = companyAEmployee();
		String entryUrl = entryUrlFor(assertion);
		mvc.perform(get(entryUrl).cookie(new Cookie("SSO_NONCE", assertion.nonce()))).andExpect(status().isFound());

		mvc.perform(get(entryUrl).cookie(new Cookie("SSO_NONCE", assertion.nonce())))
				.andExpect(status().isBadRequest())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.detail").value("만료되었거나 이미 쓴 진입 주소입니다"))
				.andExpect(jsonPath("$.code").value("invalid_ticket"));
	}

	@Test
	void entryRefusesAnEntryUrlStartedInAnotherBrowser() throws Exception {
		// 공격자가 자기 브라우저에서 받은 진입 주소를 피해자 브라우저에서 열게 한다. 피해자 브라우저에는 다른 nonce가 있다
		String attackersEntryUrl = entryUrlFor(companyAEmployee().subject("E-attacker"));

		MvcResult result = mvc.perform(get(attackersEntryUrl).cookie(new Cookie("SSO_NONCE", "victims-own-nonce")))
				.andExpect(status().isForbidden())
				.andExpect(content().contentType(MediaType.APPLICATION_PROBLEM_JSON))
				.andExpect(jsonPath("$.detail").value("이 브라우저에서 시작한 로그인이 아닙니다"))
				.andExpect(jsonPath("$.code").value("nonce_mismatch"))
				// 거절해도 쿠키를 지워 같은 nonce로 다시 시도하지 못하게 한다
				.andExpect(header().string("Set-Cookie", containsString("SSO_NONCE=;")))
				.andReturn();

		assertNull(result.getRequest().getSession(false));
	}

	@Test
	void entryRefusesABrowserWithoutANonce() throws Exception {
		String attackersEntryUrl = entryUrlFor(companyAEmployee().subject("E-attacker"));

		mvc.perform(get(attackersEntryUrl)).andExpect(status().isForbidden());
	}

	@Test
	void createsAnAccountOnFirstEntryAndReusesItAfterwards() throws Exception {
		String first = enter(companyAEmployee().subject("E-jit")).accountId();
		String second = enter(companyAEmployee().subject("E-jit")).accountId();

		assertEquals(first, second);
	}

	@Test
	void theSameEmployeeIdAtAnotherCompanyIsAnotherAccount() throws Exception {
		String companyA = enter(companyAEmployee().subject("E-shared")).accountId();
		String companyB = enter(companyAEmployee().subject("E-shared").issuer(COMPANY_B_ISSUER).signedWith(COMPANY_B_KEY)).accountId();

		assertNotEquals(companyA, companyB);
	}

	@Test
	void booksServiceLogsInWithStandardOidcWithoutAnotherScreen() throws Exception {
		Assertion assertion = companyAEmployee().subject("E-oidc");
		MvcResult entered = mvc.perform(get(entryUrlFor(assertion)).cookie(new Cookie("SSO_NONCE", assertion.nonce())))
				.andReturn();
		MockHttpSession session = (MockHttpSession) entered.getRequest().getSession(false);
		String accountId = loggedIn(entered).accountId();

		String callback = mvc.perform(get(authorizationRequest()).session(session))
				.andExpect(status().isFound())
				.andReturn().getResponse().getRedirectedUrl();
		assertTrue(callback.startsWith(REDIRECT_URI + "?code="), callback);
		String code = UriComponentsBuilder.fromUriString(callback).build().getQueryParams().getFirst("code");

		String tokenResponse = mvc.perform(post("/oauth2/token")
						.with(httpBasic("books-service", "books-service-secret"))
						.param("grant_type", "authorization_code")
						.param("code", code)
						.param("redirect_uri", REDIRECT_URI)
						.param("code_verifier", CODE_VERIFIER))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		JWTClaimsSet idToken = JWTParser.parse(JsonPath.<String>read(tokenResponse, "$.id_token")).getJWTClaimsSet();

		assertEquals("http://sso.localhost:9000", idToken.getIssuer());
		assertEquals(accountId, idToken.getSubject());
		assertEquals(List.of("books-service"), idToken.getAudience());
		assertEquals("홍길동", idToken.getStringClaim("name"));
		assertEquals("company-a", idToken.getStringClaim("company"));
	}

	@Test
	void authorizationEndpointRefusesABrowserThatDidNotEnterThroughACompanyPortal() throws Exception {
		mvc.perform(get(authorizationRequest())).andExpect(status().isUnauthorized());
	}

	/**
	 * books-service가 브라우저를 보내는 인가 요청. 인가 엔드포인트는 GET 파라미터를 쿼리 문자열에서 읽는다.
	 */
	private static URI authorizationRequest() {
		return UriComponentsBuilder.fromPath("/oauth2/authorize")
				.queryParam("response_type", "code")
				.queryParam("client_id", "books-service")
				.queryParam("scope", "openid profile")
				.queryParam("redirect_uri", REDIRECT_URI)
				.queryParam("state", "state-1")
				.queryParam("nonce", "oidc-nonce")
				.queryParam("code_challenge", CODE_CHALLENGE)
				.queryParam("code_challenge_method", "S256")
				.encode()
				.build()
				.toUri();
	}

	private String entryUrlFor(Assertion assertion) throws Exception {
		String body = mvc.perform(post("/sso/assertion").param("assertion", assertion.sign()))
				.andExpect(status().isOk())
				.andReturn().getResponse().getContentAsString();
		return JsonPath.read(body, "$.entry_url");
	}

	private SsoPrincipal enter(Assertion assertion) throws Exception {
		return loggedIn(mvc.perform(get(entryUrlFor(assertion)).cookie(new Cookie("SSO_NONCE", assertion.nonce())))
				.andExpect(status().isFound())
				.andReturn());
	}

	private static SsoPrincipal loggedIn(MvcResult result) {
		SecurityContext context = (SecurityContext) result.getRequest().getSession(false)
				.getAttribute(HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY);
		return (SsoPrincipal) context.getAuthentication().getPrincipal();
	}

}
