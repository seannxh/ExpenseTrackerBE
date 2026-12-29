-- One net worth point per person per day, for the chart over time. Starts empty: older totals were never saved.
create table net_worth_snapshots (
    id bigint not null auto_increment,
    user_id bigint not null,
    taken_on date not null,
    owned decimal(14,2) not null,
    owed decimal(14,2) not null,
    net decimal(14,2) not null,
    updated_at datetime(6) not null,
    primary key (id)
) engine=InnoDB;

alter table net_worth_snapshots add constraint uk_net_worth_snapshots_user_day unique (user_id, taken_on);

alter table net_worth_snapshots add constraint fk_net_worth_snapshots_user foreign key (user_id) references user_details (id) on delete cascade;
