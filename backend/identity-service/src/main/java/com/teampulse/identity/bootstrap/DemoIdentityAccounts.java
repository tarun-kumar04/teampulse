package com.teampulse.identity.bootstrap;

import java.util.List;
import java.util.UUID;

final class DemoIdentityAccounts {
    static final UUID TEAM_ID = UUID.fromString("20000000-0000-4000-8000-000000000001");
    static final String TEAM_NAME = "Engineering Wellness Team";
    static final String FILE_NAME = "teampulse-demo-credentials.txt";
    static final String STAGING_FILE_NAME = "teampulse-demo-credentials.txt.staging";
    static final String FILE_HEADER = "# TeamPulse local demo credentials v1";
    static final String FILE_COLUMNS = "username\tpassword";

    static final List<Account> ACCOUNTS = List.of(
            new Account("10000000-0000-4000-8000-000000000001", "employee1", "EMPLOYEE"),
            new Account("10000000-0000-4000-8000-000000000002", "employee2", "EMPLOYEE"),
            new Account("10000000-0000-4000-8000-000000000003", "employee3", "EMPLOYEE"),
            new Account("10000000-0000-4000-8000-000000000004", "employee4", "EMPLOYEE"),
            new Account("10000000-0000-4000-8000-000000000005", "employee5", "EMPLOYEE"),
            new Account("10000000-0000-4000-8000-000000000006", "manager1", "MANAGER"),
            new Account("10000000-0000-4000-8000-000000000007", "admin1", "ADMIN"));

    private DemoIdentityAccounts() { }

    record Account(UUID employeeId, String username, String role, String issuerSubject) {
        Account(String employeeId, String username, String role) {
            this(UUID.fromString(employeeId), username, role, "urn:teampulse:local-demo:" + username);
        }
    }
}
