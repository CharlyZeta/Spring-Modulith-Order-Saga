package com.showcase.ordersystem.infrastructure;

import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationIdFilterTest {

    private final CorrelationIdFilter filter = new CorrelationIdFilter();

    private String runWith(String header, MockHttpServletResponse response) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/orders");
        if (header != null) {
            request.addHeader(CorrelationIdFilter.HEADER, header);
        }
        AtomicReference<String> inMdc = new AtomicReference<>();
        filter.doFilter(request, response, (req, res) -> inMdc.set(MDC.get(CorrelationIdFilter.MDC_KEY)));
        return inMdc.get();
    }

    @Test
    void keepsTheGatewayCorrelationIdInMdcAndResponse() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThat(runWith("abc-123", response)).isEqualTo("abc-123");
        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo("abc-123");
        assertThat(MDC.get(CorrelationIdFilter.MDC_KEY)).as("cleared after the request").isNull();
    }

    @Test
    void generatesOneWhenMissingOrMalformed() throws Exception {
        MockHttpServletResponse response = new MockHttpServletResponse();

        String generated = runWith("bad\nINFO forged", response);

        assertThat(generated).matches("[A-Za-z0-9-]{1,64}");
        assertThat(response.getHeader(CorrelationIdFilter.HEADER)).isEqualTo(generated);
        assertThat(runWith(null, new MockHttpServletResponse())).isNotBlank();
    }
}
