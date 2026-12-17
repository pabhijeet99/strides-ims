// Mirrors backend/src/main/java/com/technoboost/controller/Roles.java (the server is the authority).
export const can = (user, ...roles) => !!user && (user.role === 'ROLE_ADMIN' || roles.includes(user.role))

export const perms = (user) => ({
  records: can(user, 'ROLE_ANALYST', 'ROLE_DATA_STEWARD', 'ROLE_APPROVER'),
  imports: can(user, 'ROLE_ANALYST', 'ROLE_DATA_STEWARD', 'ROLE_APPROVER'),
  upload: can(user, 'ROLE_DATA_STEWARD'),
  steward: can(user, 'ROLE_DATA_STEWARD'),
  approve: can(user, 'ROLE_APPROVER'),
  review: can(user, 'ROLE_ANALYST', 'ROLE_APPROVER'),
  governance: can(user, 'ROLE_DATA_STEWARD', 'ROLE_APPROVER'),
  admin: can(user),
})
