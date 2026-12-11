package com.tony.bookssso.support;

import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.JWSHeader;
import com.nimbusds.jose.JWSSigner;
import com.nimbusds.jose.crypto.MACSigner;
import com.nimbusds.jose.crypto.RSASSASigner;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jwt.JWTClaimsSet;
import com.nimbusds.jwt.PlainJWT;
import com.nimbusds.jwt.SignedJWT;
import com.sun.net.httpserver.HttpServer;
import org.springframework.test.context.DynamicPropertyRegistry;

import java.io.IOException;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.Date;
import java.util.UUID;

/**
 * 테스트용 회사 포털 두 곳. 실제 company-portal처럼 JWKS를 HTTP로 공개하고, 회사 키로 JWT를 서명한다.
 */
public final class TestCompanies {

	public static final String AUDIENCE = "http://sso.localhost:9000/sso/assertion";

	public static final String COMPANY_A_ISSUER = "https://company-a.example";

	public static final String COMPANY_B_ISSUER = "https://company-b.example";

	public static final RSAKey COMPANY_A_KEY = generate("company-a-2026-12");

	public static final RSAKey COMPANY_B_KEY = generate("company-b-2026-12");

	private static final HttpServer JWKS_SERVER = startJwksServer();

	private TestCompanies() {
	}

	public static void register(DynamicPropertyRegistry registry) {
		String base = "http://localhost:" + JWKS_SERVER.getAddress().getPort();
		registry.add("books-sso.companies.company-a.jwks-uri", () -> base + "/company-a/jwks.json");
		registry.add("books-sso.companies.company-b.jwks-uri", () -> base + "/company-b/jwks.json");
	}

	/**
	 * company-a 직원 E1024의 정상 JWT에서 시작한다. 테스트마다 한 값만 바꿔 그 검증만 실패하게 한다.
	 */
	public static Assertion companyAEmployee() {
		return new Assertion();
	}

	public static String newNonce() {
		return UUID.randomUUID().toString().replace("-", "");
	}

	public static final class Assertion {

		private String issuer = COMPANY_A_ISSUER;

		private String subject = "E1024";

		private String audience = AUDIENCE;

		private Instant expiresAt = Instant.now().plusSeconds(60);

		private String jti = UUID.randomUUID().toString();

		private String nonce = newNonce();

		private RSAKey key = COMPANY_A_KEY;

		public Assertion issuer(String issuer) {
			this.issuer = issuer;
			return this;
		}

		public Assertion subject(String subject) {
			this.subject = subject;
			return this;
		}

		public Assertion audience(String audience) {
			this.audience = audience;
			return this;
		}

		public Assertion expiresAt(Instant expiresAt) {
			this.expiresAt = expiresAt;
			return this;
		}

		public Assertion nonce(String nonce) {
			this.nonce = nonce;
			return this;
		}

		public Assertion signedWith(RSAKey key) {
			this.key = key;
			return this;
		}

		public String nonce() {
			return nonce;
		}

		public JWTClaimsSet claims() {
			return new JWTClaimsSet.Builder()
					.issuer(issuer)
					.subject(subject)
					.audience(audience)
					.expirationTime(Date.from(expiresAt))
					.jwtID(jti)
					.claim("nonce", nonce)
					.claim("name", "홍길동")
					.build();
		}

		public String sign() {
			JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.RS256).keyID(key.getKeyID()).build();
			return sign(header, rsaSigner(key));
		}

		/**
		 * 서명 없이 alg를 none으로 둔 JWT.
		 */
		public String unsigned() {
			return new PlainJWT(claims()).serialize();
		}

		/**
		 * 공개된 회사 공개키를 HMAC 비밀키로 써서 HS256으로 서명한 JWT. 검증 쪽이 JWT의 alg를 믿으면 통과하는 공격이다.
		 */
		public String hmacSignedWithPublicKey() {
			try {
				byte[] secret = key.toRSAPublicKey().getEncoded();
				JWSHeader header = new JWSHeader.Builder(JWSAlgorithm.HS256).keyID(key.getKeyID()).build();
				return sign(header, new MACSigner(secret));
			}
			catch (Exception ex) {
				throw new IllegalStateException(ex);
			}
		}

		private String sign(JWSHeader header, JWSSigner signer) {
			try {
				SignedJWT jwt = new SignedJWT(header, claims());
				jwt.sign(signer);
				return jwt.serialize();
			}
			catch (Exception ex) {
				throw new IllegalStateException(ex);
			}
		}

		private static JWSSigner rsaSigner(RSAKey key) {
			try {
				return new RSASSASigner(key);
			}
			catch (Exception ex) {
				throw new IllegalStateException(ex);
			}
		}

	}

	private static RSAKey generate(String kid) {
		try {
			return new RSAKeyGenerator(2048).keyID(kid).keyUse(KeyUse.SIGNATURE).algorithm(JWSAlgorithm.RS256).generate();
		}
		catch (Exception ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static HttpServer startJwksServer() {
		try {
			HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
			serve(server, "/company-a/jwks.json", COMPANY_A_KEY);
			serve(server, "/company-b/jwks.json", COMPANY_B_KEY);
			server.start();
			return server;
		}
		catch (IOException ex) {
			throw new IllegalStateException(ex);
		}
	}

	private static void serve(HttpServer server, String path, RSAKey key) {
		byte[] body = new JWKSet(key.toPublicJWK()).toString().getBytes(StandardCharsets.UTF_8);
		server.createContext(path, exchange -> {
			exchange.getResponseHeaders().add("Content-Type", "application/json");
			exchange.sendResponseHeaders(200, body.length);
			try (OutputStream out = exchange.getResponseBody()) {
				out.write(body);
			}
		});
	}

}
