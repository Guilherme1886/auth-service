package com.example.authservice.infra.config;

import com.example.authservice.infra.security.JwtProperties;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Configuration
@EnableConfigurationProperties({JwtProperties.class, IntrospectCacheProperties.class})
public class PropertiesConfig {
}
