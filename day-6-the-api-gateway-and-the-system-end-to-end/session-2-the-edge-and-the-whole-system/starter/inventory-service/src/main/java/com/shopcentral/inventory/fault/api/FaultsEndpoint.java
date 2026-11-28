package com.shopcentral.inventory.fault.api;

import com.shopcentral.inventory.fault.application.FaultSwitch;
import com.shopcentral.inventory.fault.domain.FaultSettings;
import org.jspecify.annotations.Nullable;
import org.springframework.boot.actuate.endpoint.InvalidEndpointRequestException;
import org.springframework.boot.actuate.endpoint.annotation.DeleteOperation;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;
import org.springframework.boot.actuate.endpoint.annotation.WriteOperation;
import org.springframework.stereotype.Component;

/**
 * {@code /actuator/faults}: the fault switch, for the person who runs the service. Not part of the shop's API
 * (it is under the management path, and the gateway will not route it), and only there when
 * {@code faults} is in {@code management.endpoints.web.exposure.include}.
 *
 * <pre>
 * GET    /actuator/faults                                      what is injected now
 * POST   /actuator/faults  {"delayMs": 3000}                   every request waits three seconds
 * POST   /actuator/faults  {"failureRate": 100, "requests": 4} the next four requests fail with a 500
 * POST   /actuator/faults  {"delayMs": 3000, "delayAt": "after"}   the work is done, the answer is late
 * DELETE /actuator/faults                                      off
 * </pre>
 */
@Component
@Endpoint(id = "faults")
public class FaultsEndpoint {

    private final FaultSwitch faults;

    public FaultsEndpoint(FaultSwitch faults) {
        this.faults = faults;
    }

    @ReadOperation
    public FaultSettings current() {
        return faults.current();
    }

    /** A POST with a JSON body; each member of the body is a parameter here, and every one may be left out. */
    @WriteOperation
    public FaultSettings set(@Nullable Integer delayMs, @Nullable String delayAt, @Nullable Integer failureRate,
                             @Nullable Integer requests) {
        try {
            return faults.set(new FaultSettings(delayMs == null ? 0 : delayMs,
                    delayAt == null ? FaultSettings.BEFORE : delayAt, failureRate == null ? 0 : failureRate,
                    requests));
        } catch (IllegalArgumentException e) {
            // Actuator's own way to say 400: any other exception from an operation is a 500.
            throw new InvalidEndpointRequestException(e.getMessage(), e.getMessage());
        }
    }

    @DeleteOperation
    public FaultSettings clear() {
        return faults.clear();
    }
}
