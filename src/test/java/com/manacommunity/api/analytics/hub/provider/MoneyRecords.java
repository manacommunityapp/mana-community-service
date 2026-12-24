package com.manacommunity.api.analytics.hub.provider;

import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Adds the bills and payments that the finance, payments and personal money tests share. */
class MoneyRecords {

    private final JdbcTemplate jdbc;
    private int next;

    MoneyRecords(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Adds a row: the table, then each column name followed by its value. */
    void add(String table, Object... columnsAndValues) {
        List<String> columns = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < columnsAndValues.length; i += 2) {
            columns.add((String) columnsAndValues[i]);
            values.add(columnsAndValues[i + 1]);
        }
        jdbc.update("INSERT INTO manacommunity." + table + " (" + String.join(", ", columns) + ") VALUES ("
                + String.join(", ", Collections.nCopies(values.size(), "?")) + ")", values.toArray());
    }

    void bill(long id, long community, long resident, int total, String status, int raisedDaysAgo, int dueInDays) {
        LocalDateTime raised = LocalDateTime.now().minusDays(raisedDaysAgo);
        add("invoice", "id", id, "invoice_number", "AT-" + id, "resident_id", resident, "community_id", community,
                "taxable_amount", total, "cgst", 0, "sgst", 0, "total_amount", total, "status", status,
                "due_date", LocalDateTime.now().toLocalDate().plusDays(dueInDays), "generated_at", raised,
                "paid_at", "PAID".equals(status) ? raised.plusHours(1) : null);
    }

    void payment(long community, long payer, String paidFor, long reference, String gateway, String status,
                 int amount, int refunded, int daysAgo) {
        OffsetDateTime at = OffsetDateTime.now().minusDays(daysAgo);
        add("payment_order", "community_id", community, "idempotency_key", "AT-" + next++, "gateway", gateway,
                "reference_type", paidFor, "reference_id", reference, "payer_user_id", payer, "amount", amount,
                "currency", "INR", "status", status, "refunded_amount", refunded, "created_at", at, "updated_at", at,
                "convenience_fee_amount", 0, "gross_amount", amount, "refund_attempts", 0);
    }

    void resident(long id, String block, String tower) {
        LocalDateTime now = LocalDateTime.now();
        add("app_user", "id", id, "full_name", "Resident", "email", "at" + id + "@example.test", "phone", "0" + id,
                "password_hash", "none", "date_of_birth", now.toLocalDate().minusYears(30), "gender", "OTHER", "role", "USER",
                "kyc_status", "PENDING", "is_active", true, "failed_login_attempts", 0, "created_at", now, "updated_at", now,
                "block", block, "tower", tower);
    }

    static BigDecimal amount(Object value) {
        return new BigDecimal(value.toString());
    }
}
