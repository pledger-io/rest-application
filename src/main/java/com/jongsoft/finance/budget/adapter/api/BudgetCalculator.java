package com.jongsoft.finance.budget.adapter.api;

import com.jongsoft.finance.budget.domain.model.ComputedExpense;

import java.time.YearMonth;
import java.util.Currency;
import java.util.List;
import java.util.Optional;

public interface BudgetCalculator {

    List<ComputedExpense> computeExpenses(YearMonth yearMonth);

    Optional<List<ComputedExpense>> compute(YearMonth month, Currency currency);
}
