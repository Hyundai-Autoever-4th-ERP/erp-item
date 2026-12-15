package erp.item.config;

import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.text.ParseException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.authentication.AuthenticationManagerResolver;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;
import org.springframework.security.web.authentication.preauth.PreAuthenticatedAuthenticationToken;
import org.springframework.stereotype.Component;

@Component
final class TrustedBearerClaims implements AuthenticationManagerResolver<HttpServletRequest> {
    private static final Logger log = LoggerFactory.getLogger(TrustedBearerClaims.class);
    private final List<String> trustedHosts;

    TrustedBearerClaims(@Value("${GATEWAY_PEER:gateway}") String gatewayHost,
            @Value("${TRUSTED_SERVICE_PEERS:erp-sales,erp-procurement,erp-inventory}") String servicePeers) {
        if (gatewayHost.isBlank()) {
            throw new IllegalArgumentException("GATEWAY_PEER must identify the trusted gateway");
        }
        this.trustedHosts = Stream.concat(Stream.of(gatewayHost), Arrays.stream(servicePeers.split(",")).map(String::strip))
                .filter(host -> !host.isEmpty()).distinct().toList();
    }

    @Override
    public AuthenticationManager resolve(HttpServletRequest request) {
        return token -> {
            String remote = request.getRemoteAddr();
            boolean lookupFailed = false;
            for (String host : trustedHosts) {
                try {
                    if (Arrays.asList(InetAddress.getAllByName(host)).contains(InetAddress.getByName(remote))) {
                        return readClaims(((BearerTokenAuthenticationToken) token).getToken());
                    }
                } catch (UnknownHostException ignored) {
                    // 한 호스트의 DNS 조회가 실패해도 나머지 허용 주소를 확인한다.
                    lookupFailed = true;
                }
            }
            log.warn("Item authentication rejected: reason=untrusted_peer requestId={} lookupFailed={}",
                    MDC.get("requestId"), lookupFailed);
            throw new InvalidBearerTokenException("Untrusted service peer");
        };
    }

    private Authentication readClaims(String token) {
        try {
            var claims = SignedJWT.parse(token).getJWTClaimsSet();
            String subject = claims.getSubject();
            String role = claims.getStringClaim("role");
            if (!"ACCESS".equals(claims.getStringClaim("tokenType"))) {
                throw invalidClaims("token_type");
            }
            if (subject == null || subject.isBlank()) {
                throw invalidClaims("missing_subject");
            }
            if (role == null || role.isBlank()) {
                throw invalidClaims("missing_role");
            }
            var expiration = claims.getExpirationTime();
            if (expiration == null) {
                throw invalidClaims("missing_expiration");
            }
            if (!expiration.toInstant().isAfter(Instant.now())) {
                throw invalidClaims("expired");
            }
            return new PreAuthenticatedAuthenticationToken(subject, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        } catch (ParseException failure) {
            throw invalidClaims("claim_parse");
        }
    }

    private InvalidBearerTokenException invalidClaims(String reason) {
        log.warn("Item authentication rejected: reason={} requestId={}", reason, MDC.get("requestId"));
        return new InvalidBearerTokenException("Invalid access claims");
    }
}
