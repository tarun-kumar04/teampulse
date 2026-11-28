package com.teampulse.identity.bootstrap;

import com.teampulse.identity.bootstrap.DemoIdentityAccounts.Account;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileAlreadyExistsException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFileAttributeView;
import java.nio.file.attribute.PosixFilePermission;
import java.nio.file.attribute.PosixFilePermissions;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Base64;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static java.nio.file.StandardOpenOption.CREATE_NEW;
import static java.nio.file.StandardOpenOption.READ;
import static java.nio.file.StandardOpenOption.WRITE;

@Service
public class DemoCredentialBootstrapService {
    private static final SecureRandom RANDOM = new SecureRandom();
    private static final int PASSWORD_RANDOM_BYTES = 32;
    private static final Set<PosixFilePermission> DIRECTORY_PERMISSIONS = PosixFilePermissions.fromString("rwx------");
    private static final Set<PosixFilePermission> FILE_PERMISSIONS = PosixFilePermissions.fromString("rw-------");
    private static final String MANUAL_RECOVERY = "Credentials already exist without a matching recoverable protected file; restore the original staging/final credential file or manually reconcile Identity credentials before retrying.";

    private final JdbcTemplate jdbc;
    private final PasswordEncoder passwordEncoder;
    private final TransactionTemplate transactionTemplate;
    private final Path outputDirectory;

    public DemoCredentialBootstrapService(JdbcTemplate jdbc, PasswordEncoder passwordEncoder,
                                          PlatformTransactionManager transactionManager,
                                          @Value("${teampulse.identity.credentials-bootstrap.output-directory:./secure-output}")
                                          String outputDirectory) {
        this.jdbc = jdbc;
        this.passwordEncoder = passwordEncoder;
        this.transactionTemplate = new TransactionTemplate(transactionManager);
        this.outputDirectory = Path.of(outputDirectory);
    }

    public void bootstrap() {
        Paths paths = preparePaths();
        Map<String, String> finalCredentials = readIfPresent(paths.finalFile());
        Map<String, String> stagedCredentials = readIfPresent(paths.stagingFile());

        if (finalCredentials != null) {
            if (stagedCredentials != null && !finalCredentials.equals(stagedCredentials)) {
                throw failure("Final and staged credential files disagree; preserve both files and reconcile them manually.");
            }
            requireExistingCredentialsMatch(finalCredentials);
            if (stagedCredentials != null) deleteStagingFile(paths.stagingFile());
            return;
        }

        if (stagedCredentials != null) {
            ensureCredentialsProvisioned(stagedCredentials);
            promoteStagingFile(paths.stagingFile(), paths.finalFile());
            return;
        }

        requireNoExistingCredentials();
        Map<String, String> passwords = generatePasswords();
        Map<String, String> hashes = encodePasswords(passwords);
        writeStagingFile(paths.stagingFile(), passwords);
        provisionCredentials(passwords, hashes);
        promoteStagingFile(paths.stagingFile(), paths.finalFile());
    }

    private void ensureCredentialsProvisioned(Map<String, String> passwords) {
        Map<String, String> hashes = encodePasswords(passwords);
        transactionTemplate.executeWithoutResult(status -> {
            List<CredentialRow> rows = lockAndValidateIdentityRows();
            if (rows.isEmpty()) {
                insertCredentials(passwords, hashes);
                return;
            }
            validateExistingCredentialSet(rows, passwords);
        });
    }

    private void requireExistingCredentialsMatch(Map<String, String> passwords) {
        transactionTemplate.executeWithoutResult(status -> {
            List<CredentialRow> rows = lockAndValidateIdentityRows();
            if (rows.size() != DemoIdentityAccounts.ACCOUNTS.size()) {
                throw failure(MANUAL_RECOVERY);
            }
            validateExistingCredentialSet(rows, passwords);
        });
    }

    private void requireNoExistingCredentials() {
        transactionTemplate.executeWithoutResult(status -> {
            List<CredentialRow> rows = lockAndValidateIdentityRows();
            if (!rows.isEmpty()) throw failure(MANUAL_RECOVERY);
        });
    }

