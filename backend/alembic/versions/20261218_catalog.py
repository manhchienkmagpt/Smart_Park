"""Versioned destinations and catalog retirement."""

from alembic import op
import sqlalchemy as sa

revision = "20261218_catalog"
down_revision = "20261217_business"
tables = (
    "users",
    "ticket_types",
    "rides",
    "ride_slots",
    "operating_schedules",
    "payment_channels",
)


def upgrade():
    for name in tables:
        op.add_column(name, sa.Column("deleted_at", sa.DateTime(timezone=True)))
        op.add_column(name, sa.Column("deleted_by", sa.BigInteger()))
    op.execute(
        "CREATE TABLE payment_switches (provider text PRIMARY KEY,enabled boolean NOT NULL)"
    )
    op.execute("CREATE TABLE seed_exclusions (key text PRIMARY KEY)")
    op.execute("""CREATE TABLE settlement_accounts (
        id bigserial PRIMARY KEY, channel_id bigint NOT NULL UNIQUE REFERENCES payment_channels(id),
        current boolean NOT NULL DEFAULT true, bank_bin text NOT NULL,
        account_number text NOT NULL, account_name text NOT NULL)""")
    op.execute(
        "CREATE UNIQUE INDEX uq_current_destination ON settlement_accounts(current) WHERE current"
    )
    op.execute(
        "ALTER TABLE payment_intents ADD COLUMN settlement_id bigint REFERENCES settlement_accounts(id)"
    )
    op.execute("""INSERT INTO settlement_accounts(channel_id,current,bank_bin,account_number,account_name)
        SELECT id,row_number() OVER(ORDER BY is_active DESC,is_default DESC,updated_at DESC,id DESC)=1,
        bank_bin,account_number,account_name FROM payment_channels WHERE provider='BANK_VIETQR'
        AND bank_bin IS NOT NULL AND account_number IS NOT NULL AND account_name IS NOT NULL""")
    op.execute("""UPDATE payment_intents p SET settlement_id=s.id FROM settlement_accounts s
                  WHERE s.channel_id=p.channel_id""")
    op.execute("""UPDATE payment_channels SET is_active=false,is_default=false,deleted_at=now()
        WHERE provider='BANK_VIETQR' AND id NOT IN (SELECT channel_id FROM settlement_accounts WHERE current)""")
    op.execute("""UPDATE users SET is_active=false,deleted_at=now(), token_version=token_version+1
        WHERE email IN ('counter@park.local','ride@park.local') AND role='STAFF'""")
    op.execute("""UPDATE refresh_tokens SET revoked_at=now() WHERE revoked_at IS NULL AND
        user_id IN (SELECT id FROM users WHERE deleted_at IS NOT NULL)""")


def downgrade():
    op.drop_column("payment_intents", "settlement_id")
    op.drop_table("settlement_accounts")
    op.drop_table("payment_switches")
    op.drop_table("seed_exclusions")
    for name in tables:
        op.drop_column(name, "deleted_at")
        op.drop_column(name, "deleted_by")
