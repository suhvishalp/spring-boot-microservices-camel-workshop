package com.shopcentral.inventory.fault.domain;

/** The failure the fault switch makes up. The error contract has no special case for it: it is a 500. */
public class InjectedFaultException extends RuntimeException {

    public InjectedFaultException() {
        super("Injected failure (see /actuator/faults)");
    }
}
