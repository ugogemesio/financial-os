CREATE TABLE financial_account (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    account_type VARCHAR(32) NOT NULL,
    institution_name VARCHAR(160),
    institution_code VARCHAR(100),
    custom_name VARCHAR(120) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    opening_balance NUMERIC(19,4) NOT NULL DEFAULT 0,
    opened_on DATE,
    status VARCHAR(24) NOT NULL DEFAULT 'ACTIVE',
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_financial_account_household_id UNIQUE (household_id, id),
    CONSTRAINT ck_financial_account_type CHECK (account_type IN ('CURRENT', 'SAVINGS', 'PAYMENT', 'CASH', 'CREDIT_CARD', 'INVESTMENT')),
    CONSTRAINT ck_financial_account_status CHECK (status IN ('ACTIVE', 'INACTIVE', 'CLOSED')),
    CONSTRAINT ck_financial_account_currency CHECK (currency ~ '^[A-Z]{3}$')
);
CREATE INDEX ix_financial_account_household_status ON financial_account(household_id, status);

CREATE TABLE transaction_category (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    name VARCHAR(100) NOT NULL,
    normalized_name VARCHAR(120) NOT NULL,
    kind VARCHAR(16) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_transaction_category_household_id UNIQUE (household_id, id),
    CONSTRAINT uq_transaction_category_name UNIQUE (household_id, normalized_name),
    CONSTRAINT ck_transaction_category_kind CHECK (kind IN ('INCOME', 'EXPENSE'))
);

CREATE TABLE merchant (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    name VARCHAR(160) NOT NULL,
    normalized_name VARCHAR(180) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_merchant_household_id UNIQUE (household_id, id),
    CONSTRAINT uq_merchant_name UNIQUE (household_id, normalized_name)
);

CREATE TABLE financial_transaction (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    account_id UUID NOT NULL,
    transaction_date DATE NOT NULL,
    processed_date DATE,
    description_original TEXT NOT NULL,
    description_normalized VARCHAR(500),
    merchant_id UUID,
    amount NUMERIC(19,4) NOT NULL,
    currency VARCHAR(3) NOT NULL,
    transaction_type VARCHAR(32) NOT NULL,
    status VARCHAR(24) NOT NULL DEFAULT 'POSTED',
    category_id UUID,
    source VARCHAR(24) NOT NULL,
    external_id VARCHAR(255),
    external_id_namespace VARCHAR(120),
    reversal_of_transaction_id UUID,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT uq_financial_transaction_household_id UNIQUE (household_id, id),
    CONSTRAINT fk_transaction_account_household FOREIGN KEY (household_id, account_id) REFERENCES financial_account(household_id, id),
    CONSTRAINT fk_transaction_category_household FOREIGN KEY (household_id, category_id) REFERENCES transaction_category(household_id, id),
    CONSTRAINT fk_transaction_merchant_household FOREIGN KEY (household_id, merchant_id) REFERENCES merchant(household_id, id),
    CONSTRAINT fk_transaction_reversal_household FOREIGN KEY (household_id, reversal_of_transaction_id) REFERENCES financial_transaction(household_id, id),
    CONSTRAINT ck_financial_transaction_amount CHECK (amount > 0),
    CONSTRAINT ck_financial_transaction_currency CHECK (currency ~ '^[A-Z]{3}$'),
    CONSTRAINT ck_financial_transaction_type CHECK (transaction_type IN ('INCOME', 'EXPENSE', 'INTERNAL_TRANSFER', 'CARD_PURCHASE', 'CARD_BILL_PAYMENT', 'REVERSAL', 'REFUND', 'CASH_WITHDRAWAL', 'CASH_DEPOSIT', 'FEE')),
    CONSTRAINT ck_financial_transaction_status CHECK (status IN ('PENDING', 'POSTED', 'NEEDS_REVIEW', 'VOIDED')),
    CONSTRAINT ck_financial_transaction_source CHECK (source IN ('OFX', 'CSV', 'MANUAL')),
    CONSTRAINT ck_transaction_external_namespace CHECK (external_id IS NULL OR external_id_namespace IS NOT NULL)
);
CREATE INDEX ix_financial_transaction_household_date ON financial_transaction(household_id, transaction_date DESC);
CREATE INDEX ix_financial_transaction_account_date ON financial_transaction(household_id, account_id, transaction_date DESC);
CREATE INDEX ix_financial_transaction_category_date ON financial_transaction(household_id, category_id, transaction_date DESC);
CREATE UNIQUE INDEX uq_financial_transaction_external_id
    ON financial_transaction(household_id, account_id, external_id_namespace, external_id)
    WHERE external_id IS NOT NULL;

CREATE TABLE transaction_posting (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    transaction_id UUID NOT NULL,
    account_id UUID NOT NULL,
    balance_delta NUMERIC(19,4) NOT NULL,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_posting_transaction_household FOREIGN KEY (household_id, transaction_id) REFERENCES financial_transaction(household_id, id),
    CONSTRAINT fk_posting_account_household FOREIGN KEY (household_id, account_id) REFERENCES financial_account(household_id, id),
    CONSTRAINT uq_posting_transaction_account UNIQUE (transaction_id, account_id),
    CONSTRAINT ck_transaction_posting_nonzero CHECK (balance_delta <> 0)
);
CREATE INDEX ix_transaction_posting_account ON transaction_posting(household_id, account_id, transaction_id);

CREATE TABLE transaction_change_audit (
    id UUID PRIMARY KEY,
    household_id UUID NOT NULL REFERENCES household(id),
    transaction_id UUID NOT NULL,
    actor_user_id UUID NOT NULL,
    field_name VARCHAR(40) NOT NULL,
    previous_value VARCHAR(100),
    new_value VARCHAR(100),
    changed_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT fk_transaction_audit_transaction FOREIGN KEY (household_id, transaction_id) REFERENCES financial_transaction(household_id, id),
    CONSTRAINT fk_transaction_audit_member FOREIGN KEY (household_id, actor_user_id) REFERENCES household_member(household_id, user_id),
    CONSTRAINT ck_transaction_audit_field CHECK (field_name IN ('category_id', 'merchant_id'))
);
CREATE INDEX ix_transaction_change_audit_transaction ON transaction_change_audit(household_id, transaction_id, changed_at DESC);
