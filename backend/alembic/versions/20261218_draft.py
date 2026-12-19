"""Keep the last incomplete bank destination editable and inactive."""

from alembic import op

revision = "20261218_draft"
down_revision = "20261218_catalog"


def upgrade():
    op.execute("""
        INSERT INTO settlement_accounts(channel_id,current,bank_bin,account_number,account_name)
        SELECT id,true,coalesce(bank_bin,''),account_number,coalesce(account_name,'')
        FROM payment_channels
        WHERE provider='BANK_VIETQR' AND account_number IS NOT NULL
          AND NOT is_active AND deleted_by IS NULL
          AND NOT EXISTS (SELECT 1 FROM settlement_accounts)
        ORDER BY updated_at DESC, id DESC LIMIT 1
    """)
    op.execute("""
        UPDATE payment_channels SET deleted_at=NULL
        WHERE id IN (SELECT channel_id FROM settlement_accounts WHERE current)
    """)
    op.execute("""
        UPDATE payment_intents p SET settlement_id=s.id FROM settlement_accounts s
        WHERE p.channel_id=s.channel_id AND p.settlement_id IS NULL
    """)


def downgrade():
    # The prior schema supports drafts. Preserve references acquired since upgrade.
    pass