    private void provisionCredentials(Map<String, String> passwords, Map<String, String> hashes) {
        transactionTemplate.executeWithoutResult(status -> {
            List<CredentialRow> rows = lockAndValidateIdentityRows();
            if (!rows.isEmpty()) {
                if (rows.size() == DemoIdentityAccounts.ACCOUNTS.size()) {
                    validateExistingCredentialSet(rows, passwords);
                    return;
                }
                throw failure("Partial demo credential provisioning was detected; restore the staged credential file and manually reconcile the database.");
            }
            insertCredentials(passwords, hashes);
        });
    }

    private List<CredentialRow> lockAndValidateIdentityRows() {
        List<Account> accounts = DemoIdentityAccounts.ACCOUNTS;
        for (Account account : accounts) {
            List<EmployeeRow> employees = jdbc.query(
                    "SELECT issuer_subject, active, lifecycle_generation FROM employees WHERE employee_id = ? FOR UPDATE",
                    (rs, row) -> new EmployeeRow(rs.getString("issuer_subject"), rs.getBoolean("active"),
                            rs.getLong("lifecycle_generation")), account.employeeId());
            if (employees.size() != 1) throw failure("The V3 demo identity migration is missing an expected employee.");
            EmployeeRow employee = employees.getFirst();
            if (!account.issuerSubject().equals(employee.issuerSubject()) || !employee.active()
                    || employee.lifecycleGeneration() < 1) {
                throw failure("An expected demo employee has conflicting or inactive identity data.");
            }
            List<String> roles = jdbc.queryForList(
                    "SELECT role_name FROM employee_roles WHERE employee_id = ? ORDER BY role_name",
                    String.class, account.employeeId());
            if (!roles.equals(List.of(account.role()))) {
                throw failure("An expected demo employee has missing or conflicting role data.");
            }
        }

        String idPlaceholders = String.join(",", accounts.stream().map(account -> "?").toList());
        String usernamePlaceholders = String.join(",", accounts.stream().map(account -> "?").toList());
        List<Object> parameters = new ArrayList<>();
        accounts.forEach(account -> parameters.add(account.employeeId()));
        accounts.forEach(account -> parameters.add(account.username()));
        return jdbc.query("SELECT employee_id, username, password_hash, enabled FROM employee_credentials "
                        + "WHERE employee_id IN (" + idPlaceholders + ") OR lower(trim(username)) IN ("
                        + usernamePlaceholders + ") FOR UPDATE",
                (rs, row) -> new CredentialRow(rs.getObject("employee_id", UUID.class), rs.getString("username"),
                        rs.getString("password_hash"), rs.getBoolean("enabled")), parameters.toArray());
    }

    private void validateExistingCredentialSet(List<CredentialRow> rows, Map<String, String> passwords) {
        if (rows.size() != DemoIdentityAccounts.ACCOUNTS.size()) {
            throw failure("Partial or conflicting demo credential provisioning was detected; " + MANUAL_RECOVERY);
        }
        Map<UUID, CredentialRow> byEmployee = new HashMap<>();
        rows.forEach(row -> byEmployee.put(row.employeeId(), row));
        if (byEmployee.size() != DemoIdentityAccounts.ACCOUNTS.size()) {
            throw failure("Conflicting demo credential ownership was detected; " + MANUAL_RECOVERY);
        }
        for (Account account : DemoIdentityAccounts.ACCOUNTS) {
            CredentialRow row = byEmployee.get(account.employeeId());
            String expectedPassword = passwords.get(account.username());
            if (row == null || !account.username().equals(row.username()) || !row.enabled()
                    || expectedPassword == null || !passwordEncoder.matches(expectedPassword, row.passwordHash())) {
                throw failure("Existing demo credentials do not match the recoverable credential file; " + MANUAL_RECOVERY);
            }
        }
    }

    private void insertCredentials(Map<String, String> passwords, Map<String, String> hashes) {
        for (Account account : DemoIdentityAccounts.ACCOUNTS) {
            if (passwords.get(account.username()) == null || hashes.get(account.username()) == null) {
                throw failure("The protected credential data is incomplete.");
            }
            jdbc.update("INSERT INTO employee_credentials "
                            + "(employee_id, username, password_hash, enabled, password_changed_at, created_at) "
                            + "VALUES (?, ?, ?, TRUE, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP)",
                    account.employeeId(), account.username(), hashes.get(account.username()));
        }
    }

