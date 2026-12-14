package com.tony.companyportal;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.provisioning.InMemoryUserDetailsManager;
import org.springframework.security.web.SecurityFilterChain;

import java.time.Clock;
import java.util.List;

@Configuration(proxyBeanMethods = false)
class SecurityConfig {

	@Bean
	SecurityFilterChain securityFilterChain(HttpSecurity http) {
		http.authorizeHttpRequests(authorize -> authorize
						.requestMatchers("/", "/.well-known/jwks.json", "/error").permitAll()
						.anyRequest().authenticated())
				.formLogin(login -> login.loginPage("/login").permitAll().defaultSuccessUrl("/"))
				.logout(logout -> logout.logoutSuccessUrl("/"));
		return http.build();
	}

	/**
	 * 고객사의 직원 계정을 대신하는 테스트 직원. 예제라 설정 파일의 값을 메모리에 올린다.
	 */
	@Bean
	InMemoryUserDetailsManager userDetailsService(PortalProperties properties) {
		PasswordEncoder encoder = PasswordEncoderFactories.createDelegatingPasswordEncoder();
		List<UserDetails> users = properties.employees().stream()
				.map(employee -> User.withUsername(employee.id())
						.password(encoder.encode(employee.password()))
						.roles("EMPLOYEE")
						.build())
				.toList();
		return new InMemoryUserDetailsManager(users);
	}

	@Bean
	Clock clock() {
		return Clock.systemUTC();
	}

}
