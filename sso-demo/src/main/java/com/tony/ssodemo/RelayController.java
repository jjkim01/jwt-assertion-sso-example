package com.tony.ssodemo;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * 회사 포털과 books-service가 books-sso로 보내는 서버 간 요청을 그대로 전달하며 기록한다.
 * 브라우저에는 보이지 않는 요청(JWT 전달, 토큰 요청)을 시연 화면에 보여 주려는 것이고, 요청과 응답은 바꾸지 않는다.
 * Docker Compose에서 각 서비스의 books-sso 내부 주소를 이 중계 주소로 둔다.
 */
@RestController
class RelayController {

	private static final Set<String> CALLERS = Set.of("company-a", "company-b", "books-service");

	/**
	 * 받는 서버가 판단에 쓰는 헤더만 전달한다.
	 */
	private static final List<String> FORWARDED = List.of("Content-Type", "Accept", "Authorization");

	private static final HttpClient HTTP = HttpClient.newBuilder()
			.version(HttpClient.Version.HTTP_1_1)
			.connectTimeout(Duration.ofSeconds(2))
			.build();

	private final URI target;

	private final Recorder recorder;

	RelayController(DemoProperties properties, Recorder recorder) {
		this.target = properties.booksSsoInternalUrl();
		this.recorder = recorder;
	}

	/**
	 * 중계할 주소는 늘 books-sso다. 경로를 URI.resolve에 그대로 넘기면 "//다른호스트/..."가 다른 서버를 가리키게
	 * 되므로(SSRF), 받는 서버는 설정의 주소로 고정하고 경로만 붙인다. 상위 경로(..)나 빈 경로 조각도 받지 않는다.
	 */
	static URI forwardUri(URI target, String path, String query) {
		if (!path.startsWith("/") || path.startsWith("//") || path.contains("/../") || path.endsWith("/..")
				|| path.contains("\\")) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "중계할 수 없는 경로입니다");
		}
		URI uri = URI.create(target.getScheme() + "://" + target.getRawAuthority() + path
				+ (query == null ? "" : "?" + query));
		if (!target.getRawAuthority().equals(uri.getRawAuthority())) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "중계할 수 없는 경로입니다");
		}
		return uri;
	}

	@RequestMapping("/relay/{caller}/**")
	ResponseEntity<byte[]> relay(@PathVariable String caller, HttpServletRequest request,
			@RequestBody(required = false) byte[] body) {
		if (!CALLERS.contains(caller)) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND);
		}
		URI uri = forwardUri(target, request.getRequestURI().substring(("/relay/" + caller).length()),
				request.getQueryString());

		List<Header> sent = new ArrayList<>();
		sent.add(new Header("Host", uri.getAuthority()));
		HttpRequest.Builder forward = HttpRequest.newBuilder(uri).timeout(Duration.ofSeconds(5));
		for (String name : FORWARDED) {
			String value = request.getHeader(name);
			if (value != null) {
				forward.header(name, value);
				sent.add(new Header(name, value));
			}
		}
		byte[] payload = body == null ? new byte[0] : body;
		forward.method(request.getMethod(), payload.length == 0
				? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(payload));

		HttpResponse<byte[]> response;
		try {
			response = HTTP.send(forward.build(), HttpResponse.BodyHandlers.ofByteArray());
		}
		catch (IOException ex) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "books-sso에 연결하지 못했습니다", ex);
		}
		catch (InterruptedException ex) {
			Thread.currentThread().interrupt();
			throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE, "요청이 중단되었습니다", ex);
		}

		String requestBody = payload.length == 0 ? null : new String(payload, StandardCharsets.UTF_8);
		recorder.record(Exchange.of(caller, request.getMethod(), uri, sent, requestBody, response.statusCode(),
				response.headers(), new String(response.body(), StandardCharsets.UTF_8)));

		ResponseEntity.BodyBuilder reply = ResponseEntity.status(response.statusCode());
		response.headers().firstValue("Content-Type").ifPresent(type -> reply.header("Content-Type", type));
		return reply.body(response.body());
	}

}
