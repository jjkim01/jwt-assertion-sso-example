package com.tony.ssodemo;

import java.net.URI;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 서비스 화면에서 브라우저가 다음에 쓸 값을 읽는다. 사람이 화면을 보고 누르는 것을 대신한다.
 */
final class Html {

	record Employee(String id, String password, String name) {
	}

	private static final Pattern CSRF = Pattern.compile("name=\"_csrf\"[^>]*value=\"([^\"]*)\"");

	private static final Pattern START_LINK = Pattern.compile("href=\"([^\"]*/sso/start[^\"]*)\"");

	private static final Pattern EMPLOYEE_ROW = Pattern.compile(
			"<td>([^<]*)</td>\\s*<td>([^<]*)</td>\\s*<td>([^<]*)</td>");

	private Html() {
	}

	static Optional<String> csrfToken(String html) {
		Matcher matcher = CSRF.matcher(html);
		return matcher.find() ? Optional.of(matcher.group(1)) : Optional.empty();
	}

	static Optional<URI> startLink(String html) {
		Matcher matcher = START_LINK.matcher(html);
		return matcher.find() ? Optional.of(URI.create(matcher.group(1).replace("&amp;", "&"))) : Optional.empty();
	}

	/**
	 * 포털 첫 화면의 테스트 직원 표(아이디, 비밀번호, 이름).
	 */
	static List<Employee> employees(String html) {
		List<Employee> employees = new ArrayList<>();
		Matcher matcher = EMPLOYEE_ROW.matcher(html);
		while (matcher.find()) {
			employees.add(new Employee(matcher.group(1), matcher.group(2), matcher.group(3)));
		}
		return employees;
	}

}
