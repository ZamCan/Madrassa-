-- EduNoor cloud schema — 0005 atomic SMS wallet ledger enforcement.
-- Wallet balances are mutated only by the ledger trigger. A ledger row is
-- rejected unless its balance_after equals the current wallet balance plus
-- delta_units, which prevents forged or stale balances. The AFTER INSERT
-- trigger applies the delta in the same SQLite statement, so a failed insert
-- (including a negative balance) rolls back both the ledger row and wallet.

CREATE TRIGGER IF NOT EXISTS trg_sms_ledger_validate_balance
BEFORE INSERT ON sms_ledger
BEGIN
    SELECT RAISE(ABORT, 'WALLET_NOT_FOUND')
     WHERE NOT EXISTS (
        SELECT 1 FROM sms_wallets WHERE madrassa_id = NEW.madrassa_id
     );

    SELECT RAISE(ABORT, 'WALLET_BALANCE_MISMATCH')
     WHERE NEW.balance_after <> (
        SELECT balance_units FROM sms_wallets WHERE madrassa_id = NEW.madrassa_id
     ) + NEW.delta_units;

    SELECT RAISE(ABORT, 'INSUFFICIENT_BALANCE')
     WHERE (
        SELECT balance_units FROM sms_wallets WHERE madrassa_id = NEW.madrassa_id
     ) + NEW.delta_units < 0;
END;

CREATE TRIGGER IF NOT EXISTS trg_sms_ledger_apply_balance
AFTER INSERT ON sms_ledger
BEGIN
    UPDATE sms_wallets
       SET balance_units = balance_units + NEW.delta_units,
           updated_at = NEW.created_at,
           version = version + 1
     WHERE madrassa_id = NEW.madrassa_id;
END;

-- Wallet rows are created with each institution, but legacy rows may predate
-- that rule. This insert is idempotent and gives every Madrassa a wallet.
INSERT OR IGNORE INTO sms_wallets (madrassa_id, balance_units, updated_at)
SELECT id, 0, strftime('%s','now') * 1000
  FROM madrassas
 WHERE deleted_at IS NULL;

INSERT OR IGNORE INTO schema_migrations (version, name, checksum, applied_by)
VALUES (5, '0005_sms_wallet_ledger', '804fd353b7c39d2cb5c29ddf944e2aa052c6ecbf7d37bbce0bfd0efd55ad6d79', 'turso-cli');
