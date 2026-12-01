package com.garagepro.config;

import com.garagepro.entity.AppUser;
import com.garagepro.repository.UserRepository;
import com.garagepro.security.JwtService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.messaging.Message;
import org.springframework.messaging.MessageChannel;
import org.springframework.messaging.MessagingException;
import org.springframework.messaging.simp.config.ChannelRegistration;
import org.springframework.messaging.simp.config.MessageBrokerRegistry;
import org.springframework.messaging.simp.stomp.StompCommand;
import org.springframework.messaging.simp.stomp.StompHeaderAccessor;
import org.springframework.messaging.support.ChannelInterceptor;
import org.springframework.messaging.support.MessageHeaderAccessor;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.web.socket.config.annotation.EnableWebSocketMessageBroker;
import org.springframework.web.socket.config.annotation.StompEndpointRegistry;
import org.springframework.web.socket.config.annotation.WebSocketMessageBrokerConfigurer;

import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * STOMP over SockJS. Every CONNECT must carry a valid JWT; clients may only subscribe to their own
 * /user/queue/** destinations and cannot publish application messages.
 */
@Configuration
@EnableWebSocketMessageBroker
public class WebSocketConfig implements WebSocketMessageBrokerConfigurer {
    @Value("${app.cors.origins}")
    private String corsOrigins;

    private final JwtService jwtService;
    private final UserRepository users;

    public WebSocketConfig(JwtService jwtService, UserRepository users) {
        this.jwtService = jwtService;
        this.users = users;
    }

    @Override
    public void configureMessageBroker(MessageBrokerRegistry registry) {
        registry.enableSimpleBroker("/queue");
        registry.setApplicationDestinationPrefixes("/app");
        registry.setUserDestinationPrefix("/user");
    }

    @Override
    public void registerStompEndpoints(StompEndpointRegistry registry) {
        String[] origins = Arrays.stream(corsOrigins.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .toArray(String[]::new);
        registry.addEndpoint("/ws").setAllowedOrigins(origins).withSockJS();
    }

    @Override
    public void configureClientInboundChannel(ChannelRegistration registration) {
        registration.interceptors(new ChannelInterceptor() {
            @Override
            public Message<?> preSend(Message<?> message, MessageChannel channel) {
                StompHeaderAccessor accessor = MessageHeaderAccessor.getAccessor(message, StompHeaderAccessor.class);
                if (accessor == null || accessor.getCommand() == null) {
                    return message;
                }
                StompCommand command = accessor.getCommand();
                if (StompCommand.CONNECT.equals(command)) {
                    String header = accessor.getFirstNativeHeader("Authorization");
                    if (header == null || !header.startsWith("Bearer ")) {
                        throw new MessagingException("Authentication required");
                    }
                    String token = header.substring(7).trim();
                    if (!jwtService.isValid(token)) {
                        throw new MessagingException("Invalid or expired token");
                    }
                    Optional<AppUser> user = users.findByEmail(jwtService.extractEmail(token).toLowerCase());
                    if (user.isEmpty() || !user.get().isActive() || user.get().isMustChangePassword()) {
                        throw new MessagingException("Account not allowed to connect");
                    }
                    accessor.setUser(new UsernamePasswordAuthenticationToken(
                            user.get().getEmail(), null,
                            List.of(new SimpleGrantedAuthority("ROLE_" + user.get().getRole().name()))));
                } else if (StompCommand.SUBSCRIBE.equals(command)) {
                    String destination = accessor.getDestination();
                    if (accessor.getUser() == null || destination == null || !destination.startsWith("/user/queue/")) {
                        throw new MessagingException("Subscription not permitted");
                    }
                } else if (StompCommand.SEND.equals(command)) {
                    throw new MessagingException("Clients cannot publish messages");
                }
                return message;
            }
        });
    }
}
