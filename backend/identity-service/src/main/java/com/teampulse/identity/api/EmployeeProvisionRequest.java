package com.teampulse.identity.api;

import com.teampulse.identity.domain.EmployeeRole;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;

import java.util.Set;

public record EmployeeProvisionRequest(
        @NotBlank @Size(max = 255) String issuerSubject,
        @NotEmpty Set<EmployeeRole> roles,
        Boolean active) {
}
