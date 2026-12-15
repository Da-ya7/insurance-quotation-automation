CREATE TABLE chatbot_pdf_access (
    id BIGINT NOT NULL AUTO_INCREMENT,
    quotation_id BIGINT NOT NULL,
    token_hash CHAR(64) NOT NULL,
    expires_at DATETIME NOT NULL,
    created_at DATETIME NOT NULL DEFAULT CURRENT_TIMESTAMP,
    revoked_at DATETIME NULL,

    PRIMARY KEY (id),

    CONSTRAINT uk_chatbot_pdf_access_token_hash
        UNIQUE (token_hash),

    CONSTRAINT fk_chatbot_pdf_access_quotation
        FOREIGN KEY (quotation_id)
        REFERENCES quotations(id),

    INDEX idx_chatbot_pdf_access_quotation
        (quotation_id),

    INDEX idx_chatbot_pdf_access_expiry
        (expires_at)
);
