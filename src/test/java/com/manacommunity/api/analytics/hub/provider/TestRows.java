package com.manacommunity.api.analytics.hub.provider;

import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/** Inserts a row from column names and values in turn, so that a test names only the columns it needs. */
final class TestRows {

    private TestRows() {}

    static void insert(JdbcTemplate jdbc, String table, Object... namesAndValues) {
        List<String> names = new ArrayList<>();
        List<Object> values = new ArrayList<>();
        for (int i = 0; i < namesAndValues.length; i += 2) {
            names.add((String) namesAndValues[i]);
            values.add(namesAndValues[i + 1]);
        }
        jdbc.update("INSERT INTO manacommunity." + table + " (" + String.join(", ", names) + ") VALUES ("
                + String.join(", ", Collections.nCopies(names.size(), "?")) + ")", values.toArray());
    }
}
