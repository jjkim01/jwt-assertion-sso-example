package com.tony.bookssso.entry;

/**
 * 진입 주소를 열 때 꺼내는, 검증을 마친 JWT의 내용.
 */
public record EntryTicket(String companyCode, String issuer, String subject, String name, String nonce) {
}
