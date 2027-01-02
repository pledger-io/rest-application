package com.jongsoft.finance.suggestion.domain.service.ai;

import dev.langchain4j.service.V;

public interface ClassificationAgent {

    ClassificationDTO classifyTransaction(
            @V("description") String description,
            @V("from") String from,
            @V("to") String to,
            @V("amount") double amount,
            @V("date") String date);
}
