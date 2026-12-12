package com.tony.ssodemo;

import org.springframework.stereotype.Component;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.locks.ReentrantLock;
import java.util.function.Supplier;

/**
 * 브라우저 요청 하나가 일으킨 서버 간 요청을 모은다. 서버 간 요청은 중계(RelayController)를 거치며 기록되는데,
 * 어느 브라우저 요청에서 나왔는지 알 수 없으므로 시연 요청을 한 번에 하나씩만 보내 그동안 기록된 것을 묶는다.
 */
@Component
class Recorder {

	record Captured<T>(T value, List<Exchange> serverToServer) {
	}

	private final ReentrantLock lock = new ReentrantLock();

	private volatile List<Exchange> current;

	<T> Captured<T> capture(Supplier<T> work) {
		lock.lock();
		try {
			List<Exchange> recorded = new CopyOnWriteArrayList<>();
			current = recorded;
			try {
				T value = work.get();
				return new Captured<>(value, List.copyOf(recorded));
			}
			finally {
				current = null;
			}
		}
		finally {
			lock.unlock();
		}
	}

	void record(Exchange exchange) {
		List<Exchange> recorded = current;
		if (recorded != null) {
			recorded.add(exchange);
		}
	}

}
