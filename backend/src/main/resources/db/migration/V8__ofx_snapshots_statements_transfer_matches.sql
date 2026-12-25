ALTER TABLE import_batch ALTER COLUMN profile_id DROP NOT NULL;
ALTER TABLE import_batch ADD COLUMN import_format VARCHAR(8) NOT NULL DEFAULT 'CSV';
ALTER TABLE import_batch ADD COLUMN snapshot_balance NUMERIC(19,4);
ALTER TABLE import_batch ADD COLUMN snapshot_observed_at TIMESTAMPTZ;
ALTER TABLE import_batch ADD CONSTRAINT ck_import_batch_format CHECK (import_format IN ('CSV', 'OFX'));
ALTER TABLE import_batch ADD CONSTRAINT ck_import_batch_snapshot_pair CHECK
    ((snapshot_balance IS NULL AND snapshot_observed_at IS NULL) OR
     (snapshot_balance IS NOT NULL AND snapshot_observed_at IS NOT NULL));

CREATE TABLE financial_snapshot (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    account_id UUID NOT NULL,
    observed_at TIMESTAMPTZ NOT NULL,
    reported_balance NUMERIC(19,4) NOT NULL,
    source VARCHAR(16) NOT NULL,
    import_batch_id UUID,
    created_by UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_financial_snapshot_household_id UNIQUE (household_id, id),
    CONSTRAINT fk_financial_snapshot_account FOREIGN KEY (household_id, account_id)
        REFERENCES financial_account(household_id, id),
    CONSTRAINT fk_financial_snapshot_batch FOREIGN KEY (household_id, import_batch_id)
        REFERENCES import_batch(household_id, id),
    CONSTRAINT fk_financial_snapshot_actor FOREIGN KEY (household_id, created_by)
        REFERENCES household_member(household_id, user_id),
    CONSTRAINT ck_financial_snapshot_source CHECK (source IN ('MANUAL', 'OFX')),
    CONSTRAINT ck_financial_snapshot_provenance CHECK
        ((source = 'MANUAL' AND import_batch_id IS NULL AND created_by IS NOT NULL) OR
         (source = 'OFX' AND import_batch_id IS NOT NULL))
);
CREATE INDEX ix_financial_snapshot_history ON financial_snapshot(household_id, account_id, observed_at DESC);
CREATE UNIQUE INDEX uq_financial_snapshot_import_idempotency
    ON financial_snapshot(household_id, account_id, observed_at, source, reported_balance);

ALTER TABLE import_record ADD CONSTRAINT uq_import_record_household_id UNIQUE (household_id, id);

CREATE TABLE financial_reconciliation_item (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL,
    snapshot_id UUID NOT NULL,
    import_record_id UUID NOT NULL,
    transaction_id UUID NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'MATCHED',
    matched_by UUID,
    matched_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_reconciliation_snapshot FOREIGN KEY (household_id, snapshot_id)
        REFERENCES financial_snapshot(household_id, id),
    CONSTRAINT fk_reconciliation_record FOREIGN KEY (household_id, import_record_id)
        REFERENCES import_record(household_id, id),
    CONSTRAINT fk_reconciliation_transaction FOREIGN KEY (household_id, transaction_id)
        REFERENCES financial_transaction(household_id, id),
    CONSTRAINT fk_reconciliation_actor FOREIGN KEY (household_id, matched_by)
        REFERENCES household_member(household_id, user_id),
    CONSTRAINT uq_reconciliation_snapshot_record UNIQUE (snapshot_id, import_record_id),
    CONSTRAINT uq_reconciliation_snapshot_transaction UNIQUE (snapshot_id, transaction_id),
    CONSTRAINT ck_reconciliation_item_status CHECK (status IN ('MATCHED', 'IGNORED'))
);
CREATE INDEX ix_reconciliation_item_snapshot ON financial_reconciliation_item(household_id, snapshot_id, status);

CREATE TABLE credit_card_statement (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    account_id UUID NOT NULL,
    period_start DATE NOT NULL,
    period_end DATE NOT NULL,
    closing_date DATE NOT NULL,
    due_date DATE NOT NULL,
    statement_balance NUMERIC(19,4) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'CLOSED',
    created_by UUID NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_credit_card_statement_household_id UNIQUE (household_id, id),
    CONSTRAINT fk_credit_card_statement_account FOREIGN KEY (household_id, account_id)
        REFERENCES financial_account(household_id, id),
    CONSTRAINT fk_credit_card_statement_actor FOREIGN KEY (household_id, created_by)
        REFERENCES household_member(household_id, user_id),
    CONSTRAINT uq_credit_card_statement_period UNIQUE (household_id, account_id, period_start, period_end),
    CONSTRAINT ck_credit_card_statement_dates CHECK
        (period_start <= period_end AND period_end = closing_date AND due_date > closing_date),
    CONSTRAINT ck_credit_card_statement_balance CHECK (statement_balance >= 0),
    CONSTRAINT ck_credit_card_statement_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_credit_card_statement_status CHECK (status IN ('CLOSED', 'PARTIALLY_PAID', 'PAID'))
);
CREATE INDEX ix_credit_card_statement_history ON credit_card_statement(household_id, account_id, closing_date DESC);

