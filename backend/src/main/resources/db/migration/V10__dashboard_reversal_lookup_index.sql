CREATE INDEX ix_financial_transaction_posted_reversal_target
    ON financial_transaction(household_id, reversal_of_transaction_id)
    WHERE status = 'POSTED' AND transaction_type = 'REVERSAL';
