-- One person following another (no approval, one way). Deleting either account deletes the follow.
create table follows (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    followed_id BIGINT not null,
    follower_id BIGINT not null,
    primary key (id)
) engine=InnoDB;

alter table follows add constraint uk_follows_pair unique (follower_id, followed_id);

create index ix_follows_followed on follows (followed_id);

alter table follows add constraint fk_follows_follower foreign key (follower_id) references user_details (id) on delete cascade;

alter table follows add constraint fk_follows_followed foreign key (followed_id) references user_details (id) on delete cascade;
