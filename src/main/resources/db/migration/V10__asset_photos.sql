-- Photos uploaded for a home or car, one per asset. photo_updated_at on the asset says one exists.
create table asset_photos (
    id bigint not null auto_increment,
    asset_id bigint not null,
    content_type varchar(20) not null,
    data longblob not null,
    updated_at datetime(6) not null,
    primary key (id)
) engine=InnoDB;

alter table asset_photos add constraint uk_asset_photos_asset unique (asset_id);

alter table asset_photos add constraint fk_asset_photos_asset foreign key (asset_id) references assets (id) on delete cascade;

alter table assets add column photo_updated_at datetime(6);
