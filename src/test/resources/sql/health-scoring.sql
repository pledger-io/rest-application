update user_account set currency = 'EUR' where id = 1;

insert into account (id, user_id, name, currency_id, archived, type_id)
values (1, 1, 'Current account', 1, false, 1),
       (2, 1, 'Counterparty', 1, false, 7),
       (3, 1, 'Loan', 1, false, 10);

insert into budget_expense (id, name, user_id)
values (1, 'Groceries', 1), (2, 'Transport', 1), (3, 'Leisure', 1);

insert into budget (id, expected_income, user_id, b_from, b_until)
values (1, 3000, 1, '2019-03-01', '2019-04-01');

insert into budget_period (id, bp_lower_bound, bp_upper_bound, expense_id, budget_id)
values (1, 199, 200, 1, 1), (2, 199, 200, 2, 1), (3, 279, 280, 3, 1);

insert into transaction_journal (id, created, updated, t_date, description, currency_id, type, user_id)
values (1, '2019-01-02', '2019-01-02', '2019-01-02', 'January income', 1, 'CREDIT', 1),
       (2, '2019-02-02', '2019-02-02', '2019-02-02', 'February income', 1, 'CREDIT', 1),
       (3, '2019-03-02', '2019-03-02', '2019-03-02', 'March income', 1, 'CREDIT', 1),
       (4, '2019-02-03', '2019-02-03', '2019-02-03', 'Loan payment', 1, 'CREDIT', 1),
       (5, '2019-03-03', '2019-03-03', '2019-03-03', 'Unbudgeted expenses', 1, 'CREDIT', 1),
       (6, '2019-03-04', '2019-03-04', '2019-03-04', 'Groceries', 1, 'CREDIT', 1),
       (7, '2019-03-04', '2019-03-04', '2019-03-04', 'Transport', 1, 'CREDIT', 1),
       (8, '2019-03-04', '2019-03-04', '2019-03-04', 'Leisure', 1, 'CREDIT', 1),
       (9, '2019-03-05', '2019-03-05', '2019-03-05', 'Foreign income', 2, 'CREDIT', 1),
       (10, '2018-12-02', '2018-12-02', '2018-12-02', 'Prior income', 1, 'CREDIT', 1);

insert into transaction_part (id, created, updated, journal_id, account_id, amount)
values (1, '2019-01-02', '2019-01-02', 1, 2, -3000),
       (2, '2019-01-02', '2019-01-02', 1, 1, 3000),
       (3, '2019-02-02', '2019-02-02', 2, 2, -3000),
       (4, '2019-02-02', '2019-02-02', 2, 1, 3000),
       (5, '2019-03-02', '2019-03-02', 3, 2, -3000),
       (6, '2019-03-02', '2019-03-02', 3, 1, 3000),
       (7, '2019-02-03', '2019-02-03', 4, 1, -2250),
       (8, '2019-02-03', '2019-02-03', 4, 3, 2250),
       (9, '2019-03-03', '2019-03-03', 5, 1, -4626),
       (10, '2019-03-03', '2019-03-03', 5, 2, 4626),
       (11, '2019-03-04', '2019-03-04', 6, 1, -220),
       (12, '2019-03-04', '2019-03-04', 6, 2, 220),
       (13, '2019-03-04', '2019-03-04', 7, 1, -190),
       (14, '2019-03-04', '2019-03-04', 7, 2, 190),
       (15, '2019-03-04', '2019-03-04', 8, 1, -364),
       (16, '2019-03-04', '2019-03-04', 8, 2, 364),
       (17, '2019-03-05', '2019-03-05', 9, 2, -1000),
       (18, '2019-03-05', '2019-03-05', 9, 1, 1000),
       (19, '2018-12-02', '2018-12-02', 10, 2, -10000),
       (20, '2018-12-02', '2018-12-02', 10, 1, 10000);

insert into transaction_journal_meta (journal_id, entity_id, relation_type)
values (6, 1, 'EXPENSE'), (7, 2, 'EXPENSE'), (8, 3, 'EXPENSE');
