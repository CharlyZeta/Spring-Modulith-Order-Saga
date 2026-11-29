package com.showcase.ordersystem.notifications.internal;

import io.github.resilience4j.circuitbreaker.CallNotPermittedException;
import io.github.resilience4j.circuitbreaker.CircuitBreaker;
import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.amqp.AmqpConnectException;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.net.ConnectException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.clearInvocations;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@SpringBootTest(properties = {
        "resilience4j.retry.instances.broker.wait-duration=10ms",
        "resilience4j.circuitbreaker.instances.broker.sliding-window-size=4",
        "resilience4j.circuitbreaker.instances.broker.minimum-number-of-calls=4",
        "resilience4j.circuitbreaker.instances.broker.wait-duration-in-open-state=1h"
})
@ActiveProfiles("test")
class BrokerResilienceTest {

    @MockitoBean
    RabbitTemplate rabbitTemplate;

    @Autowired
    NotificationSender sender;

    @Autowired
    CircuitBreakerRegistry circuitBreakers;

    CircuitBreaker breaker;

    @BeforeEach
    void reset() {
        breaker = circuitBreakers.circuitBreaker("broker");
        breaker.reset();
    }

    private void brokerDown() {
        doThrow(new AmqpConnectException(new ConnectException("refused")))
                .when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));
    }

    @Test
    void transientFailureIsRetriedAndSucceeds() {
        doThrow(new AmqpConnectException(new ConnectException("blip")))
                .doNothing()
                .when(rabbitTemplate).convertAndSend(anyString(), anyString(), any(Object.class));

        sender.send(NotificationContract.SAMPLE);

        verify(rabbitTemplate, times(2)).convertAndSend(anyString(), anyString(), any(Object.class));
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.CLOSED);
    }

    @Test
    void persistentFailureGivesUpAfterThreeAttemptsAndPropagates() {
        brokerDown();

        assertThatThrownBy(() -> sender.send(NotificationContract.SAMPLE)).isInstanceOf(AmqpConnectException.class);

        verify(rabbitTemplate, times(3)).convertAndSend(anyString(), anyString(), any(Object.class));
    }

    @Test
    void sustainedOutageOpensTheCircuitAndStopsCallingTheBroker() {
        brokerDown();
        // 2 sends x up to 3 attempts = enough failed calls to fill the window of 4 and open the breaker
        for (int i = 0; i < 2; i++) {
            assertThatThrownBy(() -> sender.send(NotificationContract.SAMPLE)).isInstanceOf(RuntimeException.class);
        }
        assertThat(breaker.getState()).isEqualTo(CircuitBreaker.State.OPEN);
        clearInvocations(rabbitTemplate);

        assertThatThrownBy(() -> sender.send(NotificationContract.SAMPLE)).isInstanceOf(CallNotPermittedException.class);

        verify(rabbitTemplate, never()).convertAndSend(anyString(), anyString(), any(Object.class));
    }
}