CREATE TABLE credit_card_statement_purchase (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL,
    statement_id UUID NOT NULL,
    transaction_id UUID NOT NULL,
    linked_by UUID NOT NULL,
    linked_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_statement_purchase_statement FOREIGN KEY (household_id, statement_id)
        REFERENCES credit_card_statement(household_id, id),
    CONSTRAINT fk_statement_purchase_transaction FOREIGN KEY (household_id, transaction_id)
        REFERENCES financial_transaction(household_id, id),
    CONSTRAINT fk_statement_purchase_actor FOREIGN KEY (household_id, linked_by)
        REFERENCES household_member(household_id, user_id),
    CONSTRAINT uq_statement_purchase_transaction UNIQUE (household_id, transaction_id)
);
CREATE INDEX ix_statement_purchase_statement ON credit_card_statement_purchase(household_id, statement_id);

CREATE TABLE credit_card_statement_payment (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL,
    statement_id UUID NOT NULL,
    transaction_id UUID NOT NULL,
    amount NUMERIC(19,4) NOT NULL,
    recorded_by UUID NOT NULL,
    recorded_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_statement_payment_statement FOREIGN KEY (household_id, statement_id)
        REFERENCES credit_card_statement(household_id, id),
    CONSTRAINT fk_statement_payment_transaction FOREIGN KEY (household_id, transaction_id)
        REFERENCES financial_transaction(household_id, id),
    CONSTRAINT fk_statement_payment_actor FOREIGN KEY (household_id, recorded_by)
        REFERENCES household_member(household_id, user_id),
    CONSTRAINT uq_statement_payment_transaction UNIQUE (household_id, transaction_id),
    CONSTRAINT ck_statement_payment_amount CHECK (amount > 0)
);
CREATE INDEX ix_statement_payment_statement ON credit_card_statement_payment(household_id, statement_id, recorded_at);

CREATE TABLE financial_transfer_match (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    outgoing_transaction_id UUID NOT NULL,
    incoming_transaction_id UUID NOT NULL,
    transfer_transaction_id UUID,
    confidence NUMERIC(5,4) NOT NULL,
    status VARCHAR(16) NOT NULL DEFAULT 'SUGGESTED',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    confirmed_at TIMESTAMPTZ,
    confirmed_by UUID,
    CONSTRAINT uq_financial_transfer_match_household_id UNIQUE (household_id, id),
    CONSTRAINT fk_transfer_match_outgoing FOREIGN KEY (household_id, outgoing_transaction_id)
        REFERENCES financial_transaction(household_id, id),
    CONSTRAINT fk_transfer_match_incoming FOREIGN KEY (household_id, incoming_transaction_id)
        REFERENCES financial_transaction(household_id, id),
    CONSTRAINT fk_transfer_match_transfer FOREIGN KEY (household_id, transfer_transaction_id)
        REFERENCES financial_transaction(household_id, id),
    CONSTRAINT fk_transfer_match_actor FOREIGN KEY (household_id, confirmed_by)
        REFERENCES household_member(household_id, user_id),
    CONSTRAINT uq_financial_transfer_match_pair UNIQUE (household_id, outgoing_transaction_id, incoming_transaction_id),
    CONSTRAINT ck_financial_transfer_match_confidence CHECK (confidence >= 0 AND confidence <= 1),
    CONSTRAINT ck_financial_transfer_match_status CHECK (status IN ('SUGGESTED', 'CONFIRMED', 'REJECTED')),
    CONSTRAINT ck_financial_transfer_match_confirmation CHECK
        ((status = 'CONFIRMED' AND transfer_transaction_id IS NOT NULL AND confirmed_by IS NOT NULL AND confirmed_at IS NOT NULL) OR
         (status <> 'CONFIRMED' AND transfer_transaction_id IS NULL))
);
CREATE UNIQUE INDEX uq_transfer_match_outgoing_confirmed
    ON financial_transfer_match(household_id, outgoing_transaction_id) WHERE status = 'CONFIRMED';
CREATE UNIQUE INDEX uq_transfer_match_incoming_confirmed
    ON financial_transfer_match(household_id, incoming_transaction_id) WHERE status = 'CONFIRMED';
CREATE INDEX ix_transfer_match_suggestions ON financial_transfer_match(household_id, status, confidence DESC);

ALTER TABLE transaction_change_audit
    DROP CONSTRAINT ck_transaction_audit_field;
ALTER TABLE transaction_change_audit
    ADD CONSTRAINT ck_transaction_audit_field
        CHECK (field_name IN ('category_id', 'merchant_id', 'amount', 'status'));
