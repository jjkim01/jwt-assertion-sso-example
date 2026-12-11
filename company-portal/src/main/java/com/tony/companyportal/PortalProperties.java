package com.tony.companyportal;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;
import java.util.Optional;

/**
 * 회사마다 달라지는 값. 같은 코드를 company-a, company-b 프로필로 띄운다.
 *
 * @param code books-sso에 등록된 회사 코드
 * @param displayName 화면에 보이는 회사 이름
 * @param issuer JWT의 iss. books-sso가 회사를 찾는 식별자라 실제 접속 주소와 상관없이 고정한다
 * @param signingKey 서명 키 파일 위치와 키 식별자
 * @param booksSso books-sso 주소
 * @param employees 로그인할 수 있는 테스트 직원
 */
@ConfigurationProperties("company-portal")
public record PortalProperties(
		String code,
		String displayName,
		String issuer,
		SigningKey signingKey,
		BooksSso booksSso,
		List<Employee> employees) {

	public Optional<Employee> findEmployee(String id) {
		return employees.stream().filter(employee -> employee.id().equals(id)).findFirst();
	}

	/**
	 * @param path 개인키를 담은 JWK 파일. 없으면 처음 시작할 때 만든다
	 * @param kid JWKS와 JWT 헤더에 넣는 키 식별자
	 */
	public record SigningKey(Path path, String kid) {
	}

	/**
	 * @param publicUrl 브라우저가 여는 주소. JWT의 aud와 진입 주소도 이 주소를 기준으로 한다
	 * @param internalUrl 이 서버가 JWT를 보낼 때 접속하는 주소. Docker Compose 안에서는 서비스 이름을 쓴다
	 */
	public record BooksSso(URI publicUrl, URI internalUrl) {

		public String startUrl() {
			return publicUrl + "/sso/start";
		}

		public String audience() {
			return publicUrl + "/sso/assertion";
		}

		public String assertionUrl() {
			return internalUrl + "/sso/assertion";
		}

		public String entryUrlPrefix() {
			return publicUrl + "/sso/enter?";
		}

	}

	/**
	 * @param id 바뀌지 않는 직원 ID. 로그인 아이디이자 JWT의 sub다
	 * @param password 예제용 비밀번호. 첫 화면에 그대로 보여 준다
	 * @param name 직원 이름
	 */
	public record Employee(String id, String password, String name) {
	}

}
