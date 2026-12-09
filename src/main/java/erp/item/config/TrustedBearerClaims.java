package erp.item.config;

import com.nimbusds.jwt.SignedJWT;
import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.text.ParseException;
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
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
    private final String gatewayHost;
    private final List<String> servicePeers;

    TrustedBearerClaims(@Value("${GATEWAY_PEER:gateway}") String gatewayHost,
            @Value("${TRUSTED_SERVICE_PEERS:erp-sales,erp-procurement,erp-inventory}") String servicePeers) {
        if (gatewayHost.isBlank()) {
            throw new IllegalArgumentException("GATEWAY_PEER must identify the trusted gateway");
        }
        this.gatewayHost = gatewayHost;
        this.servicePeers = Arrays.stream(servicePeers.split(",")).map(String::strip)
                .filter(host -> !host.isEmpty()).distinct().toList();
    }

    @Override
    public AuthenticationManager resolve(HttpServletRequest request) {
        return token -> {
            String remote = request.getRemoteAddr();
            if (!matchesHost(remote, gatewayHost) && servicePeers.stream().noneMatch(host -> matchesHost(remote, host))) {
                throw new InvalidBearerTokenException("Untrusted service peer");
            }
            return readClaims(((BearerTokenAuthenticationToken) token).getToken());
        };
    }

    private boolean matchesHost(String remote, String host) {
        // 전달 헤더는 사용하지 않는다. 기동하지 않은 서비스의 DNS 실패는 다른 발신자에게 영향을 주지 않는다.
        try {
            InetAddress peer = InetAddress.getByName(remote);
            return Arrays.asList(InetAddress.getAllByName(host)).contains(peer);
        } catch (UnknownHostException ignored) {
            return false;
        }
    }

    private Authentication readClaims(String token) {
        try {
            var claims = SignedJWT.parse(token).getJWTClaimsSet();
            String subject = claims.getSubject();
            String role = claims.getStringClaim("role");
            if (!"ACCESS".equals(claims.getStringClaim("tokenType")) || subject == null || subject.isBlank()
                    || role == null || role.isBlank() || claims.getExpirationTime() == null
                    || !claims.getExpirationTime().toInstant().isAfter(Instant.now())) {
                throw new InvalidBearerTokenException("Invalid access claims");
            }
            return new PreAuthenticatedAuthenticationToken(subject, null, List.of(new SimpleGrantedAuthority("ROLE_" + role)));
        } catch (ParseException failure) {
            throw new InvalidBearerTokenException("Invalid access claims", failure);
        }
    }
}
