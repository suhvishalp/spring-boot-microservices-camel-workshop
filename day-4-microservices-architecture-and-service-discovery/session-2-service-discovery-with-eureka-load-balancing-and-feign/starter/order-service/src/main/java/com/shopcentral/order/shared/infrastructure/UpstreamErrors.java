package com.shopcentral.order.shared.infrastructure;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.net.http.HttpTimeoutException;

import com.shopcentral.shared.domain.ConflictException;
import com.shopcentral.shared.domain.NotFoundException;
import com.shopcentral.shared.domain.UpstreamException;
import org.springframework.http.client.ClientHttpResponse;
import org.springframework.web.client.ResourceAccessException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Error mapping, the same for every client of this service, whatever it is built with. An HTTP client's own
 * exceptions ({@code HttpClientErrorException}, {@code ResourceAccessException}) must not travel up into the
 * use cases: there they would end as a 500. They are turned into the exceptions the error contract knows:
 *
 * <pre>
 * the other service says 404        NotFoundException   our caller asked for something that does not exist
 * the other service says 409        ConflictException   the same conflict is ours
 * any other 4xx                     UpstreamException   502: we sent something wrong; our bug, not the caller's
 * 503, or no instance in the registry UpstreamException 503
 * any other 5xx                     UpstreamException   502
 * no answer within the read timeout UpstreamException   504
 * no connection                     UpstreamException   503
 * </pre>
 */
public final class UpstreamErrors {

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private UpstreamErrors() {
    }

    /** For a response with an error status. The other service answers with a problem document; its detail is kept. */
    public static RuntimeException ofResponse(String service, ClientHttpResponse response) throws IOException {
        int status = response.getStatusCode().value();
        String detail = detailOf(response);
        if (status == 404) {
            return new NotFoundException(detail != null ? detail : service + " did not find it");
        }
        if (status == 409) {
            return new ConflictException(detail != null ? detail : service + " reported a conflict");
        }
        if (status == 503) {
            // Also what the load balancer answers by itself when the registry has no instance of the service.
            return UpstreamException.unreachable(service, null);
        }
        return UpstreamException.badAnswer(service, status);
    }

    /** For a request that got no response at all. */
    public static UpstreamException ofFailure(String service, ResourceAccessException failure) {
        for (Throwable cause = failure; cause != null; cause = cause.getCause()) {
            if (cause instanceof HttpTimeoutException || cause instanceof SocketTimeoutException) {
                // A connect timeout is a timeout too, but the request never left: the service is not there.
                boolean connecting = String.valueOf(cause.getMessage()).toLowerCase().contains("connect");
                return connecting ? UpstreamException.unreachable(service, failure)
                        : UpstreamException.timeout(service, failure);
            }
        }
        return UpstreamException.unreachable(service, failure);
    }

    private static String detailOf(ClientHttpResponse response) {
        try {
            JsonNode body = JSON.readTree(response.getBody());
            return body != null && body.hasNonNull("detail") ? body.get("detail").asString() : null;
        } catch (IOException | RuntimeException e) {
            return null;        // not a problem document: the status has to do
        }
    }
}
