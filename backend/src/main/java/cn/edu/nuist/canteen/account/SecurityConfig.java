package cn.edu.nuist.canteen.account;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.context.SecurityContextHolderFilter;

@Configuration
class SecurityConfig {

    @Bean
    PasswordEncoder passwordEncoder() {
        return new BCryptPasswordEncoder();
    }

    @Bean
    UserDetailsService userDetailsService(AccountMapper accounts) {
        return username -> {
            var account = accounts.findByUsername(username);
            if (account == null) {
                throw new UsernameNotFoundException("Account not found");
            }
            return new CanteenPrincipal(account);
        };
    }

    @Bean
    SecurityFilterChain apiSecurity(HttpSecurity http, ActiveSessions sessions) throws Exception {
        return http
                .addFilterAfter(new ActiveAccountFilter(sessions), SecurityContextHolderFilter.class)
                .authorizeHttpRequests(requests -> requests
                        .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                        .requestMatchers(HttpMethod.GET, "/api/health", "/api/auth/csrf", "/api/catalog/**").permitAll()
                        .requestMatchers(HttpMethod.POST, "/api/auth/login").permitAll()
                        .requestMatchers("/api/auth/me", "/api/auth/profile").authenticated()
                        .requestMatchers("/api/admin/**").hasRole(Account.Role.ADMIN.name())
                        .requestMatchers("/api/orders", "/api/orders/**").hasRole(Account.Role.DINER.name())
                        .requestMatchers("/api/wishes", "/api/wishes/**").hasRole(Account.Role.DINER.name())
                        .requestMatchers("/api/staff/**").hasRole(Account.Role.STAFF.name())
                        .anyRequest().denyAll())
                .formLogin(login -> login
                        .loginProcessingUrl("/api/auth/login")
                        .successHandler((request, response, auth) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT))
                        .failureHandler((request, response, error) ->
                                response.setStatus(HttpServletResponse.SC_UNAUTHORIZED)))
                .logout(logout -> logout
                        .logoutUrl("/api/auth/logout")
                        .logoutSuccessHandler((request, response, auth) ->
                                response.setStatus(HttpServletResponse.SC_NO_CONTENT)))
                .requestCache(cache -> cache.disable())
                .exceptionHandling(errors -> errors.authenticationEntryPoint((request, response, error) ->
                        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED)))
                .build();
    }
}
