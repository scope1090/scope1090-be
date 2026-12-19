package org.teamerum.api.adapter.in.ws;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;

@Configuration
@EnableWebSocket
@EnableScheduling
class WebSocketConfig implements WebSocketConfigurer {

    private final AircraftSocketHandler handler;
    private final String[] allowedOriginPatterns;

    WebSocketConfig(
            AircraftSocketHandler handler,
            @Value("${api.ws.allowed-origin-patterns}") String[] allowedOriginPatterns) {
        this.handler = handler;
        this.allowedOriginPatterns = allowedOriginPatterns;
    }

    @Override
    public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
        registry.addHandler(handler, "/ws/aircraft")
                .setAllowedOriginPatterns(allowedOriginPatterns);
    }
}
