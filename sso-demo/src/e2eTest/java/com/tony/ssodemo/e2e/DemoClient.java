package com.tony.ssodemo.e2e;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * 시연 서비스의 API로 실행 중인 스택에 로그인 흐름과 공격을 보낸다. 시연 화면이 쓰는 API와 같다.
 */
final class DemoClient {

	static final URI BASE = URI.create(System.getProperty("e2e.baseUrl", "http://localhost:8000"));

	private static final JsonMapper JSON = JsonMapper.builder().build();

	private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();

	record Reply(int status, JsonNode body) {
	}

	/**
	 * 한 시연의 기록. hops는 시작(포털 로그인)부터 지금까지 브라우저 요청 하나마다 하나씩 쌓인다.
	 */
	record Run(String id, String portal, String employee, List<JsonNode> hops) {

		String state() {
			return hops.getLast().path("state").asString();
		}

		boolean sawConsentForm() {
			return hops.stream().flatMap(hop -> hop.path("browser").valueStream())
					.anyMatch(exchange -> "GET".equals(exchange.path("method").asString())
							&& path(exchange).equals("/consent") && exchange.path("status").asInt() == 200);
		}

		/**
		 * 서버 간 요청에서 이름이 label인 JWT의 클레임. assertion(포털이 보낸 JWT), id_token(books-sso가 준 ID 토큰) 등.
		 */
		Optional<JsonNode> claims(String label) {
			return hops.stream().flatMap(hop -> hop.path("serverToServer").valueStream())
					.flatMap(exchange -> exchange.path("tokens").valueStream())
					.filter(token -> label.equals(token.path("label").asString()))
					.map(token -> token.path("claims"))
					.findFirst();
		}

		Optional<JsonNode> exchangeTo(String path) {
			return hops.stream().flatMap(hop -> hop.path("browser").valueStream())
					.filter(exchange -> path(exchange).equals(path))
					.findFirst();
		}

	}

	void requireRunningStack() {
		try {
			get("/api/portals");
		}
		catch (IllegalStateException ex) {
			throw new IllegalStateException(BASE + "에 연결하지 못했습니다. docker compose up -d --build로 스택을 먼저 띄워 주세요", ex);
		}
	}

	JsonNode portals() {
		return get("/api/portals").body();
	}

	Run start(String portal, String employee) {
		Reply reply = post("/api/runs", "{\"portal\":\"" + portal + "\",\"employee\":\"" + employee + "\"}");
		if (reply.status() != 200) {
			throw new IllegalStateException("시연을 시작하지 못했습니다: " + reply);
		}
		List<JsonNode> hops = new ArrayList<>(reply.body().path("hops").valueStream().toList());
		return new Run(reply.body().path("id").asString(), portal, employee, hops);
	}

	JsonNode next(Run run) {
		Reply reply = post("/api/runs/" + run.id() + "/next", null);
		if (reply.status() != 200) {
			throw new IllegalStateException("다음 요청을 보내지 못했습니다: " + reply);
		}
		run.hops().add(reply.body());
		return reply.body();
	}

	/**
	 * 브라우저 요청 path를 보낼 때까지 진행한다.
	 */
	void nextUntil(Run run, String path) {
		for (int i = 0; i < 20; i++) {
			JsonNode hop = next(run);
			if (path(hop.path("browser").get(0)).equals(path)) {
				return;
			}
			if (!"continue".equals(hop.path("state").asString())) {
				throw new IllegalStateException(path + "에 닿기 전에 흐름이 끝났습니다: " + hop.path("state"));
			}
		}
		throw new IllegalStateException(path + "에 닿지 못했습니다");
	}

	Run runToEnd(String portal, String employee) {
		Run run = start(portal, employee);
		finish(run);
		return run;
	}

	void finish(Run run) {
		for (int i = 0; i < 20 && "continue".equals(run.state()); i++) {
			next(run);
		}
	}

	Reply attack(Run run, String kind) {
		return post("/api/runs/" + run.id() + "/attacks/" + kind, null);
	}

	Reply withdraw(Run run) {
		return post("/api/runs/" + run.id() + "/withdraw", null);
	}

	/**
	 * 시연 화면이 내려받는 정적 파일. 화면에 적힌 규칙이 서버와 같은지 볼 때 쓴다.
	 */
	String staticText(String path) {
		HttpResponse<String> response = send(HttpRequest.newBuilder(BASE.resolve(path)).GET());
		return response.body();
	}

	Reply get(String path) {
		return reply(send(HttpRequest.newBuilder(BASE.resolve(path)).GET()));
	}

	Reply post(String path, String json) {
		HttpRequest.Builder request = HttpRequest.newBuilder(BASE.resolve(path))
				.header("Content-Type", "application/json")
				.POST(json == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
		return reply(send(request));
	}

	static String path(JsonNode exchange) {
		return URI.create(exchange.path("url").asString()).getPath();
	}

	static JsonNode decode(String jwt) {
		String payload = jwt.split("\\.")[1];
		return JSON.readTree(new String(Base64.getUrlDecoder().decode(payload), StandardCharsets.UTF_8));
	}

	static JsonNode json(String text) {
		return JSON.readTree(text);
	}

	private HttpResponse<String> send(HttpRequest.Builder request) {
		try {
			return http.send(request.timeout(Duration.ofSeconds(30)).build(),
					HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(ex);
		}
	}

	private static Reply reply(HttpResponse<String> response) {
		String body = response.body();
		return new Reply(response.statusCode(), body == null || body.isBlank() ? JSON.missingNode() : JSON.readTree(body));
	}

}
