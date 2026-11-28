-- Deterministic local/demo identity data only; credentials are provisioned separately.
DO $$
DECLARE
    seed_employee_count INTEGER;
    seed_membership_count INTEGER;
    seed_team_exists BOOLEAN;
    seed_data_exists BOOLEAN;
BEGIN
    IF EXISTS (
        SELECT 1 FROM teams
        WHERE lower(trim(display_name)) = lower('Engineering Wellness Team')
          AND team_id <> '20000000-0000-4000-8000-000000000001'::UUID
    ) THEN
        RAISE EXCEPTION 'Demo identity seed conflict: team display name is already assigned to another team';
    END IF;

    SELECT
        EXISTS (
            SELECT 1 FROM employees
            WHERE employee_id IN (
                '10000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000002',
                '10000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000004',
                '10000000-0000-4000-8000-000000000005', '10000000-0000-4000-8000-000000000006',
                '10000000-0000-4000-8000-000000000007'
            ) OR issuer_subject IN (
                'urn:teampulse:local-demo:employee1', 'urn:teampulse:local-demo:employee2',
                'urn:teampulse:local-demo:employee3', 'urn:teampulse:local-demo:employee4',
                'urn:teampulse:local-demo:employee5', 'urn:teampulse:local-demo:manager1',
                'urn:teampulse:local-demo:admin1'
            )
        ) OR EXISTS (
            SELECT 1 FROM teams
            WHERE team_id = '20000000-0000-4000-8000-000000000001'::UUID
        ) OR EXISTS (
            SELECT 1 FROM team_memberships
            WHERE team_id = '20000000-0000-4000-8000-000000000001'::UUID
               OR employee_id IN (
                    '10000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000002',
                    '10000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000004',
                    '10000000-0000-4000-8000-000000000005', '10000000-0000-4000-8000-000000000006',
                    '10000000-0000-4000-8000-000000000007'
               )
        ) OR EXISTS (
            SELECT 1 FROM teams
            WHERE lower(trim(display_name)) = lower('Engineering Wellness Team')
        )
    INTO seed_data_exists;

    IF seed_data_exists THEN
        SELECT count(*) INTO seed_employee_count
        FROM employees
        WHERE employee_id IN (
            '10000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000002',
            '10000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000004',
            '10000000-0000-4000-8000-000000000005', '10000000-0000-4000-8000-000000000006',
            '10000000-0000-4000-8000-000000000007'
        );
        SELECT EXISTS (
            SELECT 1 FROM teams WHERE team_id = '20000000-0000-4000-8000-000000000001'::UUID
        ) INTO seed_team_exists;

        IF seed_employee_count <> 7 OR NOT seed_team_exists THEN
            RAISE EXCEPTION 'Demo identity seed conflict: existing records are partial; resolve them manually before migration';
        END IF;

        IF EXISTS (
            SELECT 1
            FROM (VALUES
                ('10000000-0000-4000-8000-000000000001'::UUID, 'employee1', 'EMPLOYEE'),
                ('10000000-0000-4000-8000-000000000002'::UUID, 'employee2', 'EMPLOYEE'),
                ('10000000-0000-4000-8000-000000000003'::UUID, 'employee3', 'EMPLOYEE'),
                ('10000000-0000-4000-8000-000000000004'::UUID, 'employee4', 'EMPLOYEE'),
                ('10000000-0000-4000-8000-000000000005'::UUID, 'employee5', 'EMPLOYEE'),
                ('10000000-0000-4000-8000-000000000006'::UUID, 'manager1', 'MANAGER'),
                ('10000000-0000-4000-8000-000000000007'::UUID, 'admin1', 'ADMIN')
            ) AS expected(employee_id, username, role_name)
            LEFT JOIN employees e ON e.employee_id = expected.employee_id
            WHERE e.employee_id IS NULL
               OR e.issuer_subject <> 'urn:teampulse:local-demo:' || expected.username
               OR NOT e.active
               OR e.lifecycle_generation <= 0
               OR (SELECT count(*) FROM employee_roles r WHERE r.employee_id = expected.employee_id) <> 1
               OR NOT EXISTS (
                    SELECT 1 FROM employee_roles r
                    WHERE r.employee_id = expected.employee_id AND r.role_name = expected.role_name
               )
        ) THEN
            RAISE EXCEPTION 'Demo identity seed conflict: existing employee or role data is inconsistent';
        END IF;

        IF EXISTS (
            SELECT 1 FROM employees
            WHERE issuer_subject IN (
                'urn:teampulse:local-demo:employee1', 'urn:teampulse:local-demo:employee2',
                'urn:teampulse:local-demo:employee3', 'urn:teampulse:local-demo:employee4',
                'urn:teampulse:local-demo:employee5', 'urn:teampulse:local-demo:manager1',
                'urn:teampulse:local-demo:admin1'
            )
              AND employee_id NOT IN (
                '10000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000002',
                '10000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000004',
                '10000000-0000-4000-8000-000000000005', '10000000-0000-4000-8000-000000000006',
                '10000000-0000-4000-8000-000000000007'
              )
        ) THEN
            RAISE EXCEPTION 'Demo identity seed conflict: synthetic issuer subject is assigned to another employee';
        END IF;

        IF NOT EXISTS (
            SELECT 1 FROM teams
            WHERE team_id = '20000000-0000-4000-8000-000000000001'::UUID
              AND display_name = 'Engineering Wellness Team' AND active
        ) THEN
            RAISE EXCEPTION 'Demo identity seed conflict: deterministic team data is inconsistent';
        END IF;

        SELECT count(*) INTO seed_membership_count
        FROM team_memberships
        WHERE employee_id IN (
            '10000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000002',
            '10000000-0000-4000-8000-000000000003', '10000000-0000-4000-8000-000000000004',
            '10000000-0000-4000-8000-000000000005', '10000000-0000-4000-8000-000000000006',
            '10000000-0000-4000-8000-000000000007'
        );
        IF seed_membership_count <> 6 OR EXISTS (
            SELECT 1
            FROM (VALUES
                ('10000000-0000-4000-8000-000000000001'::UUID),
                ('10000000-0000-4000-8000-000000000002'::UUID),
                ('10000000-0000-4000-8000-000000000003'::UUID),
                ('10000000-0000-4000-8000-000000000004'::UUID),
                ('10000000-0000-4000-8000-000000000005'::UUID),
                ('10000000-0000-4000-8000-000000000006'::UUID)
            ) AS expected(employee_id)
            WHERE NOT EXISTS (
                SELECT 1 FROM team_memberships tm
                WHERE tm.employee_id = expected.employee_id
                  AND tm.team_id = '20000000-0000-4000-8000-000000000001'::UUID
                  AND tm.active AND tm.membership_version > 0
            )
        ) THEN
            RAISE EXCEPTION 'Demo identity seed conflict: existing team memberships are partial or inconsistent';
        END IF;

        RETURN;
    END IF;

    INSERT INTO employees (employee_id, issuer_subject, active, lifecycle_generation, created_at, updated_at)
    VALUES
        ('10000000-0000-4000-8000-000000000001', 'urn:teampulse:local-demo:employee1', TRUE, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000002', 'urn:teampulse:local-demo:employee2', TRUE, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000003', 'urn:teampulse:local-demo:employee3', TRUE, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000004', 'urn:teampulse:local-demo:employee4', TRUE, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000005', 'urn:teampulse:local-demo:employee5', TRUE, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000006', 'urn:teampulse:local-demo:manager1', TRUE, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000007', 'urn:teampulse:local-demo:admin1', TRUE, 1, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

    INSERT INTO employee_roles (employee_id, role_name)
    VALUES
        ('10000000-0000-4000-8000-000000000001', 'EMPLOYEE'),
        ('10000000-0000-4000-8000-000000000002', 'EMPLOYEE'),
        ('10000000-0000-4000-8000-000000000003', 'EMPLOYEE'),
        ('10000000-0000-4000-8000-000000000004', 'EMPLOYEE'),
        ('10000000-0000-4000-8000-000000000005', 'EMPLOYEE'),
        ('10000000-0000-4000-8000-000000000006', 'MANAGER'),
        ('10000000-0000-4000-8000-000000000007', 'ADMIN');

    INSERT INTO teams (team_id, display_name, active, created_at, updated_at)
    VALUES ('20000000-0000-4000-8000-000000000001', 'Engineering Wellness Team', TRUE,
            CURRENT_TIMESTAMP, CURRENT_TIMESTAMP);

    INSERT INTO team_memberships (employee_id, team_id, membership_version, active, changed_at)
    VALUES
        ('10000000-0000-4000-8000-000000000001', '20000000-0000-4000-8000-000000000001', 1, TRUE, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000002', '20000000-0000-4000-8000-000000000001', 1, TRUE, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000003', '20000000-0000-4000-8000-000000000001', 1, TRUE, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000004', '20000000-0000-4000-8000-000000000001', 1, TRUE, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000005', '20000000-0000-4000-8000-000000000001', 1, TRUE, CURRENT_TIMESTAMP),
        ('10000000-0000-4000-8000-000000000006', '20000000-0000-4000-8000-000000000001', 1, TRUE, CURRENT_TIMESTAMP);
END $$;
