package com.teampulse.habit.repository;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.util.UUID;

@Repository
public class IdentityEventOffsetRepository {

    private static final String ADVANCE_IF_NEWER = """
            INSERT INTO identity_event_offsets (aggregate_type, aggregate_key, aggregate_version, last_event_id)
            VALUES (?, ?, ?, ?)
            ON CONFLICT (aggregate_type, aggregate_key) DO UPDATE
            SET aggregate_version = EXCLUDED.aggregate_version, last_event_id = EXCLUDED.last_event_id
            WHERE identity_event_offsets.aggregate_version < EXCLUDED.aggregate_version
            RETURNING aggregate_version
            """;

    private final JdbcTemplate jdbcTemplate;

    public IdentityEventOffsetRepository(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    public boolean advanceIfNewer(String aggregateType, String aggregateKey, long version, UUID eventId) {
        return !jdbcTemplate.query(ADVANCE_IF_NEWER, (resultSet, rowNumber) -> resultSet.getLong(1),
                aggregateType, aggregateKey, version, eventId).isEmpty();
    }
}