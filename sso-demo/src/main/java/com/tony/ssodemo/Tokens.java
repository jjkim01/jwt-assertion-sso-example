package com.tony.ssodemo;

import com.nimbusds.jwt.JWT;
import com.nimbusds.jwt.JWTParser;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.text.ParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 오간 요청과 응답에서 JWT를 찾아 헤더와 클레임을 푼다. 서명은 확인하지 않는다(확인은 받는 서버가 한다).
 */
final class Tokens {

	record Decoded(String label, String raw, Map<String, Object> header, Map<String, Object> claims) {
	}

	private static final Pattern JSON_TOKEN = Pattern.compile("\"(id_token|access_token)\"\\s*:\\s*\"([^\"]+)\"");

	private Tokens() {
	}

	static List<Decoded> find(String requestBody, String responseBody) {
		List<Decoded> found = new ArrayList<>();
		formValue(requestBody, "assertion").flatMap(raw -> decode("assertion", raw)).ifPresent(found::add);
		if (responseBody != null) {
			Matcher matcher = JSON_TOKEN.matcher(responseBody);
			while (matcher.find()) {
				decode(matcher.group(1), matcher.group(2)).ifPresent(found::add);
			}
		}
		return found;
	}

	static Optional<String> formValue(String form, String name) {
		if (form == null) {
			return Optional.empty();
		}
		for (String pair : form.split("&")) {
			int equals = pair.indexOf('=');
			if (equals > 0 && pair.substring(0, equals).equals(name)) {
				return Optional.of(URLDecoder.decode(pair.substring(equals + 1), StandardCharsets.UTF_8));
			}
		}
		return Optional.empty();
	}

	static Optional<Decoded> decode(String label, String raw) {
		try {
			JWT jwt = JWTParser.parse(raw);
			return Optional.of(new Decoded(label, raw, jwt.getHeader().toJSONObject(),
					jwt.getJWTClaimsSet().toJSONObject()));
		}
		catch (ParseException ex) {
			return Optional.empty();
		}
	}

}
