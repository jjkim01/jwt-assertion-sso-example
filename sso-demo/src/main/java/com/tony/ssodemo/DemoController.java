package com.tony.ssodemo;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;
import java.util.Map;

/**
 * 시연 화면이 부르는 API. 화면은 static/index.html에 있다.
 */
@RestController
class DemoController {

	record StartRequest(String portal, String employee) {
	}

	private final DemoService demo;

	private final Attacks attacks;

	DemoController(DemoService demo, Attacks attacks) {
		this.demo = demo;
		this.attacks = attacks;
	}

	@GetMapping("/api/portals")
	List<DemoService.PortalView> portals() {
		return demo.portals();
	}

	@PostMapping("/api/runs")
	DemoService.RunView start(@RequestBody StartRequest request) {
		return demo.start(request.portal(), request.employee());
	}

	@GetMapping("/api/runs/{id}")
	DemoService.RunView find(@PathVariable String id) {
		return demo.find(id);
	}

	@PostMapping("/api/runs/{id}/next")
	DemoRun.Hop next(@PathVariable String id) {
		return demo.next(id);
	}

	@PostMapping("/api/runs/{id}/withdraw")
	List<Exchange> withdraw(@PathVariable String id) {
		return demo.withdraw(id);
	}

	@PostMapping("/api/runs/{id}/attacks/{kind}")
	Attacks.AttackView attack(@PathVariable String id, @PathVariable String kind) {
		return attacks.run(id, kind);
	}

	@ExceptionHandler(ResponseStatusException.class)
	ResponseEntity<Map<String, String>> failed(ResponseStatusException ex) {
		return ResponseEntity.status(ex.getStatusCode())
				.body(Map.of("message", ex.getReason() == null ? "요청을 처리하지 못했습니다" : ex.getReason()));
	}

}
