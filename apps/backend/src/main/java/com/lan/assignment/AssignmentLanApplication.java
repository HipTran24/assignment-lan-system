package com.lan.assignment;

import com.lan.assignment.common.config.AppProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(AppProperties.class)
public class AssignmentLanApplication {

    public static void main(String[] args) {
        SpringApplication.run(AssignmentLanApplication.class, args);
    }
}
