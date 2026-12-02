package com.projectforecast.web;

import java.util.List;

import org.springframework.context.annotation.Profile;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@Profile("local-web")
@RequestMapping("/api/session")
class SessionApi {
    @GetMapping("/csrf")
    Token csrf(CsrfToken token) {
        return new Token(token.getHeaderName(), token.getToken());
    }

    @GetMapping("/me")
    Session me(Authentication user) {
        return new Session(user.getName(), user.getAuthorities().stream().map(GrantedAuthority::getAuthority).toList());
    }

    record Token(String header, String token) {}
    record Session(String username, List<String> authorities) {}
}
