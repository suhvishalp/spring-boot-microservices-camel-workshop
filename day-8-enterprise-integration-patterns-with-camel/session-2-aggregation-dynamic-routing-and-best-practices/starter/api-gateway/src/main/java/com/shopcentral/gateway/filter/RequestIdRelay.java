package com.shopcentral.gateway.filter;

import com.shopcentral.starter.RequestIdFilter;
import com.shopcentral.starter.RequestIdProperties;
import org.slf4j.MDC;
import org.springframework.cloud.gateway.server.mvc.filter.HttpHeadersFilter.RequestHttpHeadersFilter;
import org.springframework.cloud.gateway.server.mvc.filter.HttpHeadersFilter.ResponseHttpHeadersFilter;
import org.springframework.core.Ordered;
import org.springframework.http.HttpHeaders;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.function.ServerRequest;
import org.springframework.web.servlet.function.ServerResponse;

/**
 * D6-S1 Lab 2 · The request id at the edge. The gateway is where a request gets its id: the starter's
 * {@code RequestIdFilter} took the client's {@code X-Request-Id} if it was usable, or made one, put it into the
 * logging context and on the answer. This filter puts <em>that</em> id on the request that is forwarded, so
 * the services behind the gateway all log the id the client was answered with.
 *
 * <p>Why it is needed although the starter already sends the id on outgoing calls: the gateway forwards the
 * client's headers as they came, and the starter's interceptor leaves an {@code X-Request-Id} alone that is
 * already there. A client that sent an unusable id ({@code "not an id!"}) would be answered with a new one,
 * while the unusable one travelled on and every service replaced it with another of its own.
 *
 * <p>A {@code RequestHttpHeadersFilter} bean is a <em>global</em> filter of the WebMVC gateway: it is applied
 * to the headers of every request that is forwarded, whichever route took it.
 */
@Component
public class RequestIdRelay implements RequestHttpHeadersFilter, Ordered {

    private final String header;

    public RequestIdRelay(RequestIdProperties properties) {
        this.header = properties.header();
    }

    @Override
    public HttpHeaders apply(HttpHeaders headers, ServerRequest request) {
        String requestId = MDC.get(RequestIdFilter.MDC_KEY);
        if (requestId == null) {
            return headers;
        }
        HttpHeaders relayed = new HttpHeaders();
        relayed.putAll(headers);
        relayed.set(header, requestId);
        return relayed;
    }

    /** After the gateway's own header filters (hop-by-hop headers, the Forwarded headers). */
    @Override
    public int getOrder() {
        return Ordered.LOWEST_PRECEDENCE;
    }

    /**
     * The way back. The service answers with the same id in the same header, and the gateway's own filter has
     * already put it on the answer; passed through as well, the client would get the header twice. The
     * service's copy is dropped.
     */
    @Component
    public static class Answer implements ResponseHttpHeadersFilter {

        private final String header;

        public Answer(RequestIdProperties properties) {
            this.header = properties.header();
        }

        @Override
        public HttpHeaders apply(HttpHeaders headers, ServerResponse response) {
            if (headers.getFirst(header) == null) {
                return headers;
            }
            HttpHeaders withoutIt = new HttpHeaders();
            withoutIt.putAll(headers);
            withoutIt.remove(header);
            return withoutIt;
        }
    }
}
