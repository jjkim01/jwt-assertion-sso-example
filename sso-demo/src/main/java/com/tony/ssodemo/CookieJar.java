package com.tony.ssodemo;

import java.net.URI;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Collectors;

/**
 * 브라우저의 쿠키 저장소. 세 서비스가 쓰는 범위(호스트 전용 쿠키, Path, Max-Age)만 RFC 6265대로 다룬다.
 * Max-Age가 지난 쿠키는 실제 브라우저처럼 보내지 않는다. 시연은 단계마다 멈추므로 SSO_NONCE(5분)가 만료될 수 있다.
 * 쿠키를 화면에 그대로 보여 주려고 JDK의 CookieManager 대신 직접 둔다.
 */
final class CookieJar {

	/**
	 * @param attributes 화면에 보여 줄 나머지 속성(HttpOnly, SameSite 등)
	 */
	record Cookie(String host, String name, String value, String path, String attributes, Instant expiresAt) {

		boolean expiredAt(Instant now) {
			return expiresAt != null && !expiresAt.isAfter(now);
		}

	}

	private final List<Cookie> cookies;

	private final Clock clock;

	CookieJar() {
		this(Clock.systemUTC());
	}

	CookieJar(Clock clock) {
		this(new ArrayList<>(), clock);
	}

	private CookieJar(List<Cookie> cookies, Clock clock) {
		this.cookies = cookies;
		this.clock = clock;
	}

	synchronized CookieJar copy() {
		return new CookieJar(new ArrayList<>(cookies), clock);
	}

	synchronized List<Cookie> snapshot() {
		dropExpired();
		return List.copyOf(cookies);
	}

	private void dropExpired() {
		Instant now = clock.instant();
		cookies.removeIf(cookie -> cookie.expiredAt(now));
	}

	synchronized void store(URI uri, List<String> setCookieHeaders) {
		for (String header : setCookieHeaders) {
			String[] parts = header.split(";");
			int equals = parts[0].indexOf('=');
			if (equals <= 0) {
				continue;
			}
			String name = parts[0].substring(0, equals).trim();
			String value = parts[0].substring(equals + 1).trim();
			String path = defaultPath(uri.getPath());
			Long maxAge = null;
			List<String> attributes = new ArrayList<>();
			for (int i = 1; i < parts.length; i++) {
				String attribute = parts[i].trim();
				String lower = attribute.toLowerCase(Locale.ROOT);
				if (lower.startsWith("path=")) {
					path = attribute.substring(5);
				}
				else if (lower.startsWith("max-age=")) {
					maxAge = Long.parseLong(attribute.substring(8).trim());
					attributes.add(attribute);
				}
				else if (!lower.startsWith("expires=") && !attribute.isEmpty()) {
					// Spring은 쿠키를 지울 때 Max-Age=0을 함께 보내므로 Expires는 따로 보지 않는다
					attributes.add(attribute);
				}
			}
			String host = uri.getHost();
			String cookiePath = path;
			cookies.removeIf(cookie -> cookie.host().equals(host) && cookie.name().equals(name)
					&& cookie.path().equals(cookiePath));
			if (maxAge == null || maxAge > 0) {
				Instant expiresAt = maxAge == null ? null : clock.instant().plusSeconds(maxAge);
				cookies.add(new Cookie(host, name, value, cookiePath, String.join("; ", attributes), expiresAt));
			}
		}
	}

	/**
	 * @return 이 주소로 보낼 Cookie 헤더 값. 보낼 쿠키가 없으면 null
	 */
	synchronized String header(URI uri) {
		dropExpired();
		String path = uri.getPath() == null || uri.getPath().isEmpty() ? "/" : uri.getPath();
		String header = cookies.stream()
				.filter(cookie -> cookie.host().equals(uri.getHost()) && pathMatches(path, cookie.path()))
				.sorted(Comparator.comparingInt((Cookie cookie) -> cookie.path().length()).reversed())
				.map(cookie -> cookie.name() + "=" + cookie.value())
				.collect(Collectors.joining("; "));
		return header.isEmpty() ? null : header;
	}

	static boolean pathMatches(String requestPath, String cookiePath) {
		if (requestPath.equals(cookiePath)) {
			return true;
		}
		return requestPath.startsWith(cookiePath)
				&& (cookiePath.endsWith("/") || requestPath.charAt(cookiePath.length()) == '/');
	}

	static String defaultPath(String requestPath) {
		if (requestPath == null || !requestPath.startsWith("/")) {
			return "/";
		}
		int last = requestPath.lastIndexOf('/');
		return last == 0 ? "/" : requestPath.substring(0, last);
	}

}
