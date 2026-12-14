package com.tony.ssodemo.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

/**
 * 시연 화면의 공격 실습이 각각 정해진 검증에서 막히는지.
 */
class AttackE2eTest {

	static final DemoClient demo = new DemoClient();

	@BeforeAll
	static void stackIsRunning() {
		demo.requireRunningStack();
	}

	@ParameterizedTest
	@CsvSource({
			"replay, replayed",
			"alg-none, invalid_signature",
			"other-company-key, invalid_signature",
			"wrong-audience, wrong_audience",
			"expired, expired",
			"unknown-issuer, unregistered_issuer" })
	void rejectsATamperedAssertionAtTheMatchingCheck(String kind, String reason) {
		DemoClient.Run run = demo.start("company-a", "E1024");
		demo.nextUntil(run, "/sso/issue");

		DemoClient.Reply attack = demo.attack(run, kind);

		assertThat(attack.status()).isEqualTo(200);
		assertThat(attack.body().path("result").path("status").asInt()).isEqualTo(400);
		String body = attack.body().path("result").path("responseBody").asString();
		assertThat(DemoClient.json(body).path("error_description").asString()).isEqualTo(reason);
	}

	@Test
	void blocksAnEntryAddressStartedInAnotherBrowser() {
		DemoClient.Run run = demo.start("company-a", "E1024");
		demo.nextUntil(run, "/sso/issue");

		DemoClient.Reply attack = demo.attack(run, "login-csrf");

		assertThat(attack.body().path("result").path("status").asInt()).isEqualTo(403);
		String body = attack.body().path("result").path("responseBody").asString();
		assertThat(DemoClient.json(body).path("code").asString()).isEqualTo("nonce_mismatch");
	}

	@Test
	void blocksOpeningTheSameEntryAddressTwice() {
		DemoClient.Run run = demo.start("company-a", "E1024");
		assertThat(demo.attack(run, "reuse-entry").status()).as("진입 주소를 열기 전").isEqualTo(409);
		demo.nextUntil(run, "/sso/enter");

		DemoClient.Reply attack = demo.attack(run, "reuse-entry");

		assertThat(attack.body().path("result").path("status").asInt()).isEqualTo(400);
	}

	@Test
	void theOriginalLoginStillFinishesAfterEveryAttack() {
		DemoClient.Run run = demo.start("company-a", "E1024");
		demo.nextUntil(run, "/sso/issue");
		for (String kind : new String[] { "replay", "alg-none", "other-company-key", "wrong-audience", "expired",
				"unknown-issuer", "login-csrf" }) {
			demo.attack(run, kind);
		}
		demo.nextUntil(run, "/sso/enter");
		demo.attack(run, "reuse-entry");

		demo.finish(run);

		assertThat(run.state()).isEqualTo("finished");
		assertThat(demo.attack(run, "no-such-attack").status()).isEqualTo(404);
	}

}
