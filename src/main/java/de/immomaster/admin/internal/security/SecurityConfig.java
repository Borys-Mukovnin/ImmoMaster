package de.immomaster.admin.internal.security;

import de.immomaster.common.security.Role;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.session.SessionRegistry;
import org.springframework.security.core.session.SessionRegistryImpl;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.session.HttpSessionEventPublisher;

/**
 * Global web security (F-80, spec 3.3.1): form login, BCrypt, CSRF (Spring default, on), every page
 * requires a login. Fine-grained rights are checked per module with {@code @PreAuthorize} on
 * service or controller methods, so this class only guards whole areas.
 *
 * <p>Sessions are tracked in a {@link SessionRegistry}, so user management can end the sessions of
 * a user whose role, status or password an administrator changed ({@link UserSessions}).
 *
 * <p>Hotspot: every request passes here. Changes go through a {@code shared:} PR.
 */
@Configuration
@EnableMethodSecurity
class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(HttpSecurity http, SessionRegistry sessionRegistry)
      throws Exception {
    http.authorizeHttpRequests(auth ->
            auth.requestMatchers(
                    "/login", "/error", "/css/**", "/js/**", "/images/**", "/webjars/**")
                .permitAll()
                .requestMatchers("/admin/**")
                .hasRole(Role.ADMIN.name())
                .anyRequest()
                .authenticated())
        .formLogin(form ->
            form.loginPage("/login")
                .defaultSuccessUrl("/dashboard", false)
                .failureUrl(
                    "/login?error") // generic message for wrong, unknown, locked or inactive
                // accounts
                .permitAll())
        .logout(logout -> logout.logoutSuccessUrl("/login?logout").permitAll())
        // no limit on parallel sessions; only needed so expired sessions are ended on their next
        // request (ConcurrentSessionFilter)
        .sessionManagement(session ->
            session
                .maximumSessions(-1)
                .sessionRegistry(sessionRegistry)
                .expiredUrl("/login?expired"));
    return http.build();
  }

  /** Spec 3.7: BCrypt with cost factor 12. Hashes with another factor stay valid. */
  static final int BCRYPT_STRENGTH = 12;

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder(BCRYPT_STRENGTH);
  }

  @Bean
  SessionRegistry sessionRegistry() {
    return new SessionRegistryImpl();
  }

  /** Tells the session registry when a session ends, so it does not grow without bound. */
  @Bean
  static HttpSessionEventPublisher httpSessionEventPublisher() {
    return new HttpSessionEventPublisher();
  }
}
