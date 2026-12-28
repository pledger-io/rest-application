create table bank_connection
(
    id              BIGSERIAL   not null,
    user_id         bigint not null,
    credential_ref  varchar(36) not null unique,
    access_state    varchar(24) not null,
    expires_at      timestamp,
    generation      bigint not null,

    constraint pk_bank_connection primary key (id),
    constraint uq_bank_connection_owner unique (user_id, id),
    constraint fk_bank_connection_user foreign key (user_id) references user_account (id)
);

create table bank_account_link
(
    id                BIGSERIAL   not null,
    connection_id     BIGINT not null,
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
    constraint fk_bank_link_connection foreign key (user_id, connection_id)
        references bank_connection (user_id, id) on delete cascade,
    constraint fk_bank_link_target foreign key (user_id, account_id, currency_id)
        references account (user_id, id, currency_id)
);

create table bank_staged_entry
(
    id          BIGSERIAL   not null,
    link_id     BIGINT not null,
    payload     bytea not null,

    constraint pk_bank_staged_entry primary key (id),
    constraint fk_bank_stage_link foreign key (link_id) references bank_account_link (id) on delete cascade
);

create index ix_bank_stage_link on bank_staged_entry (link_id);
