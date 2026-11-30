package com.shopcentral.inventory.fault.infrastructure;

import java.io.IOException;
import java.util.concurrent.ThreadLocalRandom;

import com.shopcentral.inventory.fault.application.FaultSwitch;
import com.shopcentral.inventory.fault.domain.FaultSettings;
import com.shopcentral.inventory.fault.domain.InjectedFaultException;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.util.ContentCachingResponseWrapper;

/**
 * Applies the {@link FaultSwitch} to every request of {@code /api/inventory/**}: a delay before the work, a
 * delay after it, or a failure in its place. Actuator is not touched, so the service still looks healthy:
 * that is the interesting case, a service that is up and useless.
 *
 * <p>Only there when {@code shopcentral.fault-injection.enabled} is {@code true}. Leave it out, and the bean
 * does not exist; the endpoint can then be set but nothing listens to it.
 */
@Component
@ConditionalOnProperty(name = "shopcentral.fault-injection.enabled", havingValue = "true")
public class FaultInjectionFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(FaultInjectionFilter.class);

    private final FaultSwitch faults;
    private final HandlerExceptionResolver errors;

    public FaultInjectionFilter(FaultSwitch faults,
                                @Qualifier("handlerExceptionResolver") HandlerExceptionResolver errors) {
        this.faults = faults;
        this.errors = errors;
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest request) {
        return !request.getRequestURI().startsWith("/api/inventory/");
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        FaultSettings fault = faults.forThisRequest();
        if (!fault.active()) {
            chain.doFilter(request, response);
            return;
        }
        String what = request.getMethod() + " " + request.getRequestURI();
        if (fault.delaysBeforeTheWork()) {
            log.warn("Injected: {} waits {} ms before the work", what, fault.delayMs());
            sleep(fault.delayMs());
        }
        if (fault.failureRate() > 0 && ThreadLocalRandom.current().nextInt(100) < fault.failureRate()) {
            log.warn("Injected: {} fails", what);
            // A filter is outside Spring MVC, so no @ExceptionHandler would see an exception thrown here.
            // Handing it to MVC's resolver gives the same problem document as a failure in a controller.
            errors.resolveException(request, response, null, new InjectedFaultException());
            return;
        }
        if (!fault.delaysAfterTheWork()) {
            chain.doFilter(request, response);
            return;
        }
        // The work is done and its transaction committed while the answer is kept back in a buffer.
        ContentCachingResponseWrapper kept = new ContentCachingResponseWrapper(response);
        chain.doFilter(request, kept);
        log.warn("Injected: {} is done, its answer waits {} ms", what, fault.delayMs());
        sleep(fault.delayMs());
        kept.copyBodyToResponse();
    }

    private static void sleep(int millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
