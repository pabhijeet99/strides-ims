package com.technoboost.enums;

/**
 * Application roles. ROLE_USER and ROLE_ADMIN come from the starter pack;
 * the others support the market-intelligence maker-checker process.
 */
public enum Role {
    ROLE_USER,          // Viewer: dashboards and reports within data scope
    ROLE_EXECUTIVE,     // Leadership: read everything in scope, AI assistant
    ROLE_ANALYST,       // Market intelligence analyst: explore, export, review AI insights
    ROLE_DATA_STEWARD,  // Maker: uploads data, proposes master data changes
    ROLE_APPROVER,      // Checker: approves imports and master data changes
    ROLE_ADMIN          // Administration
}
