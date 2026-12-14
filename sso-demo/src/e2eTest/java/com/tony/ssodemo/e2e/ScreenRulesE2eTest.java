package com.tony.ssodemo.e2e;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import java.time.Instant;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import tools.jackson.databind.JsonNode;

/**
 * 시연 화면(app.js)은 서버의 시간 규칙을 다시 적어 설명과 실패 이유를 만든다. 서버를 바꾸고 화면을 그대로 두면
 * 화면이 틀린 규칙을 가르치게 되므로, 화면에 적힌 값과 서버의 실제 동작이 같은지 확인한다.
 */
class ScreenRulesE2eTest {

	static final DemoClient demo = new DemoClient();

	static String script;

	@BeforeAll
	static void loadScreen() {
		demo.requireRunningStack();
		script = demo.staticText("/app.js");
	}

	@Test
	void theNonceCookieLivesAsLongAsTheScreenSays() {
		DemoClient.Run run = demo.start("company-a", "E1024");
		demo.nextUntil(run, "/sso/start");

		String cookie = run.exchangeTo("/sso/start").orElseThrow().path("responseHeaders").valueStream()
				.filter(header -> header.path("name").asString().equalsIgnoreCase("Set-Cookie"))
				.map(header -> header.path("value").asString())
				.filter(value -> value.startsWith("SSO_NONCE="))
				.findFirst().orElseThrow();

		assertThat(cookie).contains("Max-Age=" + constant("NONCE_SEC") + ";");
	}

	@Test
	void thePortalsAssertionExpiresWithinTheLifetimeTheScreenChecks() {
		DemoClient.Run run = demo.start("company-a", "E1024");
		demo.nextUntil(run, "/sso/issue");

		JsonNode relayed = run.hops().getLast().path("serverToServer").get(0);
		Instant received = Instant.parse(relayed.path("receivedAt").asString());
		Instant expires = Instant.ofEpochSecond(run.claims("assertion").orElseThrow().path("exp").asLong());
		Matcher rule = Pattern.compile("exp \\* 1000 - received <= ([\\d_]+)").matcher(script);

		assertThat(rule.find()).as("화면의 exp 확인 규칙").isTrue();
		assertThat(Duration.between(received, expires).toMillis())
				.isLessThanOrEqualTo(Long.parseLong(rule.group(1).replace("_", "")));
	}

	/**
	 * 진입 주소가 실제로 만료되기를 기다리므로 화면에 적힌 시간(시연용 10분)만큼 걸린다. -Pe2e.slow=true일 때만 돌린다.
	 */
	@Test
	@EnabledIfSystemProperty(named = "e2e.slow", matches = "true")
	void theEntryAddressExpiresWhenTheScreenSaysItDoes() throws InterruptedException {
		long lifetime = constant("TICKET_SEC");
		DemoClient.Run run = demo.start("company-a", "E1024");
		demo.nextUntil(run, "/sso/issue");

		Thread.sleep(Duration.ofSeconds(lifetime + 2));
		JsonNode hop = demo.next(run);

		assertThat(DemoClient.path(hop.path("browser").get(0))).isEqualTo("/sso/enter");
		assertThat(hop.path("browser").get(0).path("status").asInt()).isEqualTo(400);
		assertThat(hop.path("state").asString()).isEqualTo("failed");
	}

	private static long constant(String name) {
		Matcher matcher = Pattern.compile("const " + name + " = (\\d+);").matcher(script);
		assertThat(matcher.find()).as("app.js의 %s", name).isTrue();
		return Long.parseLong(matcher.group(1));
	}

}
