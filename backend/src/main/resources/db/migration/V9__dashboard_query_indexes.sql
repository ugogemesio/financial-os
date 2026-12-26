CREATE INDEX ix_financial_transaction_posted_household_date
    ON financial_transaction(household_id, transaction_date)
    WHERE status = 'POSTED';

CREATE INDEX ix_financial_transaction_pending_household_date
    ON financial_transaction(household_id, transaction_date)
    WHERE status = 'PENDING';

CREATE INDEX ix_credit_card_statement_due_household
    ON credit_card_statement(household_id, due_date)
    WHERE status IN ('CLOSED', 'PARTIALLY_PAID');
