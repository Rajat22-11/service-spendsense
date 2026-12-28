package com.spendsense.ledger.config;

import com.spendsense.ledger.common.ErrorCode;
import com.spendsense.ledger.common.Problems;
import com.spendsense.ledger.user.CurrentUser;
import com.spendsense.ledger.user.UserRepository;
import jakarta.servlet.DispatcherType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.security.authentication.AuthenticationServiceException;
import org.springframework.security.authentication.InsufficientAuthenticationException;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.time.Duration;
import java.util.List;

@Configuration
public class SecurityConfig {

    private static final Logger log = LoggerFactory.getLogger(SecurityConfig.class);

    /** CSRF protection is off because no cookie or session identifies the user. */
    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, Problems problems) {
        AuthenticationEntryPoint unauthorized = (request, response, failure) -> {
            ErrorCode code = codeOf(failure);
            if (code.status() == HttpStatus.UNAUTHORIZED) {
                // "Basic" would make browsers open their own login dialog.
                response.setHeader(HttpHeaders.WWW_AUTHENTICATE, "xBasic realm=\"ledger\"");
            }
            problems.write(request, response, code);
        };
        return http
                .csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .httpBasic(basic -> basic.authenticationEntryPoint(unauthorized))
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((request, response, denied) ->
                                problems.write(request, response, ErrorCode.FORBIDDEN)))
                .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/actuator/health").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/register").permitAll()
                        .requestMatchers("/api/admin/**").hasRole("ADMIN")
                        .anyRequest().authenticated())
                .build();
    }

    @Bean
    UserDetailsService userDetailsService(UserRepository users) {
        return email -> users.findByEmail(email.strip())
                .map(CurrentUser::of)
                .orElseThrow(() -> new UsernameNotFoundException("unknown user"));
    }

    @Bean
    PasswordEncoder passwordEncoder() {
        return PasswordEncoderFactories.createDelegatingPasswordEncoder();
    }

    @Bean
    CorsConfigurationSource corsConfigurationSource(AppProperties properties) {
        CorsConfiguration cors = new CorsConfiguration();
        String origin = properties.corsOrigin();
        cors.setAllowedOrigins(origin == null || origin.isBlank() ? List.of() : List.of(origin));
        cors.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE"));
        cors.setAllowedHeaders(List.of(HttpHeaders.AUTHORIZATION, HttpHeaders.CONTENT_TYPE,
                RequestLogFilter.HEADER));
        cors.setExposedHeaders(List.of(RequestLogFilter.HEADER, HttpHeaders.RETRY_AFTER));
        cors.setMaxAge(Duration.ofHours(1));
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", cors);
        return source;
    }

    /** Loading the user can fail as well. That is an outage or a bug, not a wrong password. */
    private static ErrorCode codeOf(AuthenticationException failure) {
        if (failure instanceof AuthenticationServiceException) {
            return Problems.report(failure);
        }
        if (failure instanceof InsufficientAuthenticationException) {
            return ErrorCode.LOGIN_REQUIRED;
        }
        log.warn("login failed");
        return ErrorCode.LOGIN_FAILED;
    }
}
