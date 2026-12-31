alter table bank_staged_entry add column remote_transaction_id varchar(255) /*! CHARACTER SET utf8mb4 COLLATE utf8mb4_bin */;

alter table bank_staged_entry
    add constraint uq_bank_link_remote_transaction unique (link_id, remote_transaction_id);
