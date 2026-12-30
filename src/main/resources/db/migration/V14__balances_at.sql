-- When each linked login's balances were last read, for "Last updated" and to skip reading them again right away.
alter table bank_connections add column balances_at datetime(6);
