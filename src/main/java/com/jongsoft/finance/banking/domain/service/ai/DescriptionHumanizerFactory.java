package com.jongsoft.finance.banking.domain.service.ai;

import dev.langchain4j.model.chat.ChatModel;
import dev.langchain4j.service.AiServices;

import io.micronaut.context.annotation.Bean;
import io.micronaut.context.annotation.Factory;
import io.micronaut.context.annotation.Requires;

@Factory
class DescriptionHumanizerFactory {

    @Bean
    @Requires(env = "ai")
    DescriptionHumanizer actualHumanizer(ChatModel model) {
        return AiServices.builder(DescriptionHumanizer.class).chatModel(model).build();
    }

    @Bean
    @Requires(notEnv = "ai")
    DescriptionHumanizer dummyHumanizer() {
        return description -> description;
    }
}
