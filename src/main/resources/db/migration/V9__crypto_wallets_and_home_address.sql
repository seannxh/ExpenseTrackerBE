-- A crypto holding can follow a public wallet address, and a home's address is kept in parts.
alter table assets add column wallet_address varchar(120);
alter table assets add column wallet_chain varchar(20);
alter table assets add column wallet_holdings varchar(4000);
alter table assets add column street varchar(120);
alter table assets add column unit varchar(30);
alter table assets add column city varchar(80);
alter table assets add column state varchar(2);
alter table assets add column zip varchar(10);
