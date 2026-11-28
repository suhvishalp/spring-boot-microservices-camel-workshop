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
 * Lab 2 · The request id at the edge. The gateway is where a request gets its id: the starter's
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
// TODO(lab-2.4): make this class a bean (@Component). Until then the gateway does not know it.
public class RequestIdRelay implements RequestHttpHeadersFilter, Ordered {

    private final String header;

    public RequestIdRelay(RequestIdProperties properties) {
        this.header = properties.header();
    }

    @Override
    public HttpHeaders apply(HttpHeaders headers, ServerRequest request) {
        // TODO(lab-2.4): read the request id from the logging context (MDC, key RequestIdFilter.MDC_KEY). If
        //  there is one, return a COPY of the headers in which this.header is set to it; the headers that
        //  come in must not be changed.
        return headers;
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
    // TODO(lab-2.5): a bean as well (@Component).
    public static class Answer implements ResponseHttpHeadersFilter {

        private final String header;

        public Answer(RequestIdProperties properties) {
            this.header = properties.header();
        }

        @Override
        public HttpHeaders apply(HttpHeaders headers, ServerResponse response) {
            // TODO(lab-2.5): if the service's answer carries this.header, return a copy of the headers without
            //  it.
            return headers;
        }
    }
}
