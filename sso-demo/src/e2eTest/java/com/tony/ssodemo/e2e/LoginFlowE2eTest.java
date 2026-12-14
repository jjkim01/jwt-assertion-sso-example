package com.tony.ssodemo.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import tools.jackson.databind.JsonNode;

/**
 * 고른 직원이 포털 로그인부터 전자책 서비스 첫 화면까지 가는 흐름.
 */
class LoginFlowE2eTest {

	static final DemoClient demo = new DemoClient();

	@BeforeAll
	static void stackIsRunning() {
		demo.requireRunningStack();
	}

	@Test
	void everyListedEmployeeReachesTheServiceAsThemselves() {
		for (JsonNode portal : demo.portals()) {
			String code = portal.path("code").asString();
			for (JsonNode employee : portal.path("employees")) {
				String id = employee.path("id").asString();
				DemoClient.Run run = demo.runToEnd(code, id);

				assertThat(run.state()).as("%s/%s", code, id).isEqualTo("finished");
				JsonNode assertion = run.claims("assertion").orElseThrow();
				assertThat(assertion.path("sub").asString()).isEqualTo(id);
				assertThat(assertion.path("iss").asString()).contains(code);
				assertThat(run.claims("id_token")).isPresent();
			}
		}
	}

	@Test
	void theSameEmployeeNumberAtAnotherCompanyIsAnotherAccount() {
		String first = demo.runToEnd("company-a", "E1024").claims("id_token").orElseThrow().path("sub").asString();
		String again = demo.runToEnd("company-a", "E1024").claims("id_token").orElseThrow().path("sub").asString();
		String other = demo.runToEnd("company-b", "E1024").claims("id_token").orElseThrow().path("sub").asString();

		assertThat(again).isEqualTo(first);
		assertThat(other).isNotEqualTo(first);
		assertThat(first).isNotEqualTo("E1024");
	}

	@Test
	void asksForConsentOnlyUntilTheEmployeeAgreesAndAgainAfterWithdrawing() {
		DemoClient.Run agreed = demo.runToEnd("company-a", "E2048");
		assertThat(demo.runToEnd("company-a", "E2048").sawConsentForm()).isFalse();

		assertThat(demo.withdraw(agreed).status()).isEqualTo(200);
		DemoClient.Run afterWithdrawal = demo.runToEnd("company-a", "E2048");

		assertThat(afterWithdrawal.sawConsentForm()).isTrue();
		assertThat(afterWithdrawal.state()).isEqualTo("finished");
		assertThat(demo.runToEnd("company-a", "E2048").sawConsentForm()).isFalse();
	}

	@Test
	void refusesToWithdrawBeforeTheLoginFinishes() {
		DemoClient.Run run = demo.start("company-a", "E1024");

		assertThat(demo.withdraw(run).status()).isEqualTo(409);
	}

	@Test
	void concurrentRunsKeepTheirServerToServerRecordsApart() throws Exception {
		String[][] picks = { { "company-a", "E1024" }, { "company-b", "E1024" }, { "company-a", "E2048" },
				{ "company-b", "E1024" }, { "company-a", "E1024" } };
		List<Future<DemoClient.Run>> runs = new ArrayList<>();
		try (ExecutorService pool = Executors.newFixedThreadPool(picks.length)) {
			for (String[] pick : picks) {
				runs.add(pool.submit(() -> demo.runToEnd(pick[0], pick[1])));
			}
		}

		for (Future<DemoClient.Run> future : runs) {
			DemoClient.Run run = future.get();
			assertThat(run.state()).isEqualTo("finished");
			assertThat(run.claims("assertion").orElseThrow().path("sub").asString()).isEqualTo(run.employee());
			for (JsonNode hop : run.hops().subList(1, run.hops().size())) {
				String path = DemoClient.path(hop.path("browser").get(0));
				int relayed = hop.path("serverToServer").size();
				switch (path) {
					case "/sso/issue" -> assertThat(relayed).as(path).isEqualTo(1);
					case "/login/oauth2/code/books-sso" -> assertThat(relayed).as(path).isBetween(1, 2);
					default -> assertThat(relayed).as(path).isZero();
				}
			}
		}
	}

	@Test
	void answersUnknownInputWithAMessage() {
		DemoClient.Reply unknownCompany = demo.post("/api/runs", "{\"portal\":\"company-x\",\"employee\":\"E1024\"}");
		DemoClient.Reply unknownEmployee = demo.post("/api/runs", "{\"portal\":\"company-a\",\"employee\":\"E0000\"}");
		DemoClient.Reply unknownRun = demo.get("/api/runs/no-such-run");

		assertThat(unknownCompany.status()).isEqualTo(400);
		assertThat(unknownEmployee.status()).isEqualTo(400);
		assertThat(unknownRun.status()).isEqualTo(404);
		assertThat(unknownRun.body().path("message").asString()).isNotBlank();
	}

}
