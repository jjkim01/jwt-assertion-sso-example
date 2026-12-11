package com.tony.bookssso.config;

import com.tony.bookssso.account.SsoPrincipal;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.annotation.Order;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.oauth2.server.authorization.OAuth2AuthorizationServerConfigurer;
import org.springframework.security.oauth2.core.oidc.endpoint.OidcParameterNames;
import org.springframework.security.oauth2.server.authorization.token.JwtEncodingContext;
import org.springframework.security.oauth2.server.authorization.token.OAuth2TokenCustomizer;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;

import java.nio.charset.StandardCharsets;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	/**
	 * books-service가 쓰는 표준 OIDC 엔드포인트. 클라이언트와 issuer는 application.properties에 둔다.
	 */
	@Bean
	@Order(1)
	SecurityFilterChain authorizationServerSecurityFilterChain(HttpSecurity http) {
		OAuth2AuthorizationServerConfigurer authorizationServer = new OAuth2AuthorizationServerConfigurer();
		http.securityMatcher(authorizationServer.getEndpointsMatcher())
				.with(authorizationServer, server -> server.oidc(Customizer.withDefaults()))
				.authorizeHttpRequests(authorize -> authorize.anyRequest().authenticated())
				.exceptionHandling(exceptions -> exceptions.authenticationEntryPoint(portalOnly()));
		return http.build();
	}

	@Bean
	@Order(2)
	SecurityFilterChain ssoSecurityFilterChain(HttpSecurity http) {
		http.authorizeHttpRequests(authorize -> authorize
						.requestMatchers("/sso/start", "/sso/enter", "/sso/assertion", "/error").permitAll()
						.anyRequest().denyAll())
				// 회사 서버가 보내는 요청이라 브라우저 쿠키가 없다. 요청은 JWT 서명으로 확인한다
				.csrf(csrf -> csrf.ignoringRequestMatchers("/sso/assertion"));
		return http.build();
	}

	/**
	 * 회사 포털이 보낸 이름과 회사 코드를 ID 토큰에 담는다. books-service는 UserInfo를 부르지 않고 이 값을 쓴다.
	 */
	@Bean
	OAuth2TokenCustomizer<JwtEncodingContext> idTokenClaims() {
		return context -> {
			if (OidcParameterNames.ID_TOKEN.equals(context.getTokenType().getValue())
					&& context.getPrincipal().getPrincipal() instanceof SsoPrincipal principal) {
				context.getClaims().claim("company", principal.companyCode());
				if (principal.name() != null) {
					context.getClaims().claim("name", principal.name());
				}
			}
		};
	}

	/**
	 * books-sso에는 로그인 화면이 없다. 로그인은 회사 포털에서 시작한 진입 주소로만 한다.
	 */
	private static AuthenticationEntryPoint portalOnly() {
		return (request, response, ex) -> {
			response.setStatus(401);
			response.setContentType("text/plain;charset=UTF-8");
			response.getOutputStream().write("회사 포털의 전자책 바로가기로 들어와 주세요.".getBytes(StandardCharsets.UTF_8));
		};
	}

}
