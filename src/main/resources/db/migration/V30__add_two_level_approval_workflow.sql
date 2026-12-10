
ALTER TABLE request_approvals
ADD COLUMN assigned_admin BIGINT NULL,
ADD COLUMN admin_recommendation ENUM('APPROVED', 'REJECTED') NULL,
ADD COLUMN admin_recommendation_comments TEXT NULL,
ADD COLUMN admin_recommended_at TIMESTAMP NULL;

ALTER TABLE request_approvals
ADD CONSTRAINT fk_approval_assigned_admin
FOREIGN KEY (assigned_admin)
REFERENCES users(id);

CREATE INDEX idx_approval_assigned_admin_status
ON request_approvals (assigned_admin, approval_status);
