package com.tony.companyportal;

import com.nimbusds.jose.JOSEException;
import com.nimbusds.jose.JWSAlgorithm;
import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.KeyUse;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.gen.RSAKeyGenerator;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.nimbusds.jose.proc.SecurityContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.text.ParseException;

/**
 * JWT 서명 키. 다시 시작해도 같은 키를 쓰도록 파일에 둔다.
 * 키가 바뀌는데 kid가 같으면, JWKS를 캐시한 books-sso가 캐시가 만료될 때까지 서명 검증에 실패한다.
 */
@Configuration(proxyBeanMethods = false)
class SigningKeyConfig {

	@Bean
	RSAKey signingKey(PortalProperties properties) {
		return loadOrGenerate(properties.signingKey());
	}

	@Bean
	JWKSet publicJwkSet(RSAKey signingKey) {
		return new JWKSet(signingKey.toPublicJWK());
	}

	@Bean
	JwtEncoder jwtEncoder(RSAKey signingKey) {
		return new NimbusJwtEncoder(new ImmutableJWKSet<SecurityContext>(new JWKSet(signingKey)));
	}

	static RSAKey loadOrGenerate(PortalProperties.SigningKey settings) {
		Path path = settings.path();
		try {
			if (Files.exists(path)) {
				RSAKey key = RSAKey.parse(Files.readString(path));
				if (!settings.kid().equals(key.getKeyID())) {
					throw new IllegalStateException(
							"서명 키 파일의 kid(" + key.getKeyID() + ")가 설정(" + settings.kid() + ")과 다르다: " + path);
				}
				return key;
			}
			RSAKey key = new RSAKeyGenerator(2048)
					.keyID(settings.kid())
					.keyUse(KeyUse.SIGNATURE)
					.algorithm(JWSAlgorithm.RS256)
					.generate();
			write(path, key.toJSONString());
			return key;
		}
		catch (IOException ex) {
			throw new UncheckedIOException(ex);
		}
		catch (ParseException | JOSEException ex) {
			throw new IllegalStateException("서명 키를 읽거나 만들지 못했다: " + path, ex);
		}
	}

	private static void write(Path path, String content) throws IOException {
		Path parent = path.toAbsolutePath().getParent();
		Files.createDirectories(parent);
		Files.writeString(path, content);
		// 개인키라 소유자만 읽게 한다. POSIX 권한이 없는 파일 시스템(Windows)에서는 건너뛴다
		if (parent.getFileSystem().supportedFileAttributeViews().contains("posix")) {
			Files.setPosixFilePermissions(path, PosixFilePermissions.fromString("rw-------"));
		}
	}

}
