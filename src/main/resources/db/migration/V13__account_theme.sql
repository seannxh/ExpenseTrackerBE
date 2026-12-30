-- Light or dark mode, kept on the account so it follows the person to any device. Empty means they never chose.
alter table user_details add column theme varchar(8);
