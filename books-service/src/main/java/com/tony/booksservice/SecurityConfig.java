package com.tony.booksservice;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.oauth2.client.registration.ClientRegistration;
import org.springframework.security.oauth2.client.registration.ClientRegistrationRepository;
import org.springframework.security.oauth2.client.registration.InMemoryClientRegistrationRepository;
import org.springframework.security.oauth2.core.AuthorizationGrantType;
import org.springframework.security.oauth2.core.ClientAuthenticationMethod;
import org.springframework.security.oauth2.core.oidc.IdTokenClaimNames;
import org.springframework.security.web.SecurityFilterChain;

import java.time.Clock;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	static final String REGISTRATION_ID = "books-sso";

	/**
	 * 모든 화면에 로그인이 필요하고, 로그인은 books-sso로만 한다. 클라이언트가 하나라 로그인 선택 화면 없이 books-sso로 보낸다.
	 * 로그인 후 받은 토큰은 이 서버의 세션에만 두고, 브라우저와는 HttpOnly 세션 쿠키로 이어진다.
	 */
	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http) {
		http.authorizeHttpRequests(authorize -> authorize
						.requestMatchers("/error").permitAll()
						.anyRequest().authenticated())
				.oauth2Login(Customizer.withDefaults());
		return http.build();
	}

	/**
	 * 브라우저가 가는 인가 주소는 issuer로, 서버가 부르는 토큰과 JWKS 주소는 내부 주소로 나눠 등록한다.
	 * Docker Compose에서는 내부 주소가 시연 서비스의 중계 주소라, 브라우저에 보이지 않는 토큰 요청도 시연 화면에 보여 줄 수 있다.
	 * Spring Boot 설정(issuer-uri)만 쓰면 모든 주소를 issuer에서 받아 와 이렇게 나눌 수 없다. ID 토큰의 iss는 issuerUri와 같은지 검증한다.
	 */
	@Bean
	ClientRegistrationRepository clientRegistrationRepository(SsoProperties sso) {
		ClientRegistration registration = ClientRegistration.withRegistrationId(REGISTRATION_ID)
				.clientName("books-sso")
				.clientId(sso.clientId())
				.clientSecret(sso.clientSecret())
				.clientAuthenticationMethod(ClientAuthenticationMethod.CLIENT_SECRET_BASIC)
				.authorizationGrantType(AuthorizationGrantType.AUTHORIZATION_CODE)
				.redirectUri("{baseUrl}/login/oauth2/code/{registrationId}")
				.scope("openid", "profile")
				.issuerUri(sso.issuer())
				.authorizationUri(sso.issuer() + "/oauth2/authorize")
				.tokenUri(sso.internalUrl() + "/oauth2/token")
				.jwkSetUri(sso.internalUrl() + "/oauth2/jwks")
				.userNameAttributeName(IdTokenClaimNames.SUB)
				.build();
		return new InMemoryClientRegistrationRepository(registration);
	}

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

}
