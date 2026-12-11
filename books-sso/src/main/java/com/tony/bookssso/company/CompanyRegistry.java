package com.tony.bookssso.company;

import com.tony.bookssso.BooksSsoProperties;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * 계약한 회사 목록. 회사는 화면의 회사 코드로도, JWT의 iss로도 찾는다.
 */
@Component
public class CompanyRegistry {

	private final List<RegisteredCompany> companies;

	public CompanyRegistry(BooksSsoProperties properties) {
		this.companies = properties.companies().entrySet().stream()
				.map(entry -> new RegisteredCompany(entry.getKey(), entry.getValue().issuer(),
						entry.getValue().jwksUri(), entry.getValue().issueUrl()))
				.toList();
		// iss로 회사를 하나로 정하지 못하면 서명 키도 하나로 정할 수 없다
		long distinctIssuers = companies.stream().map(RegisteredCompany::issuer).distinct().count();
		if (distinctIssuers != companies.size()) {
			throw new IllegalStateException("두 회사가 같은 iss로 등록되어 있다: " + companies.stream()
					.collect(Collectors.groupingBy(RegisteredCompany::issuer, Collectors.counting())));
		}
	}

	public List<RegisteredCompany> all() {
		return companies;
	}

	public Optional<RegisteredCompany> findByCode(String code) {
		return find(RegisteredCompany::code, code);
	}

	public Optional<RegisteredCompany> findByIssuer(String issuer) {
		return find(RegisteredCompany::issuer, issuer);
	}

	private Optional<RegisteredCompany> find(Function<RegisteredCompany, String> key, String value) {
		return companies.stream().filter(company -> key.apply(company).equals(value)).findFirst();
	}

}
