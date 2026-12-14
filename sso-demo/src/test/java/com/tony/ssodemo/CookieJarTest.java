package com.tony.ssodemo;

import org.junit.jupiter.api.Test;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CookieJarTest {

	private final CookieJar jar = new CookieJar();

	@Test
	void sendsCookieOnlyToSameHostAndMatchingPath() {
		jar.store(URI.create("http://sso.localhost:9000/sso/start"),
				List.of("SSO_NONCE=abc; Path=/sso/enter; Max-Age=300; HttpOnly; SameSite=Lax"));

		assertThat(jar.header(URI.create("http://sso.localhost:9000/sso/enter?ticket=t"))).isEqualTo("SSO_NONCE=abc");
		assertThat(jar.header(URI.create("http://sso.localhost:9000/sso/start"))).isNull();
		assertThat(jar.header(URI.create("http://sso.localhost:9000/sso/entering"))).isNull();
		assertThat(jar.header(URI.create("http://company-a.localhost:8081/sso/enter"))).isNull();
	}

	@Test
	void removesCookieWhenMaxAgeIsZero() {
		URI uri = URI.create("http://sso.localhost:9000/sso/enter");
		jar.store(uri, List.of("SSO_NONCE=abc; Path=/sso/enter"));
		jar.store(uri, List.of("SSO_NONCE=; Path=/sso/enter; Max-Age=0; Expires=Thu, 01 Jan 1970 00:00:00 GMT"));

		assertThat(jar.snapshot()).isEmpty();
	}

	@Test
	void replacesValueAndDefaultsPathToRequestDirectory() {
		URI uri = URI.create("http://books.localhost:8080/login/oauth2/code/books-sso");
		jar.store(uri, List.of("JSESSIONID=old; Path=/; HttpOnly"));
		jar.store(uri, List.of("JSESSIONID=new; Path=/; HttpOnly", "OTHER=1"));

		assertThat(jar.header(URI.create("http://books.localhost:8080/"))).isEqualTo("JSESSIONID=new");
		assertThat(jar.snapshot()).extracting(CookieJar.Cookie::path).containsExactly("/", "/login/oauth2/code");
	}

	@Test
	void copyDoesNotChangeOriginal() {
		URI uri = URI.create("http://sso.localhost:9000/sso/start");
		jar.store(uri, List.of("SSO_NONCE=abc; Path=/sso/enter"));
		CookieJar copy = jar.copy();
		copy.store(uri, List.of("SSO_NONCE=; Path=/sso/enter; Max-Age=0"));

		assertThat(copy.snapshot()).isEmpty();
		assertThat(jar.snapshot()).hasSize(1);
	}

	@Test
	void stopsSendingCookieOnceMaxAgeHasPassed() {
		MovingClock clock = new MovingClock();
		CookieJar timed = new CookieJar(clock);
		URI enter = URI.create("http://sso.localhost:9000/sso/enter?ticket=t");
		timed.store(URI.create("http://sso.localhost:9000/sso/start"),
				List.of("SSO_NONCE=abc; Path=/sso/enter; Max-Age=300; HttpOnly", "JSESSIONID=s; Path=/"));

		clock.advance(Duration.ofSeconds(299));
		assertThat(timed.header(enter)).isEqualTo("SSO_NONCE=abc; JSESSIONID=s");

		clock.advance(Duration.ofSeconds(1));
		assertThat(timed.header(enter)).isEqualTo("JSESSIONID=s");
		assertThat(timed.snapshot()).extracting(CookieJar.Cookie::name).containsExactly("JSESSIONID");
	}

	private static final class MovingClock extends Clock {

		private Instant now = Instant.parse("2026-01-01T00:00:00Z");

		void advance(Duration duration) {
			now = now.plus(duration);
		}

		@Override
		public Instant instant() {
			return now;
		}

		@Override
		public ZoneId getZone() {
			return ZoneOffset.UTC;
		}

		@Override
		public Clock withZone(ZoneId zone) {
			return this;
		}

	}

}
