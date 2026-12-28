-- Amounts were DOUBLE, which can't hold most cent values exactly (0.10 is 0.1000000000000000055...).
-- DECIMAL(12,2) stores exact cents up to 9,999,999,999.99. MySQL rounds each existing value to the nearest cent;
-- the app already saved amounts rounded to cents, so nothing visible changes.
ALTER TABLE expense_model MODIFY amount DECIMAL(12,2);
