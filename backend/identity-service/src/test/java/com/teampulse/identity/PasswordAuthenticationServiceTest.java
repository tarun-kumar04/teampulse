package com.teampulse.identity;

import com.teampulse.identity.domain.Employee;
import com.teampulse.identity.domain.EmployeeCredential;
import com.teampulse.identity.domain.EmployeeRole;
import com.teampulse.identity.repository.EmployeeCredentialRepository;
import com.teampulse.identity.repository.EmployeeRepository;
import com.teampulse.identity.service.InvalidCredentialsException;
import com.teampulse.identity.service.PasswordAuthenticationService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PasswordAuthenticationServiceTest {

    private EmployeeCredentialRepository credentialRepository;
    private EmployeeRepository employeeRepository;
    private PasswordEncoder encoder;
    private PasswordAuthenticationService service;

    @BeforeEach
    void setUp() {
        credentialRepository = mock(EmployeeCredentialRepository.class);
        employeeRepository = mock(EmployeeRepository.class);
        encoder = new BCryptPasswordEncoder();
        service = new PasswordAuthenticationService(credentialRepository, employeeRepository, encoder);
    }

    @Test
    void successfulLogin() {
        UUID employeeId = UUID.randomUUID();
        EmployeeCredential credential = credential(employeeId, " Test.User ", "secret", true);
        Employee employee = employee(employeeId, true);
        when(credentialRepository.findByNormalizedUsername("test.user")).thenReturn(List.of(credential));
        when(employeeRepository.findById(employeeId)).thenReturn(Optional.of(employee));

        assertThat(service.authenticate(" TEST.USER ", "secret")).isEqualTo(employeeId);
    }

    @Test
    void incorrectPassword() {
        UUID employeeId = UUID.randomUUID();
        EmployeeCredential credential = credential(employeeId, "test.user", "secret", true);
        when(credentialRepository.findByNormalizedUsername("test.user")).thenReturn(List.of(credential));

        assertThatThrownBy(() -> service.authenticate("test.user", "wrong"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void unknownUsername() {
        when(credentialRepository.findByNormalizedUsername("missing")).thenReturn(List.of());

        assertThatThrownBy(() -> service.authenticate(" MISSING ", "secret"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void disabledCredential() {
        UUID employeeId = UUID.randomUUID();
        EmployeeCredential credential = credential(employeeId, "test.user", "secret", false);
        when(credentialRepository.findByNormalizedUsername("test.user")).thenReturn(List.of(credential));

        assertThatThrownBy(() -> service.authenticate("test.user", "secret"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void inactiveEmployee() {
        UUID employeeId = UUID.randomUUID();
        EmployeeCredential credential = credential(employeeId, "test.user", "secret", true);
        Employee employee = employee(employeeId, false);
        when(credentialRepository.findByNormalizedUsername("test.user")).thenReturn(List.of(credential));
        when(employeeRepository.findById(employeeId)).thenReturn(Optional.of(employee));

        assertThatThrownBy(() -> service.authenticate("test.user", "secret"))
                .isInstanceOf(InvalidCredentialsException.class);
    }

    @Test
    void bcryptPasswordVerification() {
        String hash = encoder.encode("secret");

        assertThat(encoder.matches("secret", hash)).isTrue();
        assertThat(encoder.matches("wrong", hash)).isFalse();
    }

    private EmployeeCredential credential(UUID employeeId, String username, String password, boolean enabled) {
        return new EmployeeCredential(employeeId, username, encoder.encode(password), enabled, Instant.parse("2026-11-26T00:00:00Z"));
    }

    private Employee employee(UUID employeeId, boolean active) {
        return new Employee(employeeId, "subject-" + employeeId, active,
                Set.of(EmployeeRole.EMPLOYEE), Instant.parse("2026-11-26T00:00:00Z"));
    }
}
