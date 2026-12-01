package de.immomaster.admin.internal.security;

import de.immomaster.common.security.Role;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;

/**
 * Global web security (F-80, spec 3.3.1): form login, BCrypt, CSRF (Spring default, on), every page
 * requires a login. Fine-grained rights are checked per module with {@code @PreAuthorize} on
 * service or controller methods, so this class only guards whole areas.
 *
 * <p>Hotspot: every request passes here. Changes go through a {@code shared:} PR.
 */
@Configuration
@EnableMethodSecurity
class SecurityConfig {

  @Bean
  SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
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
        .logout(logout -> logout.logoutSuccessUrl("/login?logout").permitAll());
    return http.build();
  }

  @Bean
  PasswordEncoder passwordEncoder() {
    return new BCryptPasswordEncoder();
  }
}
