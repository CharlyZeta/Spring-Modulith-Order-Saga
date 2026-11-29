package com.showcase.ordersystem.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.HealthEndpointGroup;
import org.springframework.boot.actuate.health.HealthEndpointGroups;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
class HealthGroupsTest {

    @Autowired
    HealthEndpointGroups groups;

    @Test
    void readinessDependsOnTheWriteSideOnly() {
        HealthEndpointGroup readiness = groups.get("readiness");

        assertThat(readiness.isMember("db")).isTrue();
        assertThat(readiness.isMember("rabbit")).isTrue();
        assertThat(readiness.isMember("mongo")).as("read-model outage must not take the instance out").isFalse();
    }
}
