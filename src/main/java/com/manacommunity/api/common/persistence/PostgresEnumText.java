package com.manacommunity.api.common.persistence;

import java.sql.CallableStatement;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;

import org.hibernate.dialect.PostgreSQLDialect;
import org.hibernate.type.descriptor.ValueBinder;
import org.hibernate.type.descriptor.WrapperOptions;
import org.hibernate.type.descriptor.java.JavaType;
import org.hibernate.type.descriptor.jdbc.BasicBinder;
import org.hibernate.type.descriptor.jdbc.VarcharJdbcType;

/**
 * A field stored in a Postgres enum column, kept in Java as a String or as an
 * {@code @Enumerated(EnumType.STRING)} enum.
 *
 * <p>Postgres refuses a value sent as text into an enum column, and refuses
 * comparing an enum column with a text value, so saving or searching these
 * records failed. On Postgres this sends the value with no declared type, and
 * Postgres reads it as the column's enum. Other databases (the H2 tests) get
 * plain text, as before. Use with {@code @JdbcType(PostgresEnumText.class)}.
 */
public class PostgresEnumText extends VarcharJdbcType {

    private static boolean postgres(WrapperOptions options) {
        return options.getDialect() instanceof PostgreSQLDialect;
    }

    @Override
    public <X> ValueBinder<X> getBinder(JavaType<X> javaType) {
        return new BasicBinder<>(javaType, this) {
            @Override
            protected void doBind(PreparedStatement st, X value, int index, WrapperOptions options) throws SQLException {
                String text = javaType.unwrap(value, String.class, options);
                if (postgres(options)) st.setObject(index, text, Types.OTHER);
                else st.setString(index, text);
            }

            @Override
            protected void doBind(CallableStatement st, X value, String name, WrapperOptions options) throws SQLException {
                String text = javaType.unwrap(value, String.class, options);
                if (postgres(options)) st.setObject(name, text, Types.OTHER);
                else st.setString(name, text);
            }

            @Override
            protected void doBindNull(PreparedStatement st, int index, WrapperOptions options) throws SQLException {
                st.setNull(index, postgres(options) ? Types.OTHER : Types.VARCHAR);
            }

            @Override
            protected void doBindNull(CallableStatement st, String name, WrapperOptions options) throws SQLException {
                st.setNull(name, postgres(options) ? Types.OTHER : Types.VARCHAR);
            }
        };
    }
}
