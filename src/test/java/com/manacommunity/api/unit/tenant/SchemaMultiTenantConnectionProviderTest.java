package com.manacommunity.api.unit.tenant;

import com.manacommunity.api.config.tenant.SchemaMultiTenantConnectionProvider;
import org.junit.jupiter.api.Test;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class SchemaMultiTenantConnectionProviderTest {

    @Test
    void tenantSearchPathFallsBackToSharedSchema() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);

        SchemaMultiTenantConnectionProvider provider = new SchemaMultiTenantConnectionProvider(dataSource);
        provider.getConnection("community_1");

        verify(statement).execute("SET search_path TO community_1, manacommunity, public");
    }

    @Test
    void defaultSearchPathIncludesSharedSchemaAndPublic() throws Exception {
        DataSource dataSource = mock(DataSource.class);
        Connection connection = mock(Connection.class);
        Statement statement = mock(Statement.class);
        when(dataSource.getConnection()).thenReturn(connection);
        when(connection.createStatement()).thenReturn(statement);

        SchemaMultiTenantConnectionProvider provider = new SchemaMultiTenantConnectionProvider(dataSource);
        provider.getConnection("manacommunity");

        verify(statement).execute("SET search_path TO manacommunity, public");
    }
}
