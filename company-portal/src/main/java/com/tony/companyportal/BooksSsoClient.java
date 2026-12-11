package com.tony.companyportal;

import com.fasterxml.jackson.annotation.JsonProperty;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

/**
 * 서명한 JWT를 브라우저를 거치지 않고 books-sso에 직접 보낸다.
 */
@Component
public class BooksSsoClient {

	private final RestClient restClient;

	private final PortalProperties.BooksSso booksSso;

	public BooksSsoClient(RestClient.Builder builder, PortalProperties properties) {
		this.restClient = builder.build();
		this.booksSso = properties.booksSso();
	}

	/**
	 * @return 직원 브라우저를 보낼 1회용 진입 주소
	 */
	public String exchange(String assertion) {
		// 파라미터 이름은 RFC 7523(JWT를 권한 부여 수단으로 쓰는 방식)의 assertion을 따른다
		MultiValueMap<String, String> form = new LinkedMultiValueMap<>();
		form.add("assertion", assertion);
		EntryResponse response = restClient.post()
				.uri(booksSso.assertionUrl())
				.contentType(MediaType.APPLICATION_FORM_URLENCODED)
				.body(form)
				.retrieve()
				.body(EntryResponse.class);
		String entryUrl = response == null ? null : response.entryUrl();
		// 응답 주소로 직원을 그대로 보내므로, books-sso의 진입 주소가 아니면 따르지 않는다
		if (entryUrl == null || !entryUrl.startsWith(booksSso.entryUrlPrefix())) {
			throw new IllegalStateException("books-sso가 진입 주소가 아닌 값을 돌려주었다");
		}
		return entryUrl;
	}

	record EntryResponse(@JsonProperty("entry_url") String entryUrl) {
	}

}
