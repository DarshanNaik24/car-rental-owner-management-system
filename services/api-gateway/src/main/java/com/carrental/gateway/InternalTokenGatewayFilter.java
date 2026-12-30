package com.carrental.gateway;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.cloud.gateway.filter.GatewayFilterChain;
import org.springframework.cloud.gateway.filter.GlobalFilter;
import org.springframework.core.Ordered;
import org.springframework.http.server.reactive.ServerHttpRequest;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ServerWebExchange;
import reactor.core.publisher.Mono;

/**
 * Strips any client-supplied X-Internal-Token header and attaches the trusted
 * gateway secret when INTERNAL_SERVICE_TOKEN is configured.
 */
@Component
public class InternalTokenGatewayFilter implements GlobalFilter, Ordered {

    private static final String HEADER_NAME = "X-Internal-Token";

    @Value("${app.security.internal-token:}")
    private String internalToken;

    @Override
    public Mono<Void> filter(ServerWebExchange exchange, GatewayFilterChain chain) {
        ServerHttpRequest.Builder builder = exchange.getRequest().mutate()
                .headers(headers -> headers.remove(HEADER_NAME));

        if (internalToken != null && !internalToken.isBlank()) {
    builder.header(HEADER_NAME, internalToken);

    System.out.println("GATEWAY INTERNAL TOKEN DEBUG");
    System.out.println("Token configured: true");
    System.out.println("Token length: " + internalToken.length());
} else {
    System.out.println("GATEWAY INTERNAL TOKEN DEBUG");
    System.out.println("Token configured: false");
}

        return chain.filter(exchange.mutate().request(builder.build()).build());
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE;
    }
}
