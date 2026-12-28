-- Baseline: the schema as Hibernate's ddl-auto=update left it, as of the commit that added Flyway.
--
-- An existing database is not touched by this file. With spring.flyway.baseline-on-migrate=true, Flyway records a
-- database that already has tables as being at version 1 and runs only the migrations after it. A new, empty
-- database runs this file to get the same tables.
--
-- MySQL syntax, because the app talks to MySQL (mysql-connector-java, MySQL8Dialect).

create table bank_connections (
    id bigint not null auto_increment,
    encrypted_access_token varchar(500) not null,
    institution_id varchar(100) not null,
    institution_name varchar(200) not null,
    last_synced_at datetime(6),
    needs_login bit not null,
    sync_cursor varchar(500),
    user_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table budgets (
    id bigint not null auto_increment,
    amount decimal(12,2) not null,
    category varchar(100) not null,
    user_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table conversations (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    high_read_up_to bigint not null,
    high_user_id bigint,
    last_message_at datetime(6),
    low_read_up_to bigint not null,
    low_user_id bigint,
    primary key (id)
) engine=InnoDB;

create table deal_comment_reports (
    id bigint not null auto_increment,
    comment_id bigint not null,
    created_at datetime(6) not null,
    note varchar(500),
    reason varchar(30) not null,
    reporter_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table deal_comments (
    id bigint not null auto_increment,
    author_id bigint not null,
    body varchar(1000) not null,
    created_at datetime(6) not null,
    parent_id bigint,
    post_id bigint not null,
    status varchar(20) not null,
    primary key (id)
) engine=InnoDB;

create table deal_images (
    id bigint not null auto_increment,
    content_type varchar(20) not null,
    data longblob not null,
    post_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table deal_posts (
    id bigint not null auto_increment,
    author_id bigint not null,
    body varchar(2000),
    category varchar(100) not null,
    channel varchar(20) not null,
    city varchar(100),
    comment_count integer not null,
    created_at datetime(6) not null,
    expires_on date,
    has_image bit not null,
    price decimal(12,2),
    score integer not null,
    status varchar(20) not null,
    store varchar(100) not null,
    title varchar(120) not null,
    updated_at datetime(6),
    url varchar(500),
    video_url varchar(500),
    primary key (id)
) engine=InnoDB;

create table deal_reports (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    note varchar(500),
    post_id bigint not null,
    reason varchar(30) not null,
    reporter_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table deal_saves (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    post_id bigint not null,
    user_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table deal_votes (
    id bigint not null auto_increment,
    post_id bigint not null,
    user_id bigint not null,
    vote_value integer not null,
    primary key (id)
) engine=InnoDB;

create table direct_messages (
    id bigint not null auto_increment,
    body varchar(1000),
    conversation_id bigint,
    created_at datetime(6) not null,
    sender_id bigint,
    shared_post_id bigint,
    primary key (id)
) engine=InnoDB;

create table expense_model (
    id bigint not null,
    amount double precision,
    bank_connection_id bigint,
    bank_transaction_id varchar(100),
    category varchar(255),
    date date,
    kind varchar(20) default 'EXPENSE' not null,
    title varchar(255),
    user_id BIGINT,
    primary key (id)
) engine=InnoDB;

create table friend_requests (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    recipient_id bigint,
    sender_id bigint,
    primary key (id)
) engine=InnoDB;

create table friendships (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    high_user_id bigint,
    low_user_id bigint,
    primary key (id)
) engine=InnoDB;

create table hibernate_sequence (
    next_val bigint
) engine=InnoDB;

insert into hibernate_sequence values ( 1 );

create table message_reports (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    message_id bigint,
    note varchar(500),
    reason varchar(30) not null,
    reporter_id bigint,
    primary key (id)
) engine=InnoDB;

create table moderation_decisions (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    reason varchar(300),
    reviewer_id bigint,
    rule varchar(40),
    target_id bigint not null,
    target_type varchar(10) not null,
    verdict varchar(10) not null,
    primary key (id)
) engine=InnoDB;

create table password_reset_tokens (
    id bigint not null auto_increment,
    created_at datetime(6),
    expires_at datetime(6) not null,
    token_hash varchar(64) not null,
    used bit not null,
    user_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table rate_limit_counters (
    bucket_key varchar(64) not null,
    window_start bigint not null,
    hits integer not null,
    primary key (bucket_key, window_start)
) engine=InnoDB;

create table refresh_tokens (
    id bigint not null auto_increment,
    created_at datetime(6),
    expires_at datetime(6) not null,
    revoked bit not null,
    rotated_at datetime(6),
    token_hash varchar(64) not null,
    user_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table subscription_alert (
    id bigint not null auto_increment,
    charge_date date,
    sent_at datetime(6),
    subscription_key varchar(255),
    user_id bigint,
    primary key (id)
) engine=InnoDB;

create table user_blocks (
    id bigint not null auto_increment,
    blocked_id bigint not null,
    blocker_id bigint not null,
    created_at datetime(6) not null,
    primary key (id)
) engine=InnoDB;

create table user_details (
    id BIGINT not null auto_increment,
    avatar_url varchar(255),
    created_at datetime(6),
    email varchar(255),
    email_verified bit,
    failed_login_attempts integer,
    is_oauth_user bit not null,
    locked_until datetime(6),
    monthly_take_home decimal(12,2),
    name varchar(255),
    password varchar(255),
    subscription_alerts bit,
    primary key (id)
) engine=InnoDB;

create table user_profiles (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    user_id bigint,
    username varchar(20) not null,
    username_changed_at datetime(6),
    primary key (id)
) engine=InnoDB;

create table user_sessions (
    id bigint not null auto_increment,
    created_at datetime(6),
    expires_at datetime(6) not null,
    refresh_token_id bigint,
    token_hash varchar(64) not null,
    user_id bigint not null,
    primary key (id)
) engine=InnoDB;

create table watched_items (
    id bigint not null auto_increment,
    created_at datetime(6) not null,
    drop_emailed_price decimal(12,2),
    expense_id bigint,
    lowest_seen_at datetime(6),
    lowest_seen_price decimal(12,2),
    name varchar(200) not null,
    price_adjust_by date,
    price_paid decimal(12,2) not null,
    purchased_on date not null,
    reminder_sent_for date,
    return_by date,
    store varchar(100) not null,
    user_id BIGINT not null,
    primary key (id)
) engine=InnoDB;

create index IDXe5p8hfqq6638yv82wmgt0ybeb on bank_connections (user_id);

alter table budgets add constraint UKpbr5d2rm7ypq7ip5wr0yg3ygx unique (user_id, category);

create index ix_conversations_high on conversations (high_user_id);

alter table conversations add constraint uk_conversations_pair unique (low_user_id, high_user_id);

create index ix_deal_comment_reports_reporter on deal_comment_reports (reporter_id);

alter table deal_comment_reports add constraint uk_deal_comment_report unique (comment_id, reporter_id);

create index ix_deal_comments_post on deal_comments (post_id, created_at);

create index ix_deal_comments_author on deal_comments (author_id, created_at);

alter table deal_images add constraint uk_deal_image_post unique (post_id);

create index ix_deal_posts_status_created on deal_posts (status, created_at);

create index ix_deal_posts_status_score on deal_posts (status, score);

create index ix_deal_posts_author on deal_posts (author_id);

create index ix_deal_reports_reporter on deal_reports (reporter_id);

alter table deal_reports add constraint uk_deal_report_post_reporter unique (post_id, reporter_id);

create index ix_deal_saves_user on deal_saves (user_id, created_at);

alter table deal_saves add constraint uk_deal_save_post_user unique (post_id, user_id);

create index ix_deal_votes_user on deal_votes (user_id);

alter table deal_votes add constraint uk_deal_vote_post_user unique (post_id, user_id);

create index ix_direct_messages_conversation on direct_messages (conversation_id, id);

alter table expense_model add constraint uk_expense_user_bank_tx unique (user_id, bank_transaction_id);

create index ix_friend_requests_recipient on friend_requests (recipient_id);

alter table friend_requests add constraint uk_friend_requests_pair unique (sender_id, recipient_id);

create index ix_friendships_high on friendships (high_user_id);

alter table friendships add constraint uk_friendships_pair unique (low_user_id, high_user_id);

alter table message_reports add constraint uk_message_reports_pair unique (message_id, reporter_id);

create index ix_moderation_target on moderation_decisions (target_type, target_id, created_at);

create index IDXfy4rmctk9o8ss9m5mr8xpn0dh on password_reset_tokens (user_id);

alter table password_reset_tokens add constraint UK_ajre85ybxavf1tt4omkrs5p6g unique (token_hash);

create index idx_rate_limit_window on rate_limit_counters (window_start);

create index IDX9f9v6s5tnvdmhcl6xmyq2tdac on refresh_tokens (user_id);

alter table refresh_tokens add constraint UK_o2mlirhldriil2y7krapq4frt unique (token_hash);

alter table subscription_alert add constraint uk_sub_alert unique (user_id, subscription_key, charge_date);

create index ix_user_blocks_blocked on user_blocks (blocked_id);

alter table user_blocks add constraint uk_user_block_pair unique (blocker_id, blocked_id);

alter table user_details add constraint UK_4d9rdl7d52k8x3etihxlaujvh unique (email);

alter table user_profiles add constraint uk_user_profiles_user unique (user_id);

alter table user_profiles add constraint uk_user_profiles_username unique (username);

create index IDX9gj3ftfxf5uar38kcnby1vkbk on user_sessions (user_id);

create index IDX64x3rib7ig5j584gt09lqe39e on user_sessions (refresh_token_id);

alter table user_sessions add constraint UK_knsbk3ar7u5tjk79txuguwy75 unique (token_hash);

create index ix_watched_items_user on watched_items (user_id);

alter table conversations add constraint FKfofxplv6tjr2whe7obb3ysea foreign key (high_user_id) references user_details (id) on delete cascade;

alter table conversations add constraint FKpnd2fx02ucf9ias3r292pauef foreign key (low_user_id) references user_details (id) on delete cascade;

alter table direct_messages add constraint FK3db96blcdim1wl7ac5q4s3cy4 foreign key (conversation_id) references conversations (id) on delete cascade;

alter table direct_messages add constraint FKm7n2td1ah4ny5lr44po9p8lg8 foreign key (sender_id) references user_details (id) on delete cascade;

alter table expense_model add constraint FKdhst69gl52v0rit2bqhbbeusf foreign key (user_id) references user_details (id);

alter table friend_requests add constraint FKnqwna6vf7p1dpkg2lop4e3xp7 foreign key (recipient_id) references user_details (id) on delete cascade;

alter table friend_requests add constraint FK26uku7ujwwodkb7q1acylvwy8 foreign key (sender_id) references user_details (id) on delete cascade;

alter table friendships add constraint FKbdpnp1p02lh8timdhnlyt59iq foreign key (high_user_id) references user_details (id) on delete cascade;

alter table friendships add constraint FK7f5vhvwp5hum9qj7awir7mpu4 foreign key (low_user_id) references user_details (id) on delete cascade;

alter table message_reports add constraint FKmsfiarvucfsewg0lajya6gwxv foreign key (message_id) references direct_messages (id) on delete cascade;

alter table message_reports add constraint FKe9x16b07lov817h4h1dpra07o foreign key (reporter_id) references user_details (id) on delete cascade;

alter table user_profiles add constraint FKl6qjmpnyrf4n1m60ohgesgx1x foreign key (user_id) references user_details (id) on delete cascade;

alter table watched_items add constraint FKgl7h0r2bxkknhfx6gn4np3tgc foreign key (user_id) references user_details (id) on delete cascade;
