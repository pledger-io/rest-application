package com.jongsoft.finance.suggestion.domain.service.ai;

import com.jongsoft.finance.banking.domain.service.tools.TagTool;
import com.jongsoft.finance.budget.domain.service.tools.BudgetTool;
import com.jongsoft.finance.classification.domain.service.tools.CategoryTool;
import com.jongsoft.finance.core.domain.AuthenticationFacade;

import dev.langchain4j.agentic.Agent;
import dev.langchain4j.agentic.AgenticServices;
import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;
import dev.langchain4j.service.tool.ToolExecutionErrorHandler;

import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;

import java.util.List;

@Factory
@Requires(env = "ai")
class ClassificationAgentFactory {

    private static final org.slf4j.Logger log =
            org.slf4j.LoggerFactory.getLogger(ClassificationAgentFactory.class);

    public interface CategorizationAgent {
        @Agent(outputKey = "category")
        @UserMessage("""
            Select one of the categories that matches the provided transaction.
            Only return the category you have chosen. Do not return any reasoning.

            Available categories: {{categories}}

            Transfer to: {{to}}
            Transaction: {{description}}""")
        String chooseCategory(
                @V("description") String description,
                @V("to") String to,
                @V("categories") List<String> categories);
    }

    public interface BudgetAgent {
        @Agent(outputKey = "budget")
        @UserMessage("""
            Select one of the budgets that matches the provided transaction.
            You are only allowed to return the chosen budget. Do not return any reasoning.

            Available budgets: {{budgets}}

            Transfer to: {{to}}
            Transaction: {{description}}""")
        String chooseBudget(
                @V("description") String description,
                @V("to") String to,
                @V("budgets") List<String> budgets);
    }

    public interface TagAgent {

        @Agent(outputKey = "tags")
        @UserMessage("""
            Select one or more tags that describe the provided transaction.
            You are only allowed to return the chosen tags. Do not return any reasoning.

            Available tags: {{tags}}

            Transaction: {{description}}""")
        List<String> chooseTags(@V("description") String description, @V("tags") List<String> tags);
    }

    @Bean
    ClassificationAgent transactionSupportAgent(
            AuthenticationFacade authenticationFacade,
            ChatModel model,
            BudgetTool budgetTool,
            CategoryTool categoryTool,
            TagTool tagTool) {
        log.info("Setting up transaction support chat agent.");
        ToolExecutionErrorHandler errorHandler =
                ToolExecutionErrorHandler.failInvocationUnlessVisibleToLlm();

        return AgenticServices.parallelBuilder(ClassificationAgent.class)
                .name("classify-agent")
                .beforeCall(agenticScope -> {
                    agenticScope.writeStateIfAbsent("user", authenticationFacade.authenticated());
                })
                .subAgents(
                        AgenticServices.sequenceBuilder()
                                .subAgents(
                                        AgenticServices.humanInTheLoopBuilder()
                                                .responseProvider(categoryTool::availableCategories)
                                                .outputKey("categories")
                                                .build(),
                                        AgenticServices.agentBuilder(CategorizationAgent.class)
                                                .chatModel(model)
                                                .toolExecutionErrorHandler(errorHandler)
                                                .build())
                                .build(),
                        AgenticServices.sequenceBuilder()
                                .subAgents(
                                        AgenticServices.humanInTheLoopBuilder()
                                                .responseProvider(budgetTool::listBudgets)
                                                .outputKey("budgets")
                                                .build(),
                                        AgenticServices.agentBuilder(BudgetAgent.class)
                                                .toolExecutionErrorHandler(errorHandler)
                                                .chatModel(model)
                                                .build())
                                .build(),
                        AgenticServices.sequenceBuilder()
                                .subAgents(
                                        AgenticServices.humanInTheLoopBuilder()
                                                .responseProvider(tagTool::listKnownTags)
                                                .outputKey("tags")
                                                .build(),
                                        AgenticServices.agentBuilder(TagAgent.class)
                                                .chatModel(model)
                                                .build())
                                .build())
                .output(agenticScope -> {
                    String category = agenticScope.readState("category", "");
                    String budget = agenticScope.readState("budget", "");
                    List<String> tags = agenticScope.readState("tags", List.of());
                    return new ClassificationDTO(budget, category, tags);
                })
                .build();
    }
}
