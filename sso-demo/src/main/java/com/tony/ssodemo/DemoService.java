package com.tony.ssodemo;

import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.net.URI;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 브라우저 역할을 하며 실제 서비스에 요청을 한 번에 하나씩 보낸다.
 */
@Service
class DemoService {

	/**
	 * 시연 기록은 메모리에만 두고, 가장 오래 쓰이지 않은 것부터 버린다. 만든 순서로 버리면 다른 사람이 시연을
	 * 여러 번 시작하는 사이에 진행 중인 기록이 사라질 수 있다.
	 */
	private static final int MAX_RUNS = 50;

	record PortalView(String code, String url, List<Html.Employee> employees, String error) {
	}

	record RunView(String id, String portal, Html.Employee employee, List<DemoRun.Hop> hops) {
	}

	private final DemoProperties properties;

	private final Recorder recorder;

	private final Map<String, DemoRun> runs = Collections.synchronizedMap(new LinkedHashMap<>(16, 0.75f, true) {
		@Override
		protected boolean removeEldestEntry(Map.Entry<String, DemoRun> eldest) {
			return size() > MAX_RUNS;
		}
	});

	DemoService(DemoProperties properties, Recorder recorder) {
		this.properties = properties;
		this.recorder = recorder;
	}

	/**
	 * 포털마다 첫 화면에 보이는 테스트 직원을 읽는다. 포털이 아직 뜨지 않았으면 그 포털만 오류로 돌려준다.
	 */
	List<PortalView> portals() {
		List<PortalView> views = new ArrayList<>();
		for (DemoProperties.Portal portal : properties.portals()) {
			try {
				views.add(new PortalView(portal.code(), portal.url().toString(), employees(portal), null));
			}
			catch (ResponseStatusException ex) {
				views.add(new PortalView(portal.code(), portal.url().toString(), List.of(), ex.getReason()));
			}
		}
		return views;
	}

	List<Html.Employee> employees(DemoProperties.Portal portal) {
		return Html.employees(new Browser("browser", new CookieJar()).get(portal.url()).body());
	}

