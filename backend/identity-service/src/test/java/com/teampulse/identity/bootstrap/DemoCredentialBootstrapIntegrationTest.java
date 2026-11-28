package com.teampulse.identity.bootstrap;

import com.teampulse.identity.bootstrap.DemoIdentityAccounts.Account;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Testcontainers(disabledWithoutDocker = true)
@SpringBootTest(classes = IdentityCredentialBootstrapApplication.class,
        webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles("local")
@ExtendWith(OutputCaptureExtension.class)
class DemoCredentialBootstrapIntegrationTest {
    private static final Path OUTPUT_DIRECTORY = createTemporaryDirectory();
    private static final String FINAL_FILE_NAME = DemoIdentityAccounts.FILE_NAME;
    private static final String STAGING_FILE_NAME = DemoIdentityAccounts.STAGING_FILE_NAME;

    @Container
    static final PostgreSQLContainer<?> POSTGRES = new PostgreSQLContainer<>("postgres:16-alpine")
            .withDatabaseName("teampulse_identity_bootstrap")
            .withUsername("identity")
            .withPassword("test-password");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", POSTGRES::getJdbcUrl);
        registry.add("spring.datasource.username", POSTGRES::getUsername);
        registry.add("spring.datasource.password", POSTGRES::getPassword);
        registry.add("teampulse.identity.credentials-bootstrap.output-directory", OUTPUT_DIRECTORY::toString);
    }

    @Autowired private JdbcTemplate jdbc;
    @Autowired private DemoCredentialBootstrapService bootstrapService;
    @Autowired private PasswordEncoder passwordEncoder;

    @BeforeEach
    void clearCredentialsAndOutput() throws IOException {
        jdbc.execute("TRUNCATE employee_credentials");
        Files.deleteIfExists(finalFile());
        Files.deleteIfExists(stagingFile());
    }

    @AfterAll
    static void removeTemporaryOutput() throws IOException {
        if (Files.exists(OUTPUT_DIRECTORY)) {
            try (Stream<Path> paths = Files.walk(OUTPUT_DIRECTORY)) {
                for (Path path : paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
            }
        }
    }

    @Test
    void createsIndependentRandomPasswordsHashesAndProtectedCredentialFile(CapturedOutput output) throws IOException {
        bootstrapService.bootstrap();

        Map<String, String> passwords = readCredentialFile(finalFile());
        assertThat(passwords).hasSize(7);
        assertThat(passwords.values()).doesNotHaveDuplicates();
        assertThat(Files.getPosixFilePermissions(OUTPUT_DIRECTORY))
                .containsExactlyInAnyOrderElementsOf(PosixFilePermissions.fromString("rwx------"));
        assertThat(Files.getPosixFilePermissions(finalFile()))
                .containsExactlyInAnyOrderElementsOf(PosixFilePermissions.fromString("rw-------"));
        assertThat(Files.exists(stagingFile())).isFalse();

        Map<String, String> hashes = hashesByUsername();
        assertThat(hashes).hasSize(7);
        passwords.forEach((username, password) -> {
            assertThat(password).matches("[A-Za-z0-9_-]{43}");
            assertThat(hashes).containsKey(username);
            UUID employeeId = account(username).employeeId();
            assertThat(jdbc.queryForObject("SELECT enabled FROM employee_credentials WHERE employee_id = ?",
                    Boolean.class, employeeId)).isTrue();
            assertThat(passwordEncoder.matches(password, hashes.get(username))).isTrue();
            assertThat(hashes.get(username)).doesNotContain(password);
            assertThat(output.getOut() + output.getErr()).doesNotContain(password, hashes.get(username));
        });
    }

    @Test
    void repeatExecutionLeavesCredentialHashesAndFinalFileUnchanged() throws IOException {
        bootstrapService.bootstrap();
        Map<String, String> hashesBefore = hashesByUsername();
        byte[] fileBefore = Files.readAllBytes(finalFile());

        bootstrapService.bootstrap();

        assertThat(hashesByUsername()).isEqualTo(hashesBefore);
        assertThat(Files.readAllBytes(finalFile())).isEqualTo(fileBefore);
    }

    @Test
    void refusesToOverwriteAnExistingCredentialFile() throws IOException {
        Files.createDirectories(OUTPUT_DIRECTORY);
        Files.setPosixFilePermissions(OUTPUT_DIRECTORY, PosixFilePermissions.fromString("rwx------"));
        byte[] existing = "preserve-existing-file".getBytes(StandardCharsets.UTF_8);
        Files.createFile(finalFile(), PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.write(finalFile(), existing);

        assertThatThrownBy(bootstrapService::bootstrap).isInstanceOf(IllegalStateException.class);
        assertThat(Files.readAllBytes(finalFile())).isEqualTo(existing);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_credentials", Integer.class)).isZero();
    }

    @Test
    void detectsPartialDatabaseProvisioningBeforeGeneratingOrReplacingCredentials() {
        Account employee = account("employee1");
        jdbc.update("INSERT INTO employee_credentials "
                        + "(employee_id, username, password_hash, enabled, password_changed_at, created_at) "
                        + "VALUES (?, ?, ?, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                employee.employeeId(), employee.username(), passwordEncoder.encode(randomPassword()));

        assertThatThrownBy(bootstrapService::bootstrap)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("reconcile");
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_credentials", Integer.class)).isEqualTo(1);
        assertThat(Files.exists(finalFile())).isFalse();
        assertThat(Files.exists(stagingFile())).isFalse();
    }

    @Test
    void recoversValidStagedFileAndProvisionsMissingCredentials() throws IOException {
        Map<String, String> passwords = randomPasswords();
        writeProtected(stagingFile(), serialize(passwords));

        bootstrapService.bootstrap();

        assertThat(readCredentialFile(finalFile())).isEqualTo(passwords);
        assertThat(Files.exists(stagingFile())).isFalse();
        passwords.forEach((username, password) -> assertThat(passwordEncoder.matches(password,
                jdbc.queryForObject("SELECT password_hash FROM employee_credentials WHERE username = ?",
                        String.class, username))).isTrue());
    }

    @Test
    void promotesStagedFileAfterDatabaseCommitWasAlreadyCompleted() throws IOException {
        Map<String, String> passwords = randomPasswords();
        for (Account account : DemoIdentityAccounts.ACCOUNTS) {
            jdbc.update("INSERT INTO employee_credentials "
                            + "(employee_id, username, password_hash, enabled, password_changed_at, created_at) "
                            + "VALUES (?, ?, ?, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                    account.employeeId(), account.username(), passwordEncoder.encode(passwords.get(account.username())));
        }
        writeProtected(stagingFile(), serialize(passwords));

        bootstrapService.bootstrap();

        assertThat(readCredentialFile(finalFile())).isEqualTo(passwords);
        assertThat(Files.exists(stagingFile())).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_credentials", Integer.class)).isEqualTo(7);
    }

    @Test
    void aStagingFileWithPartialDatabaseProvisioningFailsAndRemainsRecoverable() throws IOException {
        Map<String, String> passwords = randomPasswords();
        writeProtected(stagingFile(), serialize(passwords));
        Account employee = account("employee1");
        jdbc.update("INSERT INTO employee_credentials "
                        + "(employee_id, username, password_hash, enabled, password_changed_at, created_at) "
                        + "VALUES (?, ?, ?, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                employee.employeeId(), employee.username(), passwordEncoder.encode(passwords.get(employee.username())));

        assertThatThrownBy(bootstrapService::bootstrap)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Partial");
        assertThat(Files.exists(stagingFile())).isTrue();
        assertThat(Files.exists(finalFile())).isFalse();
        assertThat(jdbc.queryForObject("SELECT count(*) FROM employee_credentials", Integer.class)).isEqualTo(1);
    }

    private Map<String, String> hashesByUsername() {
        Map<String, String> hashes = new HashMap<>();
        jdbc.query("SELECT username, password_hash FROM employee_credentials", (RowCallbackHandler) rs ->
                hashes.put(rs.getString("username"), rs.getString("password_hash")));
        return hashes;
    }

    private Map<String, String> readCredentialFile(Path path) throws IOException {
        List<String> lines = Files.readAllLines(path, StandardCharsets.UTF_8);
        assertThat(lines).hasSize(9).startsWith(DemoIdentityAccounts.FILE_HEADER, DemoIdentityAccounts.FILE_COLUMNS);
        Map<String, String> credentials = new LinkedHashMap<>();
        for (int index = 2; index < lines.size(); index++) {
            String[] pair = lines.get(index).split("\\t", -1);
            credentials.put(pair[0], pair[1]);
        }
        return credentials;
    }

    private String serialize(Map<String, String> passwords) {
        StringBuilder text = new StringBuilder(DemoIdentityAccounts.FILE_HEADER).append('\n')
                .append(DemoIdentityAccounts.FILE_COLUMNS).append('\n');
        DemoIdentityAccounts.ACCOUNTS.forEach(account -> text.append(account.username()).append('\t')
                .append(passwords.get(account.username())).append('\n'));
        return text.toString();
    }

    private void writeProtected(Path path, String content) throws IOException {
        Files.createDirectories(OUTPUT_DIRECTORY);
        Files.setPosixFilePermissions(OUTPUT_DIRECTORY, PosixFilePermissions.fromString("rwx------"));
        Files.createFile(path, PosixFilePermissions.asFileAttribute(PosixFilePermissions.fromString("rw-------")));
        Files.writeString(path, content, StandardCharsets.UTF_8);
    }

    private Map<String, String> randomPasswords() {
        Map<String, String> passwords = new LinkedHashMap<>();
        DemoIdentityAccounts.ACCOUNTS.forEach(account -> passwords.put(account.username(), randomPassword()));
        return passwords;
    }

    private String randomPassword() {
        byte[] random = new byte[32];
        new SecureRandom().nextBytes(random);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(random);
    }

    private Account account(String username) {
        return DemoIdentityAccounts.ACCOUNTS.stream().filter(account -> account.username().equals(username))
                .findFirst().orElseThrow();
    }

    private Path finalFile() { return OUTPUT_DIRECTORY.resolve(FINAL_FILE_NAME); }
    private Path stagingFile() { return OUTPUT_DIRECTORY.resolve(STAGING_FILE_NAME); }

    private static Path createTemporaryDirectory() {
        try {
            return Files.createTempDirectory("teampulse-credential-bootstrap-");
        } catch (IOException ex) {
            throw new ExceptionInInitializerError(ex);
        }
    }
}
