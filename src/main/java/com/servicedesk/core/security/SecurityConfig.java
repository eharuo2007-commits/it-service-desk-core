package com.servicedesk.core.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.servicedesk.core.exception.ApiErrorResponse;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.config.annotation.authentication.configuration.AuthenticationConfiguration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.annotation.web.configurers.HeadersConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.header.writers.ReferrerPolicyHeaderWriter;

import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDateTime;

@Configuration
@EnableMethodSecurity
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public SecurityConfig(JwtAuthenticationFilter jwtAuthenticationFilter,
                          ObjectMapper objectMapper,
                          Clock clock) {
        this.jwtAuthenticationFilter = jwtAuthenticationFilter;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Bean
    public PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder(10);
    }

    @Bean
    public AuthenticationManager authenticationManager(AuthenticationConfiguration configuration) throws Exception {
        return configuration.getAuthenticationManager();
    }

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
                .csrf(AbstractHttpConfigurer::disable)
                .sessionManagement(sm -> sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .headers(headers -> headers
                        .frameOptions(HeadersConfigurer.FrameOptionsConfig::sameOrigin)
                        .referrerPolicy(rp -> rp.policy(ReferrerPolicyHeaderWriter.ReferrerPolicy.STRICT_ORIGIN_WHEN_CROSS_ORIGIN))
                        .permissionsPolicyHeader(pp -> pp.policy("camera=(), microphone=(), geolocation=()"))
                )
                .exceptionHandling(eh -> eh
                        .authenticationEntryPoint((req, res, ex) -> writeError(
                                res,
                                HttpStatus.UNAUTHORIZED,
                                "Autenticação obrigatória. Envie um token Bearer JWT válido.",
                                req.getRequestURI()
                        ))
                        .accessDeniedHandler((req, res, ex) -> writeError(
                                res,
                                HttpStatus.FORBIDDEN,
                                "Acesso negado: perfil atual não possui permissão para este recurso.",
                                req.getRequestURI()
                        ))
                )
                .authorizeHttpRequests(auth -> auth
                        // Recursos estáticos do painel web e documentação OpenAPI
                        .requestMatchers("/", "/index.html", "/styles.css", "/app.js", "/stomp-client.js", "/favicon.ico").permitAll()
                        .requestMatchers("/v3/api-docs/**", "/swagger-ui/**", "/swagger-ui.html").permitAll()
                        .requestMatchers("/h2-console/**").permitAll()
                        // Endpoint de upgrade WebSocket (autenticação JWT exigida no frame STOMP CONNECT)
                        .requestMatchers("/ws", "/ws/**").permitAll()
                        // Autenticação pública
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        // Listagem de técnicos ativos para atribuição de chamados (ADMIN e TECNICO)
                        .requestMatchers(HttpMethod.GET, "/api/users/technicians").hasAnyRole("ADMIN", "TECNICO")
                        // Gestão completa de usuários exclusiva para ADMIN
                        .requestMatchers("/api/users/**").hasRole("ADMIN")
                        // Categorias / Filas: leitura para autenticados, mutação exclusiva para ADMIN
                        .requestMatchers(HttpMethod.GET, "/api/categories/**").authenticated()
                        .requestMatchers("/api/categories/**").hasRole("ADMIN")
                        // Ativos de TI: leitura para autenticados, mutação para ADMIN e TECNICO
                        .requestMatchers(HttpMethod.GET, "/api/assets/**").authenticated()
                        .requestMatchers("/api/assets/**").hasAnyRole("ADMIN", "TECNICO")
                        // KPIs e Alertas de SLA
                        .requestMatchers("/api/kpis/summary").hasRole("ADMIN")
                        .requestMatchers("/api/kpis/sla-alerts").hasAnyRole("ADMIN", "TECNICO")
                        // Demais endpoints autenticados (com validação fina RBAC na camada de serviço)
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }

    private void writeError(HttpServletResponse response,
                            HttpStatus status,
                            String message,
                            String path) throws java.io.IOException {
        response.setStatus(status.value());
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        ApiErrorResponse body = new ApiErrorResponse(
                LocalDateTime.now(clock),
                status.value(),
                status.getReasonPhrase(),
                message,
                path,
                null
        );
        objectMapper.writeValue(response.getWriter(), body);
    }
}
