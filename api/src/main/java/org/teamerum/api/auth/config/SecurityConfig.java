package org.teamerum.api.auth.config;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.MediaType;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.teamerum.api.auth.service.JwtTokenService;

@Configuration
@EnableWebSecurity
class SecurityConfig {

    private static final String UNAUTHORIZED_BODY =
            "{\"error\":{\"code\":\"UNAUTHORIZED\",\"message\":\"authentication required\"}}";
    private static final String FORBIDDEN_BODY =
            "{\"error\":{\"code\":\"FORBIDDEN\",\"message\":\"insufficient role\"}}";
    private static final String USER = "USER";
    private static final String ADMIN = "ADMIN";

    @Bean
    SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            JwtTokenService tokens,
            @Value("${auth.map-public:true}") boolean mapPublic) {
        return http.csrf(AbstractHttpConfigurer::disable)
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .logout(AbstractHttpConfigurer::disable)
                .cors(Customizer.withDefaults())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .addFilterBefore(
                        new JwtAuthenticationFilter(tokens),
                        UsernamePasswordAuthenticationFilter.class)
                .exceptionHandling(e ->
                        e.authenticationEntryPoint(
                                        (request, response, exception) -> {
                                            response.setHeader("WWW-Authenticate", "Bearer");
                                            writeJson(
                                                    response,
                                                    HttpServletResponse.SC_UNAUTHORIZED,
                                                    UNAUTHORIZED_BODY);
                                        })
                                .accessDeniedHandler((request, response, exception) ->
                                        writeJson(
                                                response,
                                                HttpServletResponse.SC_FORBIDDEN,
                                                FORBIDDEN_BODY)))
                .authorizeHttpRequests(a -> {
                    a.requestMatchers(
                                    "/api/v1/auth/**",
                                    "/actuator/**",
                                    "/v3/api-docs/**",
                                    "/swagger-ui/**",
                                    "/error",
                                    "/ws/aircraft")
                            .permitAll();
                    var map =
                            a.requestMatchers(
                                    "/api/v1/aircraft/**", "/api/v1/airports/**", "/api/v1/events");
                    if (mapPublic) {
                        map.permitAll();
                    } else {
                        map.hasAnyRole(USER, ADMIN);
                    }
                    a.requestMatchers("/api/v1/status").hasRole(ADMIN);
                    a.requestMatchers("/api/v1/agent/**").hasAnyRole(USER, ADMIN);
                    a.requestMatchers("/api/v1/me").authenticated();
                    a.requestMatchers("/api/v1/watch-items/**").hasAnyRole(USER, ADMIN);
                    a.anyRequest().denyAll();
                })
                .build();
    }

    private static void writeJson(HttpServletResponse response, int status, String body)
            throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.getOutputStream().write(body.getBytes(StandardCharsets.UTF_8));
    }

    @Bean
    PasswordEncoder passwordEncoder(@Value("${auth.bcrypt-strength:12}") int strength) {
        return new BCryptPasswordEncoder(strength);
    }
}
