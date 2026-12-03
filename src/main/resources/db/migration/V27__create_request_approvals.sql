CREATE TABLE IF NOT EXISTS request_approvals (
    id BIGINT PRIMARY KEY AUTO_INCREMENT,
    request_id BIGINT NOT NULL,
    requested_by BIGINT NOT NULL,
    decided_by BIGINT NULL,

    approval_status ENUM(
        'PENDING',
        'APPROVED',
        'REJECTED'
    ) NOT NULL DEFAULT 'PENDING',

    requested_at TIMESTAMP NOT NULL DEFAULT CURRENT_TIMESTAMP,
    decided_at TIMESTAMP NULL,
    comments TEXT NULL,

    CONSTRAINT fk_approval_request
        FOREIGN KEY (request_id)
        REFERENCES quotation_requests(id),

    CONSTRAINT fk_approval_requested_by
        FOREIGN KEY (requested_by)
        REFERENCES users(id),

    CONSTRAINT fk_approval_decided_by
        FOREIGN KEY (decided_by)
        REFERENCES users(id),

    INDEX idx_approval_request (request_id),
    INDEX idx_approval_status (approval_status)
);