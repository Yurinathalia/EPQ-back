package com.epq.epq_bakend;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class EpqBakendApplication {

	public static void main(String[] args) {
		SpringApplication.run(EpqBakendApplication.class, args);
	}

}
