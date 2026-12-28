create table bank_connection
(
    id              bigint not null auto_increment,
    user_id         bigint not null,
    credential_ref  varchar(36) not null unique,
    access_state    varchar(24) not null,
    expires_at      timestamp,
    generation      bigint not null,

    constraint pk_bank_connection primary key (id),
    constraint fk_bank_connection_user foreign key (user_id) references user_account (id)
);

create table bank_account_link
(
    id                bigint not null auto_increment,
    connection_id     bigint not null,
    user_id           bigint not null,
    source_id         varchar(36) not null,
    masked_number     varchar(16) not null,
    account_id        bigint not null,
    currency_id       bigint not null,
    start_date        date not null,
    apply_rules       boolean not null default false,
    generate_accounts boolean not null default false,

    constraint pk_bank_account_link primary key (id),
    constraint uq_bank_source unique (user_id, source_id),
    constraint uq_bank_target_link unique (account_id),
    constraint fk_bank_link_connection foreign key (connection_id)
        references bank_connection (id) on delete cascade,
    constraint fk_bank_link_target foreign key (account_id)
        references account (id)
);

create table bank_staged_entry
(
    id          bigint not null auto_increment,
    link_id     bigint not null,
    payload     longblob not null,

    constraint pk_bank_staged_entry primary key (id),
    constraint fk_bank_stage_link foreign key (link_id) references bank_account_link (id) on delete cascade
);

create index ix_bank_stage_link on bank_staged_entry (link_id);
