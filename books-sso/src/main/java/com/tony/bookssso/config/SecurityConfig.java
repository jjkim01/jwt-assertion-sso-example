package com.tony.bookssso.config;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.web.SecurityFilterChain;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	@Bean
	SecurityFilterChain ssoSecurityFilterChain(HttpSecurity http) {
		http.authorizeHttpRequests(authorize -> authorize
						.requestMatchers("/sso/assertion", "/error").permitAll()
						.anyRequest().denyAll())
				// 회사 서버가 보내는 요청이라 브라우저 쿠키가 없다. 요청은 JWT 서명으로 확인한다
				.csrf(csrf -> csrf.ignoringRequestMatchers("/sso/assertion"));
		return http.build();
	}

}