    private Map<String, String> generatePasswords() {
        Map<String, String> passwords = new LinkedHashMap<>();
        Set<String> unique = new HashSet<>();
        for (Account account : DemoIdentityAccounts.ACCOUNTS) {
            String password;
            do {
                byte[] random = new byte[PASSWORD_RANDOM_BYTES];
                RANDOM.nextBytes(random);
                password = Base64.getUrlEncoder().withoutPadding().encodeToString(random);
            } while (!unique.add(password));
            passwords.put(account.username(), password);
        }
        return Map.copyOf(passwords);
    }

    private Map<String, String> encodePasswords(Map<String, String> passwords) {
        Map<String, String> hashes = new LinkedHashMap<>();
        for (Account account : DemoIdentityAccounts.ACCOUNTS) {
            String password = passwords.get(account.username());
            if (password == null || password.length() != 43) throw failure("A generated demo password is invalid.");
            hashes.put(account.username(), passwordEncoder.encode(password));
        }
        return Map.copyOf(hashes);
    }

    private Paths preparePaths() {
        requirePosixSupport(outputDirectory);
        Path directory = outputDirectory.toAbsolutePath().normalize();
        try {
            if (Files.exists(directory, LinkOption.NOFOLLOW_LINKS)) {
                if (Files.isSymbolicLink(directory) || !Files.isDirectory(directory, LinkOption.NOFOLLOW_LINKS)) {
                    throw failure("The credential output directory must be a real directory, not a symbolic link or file.");
                }
                requireCurrentOwner(directory);
                Files.setPosixFilePermissions(directory, DIRECTORY_PERMISSIONS);
            } else {
                Files.createDirectory(directory, PosixFilePermissions.asFileAttribute(DIRECTORY_PERMISSIONS));
                requireCurrentOwner(directory);
            }
            if (!Files.getPosixFilePermissions(directory, LinkOption.NOFOLLOW_LINKS).equals(DIRECTORY_PERMISSIONS)) {
                throw failure("The credential output directory could not be restricted to owner-only access.");
            }
            return new Paths(directory.resolve(DemoIdentityAccounts.FILE_NAME),
                    directory.resolve(DemoIdentityAccounts.STAGING_FILE_NAME));
        } catch (IOException | UnsupportedOperationException ex) {
            throw failure("The filesystem cannot provide the required protected credential directory.");
        }
    }

    private void requirePosixSupport(Path path) {
        if (Files.getFileAttributeView(path.toAbsolutePath().normalize(), PosixFileAttributeView.class,
                LinkOption.NOFOLLOW_LINKS) == null) {
            throw failure("The filesystem does not support POSIX owner-only credential permissions.");
        }
    }

    private void requireCurrentOwner(Path path) throws IOException {
        Path home = Path.of(System.getProperty("user.home")).toAbsolutePath().normalize();
        if (!Files.getOwner(path, LinkOption.NOFOLLOW_LINKS).equals(Files.getOwner(home, LinkOption.NOFOLLOW_LINKS))) {
            throw failure("The credential output path is not owned by the current user.");
        }
    }

