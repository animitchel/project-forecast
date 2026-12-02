package com.projectforecast.web;

import java.io.IOException;
import java.time.Clock;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@Profile("local-web")
class LocalSecurity {
    @Bean
    PasswordEncoder passwords() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService localUsers(JdbcClient db) {
        return username -> db.sql("select password_hash, role from web_account where username = :username")
                .param("username", username).query((row, i) ->
                        User.withUsername(username).password(row.getString("password_hash"))
                                .roles(row.getString("role")).build()).optional()
                .orElseThrow(() -> new UsernameNotFoundException("Unknown local account"));
    }

    @Bean
    SecurityFilterChain localApi(HttpSecurity http, Clock clock) throws Exception {
        return http
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers("/api/session/csrf", "/api/session/login").permitAll()
                        .requestMatchers("/api/session/me").authenticated()
                        .requestMatchers("/api/markets/**", "/api/portfolio", "/api/portfolio/history").hasRole("TRADER")
                        .anyRequest().denyAll())
                .requestCache(cache -> cache.disable())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> response.sendError(401)))
                .formLogin(form -> form.loginPage("/api/session/login").loginProcessingUrl("/api/session/login")
                        .successHandler((request, response, user) -> response.setStatus(204))
                        .failureHandler((request, response, error) -> response.sendError(401)))
                .logout(logout -> logout.logoutUrl("/api/session/logout").deleteCookies("FORECAST_SESSION")
                        .logoutSuccessHandler((request, response, user) -> response.setStatus(204)))
                .addFilterBefore(new WriteLimit(clock, true), UsernamePasswordAuthenticationFilter.class)
                .addFilterAfter(new WriteLimit(clock, false), AuthorizationFilter.class)
                .build();
    }

    private static final class WriteLimit extends OncePerRequestFilter {
        private final Clock clock;
        private final boolean login;
        private final java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        private long minute = Long.MIN_VALUE;

        private WriteLimit(Clock clock, boolean login) {
            this.clock = clock;
            this.login = login;
        }

        @Override
        protected String getAlreadyFilteredAttributeName() {
            return getClass().getName() + "." + login;
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            if (!request.getMethod().equals("POST")) return true;
            return login != request.getServletPath().equals("/api/session/login");
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            String key = login ? "loopback" : auth == null ? "anonymous" : auth.getName();
            if (!allow(key)) {
                response.setHeader("Retry-After", "60");
                response.sendError(429);
                return;
            }
            chain.doFilter(request, response);
        }

        private synchronized boolean allow(String key) {
            long current = Math.floorDiv(clock.instant().getEpochSecond(), 60);
            if (current != minute) {
                counts.clear();
                minute = current;
            }
            return counts.merge(key, 1, Integer::sum) <= (login ? 30 : 120);
        }
    }
}
