package com.krs.backend;

import com.krs.backend.utils.AppTime;
import jakarta.annotation.PostConstruct;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.data.web.config.EnableSpringDataWebSupport;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.util.TimeZone;

@SpringBootApplication
@EnableScheduling
@EnableSpringDataWebSupport(pageSerializationMode = EnableSpringDataWebSupport.PageSerializationMode.VIA_DTO)
public class BackendApplication {

	@PostConstruct
	public void initTimeZone() {
		TimeZone.setDefault(TimeZone.getTimeZone(AppTime.IST_ZONE));
	}

	public static void main(String[] args) {
		TimeZone.setDefault(TimeZone.getTimeZone(AppTime.IST_ZONE));
		SpringApplication.run(BackendApplication.class, args);
	}

}
