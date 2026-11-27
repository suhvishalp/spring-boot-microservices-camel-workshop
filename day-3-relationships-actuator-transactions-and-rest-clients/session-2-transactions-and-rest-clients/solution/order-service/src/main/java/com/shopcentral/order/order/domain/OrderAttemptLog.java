package com.shopcentral.order.order.domain;

import java.util.List;

/** The audit trail of order attempts. What is recorded here stays recorded, whatever happens to the order. */
public interface OrderAttemptLog {

    void record(String email, String outcome, String detail);

    /** The latest attempts, newest first. */
    List<OrderAttempt> latest(int limit);
}
