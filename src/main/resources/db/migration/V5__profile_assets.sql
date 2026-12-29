-- Profile background, privacy switches (null means the default), and the assets behind net worth.
alter table user_details add column background_url varchar(255);
alter table user_details add column share_photos bit;
alter table user_details add column share_net_worth bit;
alter table user_details add column share_spending bit;
alter table user_details add column share_posts bit;
alter table user_details add column share_comments bit;

create table assets (
    id bigint not null auto_increment,
    user_id bigint not null,
    type varchar(20) not null,
    name varchar(80) not null,
    current_value decimal(12,2) not null,
    source varchar(20) not null,
    external_id varchar(100),
    show_on_profile bit not null,
    address varchar(200),
    loan_balance decimal(12,2),
    interest_rate decimal(6,3),
    payments_left integer,
    purchase_year integer,
    valued_at datetime(6),
    created_at datetime(6) not null,
    updated_at datetime(6) not null,
    primary key (id)
) engine=InnoDB;

create index ix_assets_user on assets (user_id);

alter table assets add constraint fk_assets_user foreign key (user_id) references user_details (id) on delete cascade;
