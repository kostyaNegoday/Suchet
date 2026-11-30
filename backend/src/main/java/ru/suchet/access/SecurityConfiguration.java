package ru.suchet.access;

import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;
import org.springframework.security.web.csrf.CookieCsrfTokenRepository;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.web.filter.OncePerRequestFilter;

@Configuration
class SecurityConfiguration {
    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(UserRepository users, AuthAccountPolicy policy) {
        return username -> users.findById(username)
                .filter(user -> policy.enabled(username))
                .map(user -> User.withUsername(user.username())
                        .password(user.passwordHash())
                        .authorities("ACCOUNT")
                        .build())
                .orElseThrow(() -> new UsernameNotFoundException("Account not found"));
    }

    @Bean
    SecurityFilterChain securityFilterChain(HttpSecurity http, AuthAccountPolicy policy,
                                            UserRepository users,
                                            @Value("${server.servlet.session.cookie.secure:false}") boolean secureCookie)
            throws Exception {
        CookieCsrfTokenRepository csrfTokens = new CookieCsrfTokenRepository();
        csrfTokens.setCookieName(secureCookie ? "__Host-SUCHET_CSRF" : "SUCHET_CSRF");
        csrfTokens.setHeaderName("X-CSRF-TOKEN");
        csrfTokens.setCookiePath(secureCookie ? "/" : "/api/v1/");
        csrfTokens.setCookieCustomizer(cookie -> cookie
                .httpOnly(true)
                .sameSite("Lax")
                .secure(secureCookie)
                .path(secureCookie ? "/" : "/api/v1/"));
        return http
                .authorizeHttpRequests(requests -> requests
                        .requestMatchers(HttpMethod.GET, "/api/v1/auth/csrf",
                                "/api/v1/auth/options", "/actuator/health/readiness").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/v1/auth/login").permitAll()
                        .requestMatchers("/api/v1/**").authenticated()
                        .anyRequest().denyAll())
                .exceptionHandling(exceptions -> exceptions
                        .accessDeniedHandler((request, response, exception) ->
                                response.setStatus(HttpServletResponse.SC_FORBIDDEN))
                        .authenticationEntryPoint((request, response, exception) ->
                                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED)))
                .requestCache(cache -> cache.disable())
                .csrf(csrf -> csrf.csrfTokenRepository(csrfTokens))
                .formLogin(form -> form
                        .loginPage("/api/v1/auth/login")
                        .loginProcessingUrl("/api/v1/auth/login")
                        .successHandler((request, response, authentication) -> {
                            if (AccessService.ROOT_ADMIN.equals(authentication.getName())) {
                                users.findById(AccessService.ROOT_ADMIN).ifPresent(user ->
                                        request.getSession(true).setAttribute(
                                                EnabledAccountSessionFilter.ROOT_PASSWORD_FINGERPRINT,
                                                passwordFingerprint(user.passwordHash())));
                            }
                            response.setStatus(HttpServletResponse.SC_NO_CONTENT);
                        })
                        .failureHandler((request, response, exception) ->
                                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED)))
                .logout(logout -> logout
                        .logoutUrl("/api/v1/auth/logout")
                        .deleteCookies("SUCHET_SESSION")
                        .logoutSuccessHandler((request, response, authentication) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .addFilterAfter(new EnabledAccountSessionFilter(policy, users), SecurityContextHolderFilter.class)
                .build();
    }

    /** Rechecks account policy on every request so disabling demo logins also ends old Redis sessions. */
    private static final class EnabledAccountSessionFilter extends OncePerRequestFilter {
        private static final String ROOT_PASSWORD_FINGERPRINT = "SUCHET_ROOT_PASSWORD_FINGERPRINT";
        private final AuthAccountPolicy policy;
        private final UserRepository users;

        private EnabledAccountSessionFilter(AuthAccountPolicy policy, UserRepository users) {
            this.policy = policy;
            this.users = users;
        }

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                        FilterChain chain) throws ServletException, IOException {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication != null && authentication.isAuthenticated()
                    && !(authentication instanceof AnonymousAuthenticationToken)) {
                HttpSession session = request.getSession(false);
                boolean enabled = policy.enabled(authentication.getName());
                if (enabled && AccessService.ROOT_ADMIN.equals(authentication.getName())) {
                    String loggedInFingerprint = session == null ? null
                            : (String) session.getAttribute(ROOT_PASSWORD_FINGERPRINT);
                    String currentHash = users.findById(AccessService.ROOT_ADMIN)
                            .map(AppUser::passwordHash).orElse(null);
                    enabled = loggedInFingerprint != null && currentHash != null
                            && loggedInFingerprint.equals(passwordFingerprint(currentHash));
                }
                if (!enabled) {
                    SecurityContextHolder.clearContext();
                    if (session != null) session.invalidate();
                    chain.doFilter(request, response);
                    return;
                }
            }
            chain.doFilter(request, response);
        }
    }

    private static String passwordFingerprint(String encodedPassword) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(encodedPassword.getBytes(StandardCharsets.UTF_8)));
        } catch (NoSuchAlgorithmException exception) {
            throw new IllegalStateException("SHA-256 is required", exception);
        }
    }
}
