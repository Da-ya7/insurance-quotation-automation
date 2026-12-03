
package com.insurance.quotation.config;

import java.util.List;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import com.insurance.quotation.security.JwtAuthenticationFilter;

@Configuration
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;

    @org.springframework.beans.factory.annotation.Value(
            "${app.cors-origin:http://localhost:4200}")
    private String corsOrigin;

    public SecurityConfig(
            JwtAuthenticationFilter jwtAuthenticationFilter) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    public AuthenticationManager authenticationManager(
            AuthenticationConfiguration configuration) throws Exception {

        return configuration.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http) throws Exception {

        http
                .csrf(csrf -> csrf.disable())

                .cors(cors ->
                        cors.configurationSource(corsConfigurationSource()))

                .sessionManagement(session ->
                        session.sessionCreationPolicy(
                                SessionCreationPolicy.STATELESS
                        )
                )

                .authorizeHttpRequests(auth -> auth

                        // OPTIONS requests
                        .requestMatchers(
                                HttpMethod.OPTIONS,
                                "/**"
                        ).permitAll()

                        // Public endpoints
                        .requestMatchers(
                                "/",
                                "/error",
                                "/api/auth/**",
                                "/actuator/health",
                                "/api/public/**"
                        ).permitAll()

                        // Chatbot integration
                        .requestMatchers(
                                "/api/integration/chatbot/**"
                        ).permitAll()

                        // Public mobile-number search
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/clients/search-by-mobile"
                        ).permitAll()

                        // User Management: ADMIN only
                        .requestMatchers(
                                "/api/admin/users/**"
                        ).hasRole("ADMIN")

                        // Master Data: ADMIN can access all operations
                        .requestMatchers(
                                "/api/master/**"
                        ).hasRole("ADMIN")

                        // Submit approval requests
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/request-approvals/requests/*/submit"
                        ).hasAnyRole("VIEWER", "APPROVER", "ADMIN")

                        // Direct approval decisions
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/request-approvals/requests/*/decision"
                        ).hasAnyRole("ADMIN", "APPROVER")

                        // View pending approval notifications
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/request-approvals/pending"
                        ).hasAnyRole("ADMIN", "APPROVER")

                        // Decide approval notifications
                        .requestMatchers(
                                HttpMethod.PUT,
                                "/api/request-approvals/*/decision"
                        ).hasAnyRole("ADMIN", "APPROVER")

                        // Deny other approval endpoints
                        .requestMatchers(
                                "/api/request-approvals/**"
                        ).denyAll()

                        // Dashboard: all four roles can view
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/dashboard/**"
                        ).hasAnyRole(
                                "ADMIN", "APPROVER", "VIEWER", "OPERATIONS"
                        )

                        // Requests: all four roles can view
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/requests/**"
                        ).hasAnyRole(
                                "ADMIN", "APPROVER", "VIEWER", "OPERATIONS"
                        )

                        // Clients: all four roles can view
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/clients/**"
                        ).hasAnyRole(
                                "ADMIN", "APPROVER", "VIEWER", "OPERATIONS"
                        )

                        // Quotations: all four roles can view
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/quotations/**"
                        ).hasAnyRole(
                                "ADMIN", "APPROVER", "VIEWER", "OPERATIONS"
                        )

                        // Incoming Emails: Admin, Approver, Operations
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/emails/**"
                        ).hasAnyRole(
                                "ADMIN", "APPROVER", "OPERATIONS"
                        )

                        // Missing Information: Admin, Approver, Operations
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/missing-information/**"
                        ).hasAnyRole(
                                "ADMIN", "APPROVER", "OPERATIONS"
                        )

                        // Reports: Admin, Approver, Operations
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/reports/**"
                        ).hasAnyRole(
                                "ADMIN", "APPROVER", "OPERATIONS"
                        )

                        // Existing staff API permissions
                        .requestMatchers("/api/**")
                        .hasAnyRole("ADMIN", "OPERATIONS")

                        // Actuator
                        .requestMatchers("/actuator/**")
                        .hasAnyRole("ADMIN", "OPERATIONS")

                        .anyRequest().permitAll()
                )

                .addFilterBefore(
                        jwtAuthenticationFilter,
                        UsernamePasswordAuthenticationFilter.class
                );

        return http.build();
    }

    @Bean
    public CorsConfigurationSource corsConfigurationSource() {

        CorsConfiguration configuration =
                new CorsConfiguration();

        configuration.setAllowedOrigins(
                List.of(corsOrigin)
        );

        configuration.setAllowedMethods(
                List.of(
                        "GET",
                        "POST",
                        "PUT",
                        "DELETE",
                        "OPTIONS"
                )
        );

        configuration.setAllowedHeaders(
                List.of("*")
        );

        configuration.setAllowCredentials(true);

        UrlBasedCorsConfigurationSource source =
                new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration(
                "/**",
                configuration
        );

        return source;
    }
}
