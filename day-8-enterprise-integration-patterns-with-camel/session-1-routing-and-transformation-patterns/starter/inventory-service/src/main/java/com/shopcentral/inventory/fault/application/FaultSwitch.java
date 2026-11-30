package com.shopcentral.inventory.fault.application;

import java.util.concurrent.atomic.AtomicReference;

import com.shopcentral.inventory.fault.domain.FaultSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * The switch: off when the service starts, set and cleared while it runs ({@code /actuator/faults}). It is kept
 * in memory, per instance: a second instance of this service has a switch of its own, and a restart clears it.
 */
@Component
public class FaultSwitch {

    private static final Logger log = LoggerFactory.getLogger(FaultSwitch.class);

    private final AtomicReference<FaultSettings> settings = new AtomicReference<>(FaultSettings.off());

    public FaultSettings current() {
        return settings.get();
    }

    public FaultSettings set(FaultSettings wanted) {
        settings.set(wanted);
        log.warn("Fault injection is ON: {}", wanted);
        return wanted;
    }

    public FaultSettings clear() {
        settings.set(FaultSettings.off());
        log.warn("Fault injection is off");
        return current();
    }

    /**
     * What to do to the request that has just arrived. When the settings are limited to a number of requests,
     * this one is counted, and the last one turns the switch off.
     */
    public FaultSettings forThisRequest() {
        FaultSettings applied = settings.getAndUpdate(now -> {
            if (!now.active() || now.requests() == null) {
                return now;
            }
            return now.requests() <= 1 ? FaultSettings.off()
                    : new FaultSettings(now.delayMs(), now.delayAt(), now.failureRate(), now.requests() - 1);
        });
        if (applied.active() && applied.requests() != null && applied.requests() <= 1) {
            log.warn("Fault injection is off again: it was limited to a number of requests, and this was the last");
        }
        return applied;
    }
}
