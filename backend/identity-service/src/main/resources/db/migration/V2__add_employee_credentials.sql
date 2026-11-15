CREATE TABLE employee_credentials (
                                      employee_id UUID PRIMARY KEY
                                          REFERENCES employees(employee_id) ON DELETE CASCADE,
                                      username VARCHAR(150) NOT NULL UNIQUE,
                                      password_hash VARCHAR(255) NOT NULL,
                                      enabled BOOLEAN NOT NULL DEFAULT TRUE,
                                      password_changed_at TIMESTAMPTZ NOT NULL,
                                      created_at TIMESTAMPTZ NOT NULL
);