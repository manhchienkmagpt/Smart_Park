"""Orders, payments, admission history and ride quotas."""

from alembic import op

revision = "20261217_business"
down_revision = "51d99e52615d"


def upgrade():
    op.execute(
        "CREATE TABLE payment_channels (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, provider text NOT NULL, display_name text NOT NULL, bank_bin text, bank_name text, account_number text, account_name text, branch text, transfer_prefix text NOT NULL DEFAULT 'SPK', merchant_code text, config_encrypted text, is_active boolean NOT NULL DEFAULT 'false', is_default boolean NOT NULL DEFAULT 'false', updated_by bigint REFERENCES users(id), updated_at timestamptz NOT NULL DEFAULT now())"
    )
    op.execute(
        "CREATE TABLE linked_payment_methods (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, user_id bigint REFERENCES users(id) NOT NULL, provider text NOT NULL, bank_bin text, provider_name text NOT NULL, masked_account text NOT NULL, account_holder text, token_hash text NOT NULL, is_default boolean NOT NULL DEFAULT 'false', status text NOT NULL DEFAULT 'PENDING_VERIFY', verified_at timestamptz, created_at timestamptz NOT NULL DEFAULT now(), otp_hash text, otp_attempts integer NOT NULL DEFAULT '0', otp_expires_at timestamptz)"
    )
    op.execute(
        "CREATE TABLE payment_intents (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, reference_code text NOT NULL UNIQUE, user_id bigint REFERENCES users(id) NOT NULL, purpose text NOT NULL, method text NOT NULL, channel_id bigint REFERENCES payment_channels(id) NOT NULL, linked_method_id bigint REFERENCES linked_payment_methods(id), amount bigint NOT NULL, status text NOT NULL DEFAULT 'PENDING', qr_payload text, checkout_url text, order_payload jsonb, visit_date date, held_qty integer NOT NULL DEFAULT '0', external_tx_id text, confirmed_by bigint REFERENCES users(id), expires_at timestamptz NOT NULL, completed_at timestamptz, created_at timestamptz NOT NULL DEFAULT now(), simulated boolean NOT NULL DEFAULT 'false', otp_hash text, otp_attempts integer NOT NULL DEFAULT '0', otp_expires_at timestamptz)"
    )
    op.execute(
        "CREATE TABLE ticket_orders (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, user_id bigint REFERENCES users(id) NOT NULL, visit_date date NOT NULL, total_amount bigint NOT NULL, payment_method text NOT NULL, payment_intent_id bigint REFERENCES payment_intents(id) UNIQUE, created_by_staff_id bigint REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now())"
    )
    op.execute(
        "CREATE TABLE gate_logs (id bigint GENERATED ALWAYS AS IDENTITY PRIMARY KEY, ticket_id bigint REFERENCES tickets(id) NOT NULL, action text NOT NULL, staff_id bigint REFERENCES users(id), created_at timestamptz NOT NULL DEFAULT now())"
    )
    op.execute(
        "ALTER TABLE users ADD assigned_station_type text, ADD assigned_ride_id bigint REFERENCES rides(id)"
    )
    op.execute(
        "ALTER TABLE ticket_types ADD fast_pass_quota integer NOT NULL DEFAULT '0', ADD min_height_cm integer, ADD max_height_cm integer"
    )
    op.execute(
        "ALTER TABLE tickets ADD order_id bigint REFERENCES ticket_orders(id), ADD fast_pass_remaining integer NOT NULL DEFAULT '0', ADD auto_checked_out boolean NOT NULL DEFAULT 'false'"
    )
    op.execute("ALTER TABLE operating_schedules ADD daily_capacity integer NOT NULL DEFAULT '2000'")
    op.execute(
        "ALTER TABLE rides ADD booking_quota_percent integer NOT NULL DEFAULT '50', ADD boarding_minutes integer NOT NULL DEFAULT '2'"
    )
    op.execute(
        "ALTER TABLE bookings ADD party_size integer NOT NULL DEFAULT '1', ADD vip_pass_used integer NOT NULL DEFAULT '0', ADD vip_ticket_ids jsonb NOT NULL DEFAULT '[]'"
    )
    op.execute(
        "ALTER TABLE queue_entries ADD party_size integer NOT NULL DEFAULT '1', ADD vip_pass_used integer NOT NULL DEFAULT '0', ADD vip_ticket_ids jsonb NOT NULL DEFAULT '[]', ADD is_priority boolean NOT NULL DEFAULT 'false', ADD price_paid bigint NOT NULL DEFAULT '0', ADD entry_mode text NOT NULL DEFAULT 'QUEUE'"
    )
    op.execute("ALTER TABLE qr_nonces ADD resource_ids jsonb")
    op.execute("ALTER TABLE tickets DROP CONSTRAINT ck_tickets_status_valid")
    op.execute(
        "ALTER TABLE tickets ADD CONSTRAINT ck_tickets_status_valid CHECK (status IN ('ISSUED','CHECKED_IN','CHECKED_OUT','CANCELLED','TEMP_OUT'))"
    )
    op.execute(
        "ALTER TABLE users ADD CHECK (assigned_station_type IN ('GATE','COUNTER','RIDE')), ADD CHECK ((assigned_station_type IS NOT DISTINCT FROM 'RIDE') = (assigned_ride_id IS NOT NULL))"
    )
    op.execute(
        "ALTER TABLE rides ADD CHECK (booking_quota_percent BETWEEN 0 AND 100 AND boarding_minutes >= 0)"
    )
    op.execute("ALTER TABLE tickets ADD CHECK (fast_pass_remaining >= 0)")
    op.execute("ALTER TABLE operating_schedules ADD CHECK (daily_capacity > 0)")
    op.execute("ALTER TABLE payment_intents ADD CHECK (amount>0 AND held_qty BETWEEN 0 AND 10)")
    op.execute("CREATE UNIQUE INDEX uq_channel_default ON payment_channels(is_default) WHERE is_default")
    op.execute("CREATE UNIQUE INDEX uq_link_default ON linked_payment_methods(user_id) WHERE is_default")
    op.execute(
        "CREATE UNIQUE INDEX uq_external ON payment_intents(channel_id, external_tx_id) WHERE external_tx_id IS NOT NULL"
    )
    op.execute("CREATE INDEX ix_intent_hold ON payment_intents(visit_date,status,expires_at)")
    op.execute("CREATE INDEX ix_tickets_day ON tickets(visit_date,status)")
    op.execute("CREATE INDEX ix_gate_ticket ON gate_logs(ticket_id)")
    op.execute("UPDATE ticket_types SET fast_pass_quota=3 WHERE code='VIP'")
    op.execute("UPDATE ticket_types SET min_height_cm=140 WHERE code='ADULT'")
    op.execute("UPDATE ticket_types SET min_height_cm=100,max_height_cm=139 WHERE code='CHILD'")
    op.execute(
        "UPDATE tickets SET fast_pass_remaining=3 WHERE ticket_type_id IN (SELECT id FROM ticket_types WHERE code='VIP') AND status IN ('ISSUED','CHECKED_IN')"
    )
    op.execute(
        "UPDATE users SET assigned_station_type='GATE' WHERE role='STAFF' AND email='staff@park.local'"
    )
    op.execute(
        "UPDATE ride_slots s SET end_at=start_at+interval '30 minutes',capacity=greatest(1,r.capacity_per_run/2) FROM rides r WHERE r.id=s.ride_id AND s.start_at>now() AND booked_count=0"
    )


