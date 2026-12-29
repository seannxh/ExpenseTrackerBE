-- What kind of home it is (house, townhouse, condo...), sent with the value estimate. Null means not picked yet.
alter table assets add column home_type varchar(20);
