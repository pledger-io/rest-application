package com.jongsoft.finance.budget.domain.service.tools;

import com.jongsoft.finance.budget.adapter.api.BudgetProvider;
import com.jongsoft.finance.budget.domain.model.Budget;
import com.jongsoft.finance.core.domain.commands.InternalAuthenticationEvent;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agentic.scope.AgenticScope;
import dev.langchain4j.exception.ToolErrorVisibleToLlmException;

import io.micronaut.context.annotation.Requires;

import jakarta.inject.Singleton;

import org.slf4j.Logger;

import java.time.LocalDate;
import java.util.List;
import java.util.stream.Stream;

@Singleton
@Requires(env = "ai")
public class BudgetTool {

    private final Logger logger = org.slf4j.LoggerFactory.getLogger(BudgetTool.class);

    private final BudgetProvider budgetProvider;

    BudgetTool(BudgetProvider budgetProvider) {
        this.budgetProvider = budgetProvider;
    }

    @Tool(name = "availableBudgets", value = "Obtain a list of allowed budgets")
    public List<String> listBudgets(AgenticScope agenticScope) {
        logger.debug("Ai tool fetching available budgets.");
        int year = LocalDate.now().getYear();
        int month = LocalDate.now().getMonthValue();

        if (agenticScope.hasState("allowedBudgets")) {
            throw new ToolErrorVisibleToLlmException("You already have a list of allowed budgets.");
        }

        if (agenticScope.hasState("user")) {
            InternalAuthenticationEvent.authenticate(
                    agenticScope.readState("user").toString());
        }

        List<String> availableBudgets = budgetProvider
                .lookup(year, month)
                .map(b -> b.getExpenses().stream().map(Budget.Expense::getName))
                .getOrSupply(Stream::of)
                .toList();

        agenticScope.writeState("allowedBudgets", availableBudgets);
        return availableBudgets;
    }
}
