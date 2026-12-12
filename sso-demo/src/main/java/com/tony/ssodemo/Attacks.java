package com.tony.ssodemo;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.JWTParser;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.text.ParseException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * 진행 중인 시연 위에서 공격을 실제로 보내 본다. 진행 중인 흐름은 건드리지 않는다.
 */
@Service
class Attacks {

	/**
	 * @param preparation 공격을 준비하느라 보낸 요청(공격자의 로그인 등)
	 * @param result 공격 요청과 그 응답
	 */
	record AttackView(List<Exchange> preparation, Exchange result) {
	}

	private final DemoService demo;

	private final Recorder recorder;

	private final URI assertionUrl;

	Attacks(DemoService demo, Recorder recorder, DemoProperties properties) {
		this.demo = demo;
		this.recorder = recorder;
		this.assertionUrl = properties.booksSsoInternalUrl().resolve("/sso/assertion");
	}

	AttackView run(String runId, String kind) {
		DemoRun run = demo.run(runId);
		synchronized (run) {
			return switch (kind) {
				case "replay" -> sendAssertion(requireAssertion(run));
				case "alg-none" -> sendAssertion(new PlainJWT(fresh(run).build()).serialize());
				case "other-company-key" -> sendAssertion(sign(fresh(run).build(), otherPortal(run)));
				case "wrong-audience" -> sendAssertion(sign(fresh(run)
						.audience("http://other-service.localhost/sso/assertion").build(), run.portal));
				case "expired" -> {
					Instant now = Instant.now();
					yield sendAssertion(sign(fresh(run)
							.issueTime(Date.from(now.minusSeconds(180)))
							.expirationTime(Date.from(now.minusSeconds(120))).build(), run.portal));
				}
				case "unknown-issuer" -> sendAssertion(sign(fresh(run)
						.issuer("https://unknown-company.example").build(), run.portal));
				case "login-csrf" -> loginCsrf(run);
				case "reuse-entry" -> reuseEntry(run);
				default -> throw new ResponseStatusException(HttpStatus.NOT_FOUND, "모르는 공격입니다");
			};
		}
	}

	private AttackView sendAssertion(String assertion) {
		Exchange result = recorder.capture(() -> new Browser("attacker", new CookieJar())
				.post(assertionUrl, Map.of("assertion", assertion)).exchange()).value();
		return new AttackView(List.of(), result);
	}

	/**
	 * 포털이 보낸 JWT를 바탕으로, 바꾸려는 값 외에는 정상인 새 JWT를 만든다. jti와 시각을 새로 넣어
	 * 재사용이나 만료가 아니라 바꾼 값 때문에 거절되는지 볼 수 있게 한다.
	 */
	private static JWTClaimsSet.Builder fresh(DemoRun run) {
		try {
			JWTClaimsSet original = JWTParser.parse(requireAssertion(run)).getJWTClaimsSet();
			Instant now = Instant.now();
			return new JWTClaimsSet.Builder(original)
					.jwtID(UUID.randomUUID().toString())
					.issueTime(Date.from(now))
					.expirationTime(Date.from(now.plusSeconds(60)));
		}
		catch (ParseException ex) {
			throw new IllegalStateException("포털이 보낸 JWT를 읽지 못했다", ex);
		}
	}

	private static String sign(JWTClaimsSet claims, DemoProperties.Portal portal) {
		try {
			RSAKey key = RSAKey.parse(Files.readString(portal.keyPath()));
			SignedJWT jwt = new SignedJWT(new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build(),
					claims);
			jwt.sign(new RSASSASigner(key));
			return jwt.serialize();
		}
		catch (IOException | ParseException | JOSEException ex) {
			throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR,
					portal.code() + " 서명 키를 읽지 못했습니다", ex);
		}
	}

	private DemoProperties.Portal otherPortal(DemoRun run) {
		return demo.portal("company-a".equals(run.portal.code()) ? "company-b" : "company-a");
	}

	private static String requireAssertion(DemoRun run) {
		if (run.assertion == null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "포털이 JWT를 보낸 뒤에 시도할 수 있습니다");
		}
		return run.assertion;
	}

	/**
	 * 공격자가 자기 계정으로 흐름을 시작해 진입 주소를 얻고, 그 주소를 직원 브라우저가 열게 한다.
	 * 직원 브라우저의 쿠키를 복사해 열어, 진행 중인 직원의 흐름(SSO_NONCE 쿠키)은 그대로 둔다.
	 */
	private AttackView loginCsrf(DemoRun run) {
		DemoProperties.Portal portal = demo.portal("company-a");
		Html.Employee attacker = demo.employees(portal).stream()
				.filter(candidate -> !(portal.code().equals(run.portal.code())
						&& candidate.id().equals(run.employee.id())))
				.findFirst()
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.CONFLICT, "공격자로 쓸 직원이 없습니다"));
		Recorder.Captured<AttackView> captured = recorder.capture(() -> {
			List<Exchange> preparation = new ArrayList<>();
			Browser attackerBrowser = new Browser("attacker-browser", new CookieJar());
			URI start = DemoService.logIn(attackerBrowser, portal, attacker, preparation);
			Browser.Response started = attackerBrowser.get(start);
			preparation.add(started.exchange());
			Browser.Response issued = attackerBrowser.get(started.location());
			preparation.add(issued.exchange());
			if (issued.location() == null || !"/sso/enter".equals(issued.location().getPath())) {
				throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "공격자의 진입 주소를 얻지 못했습니다");
			}
			Browser victim = new Browser("browser", run.browser.jar().copy());
			return new AttackView(preparation, victim.get(issued.location()).exchange());
		});
		List<Exchange> preparation = new ArrayList<>(captured.value().preparation());
		preparation.addAll(captured.serverToServer());
		return new AttackView(preparation, captured.value().result());
	}

	/**
	 * 이미 연 진입 주소를 다시 연다. 주소가 브라우저 기록이나 로그에 남아도 다시 쓸 수 없는지 본다.
	 */
	private AttackView reuseEntry(DemoRun run) {
		if (!run.entered || run.entryUrl == null) {
			throw new ResponseStatusException(HttpStatus.CONFLICT, "진입 주소를 연 뒤에 시도할 수 있습니다");
		}
		Exchange result = recorder.capture(
				() -> new Browser("browser", run.browser.jar().copy()).get(run.entryUrl).exchange()).value();
		return new AttackView(List.of(), result);
	}

}
