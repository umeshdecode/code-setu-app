package com.cargosetu.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.Customizer;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.annotation.web.configurers.AbstractHttpConfigurer;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;
import org.springframework.web.cors.UrlBasedCorsConfigurationSource;

import java.util.List;

@Configuration
@EnableWebSecurity
@RequiredArgsConstructor
public class SecurityConfig {
    private final JwtAuthenticationFilter jwtFilter;
    private final RestAuthErrorHandlers authErrorHandlers;

//    public SecurityConfig(JwtAuthenticationFilter jwtFilter) {
//        this.jwtFilter = jwtFilter;
//    }

    @Bean
    public BCryptPasswordEncoder bCryptPasswordEncoder(){
        return new BCryptPasswordEncoder();
    }
    //    @Bean
//    public UserDetailsService userDetailsService() {
//       return new UserDetailsServiceImpl();
//    }

    @PostConstruct
    public void checkConfigLoaded(){
        System.out.println("security config loaded");
    }

//    public DaoAuthenticationProvider daoAuthenticationProvider() {
//        DaoAuthenticationProvider daoAuthenticationProvider = new DaoAuthenticationProvider();
//        daoAuthenticationProvider.setUserDetailsService(userDetailsService());
//        daoAuthenticationProvider.setPasswordEncoder(bCryptPasswordEncoder());
//        return daoAuthenticationProvider;
//    }

    @Bean
    public SecurityFilterChain filterChain(HttpSecurity http) throws Exception {

        http.cors(Customizer.withDefaults())
                .csrf(csrf -> csrf.disable())
                .sessionManagement(sm ->
                        sm.sessionCreationPolicy(SessionCreationPolicy.STATELESS)
                )
                .formLogin(AbstractHttpConfigurer::disable)
                .httpBasic(AbstractHttpConfigurer::disable)
                .oauth2Login(AbstractHttpConfigurer::disable)
                // 401 JSON for a missing/expired/invalid token, 403 JSON only for a real
                // permission refusal, so the apps know when to refresh the token.
                .exceptionHandling(eh -> eh
                        .authenticationEntryPoint(authErrorHandlers)
                        .accessDeniedHandler(authErrorHandlers))
                .authorizeHttpRequests(auth -> auth
                        // CORS preflight requests carry no auth header by design; let them
                        // through so the browser can read the actual CORS response instead
                        // of a 403 before the real request is even attempted.
                        .requestMatchers(org.springframework.http.HttpMethod.OPTIONS, "/**").permitAll()
                        // Public endpoints
                        .requestMatchers(
                                "/auth/**",
                                "/login.html",
                                "/css/**",
                                "/resources/static/assests**",
                                "/js/**",
                                "/images/**",
                                "/swagger-ui/**",
                                "/v3/api-docs/**",
                                "/swagger-ui.html",
                                "/api/demo-notifications/**",
                                "/public/plan/public/**",
                                "/public/**",
                                "/api/v2/cargosetu/refreshtoken",
                                "/refreshtoken",
                                "/api/v2/cargosetu/vehicles/**",
                                "/api/v2/cargosetu/marketplace/payments/webhook"
                        ).permitAll()
                        .requestMatchers("/api/admin/vehicle-catalogue/**").hasAnyRole("SUPERADMIN", "COMPANY_ADMIN")
                        // Country dial codes feed the phone fields on signup/login, before a user has a token.
                        .requestMatchers(org.springframework.http.HttpMethod.GET,
                                "/api/v2/cargosetu/options/COUNTRY_DIAL_CODE",
                                // The language picker on the login screen.
                                "/api/v2/cargosetu/options/APP_LANGUAGE").permitAll()
                        .requestMatchers("/api/admin/options/**").hasRole("SUPERADMIN")
                        .requestMatchers("/ws/**").permitAll()   // ✅ allow websocket
                        .requestMatchers("/topic/**").permitAll() // optional
                        .anyRequest().authenticated()
                )
                .addFilterBefore(jwtFilter, UsernamePasswordAuthenticationFilter.class);

        return http.build();
    }


    @Bean
    CorsConfigurationSource corsConfigurationSource() {
        CorsConfiguration configuration = new CorsConfiguration();

        // Origin patterns (not a fixed list) so local dev servers on any port - e.g. the
        // Flutter web dev server, which picks a new random localhost/127.0.0.1 port each
        // run - aren't rejected by the CORS preflight check with a 403.
        configuration.setAllowedOriginPatterns(List.of(
                "http://localhost:*",
                "http://127.0.0.1:*",
                "https://code-setu-app.onrender.com",
                "https://code-setu-app-ui.umeshsharma-code.workers.dev",
                "https://code-setu-app-ui.onrender.com"
        ));
        configuration.setAllowedMethods(List.of("GET","POST","PUT","DELETE","OPTIONS"));
        configuration.setAllowedHeaders(List.of("Authorization","Content-Type"));
        configuration.setAllowCredentials(true);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();

        source.registerCorsConfiguration("/**",configuration);

        return source;
    }

//    @Bean
//    public AuthenticationManager authenticationManager(AuthenticationConfiguration config) throws Exception {
//        return config.getAuthenticationManager();
//    }

}
