package com.tony.booksservice;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * books-sso에 OIDC 클라이언트로 붙는 데 필요한 값.
 *
 * @param issuer books-sso의 issuer. 브라우저를 보내는 인가 주소와 ID 토큰의 iss 검증에 쓴다
 * @param internalUrl 이 서버가 토큰과 JWKS를 받으러 접속하는 주소. Docker Compose 안에서는 서비스 이름을 쓴다
 * @param clientId books-sso에 등록한 클라이언트 ID
 * @param clientSecret books-sso에 등록한 클라이언트 비밀값
 */
@ConfigurationProperties("books-service.sso")
public record SsoProperties(String issuer, String internalUrl, String clientId, String clientSecret) {
}
