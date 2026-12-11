package com.tony.bookssso.support;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * MySQL을 Testcontainers로 띄우고, 테스트용 회사 포털의 JWKS 주소를 등록한다. 테스트 클래스들이 같은 컨텍스트를 함께 쓴다.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
public abstract class IntegrationTest {

	@DynamicPropertySource
	static void companies(DynamicPropertyRegistry registry) {
		TestCompanies.register(registry);
	}

}
