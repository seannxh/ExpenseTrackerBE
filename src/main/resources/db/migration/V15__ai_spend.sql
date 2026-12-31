-- What the AI cost each day: one row per person and one for the whole app, in billionths of a dollar.
create table ai_spend (
    spender varchar(64) not null,
    spend_day date not null,
    spent_nanos bigint not null,
    tokens_in bigint not null,
    tokens_out bigint not null,
    primary key (spender, spend_day)
);
