alter table bank_account_link add column checked_at timestamp null;
alter table bank_account_link add column last_collected date;

alter table bank_staged_entry add column collection_id varchar(36);
alter table bank_staged_entry add column collected_at timestamp null;
alter table bank_staged_entry add column processed_at timestamp null;
create index ix_bank_collection on bank_staged_entry (link_id, collection_id);
