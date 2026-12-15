package com.tony.bookssso;

import com.nimbusds.jose.jwk.RSAKey;
import com.tony.bookssso.assertion.UsedAssertionStore;
import com.tony.bookssso.support.IntegrationTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.time.Instant;

import static com.tony.bookssso.support.TestCompanies.COMPANY_A_ISSUER;
import static com.tony.bookssso.support.TestCompanies.COMPANY_B_KEY;
import static com.tony.bookssso.support.TestCompanies.companyAEmployee;
import static org.hamcrest.Matchers.startsWith;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * README의 검증 항목마다 그 검증 하나만 어긴 JWT를 보내, 정해 둔 이유로 거절되는지 확인한다.
 */
class AssertionEndpointTest extends IntegrationTest {

	@Autowired
	MockMvc mvc;

	@Autowired
	UsedAssertionStore usedAssertions;

	@Test
	void returnsAOneTimeEntryUrlForAValidJwt() throws Exception {
		send(companyAEmployee().sign())
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.entry_url", startsWith("http://sso.localhost:9000/sso/enter?ticket=")));
	}

	@Test
	void rejectsAnUnsignedJwtWithAlgNone() throws Exception {
		expectRejected(companyAEmployee().unsigned(), "invalid_signature");
	}

	@Test
	void rejectsAJwtSignedWithHs256UsingThePublicKeyAsTheSecret() throws Exception {
		expectRejected(companyAEmployee().hmacSignedWithPublicKey(), "invalid_signature");
	}

	@Test
	void rejectsAnUnregisteredIssuer() throws Exception {
		expectRejected(companyAEmployee().issuer("https://unknown.example").sign(), "unregistered_issuer");
	}

	@Test
	void rejectsAJwtMeantForAnotherService() throws Exception {
		expectRejected(companyAEmployee().audience("https://other-service.example/sso/assertion").sign(), "wrong_audience");
	}

	@Test
	void rejectsAnExpiredJwt() throws Exception {
		expectRejected(companyAEmployee().expiresAt(Instant.now().minusSeconds(30)).sign(), "expired");
	}

	@Test
	void rejectsAJwtThatLivesLongerThanSixtySeconds() throws Exception {
		expectRejected(companyAEmployee().expiresAt(Instant.now().plusSeconds(3600)).sign(), "lifetime_too_long");
	}

	@Test
	void rejectsTheSameJwtSentTwice() throws Exception {
		String jwt = companyAEmployee().sign();
		send(jwt).andExpect(status().isOk());

		expectRejected(jwt, "replayed");
	}

	@Test
	void keepsTheJtiOfAJwtStillAcceptedWithinTheClockSkewAfterCleanup() throws Exception {
		// exp가 지났어도 시계 오차 10초 안이면 받는다. 그동안 jti 기록이 지워지면 같은 JWT를 다시 쓸 수 있다
		String jwt = companyAEmployee().expiresAt(Instant.now().minusSeconds(5)).sign();
		send(jwt).andExpect(status().isOk());

		usedAssertions.deleteExpired(Instant.now());

		expectRejected(jwt, "replayed");
	}

	@Test
	void rejectsCompanyBSigningAJwtInTheNameOfCompanyA() throws Exception {
		// company-b가 자기 키로 서명하면서 iss와 kid를 company-a로 적었다
		RSAKey companyBKeyWithCompanyAKid = new RSAKey.Builder(COMPANY_B_KEY).keyID("company-a-2026-12").build();
		String jwt = companyAEmployee().issuer(COMPANY_A_ISSUER).signedWith(companyBKeyWithCompanyAKid).sign();

		expectRejected(jwt, "invalid_signature");
	}

	@Test
	void rejectsAJwtWithoutNonce() throws Exception {
		expectRejected(companyAEmployee().nonce(null).sign(), "missing_claim");
	}

	@Test
	void rejectsAValueThatIsNotAJwt() throws Exception {
		expectRejected("not-a-jwt", "malformed");
	}

	private ResultActions send(String assertion) throws Exception {
		return mvc.perform(post("/sso/assertion").param("assertion", assertion));
	}

	private void expectRejected(String assertion, String reason) throws Exception {
		send(assertion)
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.error").value("invalid_grant"))
				.andExpect(jsonPath("$.error_description").value(reason));
	}

}
