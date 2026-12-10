package erp.item.config;

import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.text.ParseException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.regex.Pattern;
import java.util.stream.Stream;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
    private static final Pattern LOG_IDENTIFIER = Pattern.compile("[A-Za-z0-9_-]{1,40}");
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
                        return readClaims(((BearerTokenAuthenticationToken) token).getToken(), remote);
                    }
                } catch (UnknownHostException ignored) {
                    // 한 호스트의 DNS 조회가 실패해도 나머지 허용 주소를 확인한다.
                    lookupFailed = true;
                }
            }
            log.warn("Item authentication rejected: reason=untrusted_peer remote={} lookupFailed={}", remote, lookupFailed);
            throw new InvalidBearerTokenException("Untrusted service peer");
        };
    }

    private Authentication readClaims(String token, String remote) {
        try {
            var claims = SignedJWT.parse(token).getJWTClaimsSet();
            String subject = claims.getSubject();
            String role = claims.getStringClaim("role");
            if (!"ACCESS".equals(claims.getStringClaim("tokenType"))) {
                throw invalidClaims("token_type", remote, subject, role);
            }
            if (subject == null || subject.isBlank()) {
                throw invalidClaims("missing_subject", remote, subject, role);
            }
            if (role == null || role.isBlank()) {
                throw invalidClaims("missing_role", remote, subject, role);
            }
            var expiration = claims.getExpirationTime();
            if (expiration == null) {
                throw invalidClaims("missing_expiration", remote, subject, role);
            }
            if (!expiration.toInstant().isAfter(Instant.now())) {
                throw invalidClaims("expired", remote, subject, role);
            }
            return new PreAuthenticatedAuthenticationToken(subject, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        } catch (ParseException failure) {
            log.warn("Item authentication rejected: reason=claim_parse remote={}", remote);
            throw new InvalidBearerTokenException("Invalid access claims", failure);
        }
    }

    private InvalidBearerTokenException invalidClaims(String reason, String remote, String subject, String role) {
        log.warn("Item authentication rejected: reason={} remote={} sub={} role={}",
                reason, remote, logIdentifier(subject), logIdentifier(role));
        return new InvalidBearerTokenException("Invalid access claims");
    }

    private String logIdentifier(String value) {
        return value != null && LOG_IDENTIFIER.matcher(value).matches() ? value : "-";
    }
}