def downgrade():
    op.execute("DROP INDEX ix_tickets_day")
    op.execute("ALTER TABLE tickets DROP CONSTRAINT ck_tickets_status_valid")
    op.execute(
        "ALTER TABLE tickets ADD CONSTRAINT ck_tickets_status_valid CHECK (status IN ('ISSUED','CHECKED_IN','CHECKED_OUT','CANCELLED'))"
    )
    op.execute("ALTER TABLE qr_nonces DROP resource_ids")
    op.execute(
        "ALTER TABLE queue_entries DROP party_size, DROP vip_pass_used, DROP vip_ticket_ids, DROP is_priority, DROP price_paid, DROP entry_mode"
    )
    op.execute("ALTER TABLE bookings DROP party_size, DROP vip_pass_used, DROP vip_ticket_ids")
    op.execute("ALTER TABLE rides DROP booking_quota_percent, DROP boarding_minutes")
    op.execute("ALTER TABLE operating_schedules DROP daily_capacity")
    op.execute("ALTER TABLE tickets DROP order_id, DROP fast_pass_remaining, DROP auto_checked_out")
    op.execute("ALTER TABLE ticket_types DROP fast_pass_quota, DROP min_height_cm, DROP max_height_cm")
    op.execute("ALTER TABLE users DROP assigned_station_type, DROP assigned_ride_id")
    op.execute("DROP TABLE gate_logs")
    op.execute("DROP TABLE ticket_orders")
    op.execute("DROP TABLE payment_intents")
    op.execute("DROP TABLE linked_payment_methods")
    op.execute("DROP TABLE payment_channels")
