package com.notification.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.servers.Server;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.List;

@Configuration
public class OpenApiConfig {

    @Value("${server.port:8081}")
    private int serverPort;

    @Value("${notification.api.base-url:}")
    private String baseUrl;

    @Bean
    public OpenAPI notificationServiceOpenAPI() {
        String serverUrl = baseUrl.isBlank() 
                ? "http://localhost:" + serverPort 
                : baseUrl;
        
        return new OpenAPI()
                .info(new Info()
                        .title("Notification Service API")
                        .description("REST API for Notification Service - handles booking event notifications via RabbitMQ")
                        .version("1.0.0")
                        .contact(new Contact()
                                .name("API Support")
                                .email("support@notification.local")))
                .servers(List.of(
                        new Server().url(serverUrl).description("API Server")
                ));
    }
}
