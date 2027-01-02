package com.jongsoft.finance.classification.domain.service.tools;

import com.jongsoft.finance.classification.adapter.api.CategoryProvider;
import com.jongsoft.finance.classification.domain.model.Category;
import com.jongsoft.finance.core.domain.commands.InternalAuthenticationEvent;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agentic.scope.AgenticScope;
import dev.langchain4j.exception.ToolErrorVisibleToLlmException;

import io.micronaut.context.annotation.Requires;

import jakarta.inject.Singleton;

import org.slf4j.Logger;

import java.util.List;

@Singleton
@Requires(env = "ai")
public class CategoryTool {

    private final Logger logger = org.slf4j.LoggerFactory.getLogger(CategoryTool.class);
    private final CategoryProvider categoryProvider;

    CategoryTool(CategoryProvider categoryProvider) {
        this.categoryProvider = categoryProvider;
    }

    @Tool(name = "availableCategories", value = "Obtain a list of allowed categories")
    public List<String> availableCategories(AgenticScope agenticScope) {
        logger.debug(
                "Ai tool fetching available categories for {}.", agenticScope.readState("user"));

        if (agenticScope.hasState("allowedCategories")) {
            throw new ToolErrorVisibleToLlmException(
                    "You already have a list of allowed categories.");
        }

        if (agenticScope.hasState("user")) {
            InternalAuthenticationEvent.authenticate(
                    agenticScope.readState("user").toString());
        }

        List<String> availableCategories =
                categoryProvider.lookup().map(Category::getLabel).toJava();
        agenticScope.writeState("allowedCategories", availableCategories);
        return availableCategories;
    }
}
