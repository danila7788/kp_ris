package org.example.lawyer_platform;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@EnableScheduling
public class LawyerPlatformApplication {

    public static void main(String[] args) {
        SpringApplication.run(LawyerPlatformApplication.class, args);
    }

}
