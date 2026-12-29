-- Savings goals, and a privacy switch for showing level and badges to mutual followers.
create table goals (
    id bigint not null auto_increment,
    user_id bigint not null,
    title varchar(80) not null,
    target_amount decimal(12,2) not null,
    saved_amount decimal(12,2) not null,
    image_url varchar(255),
    achieved_at datetime(6),
    created_at datetime(6) not null,
    primary key (id)
) engine=InnoDB;

create index ix_goals_user on goals (user_id);

alter table goals add constraint fk_goals_user foreign key (user_id) references user_details (id) on delete cascade;

alter table user_details add column share_level bit;

-- A photo for a home or car (their own link, or one found for the car's year and model), and a car's color.
alter table assets add column image_url varchar(255);
alter table assets add column color varchar(30);

-- Home details that make the value estimate closer, and the loan's length.
alter table assets add column bedrooms integer;
alter table assets add column bathrooms decimal(3,1);
alter table assets add column square_feet integer;
alter table assets add column loan_term_years integer;
alter table assets add column loan_original decimal(12,2);
alter table assets add column loan_start date;
