package com.teampulse.identity.api;

import com.teampulse.identity.domain.EmployeeRole;

import java.util.Set;

public record EmployeePatchRequest(Boolean active, Set<EmployeeRole> roles) {
}
