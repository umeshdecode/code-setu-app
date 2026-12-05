package com.cargosetu.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {

    @Override
    public void configureMessageBroker(MessageBrokerRegistry config) {
        config.enableSimpleBroker("/topic");
        config.setApplicationDestinationPrefixes("/app");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        // Keep in sync with SecurityConfig.corsConfigurationSource()'s allowed origins.
        registry.addEndpoint("/ws").setAllowedOriginPatterns(
                "http://127.0.0.1:31201",
                "http://localhost:4200",
                "https://code-setu-app.onrender.com",
                "https://code-setu-app-ui.umeshsharma-code.workers.dev",
                "https://code-setu-app-ui.onrender.com"
        ).withSockJS();
    }
}
