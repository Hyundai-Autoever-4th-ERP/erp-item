package erp.item.config;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.oauth2.server.resource.InvalidBearerTokenException;
import org.springframework.security.oauth2.server.resource.authentication.BearerTokenAuthenticationToken;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@ExtendWith(OutputCaptureExtension.class)
class TrustedBearerClaimsTest {
    @Test
    void rejectsDirectPeerEvenWithForwardingHeadersAndValidToken(CapturedOutput output) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("192.0.2.10");
        request.addHeader("X-Forwarded-For", "127.0.0.1");
        var manager = new TrustedBearerClaims("127.0.0.1", "127.0.0.2").resolve(request);
        var token = new BearerTokenAuthenticationToken(TestAccessTokens.issue("employee", "ADMIN", 60));
        assertThatThrownBy(() -> manager.authenticate(token)).isInstanceOf(InvalidBearerTokenException.class);
        assertThat(output.getAll()).contains("reason=untrusted_peer remote=192.0.2.10 lookupFailed=false")
                .doesNotContain(token.getToken(), "sub=employee");
    }

    @Test
    void acceptsAllowedInternalPeerWithoutGateway() {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.2");
        var manager = new TrustedBearerClaims("127.0.0.1", "127.0.0.3,127.0.0.2").resolve(request);
        var token = new BearerTokenAuthenticationToken(TestAccessTokens.issue("employee", "HQ_STAFF", 60));
        assertThat(manager.authenticate(token).getName()).isEqualTo("employee");
    }

    @Test
    void logsExpiredClaimsWithoutLoggingTheBearerToken(CapturedOutput output) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        var manager = new TrustedBearerClaims("127.0.0.1", "").resolve(request);
        var token = new BearerTokenAuthenticationToken(TestAccessTokens.issue("BR001", "BRANCH_MANAGER", -60));

        assertThatThrownBy(() -> manager.authenticate(token)).isInstanceOf(InvalidBearerTokenException.class);
        assertThat(output.getAll()).contains("reason=expired remote=127.0.0.1 sub=BR001 role=BRANCH_MANAGER")
                .doesNotContain(token.getToken());
    }

    @Test
    void omitsUnexpectedClaimTextFromTheLog(CapturedOutput output) {
        var request = new MockHttpServletRequest();
        request.setRemoteAddr("127.0.0.1");
        var manager = new TrustedBearerClaims("127.0.0.1", "").resolve(request);
        var token = new BearerTokenAuthenticationToken(TestAccessTokens.issue("private detail", "", 60));

        assertThatThrownBy(() -> manager.authenticate(token)).isInstanceOf(InvalidBearerTokenException.class);
        assertThat(output.getAll()).contains("reason=missing_role remote=127.0.0.1 sub=- role=-")
                .doesNotContain(token.getToken(), "private detail");
    }
}
