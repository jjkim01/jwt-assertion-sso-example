package com.tony.booksservice;

import java.time.Instant;

/**
 * 약관에 동의한 직원. 동의하기 전에는 만들지 않는다.
 *
 * @param ssoSubject books-sso ID 토큰의 sub
 */
public record Member(long id, String ssoSubject, String companyCode, Instant termsAgreedAt, boolean marketingAgreed) {
}
