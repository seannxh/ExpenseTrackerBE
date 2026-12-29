-- Retirement and brokerage logins sit beside bank logins; a home or loan keeps its monthly payment.
alter table bank_connections add column purpose varchar(20);
alter table assets add column monthly_payment decimal(12,2);
