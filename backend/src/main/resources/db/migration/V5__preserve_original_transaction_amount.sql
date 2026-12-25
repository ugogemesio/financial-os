ALTER TABLE financial_transaction
    ADD COLUMN original_amount NUMERIC(19,4);

UPDATE financial_transaction
SET original_amount = amount;

ALTER TABLE financial_transaction
    ALTER COLUMN original_amount SET NOT NULL;

ALTER TABLE transaction_change_audit
    DROP CONSTRAINT ck_transaction_audit_field;

ALTER TABLE transaction_change_audit
    ADD CONSTRAINT ck_transaction_audit_field
        CHECK (field_name IN ('category_id', 'merchant_id', 'amount'));
