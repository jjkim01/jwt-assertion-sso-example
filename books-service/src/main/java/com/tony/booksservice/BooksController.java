package com.tony.booksservice;

import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.core.oidc.user.OidcUser;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;

import java.time.Clock;
import java.util.List;

/**
 * 전자책 서비스 화면. 처음 들어온 직원은 약관 동의를 마쳐야 서비스를 쓸 수 있다.
 */
@Controller
class BooksController {

	/**
	 * 예제 화면에 보여 줄 책. 저작권 보호 기간이 끝난 작품이다.
	 */
	private static final List<Book> BOOKS = List.of(
			new Book("운수 좋은 날", "현진건", 72),
			new Book("메밀꽃 필 무렵", "이효석", 35),
			new Book("진달래꽃", "김소월", 100),
			new Book("날개", "이상", 8));

	/**
	 * @param progress 읽은 정도(%). 화면의 진행 막대에 쓴다
	 */
	record Book(String title, String author, int progress) {
	}

	private final MemberStore members;

	private final Clock clock;

	BooksController(MemberStore members, Clock clock) {
		this.members = members;
		this.clock = clock;
	}

	@GetMapping("/")
	String home(@AuthenticationPrincipal OidcUser user, Model model) {
		if (members.findBySsoSubject(user.getSubject()).isEmpty()) {
			return "redirect:/consent";
		}
		model.addAttribute("name", user.getFullName());
		model.addAttribute("company", user.getClaimAsString("company"));
		model.addAttribute("books", BOOKS);
		return "home";
	}

	@GetMapping("/consent")
	String consentForm(@AuthenticationPrincipal OidcUser user, Model model) {
		if (members.findBySsoSubject(user.getSubject()).isPresent()) {
			return "redirect:/";
		}
		model.addAttribute("name", user.getFullName());
		model.addAttribute("company", user.getClaimAsString("company"));
		return "consent";
	}

	/**
	 * 개인정보 처리 동의는 회사가 직원 대신 할 수 없어 직원에게 직접 받는다. 약관은 필수, 마케팅은 선택이다.
	 */
	@PostMapping("/consent")
	String consent(@AuthenticationPrincipal OidcUser user,
			@RequestParam(defaultValue = "false") boolean terms,
			@RequestParam(defaultValue = "false") boolean marketing,
			Model model, HttpServletResponse response) {
		if (!terms) {
			response.setStatus(HttpStatus.BAD_REQUEST.value());
			model.addAttribute("name", user.getFullName());
			model.addAttribute("company", user.getClaimAsString("company"));
			model.addAttribute("error", "서비스 이용 약관에 동의해야 전자책 서비스를 쓸 수 있습니다.");
			return "consent";
		}
		members.createIfAbsent(user.getSubject(), user.getClaimAsString("company"), marketing, clock.instant());
		return "redirect:/";
	}

	/**
	 * 개인정보 처리 동의를 철회한다. 회원 정보만 지우고 로그인은 그대로 두므로, 첫 화면으로 가면 동의 화면이 다시 나온다.
	 */
	@PostMapping("/withdraw")
	String withdraw(@AuthenticationPrincipal OidcUser user) {
		members.deleteBySsoSubject(user.getSubject());
		return "redirect:/";
	}

}
