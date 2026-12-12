package com.tony.bookssso.entry;

import com.tony.bookssso.BooksSsoProperties;
import com.tony.bookssso.account.SsoAccountStore;
import com.tony.bookssso.account.SsoPrincipal;
import com.tony.bookssso.company.CompanyRegistry;
import com.tony.bookssso.company.RegisteredCompany;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseCookie;
import org.springframework.http.ResponseEntity;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.FactorGrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContext;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.HttpSessionSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.bind.annotation.CookieValue;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.Duration;
import java.util.List;

/**
 * 브라우저가 지나가는 두 주소. 흐름을 시작할 때 nonce를 심고, 진입 주소를 열 때 JWT에 담겨 온 nonce와 대조한다.
 */
@RestController
class EntryController {

	static final String NONCE_COOKIE = "SSO_NONCE";

	static final String JWT_ASSERTION_FACTOR = "JWT_ASSERTION";

	/**
	 * 포털에 로그인하지 않은 직원은 포털 로그인을 거쳐 돌아오므로, 진입 티켓보다 넉넉하게 둔다.
	 */
	private static final Duration NONCE_LIFETIME = Duration.ofMinutes(5);

	private static final Logger log = LoggerFactory.getLogger(EntryController.class);

	private final CompanyRegistry companies;

	private final EntryTicketStore tickets;

	private final SsoAccountStore accounts;

	private final URI serviceLoginUrl;

	private final boolean secureCookie;

	private final Clock clock;

	private final SecurityContextRepository securityContextRepository = new HttpSessionSecurityContextRepository();

	EntryController(CompanyRegistry companies, EntryTicketStore tickets, SsoAccountStore accounts,
			BooksSsoProperties properties, Clock clock) {
		this.companies = companies;
		this.tickets = tickets;
		this.accounts = accounts;
		this.serviceLoginUrl = properties.serviceLoginUrl();
		this.secureCookie = "https".equals(properties.publicUrl().getScheme());
		this.clock = clock;
	}

	/**
	 * 회사 포털의 "전자책 바로가기"가 여는 주소.
	 */
	@GetMapping("/sso/start")
	ResponseEntity<Void> start(@RequestParam String company) {
		RegisteredCompany registered = companies.findByCode(company)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "등록되지 않은 회사입니다"));
		String nonce = EntryTicketStore.randomToken();
		URI issueUrl = UriComponentsBuilder.fromUri(registered.issueUrl()).queryParam("nonce", nonce).build().toUri();
		return ResponseEntity.status(HttpStatus.FOUND)
				.header(HttpHeaders.SET_COOKIE, nonceCookie(nonce, NONCE_LIFETIME).toString())
				.location(issueUrl)
				.build();
	}

	/**
	 * 회사 포털이 직원을 보내는 1회용 진입 주소. 티켓은 nonce가 맞지 않아도 쓴 것으로 처리한다.
	 */
	@GetMapping("/sso/enter")
	ResponseEntity<Void> enter(@RequestParam String ticket,
			@CookieValue(name = NONCE_COOKIE, required = false) String browserNonce,
			HttpServletRequest request, HttpServletResponse response) {
		EntryTicket entry = tickets.consume(ticket)
				.orElseThrow(() -> new ResponseStatusException(HttpStatus.BAD_REQUEST, "만료되었거나 이미 쓴 진입 주소입니다"));
		response.addHeader(HttpHeaders.SET_COOKIE, nonceCookie("", Duration.ZERO).toString());
		// 다른 사람이 자기 진입 주소를 이 브라우저에서 열게 한 경우(로그인 CSRF), 이 브라우저에는 그 nonce가 없다
		if (browserNonce == null || !MessageDigest.isEqual(
				browserNonce.getBytes(StandardCharsets.UTF_8), entry.nonce().getBytes(StandardCharsets.UTF_8))) {
			log.warn("[ENTRY] nonce mismatch company={}", entry.companyCode());
			throw new ResponseStatusException(HttpStatus.FORBIDDEN, "이 브라우저에서 시작한 로그인이 아닙니다");
		}
		String accountId = accounts.findOrCreate(entry.companyCode(), entry.issuer(), entry.subject());
		logIn(new SsoPrincipal(accountId, entry.companyCode(), entry.name()), request, response);
		// books-service 첫 화면이 아니라 OIDC 로그인 시작 주소로 보낸다. books-service에 앞 사람의 세션이 남아 있어도
		// 방금 들어온 직원으로 다시 로그인한다
		return ResponseEntity.status(HttpStatus.FOUND).location(serviceLoginUrl).build();
	}

	/**
	 * 직원 브라우저가 여는 주소라, 거절할 때 직원이 읽을 문구를 본문에 담는다.
	 * Spring Boot 기본 오류 응답은 메시지를 감춘다. 전역 설정으로 메시지를 켜면 다른 예외의 내부 메시지까지 나가므로,
	 * 이 컨트롤러가 직접 쓴 ResponseStatusException의 문구만 보여 준다.
	 */
	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<String> refused(ResponseStatusException ex) {
		return ResponseEntity.status(ex.getStatusCode())
				.contentType(new MediaType(MediaType.TEXT_PLAIN, StandardCharsets.UTF_8))
				.body(ex.getReason());
	}

	private void logIn(SsoPrincipal principal, HttpServletRequest request, HttpServletResponse response) {
		// 로그인 전에 쓰던 세션 ID를 이어 쓰지 않는다(세션 고정 공격)
		HttpSession previous = request.getSession(false);
		if (previous != null) {
			previous.invalidate();
		}
		SecurityContext context = SecurityContextHolder.createEmptyContext();
		// Spring Security 7은 인증 수단과 시각을 FactorGrantedAuthority로 남기고, Authorization Server가 이 시각을
		// ID 토큰의 auth_time으로 쓴다. 이 로그인의 인증 수단은 회사가 서명한 JWT라 이름을 따로 둔다
		List<GrantedAuthority> authorities = List.of(
				new SimpleGrantedAuthority("ROLE_EMPLOYEE"),
				FactorGrantedAuthority.withFactor(JWT_ASSERTION_FACTOR).issuedAt(clock.instant()).build());
		context.setAuthentication(UsernamePasswordAuthenticationToken.authenticated(principal, null, authorities));
		securityContextRepository.saveContext(context, request, response);
	}

	private ResponseCookie nonceCookie(String value, Duration maxAge) {
		return ResponseCookie.from(NONCE_COOKIE, value)
				.httpOnly(true)
				.secure(secureCookie)
				.sameSite("Lax")
				.path("/sso/enter")
				.maxAge(maxAge)
				.build();
	}

}
