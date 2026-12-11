package com.tony.bookssso;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.util.Map;

/**
 * @param publicUrl 브라우저가 여는 books-sso 주소. 진입 주소와 JWT의 aud가 이 주소를 기준으로 한다
 * @param serviceLoginUrl 진입을 마친 직원을 보낼 books-service의 OIDC 로그인 시작 주소
 * @param companies 회사 코드별 등록 정보
 */
@ConfigurationProperties("books-sso")
public record BooksSsoProperties(URI publicUrl, URI serviceLoginUrl, Map<String, Company> companies) {

	public String assertionAudience() {
		return publicUrl + "/sso/assertion";
	}

	public String entryUrl() {
		return publicUrl + "/sso/enter";
	}

	/**
	 * 회사 하나를 신뢰하는 데 필요한 값을 한 묶음으로 등록한다.
	 *
	 * @param issuer 회사가 JWT의 iss에 넣는 식별자. 접속 주소가 아니다
	 * @param jwksUri 이 회사의 서명 공개키를 받는 주소. books-sso 서버가 실제로 접속하는 주소를 쓴다
	 * @param issueUrl nonce를 붙여 직원 브라우저를 보낼 회사 포털 주소
	 */
	public record Company(String issuer, URI jwksUri, URI issueUrl) {
	}

}
