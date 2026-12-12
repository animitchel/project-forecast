package com.projectforecast.web;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.web.csrf.CsrfAuthenticationStrategy;
import org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository;

import static org.assertj.core.api.Assertions.assertThat;

class LoginCsrfTest {
    @Test
    void replacementIsStoredBeforeAnyFollowUpRequest() throws Exception {
        var request = new MockHttpServletRequest("POST", "/api/session/login");
        var response = new MockHttpServletResponse();
        var user = UsernamePasswordAuthenticationToken.authenticated("synthetic", null, java.util.List.of());
        var repository = new HttpSessionCsrfTokenRepository();
        var prior = repository.generateToken(request);
        repository.saveToken(prior, request, response);
        new CsrfAuthenticationStrategy(repository).onAuthentication(user, request, response);

        LocalSecurity.LOGIN_SUCCESS.onAuthenticationSuccess(request, response, user);

        // Inspect storage directly. Fetching /csrf here would mask a missing replacement.
        var stored = repository.loadToken(request);
        assertThat(stored).isNotNull();
        assertThat(stored.getToken().equals(prior.getToken())).isFalse();
        assertThat(response.getStatus()).isEqualTo(204);
        assertThat(response.getContentAsByteArray()).isEmpty();
    }
}
