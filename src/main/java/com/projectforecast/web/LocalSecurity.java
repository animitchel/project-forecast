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
import org.springframework.http.HttpMethod;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.security.authentication.ProviderManager;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.access.intercept.AuthorizationFilter;
import org.springframework.security.web.authentication.AuthenticationSuccessHandler;
import org.springframework.security.web.csrf.CsrfToken;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
@Profile("local-web")
class LocalSecurity {
    static final AuthenticationSuccessHandler LOGIN_SUCCESS = (request, response, user) -> {
        // Spring rotates the token on login. Resolve its deferred replacement before
        // concurrent first requests can each initialise a different session token.
        ((CsrfToken) request.getAttribute(CsrfToken.class.getName())).getToken();
        response.setStatus(HttpServletResponse.SC_NO_CONTENT);
    };

    @Bean
    PasswordEncoder passwords() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService localUsers(JdbcClient db) {
        return username -> db.sql("""
                select w.password_hash, w.role, m.session_revision from web_account w
                left join pilot_member m on m.trader_id = w.trader_id where w.username = :username
                """).param("username", username).query((row, i) -> {
                    String role = row.getString("role");
                    String password = row.getString("password_hash");
                    if (role.equals("PILOT_TRADER")) {
                        var revision = row.getObject("session_revision", Long.class);
                        if (revision == null) throw new UsernameNotFoundException("Pilot account is unavailable");
                        return new PilotUser(username, password, revision);
                    }
                    return User.withUsername(username).password(password).roles(role).build();
                }).optional()
                .orElseThrow(() -> new UsernameNotFoundException("Unknown local account"));
    }

