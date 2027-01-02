package com.jongsoft.finance.banking.domain.service.tools;

import com.jongsoft.finance.banking.adapter.api.TagProvider;
import com.jongsoft.finance.banking.domain.model.Tag;
import com.jongsoft.finance.core.domain.commands.InternalAuthenticationEvent;

import dev.langchain4j.agent.tool.Tool;
import dev.langchain4j.agentic.scope.AgenticScope;

import io.micronaut.context.annotation.Requires;

import jakarta.inject.Singleton;

import org.slf4j.Logger;

import java.util.List;

@Singleton
@Requires(env = "ai")
public class TagTool {

    private final Logger logger = org.slf4j.LoggerFactory.getLogger(TagTool.class);

    private final TagProvider tagProvider;

    public TagTool(TagProvider tagProvider) {
        this.tagProvider = tagProvider;
    }

    @Tool(name = "listKnownTags", value = "Obtain a list of the allowed tags")
    public List<String> listKnownTags(AgenticScope agenticScope) {
        logger.trace("Ai tool fetching available tags.");
        if (agenticScope.hasState("user")) {
            InternalAuthenticationEvent.authenticate(
                    agenticScope.readState("user").toString());
        }
        return tagProvider.lookup().map(Tag::name).toJava();
    }
}