	/**
	 * 고른 직원으로 포털에 로그인하고, 포털 첫 화면의 "전자책 바로가기" 주소를 다음 요청으로 둔다.
	 */
	RunView start(String portalCode, String employeeId) {
		DemoProperties.Portal portal = portal(portalCode);
		Html.Employee employee = employees(portal).stream().filter(candidate -> candidate.id().equals(employeeId))
				.findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "포털에 없는 직원입니다"));
		DemoRun run = new DemoRun(UUID.randomUUID().toString(), portal, employee);
		List<Exchange> login = new ArrayList<>();
		Recorder.Captured<URI> captured = recorder.capture(() -> logIn(run.browser, portal, employee, login));
		run.next = new DemoRun.Pending("GET", captured.value(), null);
		run.hops.add(new DemoRun.Hop(login, captured.serverToServer(), run.browser.jar().snapshot(),
				run.nextView(), "continue"));
		runs.put(run.id, run);
		return view(run);
	}

	RunView find(String id) {
		return view(run(id));
	}

	/**
	 * 다음 요청 하나를 보낸다. 그 요청이 일으킨 서버 간 요청도 함께 돌려준다.
	 */
	DemoRun.Hop next(String id) {
		DemoRun run = run(id);
		synchronized (run) {
			DemoRun.Pending pending = run.next;
			if (pending == null) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "더 보낼 요청이 없습니다");
			}
			Recorder.Captured<Browser.Response> captured = recorder.capture(
					() -> run.browser.send(pending.method(), pending.uri(),
							pending.form() == null ? null : Browser.encode(pending.form())));
			Browser.Response response = captured.value();

			captured.serverToServer().stream()
					.filter(exchange -> exchange.url().endsWith("/sso/assertion"))
					.findFirst()
					.flatMap(exchange -> Tokens.formValue(exchange.requestBody(), "assertion"))
					.ifPresent(assertion -> run.assertion = assertion);
			if (response.location() != null && "/sso/enter".equals(response.location().getPath())) {
				run.entryUrl = response.location();
			}
			if ("/sso/enter".equals(pending.uri().getPath()) && response.status() < 400) {
				run.entered = true;
			}

			run.next = following(pending, response);
			String state = response.status() >= 400 ? "failed" : run.next == null ? "finished" : "continue";
			DemoRun.Hop hop = new DemoRun.Hop(List.of(response.exchange()), captured.serverToServer(),
					run.browser.jar().snapshot(), run.nextView(), state);
			run.hops.add(hop);
			return hop;
		}
	}

	/**
	 * 로그인을 마친 직원의 브라우저로 전자책 서비스의 동의 철회를 보낸다. 다음에 같은 직원으로 들어오면 동의 화면이 다시 나온다.
	 */
	List<Exchange> withdraw(String id) {
		DemoRun run = run(id);
		synchronized (run) {
			if (run.next != null || !run.entered) {
				throw new ResponseStatusException(HttpStatus.CONFLICT, "로그인을 마친 뒤에 동의를 철회할 수 있습니다");
			}
			URI home = properties.booksServiceUrl().resolve("/");
			Browser.Response page = run.browser.get(home);
			String csrf = Html.csrfToken(page.body())
					.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_GATEWAY, "전자책 서비스 첫 화면을 읽지 못했습니다"));
			Browser.Response withdrawn = run.browser.post(home.resolve("/withdraw"), Map.of("_csrf", csrf));
			if (withdrawn.status() != 302) {
				throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "동의를 철회하지 못했습니다");
			}
			return List.of(page.exchange(), withdrawn.exchange());
		}
	}

	/**
	 * 포털 로그인 화면에서 CSRF 토큰을 받아 로그인하고, 포털 첫 화면에서 바로가기 주소를 읽는다.
	 */
	static URI logIn(Browser browser, DemoProperties.Portal portal, Html.Employee employee, List<Exchange> out) {
		URI loginUrl = portal.url().resolve("/login");
		Browser.Response form = browser.get(loginUrl);
		out.add(form.exchange());
		String csrf = Html.csrfToken(form.body())
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_GATEWAY, "포털 로그인 화면을 읽지 못했습니다"));
		Map<String, String> credentials = new LinkedHashMap<>();
		credentials.put("username", employee.id());
		credentials.put("password", employee.password());
		credentials.put("_csrf", csrf);
		Browser.Response login = browser.post(loginUrl, credentials);
		out.add(login.exchange());
		if (login.location() == null || login.location().getPath().equals("/login")) {
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "포털 로그인에 실패했습니다");
		}
		Browser.Response home = browser.get(portal.url().resolve("/"));
		out.add(home.exchange());
		return Html.startLink(home.body())
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_GATEWAY, "포털에서 바로가기 주소를 찾지 못했습니다"));
	}

	/**
	 * 리다이렉트면 그 주소를, 동의 화면이면 필수 약관에만 동의하는 양식 제출을 다음 요청으로 둔다.
	 */
	private static DemoRun.Pending following(DemoRun.Pending sent, Browser.Response response) {
		if (response.status() / 100 == 3 && response.location() != null) {
			return new DemoRun.Pending("GET", response.location(), null);
		}
		if (response.status() == 200 && "GET".equals(sent.method()) && "/consent".equals(sent.uri().getPath())) {
			Map<String, String> form = new LinkedHashMap<>();
			form.put("terms", "true");
			Html.csrfToken(response.body()).ifPresent(token -> form.put("_csrf", token));
			return new DemoRun.Pending("POST", sent.uri(), form);
		}
		return null;
	}

	DemoRun run(String id) {
		DemoRun run = runs.get(id);
		if (run == null) {
			throw new ResponseStatusException(HttpStatus.NOT_FOUND, "시연 기록이 없습니다. 처음부터 다시 시작해 주세요");
		}
		return run;
	}

	DemoProperties.Portal portal(String code) {
		return properties.portals().stream().filter(portal -> portal.code().equals(code)).findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "모르는 회사입니다"));
	}

	private static RunView view(DemoRun run) {
		synchronized (run) {
			return new RunView(run.id, run.portal.code(), run.employee, List.copyOf(run.hops));
		}
	}

}
