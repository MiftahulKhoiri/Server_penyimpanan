"""profil pengguna: nama tampilan & foto

Revision ID: 0003
Revises: 0002
Create Date: 2026-12-18 15:00:00

"""
from collections.abc import Sequence

import sqlalchemy as sa
from alembic import op

revision: str = '0003'
down_revision: str | None = '0002'
branch_labels: str | Sequence[str] | None = None
depends_on: str | Sequence[str] | None = None


def upgrade() -> None:
    with op.batch_alter_table('users') as batch:
        batch.add_column(sa.Column('display_name', sa.String(length=64), nullable=True))
        batch.add_column(sa.Column('avatar_updated_at', sa.DateTime(), nullable=True))


def downgrade() -> None:
    with op.batch_alter_table('users') as batch:
        batch.drop_column('avatar_updated_at')
        batch.drop_column('display_name')
