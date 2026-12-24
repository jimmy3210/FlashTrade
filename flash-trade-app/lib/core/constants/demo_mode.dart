// Demo mode removed.
// Previous demo constants (kDemoMode / kDemoUsername / kDemoPassword) were removed to avoid
// retaining any front-end fake data switches. Local testing should use the seeded
// admin account is inserted by Flyway; the local password is environment-specific and must not be embedded.
//
// If mock broker behavior is needed for local testing, use the back-end mock broker
// APIs. Do not reintroduce front-end demo-mode flags that embed fake data.
