package com.tony.bookssso.assertion;

/**
 * JWT를 받아들이지 않은 이유. 이유는 응답과 로그에 남겨, 연동하는 회사가 무엇을 고칠지 알 수 있게 한다.
 */
public class InvalidAssertionException extends RuntimeException {

	private final Reason reason;

	public InvalidAssertionException(Reason reason, String message) {
		this(reason, message, null);
	}

	public InvalidAssertionException(Reason reason, String message, Throwable cause) {
		super(message, cause);
		this.reason = reason;
	}

	public Reason reason() {
		return reason;
	}

	public enum Reason {

		MALFORMED,
		UNREGISTERED_ISSUER,
		INVALID_SIGNATURE,
		WRONG_AUDIENCE,
		EXPIRED,
		LIFETIME_TOO_LONG,
		MISSING_CLAIM,
		REPLAYED;

		public String code() {
			return name().toLowerCase();
		}

	}

}
