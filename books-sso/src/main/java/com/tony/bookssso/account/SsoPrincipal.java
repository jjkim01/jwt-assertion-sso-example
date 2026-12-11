package com.tony.bookssso.account;

import org.springframework.security.core.AuthenticatedPrincipal;

import java.io.Serializable;

/**
 * books-sso에 로그인한 직원. getName()이 OIDC ID 토큰의 sub가 된다.
 *
 * @param accountId books-sso가 (iss, sub)마다 만든 계정 ID. 회사의 직원 ID를 books-service에 그대로 넘기지 않는다
 * @param companyCode 직원이 속한 회사 코드
 * @param name 회사가 JWT에 담아 보낸 이름. 저장하지 않고 ID 토큰으로만 넘긴다
 */
public record SsoPrincipal(String accountId, String companyCode, String name) implements AuthenticatedPrincipal, Serializable {

	@Override
	public String getName() {
		return accountId;
	}

}
