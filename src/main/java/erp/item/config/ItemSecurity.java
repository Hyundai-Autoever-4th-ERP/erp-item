package erp.item.config;

import erp.item.dto.response.ApiResult;
import io.swagger.v3.oas.annotations.enums.SecuritySchemeType;
import io.swagger.v3.oas.annotations.security.SecurityScheme;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.SecurityFilterChain;
import tools.jackson.databind.ObjectMapper;

@Configuration
@SecurityScheme(name = "bearerAuth", type = SecuritySchemeType.HTTP, scheme = "bearer", bearerFormat = "JWT")
class ItemSecurity {
    @Bean
    SecurityFilterChain itemChain(HttpSecurity http, ObjectMapper mapper, TrustedBearerClaims trustedClaims,
            @Value("${ERP_METRICS_KEY:}") String metricsKey) throws Exception {
        AuthenticationEntryPoint unauthorized = (req, res, ex) -> {
            res.setHeader("WWW-Authenticate", "Bearer");
            write(mapper, res, 401, "UNAUTHORIZED", "유효한 액세스 토큰이 필요합니다.");
        };
        return http.csrf(csrf -> csrf.disable())
                .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/actuator/prometheus")
                        .access((authentication, context) -> {
                            String key = context.getRequest().getHeader("X-Metrics-Key");
                            return new AuthorizationDecision(metricsKey.length() >= 32 && key != null
                                    && MessageDigest.isEqual(metricsKey.getBytes(StandardCharsets.UTF_8),
                                            key.getBytes(StandardCharsets.UTF_8)));
                        })
                        .requestMatchers("/actuator/health", "/actuator/health/**", "/swagger-ui.html",
                                "/swagger-ui/**", "/v3/api-docs", "/v3/api-docs/**").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/v1/items", "/api/v1/items/*",
                                "/api/v1/items/catalog/categories", "/api/v1/items/catalog/manufacturers",
                                "/api/v1/items/catalog/vehicle-models", "/api/v1/items/*/catalog-details",
                                "/api/v1/items/*/unit-conversions", "/api/v1/items/*/price-history").authenticated()
                        .requestMatchers(HttpMethod.POST, "/api/v1/items", "/api/v1/items/catalog/manufacturers",
                                "/api/v1/items/catalog/vehicle-models").hasAnyRole("ADMIN", "HQ_MANAGER", "HQ_STAFF")
                        .requestMatchers(HttpMethod.PATCH, "/api/v1/items/*").hasAnyRole("ADMIN", "HQ_MANAGER", "HQ_STAFF")
                        .requestMatchers(HttpMethod.PUT, "/api/v1/items/catalog/categories",
                                "/api/v1/items/*/catalog-details", "/api/v1/items/*/unit-conversions")
                                .hasAnyRole("ADMIN", "HQ_MANAGER", "HQ_STAFF")
                        .anyRequest().denyAll())
                .exceptionHandling(e -> e.authenticationEntryPoint(unauthorized)
                        .accessDeniedHandler((req, res, ex) -> write(mapper, res, 403, "FORBIDDEN", "부품 쓰기 권한이 없습니다.")))
                .oauth2ResourceServer(resource -> resource
                        .authenticationEntryPoint(unauthorized)
                        .authenticationManagerResolver(trustedClaims))
                .build();
    }

    private static void write(ObjectMapper mapper, HttpServletResponse res, int status, String code, String message)
            throws IOException {
        res.setStatus(status);
        res.setContentType("application/json;charset=UTF-8");
        mapper.writeValue(res.getOutputStream(), ApiResult.failure(code, message));
    }
}
