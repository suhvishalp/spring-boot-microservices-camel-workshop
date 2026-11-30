package com.shopcentral.gateway.filter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.shopcentral.gateway.testing.GatewayTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.cloud.gateway.server.mvc.common.MvcUtils;
import org.springframework.http.HttpStatus;
import org.springframework.http.ProblemDetail;
import org.springframework.http.ResponseEntity;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.context.request.ServletWebRequest;

/**
 * D6-S1 Lab 1 · {@code lb://} without an instance. When the registry knows no instance of a service, the load
 * balancer filter throws; the gateway answers 503 in the error contract and names the route. (With a real
 * registry: stop a service and wait until it is gone from the gateway's copy, about forty seconds.)
 */
@GatewayTest
class GatewayErrorsTest {

    @Autowired
    GatewayErrors errors;

    @Test
    void noInstanceInTheRegistryIsA503ThatNamesTheRoute() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/stock/KURTA-M");
        request.setAttribute(MvcUtils.GATEWAY_ROUTE_ID_ATTR, "stock");

        ResponseEntity<Object> response = errors.noInstance(new HttpServerErrorException(
                HttpStatus.SERVICE_UNAVAILABLE, "Unable to find instance for inventory-service"),
                new ServletWebRequest(request), request);

        assertThat(response.getStatusCode().value()).isEqualTo(503);
        ProblemDetail problem = (ProblemDetail) response.getBody();
        assertThat(problem.getDetail()).isEqualTo("stock could not be reached");
        assertThat(problem.getType().toString()).endsWith("/problems/upstream-failure");
        assertThat(problem.getProperties()).containsEntry("service", "stock");
    }

    /** Any other exception of that type is not the load balancer's "nobody there", and is not disguised as one. */
    @Test
    void anotherServerErrorIsNotTurnedIntoA503() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/stock/KURTA-M");
        HttpServerErrorException other = new HttpServerErrorException(HttpStatus.INTERNAL_SERVER_ERROR, "boom");

        assertThatThrownBy(() -> errors.noInstance(other, new ServletWebRequest(request), request)).isSameAs(other);
    }
}
