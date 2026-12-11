package com.tony.companyportal;

import com.nimbusds.jose.jwk.RSAKey;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

class SigningKeyConfigTest {

	@TempDir
	Path dir;

	@Test
	void keepsTheSameKeyAcrossRestarts() {
		PortalProperties.SigningKey settings = new PortalProperties.SigningKey(dir.resolve("keys/company-a.json"), "company-a-2026-12");

		RSAKey first = SigningKeyConfig.loadOrGenerate(settings);
		RSAKey second = SigningKeyConfig.loadOrGenerate(settings);

		assertEquals(first, second);
		assertEquals("company-a-2026-12", second.getKeyID());
	}

	@Test
	void refusesAKeyFileWhoseKidDiffersFromTheSettings() {
		Path path = dir.resolve("company-a.json");
		SigningKeyConfig.loadOrGenerate(new PortalProperties.SigningKey(path, "company-a-2026-11"));

		assertThrows(IllegalStateException.class,
				() -> SigningKeyConfig.loadOrGenerate(new PortalProperties.SigningKey(path, "company-a-2026-12")));
	}

}
