package com.teampulse.identity;

import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.FlywayException;
import org.flywaydb.core.api.configuration.FluentConfiguration;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
class DemoIdentityMigrationIntegrationTest {
    private static final UUID TEAM_ID = UUID.fromString("20000000-0000-4000-8000-000000000001");
    private static final Map<String, String> ACCOUNTS = Map.of(
            "employee1", "EMPLOYEE", "employee2", "EMPLOYEE", "employee3", "EMPLOYEE",
            "employee4", "EMPLOYEE", "employee5", "EMPLOYEE", "manager1", "MANAGER", "admin1", "ADMIN");

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("teampulse_identity_migration")
            .withUsername("identity")
            .withPassword("test-password");

    private JdbcTemplate jdbc;

    @BeforeEach
    void migrateOnlyTheExistingSchema() {
        jdbc = new JdbcTemplate(new DriverManagerDataSource(POSTGRES.getJdbcUrl(),
                POSTGRES.getUsername(), POSTGRES.getPassword()));
        jdbc.execute("DROP SCHEMA public CASCADE");
        jdbc.execute("CREATE SCHEMA public");
        flyway("2").migrate();
    }

    @Test
    void createsExpectedDeterministicEmployeesRolesTeamAndMembershipsWithoutCredentials() {
        flyway(null).migrate();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM employees", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_roles", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teams", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_memberships", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_credentials", Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT display_name FROM teams WHERE team_id = ?", String.class, TEAM_ID))
                .isEqualTo("Engineering Wellness Team");

        ACCOUNTS.forEach((username, role) -> {
            UUID expectedId = UUID.fromString("10000000-0000-4000-8000-00000000000" + accountNumber(username));
            String subject = jdbc.queryForObject("SELECT issuer_subject FROM employees WHERE employee_id = ?",
                    String.class, expectedId);
            assertThat(subject).isEqualTo("urn:teampulse:local-demo:" + username);
            assertThat(subject).isNotEqualTo(username);
            assertThat(jdbc.queryForObject("SELECT role_name FROM employee_roles WHERE employee_id = ?",
                    String.class, expectedId)).isEqualTo(role);
            assertThat(jdbc.queryForObject("SELECT lifecycle_generation FROM employees WHERE employee_id = ?",
                    Long.class, expectedId)).isPositive();
            int memberships = jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE employee_id = ?",
                    Integer.class, expectedId);
            assertThat(memberships).isEqualTo(username.equals("admin1") ? 0 : 1);
        });
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_memberships WHERE team_id = ? AND active "
                + "AND membership_version > 0", Integer.class, TEAM_ID)).isEqualTo(6);
    }

    @Test
    void preservesACompleteConsistentLegacyLocalSeedSet() {
        insertExistingCompleteSet();
        flyway(null).migrate();

        assertThat(jdbc.queryForObject("SELECT count(*) FROM employees", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_roles", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM team_memberships", Integer.class)).isEqualTo(6);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_credentials", Integer.class)).isEqualTo(7);
        assertThat(jdbc.queryForObject("SELECT password_hash FROM employee_credentials WHERE username = 'employee1'",
                String.class)).isEqualTo("legacy-hash-employee1");
    }

    @Test
    void rejectsPartialSeedDataWithoutAddingRows() {
        insertEmployee(1, "urn:teampulse:local-demo:employee1");
        jdbc.update("INSERT INTO employee_roles (employee_id, role_name) VALUES (?, 'EMPLOYEE')", employeeId(1));

        assertThatThrownBy(() -> flyway(null).migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("partial");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employees", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teams", Integer.class)).isZero();
    }

    @Test
    void rejectsConflictingDeterministicEmployeeDataWithoutOverwritingIt() {
        insertEmployee(7, "urn:teampulse:unrelated:admin");
        jdbc.update("INSERT INTO employee_roles (employee_id, role_name) VALUES (?, 'ADMIN')", employeeId(7));

        assertThatThrownBy(() -> flyway(null).migrate())
                .isInstanceOf(FlywayException.class)
                .hasMessageContaining("partial");
        assertThat(jdbc.queryForObject("SELECT issuer_subject FROM employees WHERE employee_id = ?",
                String.class, employeeId(7))).isEqualTo("urn:teampulse:unrelated:admin");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM teams", Integer.class)).isZero();
    }

    private Flyway flyway(String target) {
        FluentConfiguration configuration = Flyway.configure()
                .dataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword())
                .locations("classpath:db/migration");
        if (target != null) configuration = configuration.target(target);
        return configuration.load();
    }

    private void insertExistingCompleteSet() {
        Timestamp now = Timestamp.from(Instant.now());
                jdbc.update("INSERT INTO teams (team_id, display_name, active, created_at, updated_at) "
                                                + "VALUES (?, 'Engineering Wellness Team', TRUE, ?, ?)", TEAM_ID, now, now);
        for (int number = 1; number <= 7; number++) {
            int currentNumber = number;
            String username = ACCOUNTS.keySet().stream()
                    .filter(name -> accountNumber(name) == currentNumber).findFirst().orElseThrow();
            insertEmployee(number, "urn:teampulse:local-demo:" + username);
            jdbc.update("INSERT INTO employee_roles (employee_id, role_name) VALUES (?, ?)",
                    employeeId(number), ACCOUNTS.get(username));
            jdbc.update("INSERT INTO employee_credentials "
                            + "(employee_id, username, password_hash, enabled, password_changed_at, created_at) "
                            + "VALUES (?, ?, ?, TRUE, ?, ?)",
                    employeeId(number), username, "legacy-hash-" + username, now, now);
            if (number <= 6) {
                jdbc.update("INSERT INTO team_memberships "
                                + "(employee_id, team_id, membership_version, active, changed_at) "
                                + "VALUES (?, ?, 1, TRUE, ?)", employeeId(number), TEAM_ID, now);
            }
        }
    }

    private void insertEmployee(int number, String subject) {
        Timestamp now = Timestamp.from(Instant.now());
        jdbc.update("INSERT INTO employees "
                        + "(employee_id, issuer_subject, active, lifecycle_generation, created_at, updated_at) "
                        + "VALUES (?, ?, TRUE, 1, ?, ?)", employeeId(number), subject, now, now);
    }

    private UUID employeeId(int number) {
        return UUID.fromString("10000000-0000-4000-8000-00000000000" + number);
    }

    private int accountNumber(String username) {
        return switch (username) {
            case "employee1" -> 1;
            case "employee2" -> 2;
            case "employee3" -> 3;
            case "employee4" -> 4;
            case "employee5" -> 5;
            case "manager1" -> 6;
            case "admin1" -> 7;
            default -> throw new IllegalArgumentException("Unknown demo username");
        };
    }
}
