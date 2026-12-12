package com.tony.ssodemo;

import org.junit.jupiter.api.Test;

import java.net.URI;

import static org.assertj.core.api.Assertions.assertThat;

class HtmlTest {

	@Test
	void readsValuesFromPortalPages() {
		String page = """
				<input type="hidden" name="_csrf" value="token-1"/>
				<tr><td>E1024</td><td>password</td><td>홍길동</td></tr>
				<a class="button" href="http://sso.localhost:9000/sso/start?company=company-a&amp;x=1">전자책 바로가기</a>
				""";

		assertThat(Html.csrfToken(page)).contains("token-1");
		assertThat(Html.employees(page)).containsExactly(new Html.Employee("E1024", "password", "홍길동"));
		assertThat(Html.startLink(page))
				.contains(URI.create("http://sso.localhost:9000/sso/start?company=company-a&x=1"));
	}

}
