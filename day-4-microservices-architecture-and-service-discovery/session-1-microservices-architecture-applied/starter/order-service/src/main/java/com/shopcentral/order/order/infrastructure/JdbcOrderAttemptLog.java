package com.shopcentral.order.order.infrastructure;

import java.sql.Timestamp;
import java.time.Clock;
import java.util.List;

import com.shopcentral.order.order.domain.OrderAttempt;
import com.shopcentral.order.order.domain.OrderAttemptLog;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The audit trail in {@code orders.order_attempts}, written with plain SQL. */
@Repository
public class JdbcOrderAttemptLog implements OrderAttemptLog {

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public JdbcOrderAttemptLog(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * REQUIRES_NEW: the caller's transaction is suspended, this insert runs and commits in a transaction of its
     * own (on a second connection), and the caller's transaction continues. If the caller then rolls back, the
     * attempt is still there. The price: two connections for one request.
     */
    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void record(String email, String outcome, String detail) {
        jdbc.update("INSERT INTO order_attempts (email, outcome, detail, created_at) VALUES (?, ?, ?, ?)",
                email, outcome, detail, Timestamp.from(clock.instant()));
    }

    @Override
    @Transactional(readOnly = true)
    public List<OrderAttempt> latest(int limit) {
        return jdbc.query("SELECT email, outcome, detail, created_at FROM order_attempts ORDER BY id DESC LIMIT ?",
                (row, n) -> new OrderAttempt(row.getString("email"), row.getString("outcome"),
                        row.getString("detail"), row.getTimestamp("created_at").toInstant()), limit);
    }
}
