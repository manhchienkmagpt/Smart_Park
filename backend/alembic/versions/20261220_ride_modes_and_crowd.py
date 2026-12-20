"""Add ride requires_booking flag and real-time crowd_level status."""

from alembic import op

revision = "20261220_ride_modes_and_crowd"
down_revision = "20261219_park_map"


def upgrade():
    op.execute(
        "ALTER TABLE rides ADD COLUMN requires_booking BOOLEAN NOT NULL DEFAULT false"
    )
    op.execute(
        "ALTER TABLE rides ADD COLUMN crowd_level TEXT NOT NULL DEFAULT 'LOW' "
        "CHECK (crowd_level IN ('LOW', 'MEDIUM', 'HIGH'))"
    )
    op.execute(
        "UPDATE rides SET requires_booking = true WHERE seed_name = 'Rạp phim 5D' OR name = 'Rạp phim 5D'"
    )


def downgrade():
    op.execute("ALTER TABLE rides DROP COLUMN crowd_level")
    op.execute("ALTER TABLE rides DROP COLUMN requires_booking")
