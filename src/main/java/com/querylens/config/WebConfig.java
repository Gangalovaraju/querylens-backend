package com.querylens.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.info.Contact;
import io.swagger.v3.oas.models.info.Info;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Web configuration for QueryLens.
 *
 * @author Ganga Lova Raju Yerikireddy
 */
@Configuration
public class WebConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOrigins("http://localhost:3000", "http://localhost:5173", "http://localhost:4173")
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("*")
                .maxAge(3600);
    }

    @Bean
    public OpenAPI queryLensOpenAPI() {
        return new OpenAPI()
                .info(new Info()
                        .title("QueryLens API")
                        .version("1.0.0")
                        .description("PostgreSQL Query Intelligence Platform — Analyze EXPLAIN plans, detect performance issues, and get actionable optimization suggestions.")
                        .contact(new Contact()
                                .name("Ganga Lova Raju Yerikireddy")
                                .url("https://github.com/gangalovaraju")
                                .email("gangalovaraju2002@gmail.com")));
    }
}
