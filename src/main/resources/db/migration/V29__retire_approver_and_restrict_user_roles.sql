-- Add active status to existing users.
-- The column has already been added manually, so do not add it again.

-- Retire Vijay's legacy APPROVER account.
UPDATE users
SET is_active = 0,
    role = 'VIEWER'
WHERE id = 2;

-- Restrict roles to ADMIN and VIEWER.
ALTER TABLE users
MODIFY COLUMN role ENUM('ADMIN', 'VIEWER')
NOT NULL DEFAULT 'VIEWER';