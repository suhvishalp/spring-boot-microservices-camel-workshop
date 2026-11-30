package com.shopcentral.order.checkout.infrastructure;

import com.shopcentral.order.checkout.domain.CheckoutFaults;
import com.shopcentral.shared.domain.UpstreamException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Fails a checkout step when the request being handled carries {@code X-Fail-At-Step: <step>} and
 * {@code shopcentral.checkout.fault-injection} is {@code true}. A teaching aid: it lets one request show what
 * a failing service would cause, without stopping a service.
 */
@Component
public class HeaderCheckoutFaults implements CheckoutFaults {

    public static final String HEADER = "X-Fail-At-Step";

    private final boolean enabled;

    public HeaderCheckoutFaults(@Value("${shopcentral.checkout.fault-injection:false}") boolean enabled) {
        this.enabled = enabled;
    }

    @Override
    public void at(int step, String name) {
        if (enabled && RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes request
                && String.valueOf(step).equals(request.getRequest().getHeader(HEADER))) {
            throw new UpstreamException(name, HttpStatus.BAD_GATEWAY,
                    "Injected failure at step " + step + " (" + name + ")", null);
        }
    }
}
