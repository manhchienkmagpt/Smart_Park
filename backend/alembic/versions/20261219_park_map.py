"""Walkable map and demo-account lookup codes."""

from alembic import op

revision = "20261219_park_map"
down_revision = "20261218_draft"


def upgrade():
    op.execute("ALTER TABLE users ADD COLUMN sample_code TEXT UNIQUE")
    op.execute("ALTER TABLE rides ADD COLUMN seed_name TEXT UNIQUE")
    op.execute("""CREATE TABLE map_points (
        node TEXT PRIMARY KEY, ride_id BIGINT UNIQUE REFERENCES rides(id) ON DELETE CASCADE,
        kind TEXT NOT NULL, name TEXT, image_url TEXT)""")
    op.execute("""INSERT INTO map_points(node,name,kind) VALUES
        ('4-4','Cổng chính','gate'),('4-5','Cổng ra','gate'),('4-3','Quầy vé','ticket'),
        ('0-3','Nhà hàng ven đồi','food'),('2-5','Quầy đồ ăn','food'),('1-3','Nhà vệ sinh','wc'),
        ('3-3','Trạm y tế','medical'),('4-6','Bãi đỗ xe','parking'),('2-3','ATM','atm')""")


def downgrade():
    op.execute("DROP TABLE map_points")
    op.execute("ALTER TABLE rides DROP COLUMN seed_name")
    op.execute("ALTER TABLE users DROP COLUMN sample_code")
