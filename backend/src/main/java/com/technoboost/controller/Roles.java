package com.technoboost.controller;

/** SpEL expressions for @PreAuthorize, matching the role matrix in FUNCTIONAL_REQUIREMENTS.md. */
public final class Roles {
    public static final String ANY = "isAuthenticated()";
    public static final String ANALYTICS = "hasAnyRole('EXECUTIVE','ANALYST','DATA_STEWARD','APPROVER','ADMIN','USER')";
    public static final String RECORDS = "hasAnyRole('ANALYST','DATA_STEWARD','APPROVER','ADMIN')";
    public static final String STEWARD = "hasAnyRole('DATA_STEWARD','ADMIN')";
    public static final String IMPORT_READ = "hasAnyRole('ANALYST','DATA_STEWARD','APPROVER','ADMIN')";
    public static final String APPROVER = "hasAnyRole('APPROVER','ADMIN')";
    public static final String REVIEWER = "hasAnyRole('ANALYST','APPROVER','ADMIN')";
    public static final String GOVERNANCE = "hasAnyRole('DATA_STEWARD','APPROVER','ADMIN')";
    public static final String ADMIN = "hasRole('ADMIN')";

    private Roles() {
    }
}
