package com.tony.ssodemo;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.net.URI;
import java.nio.file.Path;
import java.util.List;

/**
 * @param booksSsoInternalUrl 서버 간 요청을 중계할 books-sso 주소
 * @param booksServiceUrl 브라우저가 여는 전자책 서비스 주소. 동의 철회를 보낼 때 쓴다
 * @param portals 시연에 쓰는 회사 포털
 */
@ConfigurationProperties("sso-demo")
record DemoProperties(URI booksSsoInternalUrl, URI booksServiceUrl, List<Portal> portals) {

	/**
	 * @param code books-sso에 등록된 회사 코드
	 * @param url 브라우저가 여는 포털 주소
	 * @param keyPath 포털의 서명 키 파일. 잘못 만든 JWT를 서명해 보내는 시연에만 쓴다
	 */
	record Portal(String code, URI url, Path keyPath) {
	}

}