    @Bean
    SecurityFilterChain localApi(HttpSecurity http, Clock clock, UserDetailsService users,
                                 PasswordEncoder passwords, JdbcClient db, CredentialLimits limits) throws Exception {
        return http
                .authenticationManager(new ProviderManager(new StaffAuthentication(users, passwords, db, clock, limits)))
                .authorizeHttpRequests(auth -> auth
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/live", "/api/live/prints").hasAnyRole("TRADER", "PILOT_TRADER")
                        .requestMatchers("/api/session/csrf", "/api/session/login").permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/pilot").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/pilot/enroll", "/api/pilot/reset").permitAll()
                        .requestMatchers("/api/pilot/support").hasRole("PILOT_TRADER")
                        .requestMatchers(HttpMethod.GET, "/api/staff/pilot/incidents", "/api/staff/pilot/reconciliation")
                        .hasAnyRole("PILOT_OPERATOR", "PILOT_RESUME_REVIEWER")
                        .requestMatchers(HttpMethod.POST, "/api/staff/pilot/resume-requests/*/decision")
                        .hasRole("PILOT_RESUME_REVIEWER")
                        .requestMatchers("/api/staff/pilot/resume").denyAll()
                        .requestMatchers("/api/staff/pilot", "/api/staff/pilot/**").hasRole("PILOT_OPERATOR")
                        .requestMatchers("/api/session/me").authenticated()
                        .requestMatchers("/api/portfolio/risk", "/api/portfolio/risk/**").hasRole("TRADER")
                        .requestMatchers("/api/discovery", "/api/discovery/**", "/api/notifications", "/api/notifications/**").hasRole("TRADER")
                        .requestMatchers("/api/portfolio/preferences", "/api/portfolio/updates")
                        .hasAnyRole("TRADER", "PILOT_TRADER")
                        .requestMatchers("/api/markets/*/trends", "/api/markets/*/alerts").hasRole("TRADER")
                        .requestMatchers("/api/markets/**", "/api/portfolio", "/api/portfolio/activity", "/api/portfolio/history", "/api/portfolio/settlements")
                        .hasAnyRole("TRADER", "PILOT_TRADER")
                        .requestMatchers(HttpMethod.GET, "/api/staff/liquidity-alerts").hasRole("PILOT_OPERATOR")
                        .requestMatchers(HttpMethod.GET, "/api/staff/liquidity-investigations",
                                "/api/staff/liquidity-investigations/*").hasRole("PILOT_OPERATOR")
                        .requestMatchers(HttpMethod.POST, "/api/staff/liquidity-investigations/*/actions")
                        .hasRole("PILOT_OPERATOR")
                        .requestMatchers(HttpMethod.GET, "/api/staff/market-liquidity", "/api/staff/market-liquidity/history",
                                "/api/staff/market-liquidity/execution", "/api/staff/market-liquidity/sampling").hasRole("PILOT_OPERATOR")
                        .requestMatchers("/api/staff/news", "/api/staff/news/**").hasRole("MARKET_REVIEWER")
                        .requestMatchers("/api/staff/discussions", "/api/staff/discussions/**").hasRole("MARKET_REVIEWER")
                        .requestMatchers(HttpMethod.GET, "/api/staff/markets").hasAnyRole("MARKET_AUTHOR", "MARKET_REVIEWER")
                        .requestMatchers(HttpMethod.POST, "/api/staff/markets").hasRole("MARKET_AUTHOR")
                        .requestMatchers(HttpMethod.POST, "/api/staff/markets/*/review", "/api/staff/markets/*/open")
                        .hasRole("MARKET_REVIEWER")
                        .requestMatchers(HttpMethod.GET, "/api/staff/resolutions").hasAnyRole("RESOLVER", "RESOLUTION_REVIEWER")
                        .requestMatchers(HttpMethod.POST, "/api/staff/resolutions/*/proposals").hasRole("RESOLVER")
                        .requestMatchers(HttpMethod.POST, "/api/staff/resolutions/*/*/publish", "/api/staff/resolutions/*/*/finalize",
                                "/api/staff/resolutions/*/*/challenges/*/decision").hasRole("RESOLUTION_REVIEWER")
                        .anyRequest().denyAll())
                .requestCache(cache -> cache.disable())
                .exceptionHandling(errors -> errors
                        .authenticationEntryPoint((request, response, error) -> response.sendError(401)))
                .formLogin(form -> form.loginPage("/api/session/login").loginProcessingUrl("/api/session/login")
                        .authenticationDetailsSource(request -> new StaffAuthentication.Code(request.getParameter("code")))
                        .successHandler(LOGIN_SUCCESS)
                        .failureHandler((request, response, error) -> response.sendError(401)))
                .logout(logout -> logout.logoutUrl("/api/session/logout").deleteCookies("FORECAST_SESSION")
                        .logoutSuccessHandler((request, response, user) -> response.setStatus(204)))
                .addFilterBefore(new PilotSessionCheck(db), AuthorizationFilter.class)
                .addFilterAfter(new WriteLimit(clock), AuthorizationFilter.class)
                .build();
    }

    static final class PilotUser extends User {
        private final long revision;

        PilotUser(String username, String password, long revision) {
            super(username, password, java.util.List.of(new SimpleGrantedAuthority("ROLE_PILOT_TRADER")));
            this.revision = revision;
        }

        long revision() { return revision; }
    }

    private static final class PilotSessionCheck extends OncePerRequestFilter {
        private final JdbcClient db;

        PilotSessionCheck(JdbcClient db) { this.db = db; }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            var authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.getPrincipal() instanceof PilotUser user) {
                var current = db.sql("select session_revision from pilot_member where trader_id = :trader")
                        .param("trader", user.getUsername()).query(Long.class).optional();
                if (current.isEmpty() || current.orElseThrow() != user.revision()) {
                    var session = request.getSession(false);
                    if (session != null) session.invalidate();
                    SecurityContextHolder.clearContext();
                    response.sendError(401);
                    return;
                }
            }
            chain.doFilter(request, response);
        }
    }

    private static final class WriteLimit extends OncePerRequestFilter {
        private final Clock clock;
        private final java.util.Map<String, Integer> counts = new java.util.HashMap<>();
        private long minute = Long.MIN_VALUE;

        private WriteLimit(Clock clock) {
            this.clock = clock;
        }

        @Override
        protected boolean shouldNotFilter(HttpServletRequest request) {
            if (!request.getMethod().equals("POST")) return true;
            // Credential requests have their own admission control at the provider/API.
            return switch (request.getServletPath()) {
                case "/api/session/login", "/api/pilot/enroll", "/api/pilot/reset" -> true;
                default -> false;
            };
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws IOException, ServletException {
            var auth = SecurityContextHolder.getContext().getAuthentication();
            String key = auth == null ? "anonymousUser" : auth.getName();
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
            int count = counts.getOrDefault(key, 0);
            if (count >= (key.equals("anonymousUser") ? 20 : 120)) return false;
            counts.put(key, count + 1);
            return true;
        }
    }
}
