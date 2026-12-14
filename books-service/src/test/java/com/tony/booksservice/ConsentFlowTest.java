package com.tony.booksservice;

import com.tony.booksservice.support.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.OidcLoginRequestPostProcessor;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.hamcrest.Matchers.containsString;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.oidcLogin;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.redirectedUrl;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * books-sso로 처음 로그인한 직원이 약관 동의를 거쳐 회원이 되는 흐름.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ConsentFlowTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	MemberStore members;

	@Test
	void sendsABrowserWithoutLoginToBooksSso() throws Exception {
		mvc.perform(get("/")).andExpect(status().isFound()).andExpect(redirectedUrl("/oauth2/authorization/books-sso"));
	}

	@Test
	void sendsTheBrowserToTheBooksSsoIssuerWithPkce() throws Exception {
		String location = mvc.perform(get("/oauth2/authorization/books-sso"))
				.andExpect(status().isFound())
				.andReturn().getResponse().getRedirectedUrl();

		assertTrue(location.startsWith("http://sso.localhost:9000/oauth2/authorize?"), location);
		assertTrue(location.contains("code_challenge="), location);
		assertTrue(location.contains("code_challenge_method=S256"), location);
	}

	@Test
	void asksAFirstTimeEmployeeForConsentBeforeCreatingAMember() throws Exception {
		String subject = newSubject();

		mvc.perform(get("/").with(employee(subject))).andExpect(redirectedUrl("/consent"));
		mvc.perform(get("/consent").with(employee(subject)))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("홍길동")));

		assertTrue(members.findBySsoSubject(subject).isEmpty());
	}

	@Test
	void doesNotCreateAMemberWithoutAgreeingToTheTerms() throws Exception {
		String subject = newSubject();

		mvc.perform(post("/consent").param("marketing", "true").with(employee(subject)).with(csrf()))
				.andExpect(status().isBadRequest());

		assertTrue(members.findBySsoSubject(subject).isEmpty());
	}

	@Test
	void createsTheMemberOnceTheEmployeeAgrees() throws Exception {
		String subject = newSubject();

		mvc.perform(post("/consent").param("terms", "true").with(employee(subject)).with(csrf()))
				.andExpect(redirectedUrl("/"));

		Member member = members.findBySsoSubject(subject).orElseThrow();
		assertEquals("company-a", member.companyCode());
		assertFalse(member.marketingAgreed());
		mvc.perform(get("/").with(employee(subject)))
				.andExpect(status().isOk())
				.andExpect(content().string(containsString("내 서재")));
	}

	@Test
	void asksForConsentAgainAfterTheEmployeeWithdraws() throws Exception {
		String subject = newSubject();
		mvc.perform(post("/consent").param("terms", "true").with(employee(subject)).with(csrf()));

		mvc.perform(post("/withdraw").with(employee(subject)).with(csrf())).andExpect(redirectedUrl("/"));

		assertTrue(members.findBySsoSubject(subject).isEmpty());
		mvc.perform(get("/").with(employee(subject))).andExpect(redirectedUrl("/consent"));
	}

	@Test
	void recordsTheOptionalMarketingConsent() throws Exception {
		String subject = newSubject();

		mvc.perform(post("/consent").param("terms", "true").param("marketing", "true").with(employee(subject)).with(csrf()));

		assertTrue(members.findBySsoSubject(subject).orElseThrow().marketingAgreed());
	}

	@Test
	void doesNotAskAgainAfterConsent() throws Exception {
		String subject = newSubject();
		mvc.perform(post("/consent").param("terms", "true").with(employee(subject)).with(csrf()));

		mvc.perform(get("/consent").with(employee(subject))).andExpect(redirectedUrl("/"));
	}

	/**
	 * books-sso가 발급한 ID 토큰으로 로그인한 상태. sub는 books-sso의 계정 ID다.
	 */
	private static OidcLoginRequestPostProcessor employee(String subject) {
		return oidcLogin().idToken(token -> token
				.subject(subject)
				.claim("name", "홍길동")
				.claim("company", "company-a"));
	}

	private static String newSubject() {
		return UUID.randomUUID().toString();
	}

}
