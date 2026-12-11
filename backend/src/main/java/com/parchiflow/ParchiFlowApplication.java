package com.parchiflow;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.autoconfigure.security.servlet.UserDetailsServiceAutoConfiguration;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;

@SpringBootApplication(exclude = UserDetailsServiceAutoConfiguration.class) // no default in-memory user / generated password
@ConfigurationPropertiesScan
public class ParchiFlowApplication {
    public static void main(String[] args) {
        SpringApplication.run(ParchiFlowApplication.class, args);
    }
}
