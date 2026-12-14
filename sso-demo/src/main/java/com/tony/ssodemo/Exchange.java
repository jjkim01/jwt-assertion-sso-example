package com.tony.ssodemo;

import java.net.URI;
import java.net.http.HttpHeaders;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/**
 * 요청 하나와 그 응답. 화면에 그대로 보여 준다.
 *
 * @param actor 요청을 보낸 쪽(browser, company-a, books-service, attacker 등)
 * @param receivedAt 응답을 받은 시각. 진입 주소(60초)나 SSO_NONCE 쿠키(5분)가 만료돼 거절됐는지 화면에서 가려낼 때 쓴다
 */
record Exchange(String actor, String method, String url, List<Header> requestHeaders, String requestBody,
		int status, List<Header> responseHeaders, String responseBody, List<Tokens.Decoded> tokens, Instant receivedAt) {

	/**
	 * 흐름을 따라가는 데 필요한 응답 헤더만 보여 준다. 나머지(캐시, 보안 헤더 등)는 흐름과 상관없다.
	 */
	private static final List<String> SHOWN_HEADERS = List.of("Location", "Set-Cookie", "Content-Type");

	/**
	 * 사용자 시점 미리보기가 받은 화면을 그대로 그리므로 보통 크기의 화면은 자르지 않는다. 기록이 메모리에만 있어 아주 큰 화면만 자른다.
	 */
	private static final int HTML_LIMIT = 20_000;

	static Exchange of(String actor, String method, URI uri, List<Header> requestHeaders, String requestBody,
			int status, HttpHeaders responseHeaders, String responseBody) {
		List<Header> shown = new ArrayList<>();
		for (String name : SHOWN_HEADERS) {
			responseHeaders.allValues(name).forEach(value -> shown.add(new Header(name, value)));
		}
		String contentType = responseHeaders.firstValue("Content-Type").orElse("");
		return new Exchange(actor, method, uri.toString(), List.copyOf(requestHeaders), requestBody, status,
				shown, abbreviate(responseBody, contentType), Tokens.find(requestBody, responseBody), Instant.now());
	}

	/**
	 * 아주 긴 HTML 화면은 앞부분만 둔다. JSON과 문구는 그대로 둔다.
	 */
	private static String abbreviate(String body, String contentType) {
		if (body == null) {
			return "";
		}
		if (contentType.startsWith("text/html") && body.length() > HTML_LIMIT) {
			return body.substring(0, HTML_LIMIT) + "\n… (HTML " + body.length() + "자 중 앞부분)";
		}
		return body;
	}

}
