-- Crypto holdings: which coin, how much, and what it cost. Its value is kept up to date from live prices.
alter table assets add column coin_id varchar(60);
alter table assets add column coin_symbol varchar(20);
alter table assets add column quantity decimal(28,10);
alter table assets add column cost_basis decimal(12,2);
