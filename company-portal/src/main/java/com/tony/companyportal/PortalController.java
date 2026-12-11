package com.tony.companyportal;

import com.nimbusds.jose.jwk.JWKSet;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseBody;
import org.springframework.web.client.RestClientException;
import org.springframework.web.server.ResponseStatusException;

import java.util.Map;
import java.util.regex.Pattern;

@Controller
class PortalController {

	/**
	 * books-sso가 만드는 nonce는 Base64URL 문자열이다. 다른 값은 JWT에 넣지 않는다.
	 */
	private static final Pattern NONCE = Pattern.compile("[A-Za-z0-9_-]{16,128}");

	private final PortalProperties properties;

	private final AssertionIssuer assertionIssuer;

	private final BooksSsoClient booksSsoClient;

	private final JWKSet publicJwkSet;

	PortalController(PortalProperties properties, AssertionIssuer assertionIssuer, BooksSsoClient booksSsoClient,
			JWKSet publicJwkSet) {
		this.properties = properties;
		this.assertionIssuer = assertionIssuer;
		this.booksSsoClient = booksSsoClient;
		this.publicJwkSet = publicJwkSet;
	}

	@GetMapping("/")
	String home(@AuthenticationPrincipal UserDetails user, Model model) {
		model.addAttribute("company", properties);
		model.addAttribute("employee", user == null ? null : properties.findEmployee(user.getUsername()).orElse(null));
		model.addAttribute("booksUrl", properties.booksSso().startUrl() + "?company=" + properties.code());
		return "index";
	}

	/**
	 * books-sso가 nonce를 붙여 직원을 보내는 주소. 로그인하지 않았으면 로그인한 뒤 이 주소로 돌아온다.
	 */
	@GetMapping("/sso/issue")
	String issue(@AuthenticationPrincipal UserDetails user, @RequestParam String nonce) {
		if (!NONCE.matcher(nonce).matches()) {
			throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "nonce 형식이 올바르지 않습니다");
		}
		PortalProperties.Employee employee = properties.findEmployee(user.getUsername()).orElseThrow();
		try {
			return "redirect:" + booksSsoClient.exchange(assertionIssuer.issue(employee, nonce));
		}
		catch (RestClientException | IllegalStateException ex) {
			// books-sso가 JWT를 거절했거나 응답하지 않았다. 거절 이유는 books-sso 로그에 남는다
			throw new ResponseStatusException(HttpStatus.BAD_GATEWAY, "전자책 서비스에 연결하지 못했습니다", ex);
		}
	}

	/**
	 * RFC 7517 JWK Set. 공개키만 담는다.
	 */
	@GetMapping("/.well-known/jwks.json")
	@ResponseBody
	Map<String, Object> jwks() {
		return publicJwkSet.toJSONObject(true);
	}

}
