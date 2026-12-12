package com.tony.ssodemo;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication
@ConfigurationPropertiesScan
public class SsoDemoApplication {

	public static void main(String[] args) {
		SpringApplication.run(SsoDemoApplication.class, args);
	}

}
