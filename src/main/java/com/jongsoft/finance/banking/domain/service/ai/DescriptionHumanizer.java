package com.jongsoft.finance.banking.domain.service.ai;

import dev.langchain4j.service.UserMessage;
import dev.langchain4j.service.V;

public interface DescriptionHumanizer {

    @UserMessage("""
        Make the following transaction data human readable, your response should only contain a short description of the transaction. Your answer should:
    - preserve the original language
    - only contain human readable text (eg: groceries at, or shoe sopping at)

    {{description}}""")
    String humanize(@V("description") String description);
}
