package com.shopcentral.notification.confirmation.infrastructure;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.List;
import java.util.Optional;

import com.shopcentral.notification.confirmation.domain.ConfirmationRepository;
import com.shopcentral.notification.confirmation.domain.OrderConfirmation;
import com.shopcentral.shared.domain.Money;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** {@code notification.order_confirmations}, with plain SQL. */
@Repository
public class JdbcConfirmationRepository implements ConfirmationRepository {

    private static final String COLUMNS = "order_number, store_key, email, currency_code, total, placed_at, "
            + "sent_at, request_id, store_name";

    private final JdbcTemplate jdbc;

    public JdbcConfirmationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<OrderConfirmation> findByOrderNumber(String orderNumber) {
        return jdbc.query("SELECT " + COLUMNS + " FROM order_confirmations WHERE order_number = ?",
                JdbcConfirmationRepository::row, orderNumber).stream().findFirst();
    }

    @Override
    public List<OrderConfirmation> latest(String email, int limit) {
        return email == null
                ? jdbc.query("SELECT " + COLUMNS + " FROM order_confirmations ORDER BY id DESC LIMIT ?",
                        JdbcConfirmationRepository::row, limit)
                : jdbc.query("SELECT " + COLUMNS + " FROM order_confirmations WHERE email = ? ORDER BY id DESC "
                        + "LIMIT ?", JdbcConfirmationRepository::row, email, limit);
    }

    /**
     * The unique key on {@code order_number} decides, not a SELECT before the INSERT: two notices for the same
     * order that arrive together both find nothing, and only the database can let exactly one of them in.
     */
    @Override
    public boolean saveIfNew(OrderConfirmation confirmation) {
        try {
            jdbc.update("INSERT INTO order_confirmations (" + COLUMNS + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)",
                    confirmation.orderNumber(), confirmation.storeKey(), confirmation.email(),
                    confirmation.total().currencyCode(), confirmation.total().centAmount(),
                    Timestamp.from(confirmation.placedAt()), Timestamp.from(confirmation.sentAt()),
                    confirmation.requestId(), confirmation.storeName());
            return true;
        } catch (DuplicateKeyException alreadyThere) {
            return false;
        }
    }

    private static OrderConfirmation row(ResultSet row, int number) throws SQLException {
        return new OrderConfirmation(row.getString("order_number"), row.getString("store_key"),
                row.getString("email"), Money.of(row.getString("currency_code"), row.getLong("total")),
                row.getTimestamp("placed_at").toInstant(), row.getTimestamp("sent_at").toInstant(),
                row.getString("request_id"), row.getString("store_name"));
    }
}
