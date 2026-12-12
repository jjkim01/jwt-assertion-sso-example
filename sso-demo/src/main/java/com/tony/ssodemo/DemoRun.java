package com.tony.ssodemo;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * 직원 한 명의 로그인 시연. 브라우저 쿠키와 다음에 보낼 요청을 들고 있다.
 */
final class DemoRun {

	/**
	 * 브라우저가 다음에 보낼 요청. 리다이렉트면 GET, 동의 화면이면 동의 양식 제출이다.
	 */
	record Pending(String method, URI uri, Map<String, String> form) {
	}

	/**
	 * 브라우저 요청 한 번과 그 사이에 일어난 서버 간 요청, 그 뒤의 쿠키.
	 *
	 * @param state continue(다음 요청이 있음), finished(서비스 화면에 도착), failed(거절되어 멈춤)
	 */
	record Hop(List<Exchange> browser, List<Exchange> serverToServer, List<CookieJar.Cookie> cookies, Next next,
			String state) {
	}

	record Next(String method, String url) {
	}

	final String id;

	final DemoProperties.Portal portal;

	final Html.Employee employee;

	final Browser browser = new Browser("browser", new CookieJar());

	final List<Hop> hops = new ArrayList<>();

	Pending next;

	/**
	 * 포털이 books-sso에 보낸 JWT. 잘못 만든 JWT를 보내 보는 시연의 바탕이 된다.
	 */
	String assertion;

	URI entryUrl;

	boolean entered;

	DemoRun(String id, DemoProperties.Portal portal, Html.Employee employee) {
		this.id = id;
		this.portal = portal;
		this.employee = employee;
	}

	Next nextView() {
		return next == null ? null : new Next(next.method(), next.uri().toString());
	}

}
