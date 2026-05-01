package com.cobolconversion.platforms.aws;

import com.cobolconversion.interfaces.stores.KeyedStore;

import java.io.IOException;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/**
 * {@link KeyedStore} backed by a JDBC connection (e.g. Amazon RDS Postgres).
 *
 * Each {@link #get} executes a single-parameter prepared statement and maps
 * the first row to a model instance. The prepared statement is compiled once
 * and reused for the life of the store.
 *
 * A single long-lived {@link Connection} is adequate for a batch job that
 * runs to completion in one pass. A production service with unbounded uptime
 * should front this with a connection pool (e.g. HikariCP) to tolerate
 * dropped connections and concurrent access.
 *
 * @param <M> the model type returned by this store
 */
public class RdsKeyedStore<M> implements KeyedStore<M> {

    /** Maps the current row of a {@link ResultSet} to a model instance. */
    @FunctionalInterface
    public interface RowMapper<M> {
        M fromRow(ResultSet rs) throws SQLException;
    }

    private final Connection        connection;
    private final PreparedStatement statement;
    private final RowMapper<M>      mapper;

    public RdsKeyedStore(String jdbcUrl,
                         String user,
                         String password,
                         String sql,
                         RowMapper<M> mapper) throws IOException {
        try {
            this.connection = DriverManager.getConnection(jdbcUrl, user, password);
            this.statement  = connection.prepareStatement(sql);
            this.mapper     = mapper;
        } catch (SQLException e) {
            throw new IOException("Failed to open RDS connection: " + jdbcUrl, e);
        }
    }

    @Override
    public M get(String key) throws IOException {
        try {
            statement.setString(1, key);
            try (ResultSet rs = statement.executeQuery()) {
                return rs.next() ? mapper.fromRow(rs) : null;
            }
        } catch (SQLException e) {
            throw new IOException("RDS lookup failed for key=" + key, e);
        }
    }

    @Override
    public void close() throws IOException {
        try {
            statement.close();
            connection.close();
        } catch (SQLException e) {
            throw new IOException("Failed to close RDS connection", e);
        }
    }
}
