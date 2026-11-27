package com.shopcentral.starter;

import java.io.IOException;

import org.slf4j.MDC;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/**
 * The other half of the request id. {@link RequestIdFilter} takes the id from an incoming request and puts it
 * into the logging context; this interceptor takes it from the logging context and puts it on every outgoing
 * request. The next service's filter finds it there, and so one id marks the log lines of a request in every
 * service it passes through: a correlation id.
 *
 * <p>It works because the outgoing call is made on the thread that handles the incoming request, and the
 * logging context (MDC) belongs to that thread. Work handed to another thread does not carry it by itself.
 */
public class RequestIdPropagationInterceptor implements ClientHttpRequestInterceptor {

    private final String header;

    public RequestIdPropagationInterceptor(String header) {
        this.header = header;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        // TODO(lab-4.1) take the request id from the logging context (MDC) and set it as a header of the outgoing
        //   request, unless the caller already set one. Outside a request there is no id, and no header.
        return execution.execute(request, body);
    }
}
