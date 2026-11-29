package com.showcase.gateway;

import org.springframework.cloud.gateway.filter.ratelimit.KeyResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import reactor.core.publisher.Mono;

import java.net.InetSocketAddress;

@Configuration
class RateLimitConfig {

    /**
     * Rate-limit bucket per client IP.
     * shortcut: behind a load balancer every client shares its IP; switch to a trusted
     * X-Forwarded-For (ForwardedHeadersFilter) or to the authenticated user once there is auth.
     */
    @Bean
    KeyResolver clientIpKeyResolver() {
        return exchange -> Mono.justOrEmpty(exchange.getRequest().getRemoteAddress())
                .map(InetSocketAddress::getAddress)
                .map(address -> address.getHostAddress());
    }
}
