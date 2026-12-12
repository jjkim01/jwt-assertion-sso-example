package com.tony.ssodemo;

import org.springframework.http.HttpStatus;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 직원 브라우저 대신 요청을 보낸다. 리다이렉트를 따라가지 않아, 브라우저가 거치는 요청을 하나씩 보여 줄 수 있다.
 * 브라우저 주소(*.localhost)는 Docker Compose 네트워크 별칭으로 각 서비스에 닿는다.
 */
final class Browser {

	/**
	 * 서비스들이 HTTP/1.1로 뜨므로 업그레이드 시도 없이 HTTP/1.1로 보낸다.
	 */
	private static final HttpClient HTTP = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.followRedirects(HttpClient.Redirect.NEVER)
			.connectTimeout(Duration.ofSeconds(3))
			.build();

	private static final String FORM = "application/x-www-form-urlencoded";

	/**
	 * @param location 리다이렉트 응답이면 요청 주소 기준으로 푼 Location
	 * @param body 줄이지 않은 응답 본문. 다음 요청에 쓸 값(CSRF 토큰 등)을 읽는다
	 */
	record Response(Exchange exchange, int status, URI location, String body) {
	}

	private final String actor;

	private final CookieJar jar;

	Browser(String actor, CookieJar jar) {
		this.actor = actor;
		this.jar = jar;
	}

	CookieJar jar() {
		return jar;
	}

	Response get(URI uri) {
		return send("GET", uri, null);
	}

	Response post(URI uri, Map<String, String> form) {
		return send("POST", uri, encode(form));
	}

	Response send(String method, URI uri, String form) {
		List<Header> sent = new ArrayList<>();
		sent.add(new Header("Host", uri.getAuthority()));
		HttpRequest.Builder request = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(10));
		String cookies = jar.header(uri);
		if (cookies != null) {
			request.header("Cookie", cookies);
			sent.add(new Header("Cookie", cookies));
		}
		if (form != null) {
			request.header("Content-Type", FORM).POST(HttpRequest.BodyPublishers.ofString(form));
			sent.add(new Header("Content-Type", FORM));
		}
		HttpResponse<String> response = send(request.build());
		jar.store(uri, response.headers().allValues("Set-Cookie"));
		URI location = response.headers().firstValue("Location").map(uri::resolve).orElse(null);
		Exchange exchange = Exchange.of(actor, method, uri, sent, form, response.statusCode(), response.headers(),
				response.body());
		return new Response(exchange, response.statusCode(), location, response.body());
	}

	private static HttpResponse<String> send(HttpRequest request) {
		try {
			return HTTP.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
		}
		catch (IOException ex) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, request.uri().getAuthority() + "에 연결하지 못했습니다", ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "요청이 중단되었습니다", ex);
		}
	}

	static String encode(Map<String, String> form) {
		return form.entrySet().stream()
				.map(entry -> URLEncoder.encode(entry.getKey(), StandardCharsets.UTF_8) + "="
						+ URLEncoder.encode(entry.getValue(), StandardCharsets.UTF_8))
				.collect(Collectors.joining("&"));
	}

}
