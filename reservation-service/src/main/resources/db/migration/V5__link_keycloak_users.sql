ALTER TABLE app_users ADD COLUMN oidc_subject uuid UNIQUE;

UPDATE app_users SET oidc_subject = '11111111-1111-4111-8111-111111111111' WHERE username = 'alice';
UPDATE app_users SET oidc_subject = '22222222-2222-4222-8222-222222222222' WHERE username = 'bob';
UPDATE app_users SET oidc_subject = '33333333-3333-4333-8333-333333333333' WHERE username = 'operator';
