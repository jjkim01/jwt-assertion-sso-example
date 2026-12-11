package com.tony.bookssso;

import com.tony.bookssso.assertion.UsedAssertionStore;
import com.tony.bookssso.entry.EntryTicketStore;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Clock;

/**
 * 만료된 jti 기록과 진입 티켓을 지운다. 둘 다 만료 뒤에는 판정에 쓰이지 않는다.
 */
@Component
class ExpiredRecordCleaner {

	private final UsedAssertionStore usedAssertions;

	private final EntryTicketStore entryTickets;

	private final Clock clock;

	ExpiredRecordCleaner(UsedAssertionStore usedAssertions, EntryTicketStore entryTickets, Clock clock) {
		this.usedAssertions = usedAssertions;
		this.entryTickets = entryTickets;
		this.clock = clock;
	}

	@Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT10M")
	void deleteExpired() {
		usedAssertions.deleteExpired(clock.instant());
		entryTickets.deleteExpired(clock.instant());
	}

}
