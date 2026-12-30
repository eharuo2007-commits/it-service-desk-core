package com.servicedesk.core;

import com.servicedesk.core.config.ServiceDeskProperties;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;

@SpringBootApplication
@EnableConfigurationProperties(ServiceDeskProperties.class)
public class ItServiceDeskCoreApplication {

    public static void main(String[] args) {
        SpringApplication.run(ItServiceDeskCoreApplication.class, args);
    }
}
