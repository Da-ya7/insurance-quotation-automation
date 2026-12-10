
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

                        // USER MANAGEMENT
                        .requestMatchers(
                                "/api/admin/users",
                                "/api/admin/users/"
                        ).hasAnyRole("ADMIN", "VIEWER")

                        .requestMatchers(
                                "/api/admin/users/**"
                        ).hasAnyRole("ADMIN", "VIEWER")

                        // MASTER DATA - ADMIN ONLY
                        .requestMatchers(
                                "/api/master/**"
                        ).hasRole("ADMIN")

                        // APPROVAL WORKFLOW

                        // Viewer: eligible requests
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/request-approvals/eligible-requests"
                        ).hasRole("VIEWER")

                        // Viewer: submit request to Admin
                        .requestMatchers(
                                HttpMethod.POST,
                                "/api/request-approvals/requests/*/submit"
                        ).hasAnyRole("VIEWER", "ADMIN")

                        // Viewer: final approvals
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/request-approvals/my-approvals"
                        ).hasRole("VIEWER")

                        .requestMatchers(
                                HttpMethod.PUT,
                                "/api/request-approvals/*/final-decision"
                        ).hasRole("VIEWER")

                        // Admin: pending approvals
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/request-approvals/pending"
                        ).hasRole("ADMIN")

                        // Admin: recommendation
                        .requestMatchers(
                                HttpMethod.PUT,
                                "/api/request-approvals/*/decision"
                        ).hasRole("ADMIN")

                        // Admin: direct final approval or rejection
                        .requestMatchers(
                                HttpMethod.PUT,
                                "/api/request-approvals/*/direct-decision"
                        ).hasRole("ADMIN")

                        // Deny all other approval endpoints
                        .requestMatchers(
                                "/api/request-approvals/**"
                        ).denyAll()

                        // DASHBOARD
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/dashboard/**"
                        ).hasAnyRole("ADMIN", "VIEWER")

                        // REQUESTS
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/requests/**"
                        ).hasAnyRole("ADMIN", "VIEWER")

                        // CLIENTS
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/clients/**"
                        ).hasAnyRole("ADMIN", "VIEWER")

                        // QUOTATIONS
                        .requestMatchers(
                                HttpMethod.GET,
                                "/api/quotations/**"
                        ).hasAnyRole("ADMIN", "VIEWER")

                        // INCOMING EMAILS - ADMIN ONLY
                        .requestMatchers(
                                "/api/emails/**"
                        ).hasRole("ADMIN")

                        // MISSING INFORMATION - ADMIN ONLY
                        .requestMatchers(
                                "/api/missing-information/**"
                        ).hasRole("ADMIN")

                        // REPORTS - ADMIN ONLY
                        .requestMatchers(
                                "/api/reports/**"
                        ).hasRole("ADMIN")

                        // ACTUATOR - ADMIN ONLY
                        .requestMatchers(
                                "/actuator/**"
                        ).hasRole("ADMIN")

                        // Remaining authenticated API endpoints
                        .requestMatchers("/api/**")
                        .hasAnyRole("ADMIN", "VIEWER")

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