    private Map<String, String> readIfPresent(Path path) {
        try {
            if (!Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return null;
            verifyProtectedFile(path);
            byte[] contents;
            try (FileChannel channel = FileChannel.open(path, Set.of(READ, LinkOption.NOFOLLOW_LINKS))) {
                ByteBuffer buffer = ByteBuffer.allocate((int) Math.min(channel.size(), 16_384));
                while (channel.read(buffer) >= 0) {
                    if (!buffer.hasRemaining()) break;
                }
                contents = new byte[buffer.position()];
                buffer.flip();
                buffer.get(contents);
            }
            return parseCredentials(new String(contents, StandardCharsets.UTF_8));
        } catch (IOException | UnsupportedOperationException ex) {
            throw failure("A credential file could not be read safely; preserve it and resolve the filesystem issue manually.");
        }
    }

    private Map<String, String> parseCredentials(String content) {
        String[] lines = content.split("\\R", -1);
        if (lines.length != DemoIdentityAccounts.ACCOUNTS.size() + 3
                || !DemoIdentityAccounts.FILE_HEADER.equals(lines[0])
                || !DemoIdentityAccounts.FILE_COLUMNS.equals(lines[1]) || !lines[lines.length - 1].isEmpty()) {
            throw failure("A staged or final credential file has an invalid format; preserve it and resolve it manually.");
        }
        Map<String, String> credentials = new LinkedHashMap<>();
        for (int index = 0; index < DemoIdentityAccounts.ACCOUNTS.size(); index++) {
            String[] pair = lines[index + 2].split("\\t", -1);
            Account expected = DemoIdentityAccounts.ACCOUNTS.get(index);
            if (pair.length != 2 || !expected.username().equals(pair[0])
                    || !pair[1].matches("[A-Za-z0-9_-]{43}")) {
                throw failure("A staged or final credential file has invalid or incomplete account data; preserve it and resolve it manually.");
            }
            credentials.put(pair[0], pair[1]);
        }
        if (new HashSet<>(credentials.values()).size() != DemoIdentityAccounts.ACCOUNTS.size()) {
            throw failure("A staged or final credential file reuses a password; preserve it and resolve it manually.");
        }
        return Map.copyOf(credentials);
    }

    private void writeStagingFile(Path stagingFile, Map<String, String> passwords) {
        StringBuilder text = new StringBuilder(DemoIdentityAccounts.FILE_HEADER).append('\n')
                .append(DemoIdentityAccounts.FILE_COLUMNS).append('\n');
        DemoIdentityAccounts.ACCOUNTS.forEach(account -> text.append(account.username()).append('\t')
                .append(passwords.get(account.username())).append('\n'));
        try (FileChannel channel = FileChannel.open(stagingFile, Set.of(CREATE_NEW, WRITE, LinkOption.NOFOLLOW_LINKS),
                PosixFilePermissions.asFileAttribute(FILE_PERMISSIONS))) {
            verifyProtectedFile(stagingFile);
            ByteBuffer contents = StandardCharsets.UTF_8.encode(text.toString());
            while (contents.hasRemaining()) channel.write(contents);
            channel.force(true);
        } catch (FileAlreadyExistsException ex) {
            throw failure("A staging credential file already exists; preserve it and rerun to recover or resolve it manually.");
        } catch (IOException | UnsupportedOperationException ex) {
            throw failure("The protected staging credential file could not be created; no credentials were provisioned.");
        }
    }

    private void verifyProtectedFile(Path path) throws IOException {
        if (Files.isSymbolicLink(path) || !Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS)) {
            throw failure("Credential files must be regular files and may not be symbolic links.");
        }
        requireCurrentOwner(path);
        if (!Files.getPosixFilePermissions(path, LinkOption.NOFOLLOW_LINKS).equals(FILE_PERMISSIONS)) {
            throw failure("Credential files must have owner read/write permissions only.");
        }
    }

    private void promoteStagingFile(Path stagingFile, Path finalFile) {
        try {
            if (Files.exists(finalFile, LinkOption.NOFOLLOW_LINKS)) {
                throw failure("The final credential file already exists; it was not overwritten.");
            }
            verifyProtectedFile(stagingFile);
            Files.createLink(finalFile, stagingFile);
            verifyProtectedFile(finalFile);
            Files.delete(stagingFile);
        } catch (IOException | UnsupportedOperationException ex) {
            throw failure("Atomic credential-file promotion is unsupported or failed; the staging file is retained for recovery.");
        }
    }

    private void deleteStagingFile(Path stagingFile) {
        try {
            verifyProtectedFile(stagingFile);
            Files.delete(stagingFile);
        } catch (IOException ex) {
            throw failure("The recovered final credential file is valid, but the redundant staging file could not be removed.");
        }
    }

    private static IllegalStateException failure(String message) {
        return new IllegalStateException(message);
    }

    private record Paths(Path finalFile, Path stagingFile) { }
    private record EmployeeRow(String issuerSubject, boolean active, long lifecycleGeneration) { }
    private record CredentialRow(UUID employeeId, String username, String passwordHash, boolean enabled) { }
}
