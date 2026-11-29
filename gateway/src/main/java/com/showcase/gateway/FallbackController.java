package com.showcase.gateway;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Target of the CircuitBreaker filter when the order service is failing, slow or the circuit is open. */
@RestController
class FallbackController {

    static final String RETRY_AFTER_SECONDS = "10";

    @RequestMapping("/fallback/order-service")
    ResponseEntity<ProblemDetail> orderServiceUnavailable() {
        ProblemDetail problem = ProblemDetail.forStatusAndDetail(HttpStatus.SERVICE_UNAVAILABLE,
                "The order service is temporarily unavailable. Please retry later.");
        problem.setTitle("Service Unavailable");
        return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                .header(HttpHeaders.RETRY_AFTER, RETRY_AFTER_SECONDS)
                .body(problem);
    }
}
