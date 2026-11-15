package com.teampulse.identity.service;

public class EmployeeSubjectConflictException extends IdentityConflictException {
    public EmployeeSubjectConflictException() { super("Issuer subject is already mapped."); }
}
