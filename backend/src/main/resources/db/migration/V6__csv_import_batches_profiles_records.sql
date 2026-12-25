CREATE TABLE import_profile (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    account_id UUID,
    name VARCHAR(120) NOT NULL,
    delimiter VARCHAR(1) NOT NULL,
    decimal_separator VARCHAR(1) NOT NULL,
    grouping_separator VARCHAR(1),
    date_format VARCHAR(64) NOT NULL,
    sign_convention VARCHAR(32) NOT NULL,
    column_mapping JSONB NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_import_profile_household_id UNIQUE (household_id, id),
    CONSTRAINT fk_import_profile_account FOREIGN KEY (household_id, account_id) REFERENCES financial_account(household_id, id),
    CONSTRAINT uq_import_profile_name UNIQUE (household_id, name),
    CONSTRAINT ck_import_profile_sign CHECK (sign_convention IN ('NEGATIVE_IS_DEBIT', 'POSITIVE_IS_DEBIT', 'DEBIT_CREDIT_COLUMNS')),
    CONSTRAINT ck_import_profile_separators CHECK (delimiter <> decimal_separator AND (grouping_separator IS NULL OR (grouping_separator <> delimiter AND grouping_separator <> decimal_separator)))
);
CREATE INDEX ix_import_profile_household ON import_profile(household_id, name);

CREATE TABLE import_batch (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    account_id UUID NOT NULL,
    profile_id UUID NOT NULL,
    uploaded_by UUID NOT NULL,
    file_name VARCHAR(255) NOT NULL,
    file_sha256 CHAR(64) NOT NULL,
    parser_version VARCHAR(32) NOT NULL,
    status VARCHAR(24) NOT NULL,
    total_rows INTEGER NOT NULL DEFAULT 0,
    imported_rows INTEGER NOT NULL DEFAULT 0,
    duplicate_rows INTEGER NOT NULL DEFAULT 0,
    invalid_rows INTEGER NOT NULL DEFAULT 0,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    confirmed_at TIMESTAMPTZ,
    CONSTRAINT uq_import_batch_household_id UNIQUE (household_id, id),
    CONSTRAINT fk_import_batch_account FOREIGN KEY (household_id, account_id) REFERENCES financial_account(household_id, id),
    CONSTRAINT fk_import_batch_profile FOREIGN KEY (household_id, profile_id) REFERENCES import_profile(household_id, id),
    CONSTRAINT fk_import_batch_user FOREIGN KEY (household_id, uploaded_by) REFERENCES household_member(household_id, user_id),
    CONSTRAINT ck_import_batch_status CHECK (status IN ('PREVIEWED', 'CONFIRMED', 'PARTIAL', 'CANCELLED', 'FAILED')),
    CONSTRAINT ck_import_batch_counts CHECK (total_rows >= 0 AND imported_rows >= 0 AND duplicate_rows >= 0 AND invalid_rows >= 0)
);
CREATE INDEX ix_import_batch_household_created ON import_batch(household_id, created_at DESC);
CREATE INDEX ix_import_batch_replay ON import_batch(household_id, account_id, file_sha256, status);

CREATE TABLE import_record (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    batch_id UUID NOT NULL,
    row_number INTEGER NOT NULL,
    raw_record TEXT NOT NULL,
    raw_fields JSONB NOT NULL,
    interpreted_fields JSONB NOT NULL DEFAULT '{}'::jsonb,
    row_fingerprint CHAR(64),
    record_status VARCHAR(32) NOT NULL,
    transaction_date DATE,
    processed_date DATE,
    description_original TEXT,
    amount NUMERIC(19,4),
    currency VARCHAR(3),
    transaction_type VARCHAR(32),
    external_id VARCHAR(255),
    duplicate_candidate_transaction_id UUID,
    financial_transaction_id UUID,
    error_code VARCHAR(64),
    error_message VARCHAR(500),
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_import_record_batch FOREIGN KEY (household_id, batch_id) REFERENCES import_batch(household_id, id),
    CONSTRAINT fk_import_record_candidate FOREIGN KEY (household_id, duplicate_candidate_transaction_id) REFERENCES financial_transaction(household_id, id),
    CONSTRAINT fk_import_record_transaction FOREIGN KEY (household_id, financial_transaction_id) REFERENCES financial_transaction(household_id, id),
    CONSTRAINT uq_import_record_batch_row UNIQUE (batch_id, row_number),
    CONSTRAINT ck_import_record_status CHECK (record_status IN ('READY', 'POSSIBLE_DUPLICATE', 'DUPLICATE', 'INVALID', 'IMPORTED')),
    CONSTRAINT ck_import_record_row CHECK (row_number > 0)
);
CREATE INDEX ix_import_record_batch_row ON import_record(household_id, batch_id, row_number);
CREATE INDEX ix_import_record_fingerprint ON import_record(household_id, row_fingerprint) WHERE row_fingerprint IS NOT NULL;
