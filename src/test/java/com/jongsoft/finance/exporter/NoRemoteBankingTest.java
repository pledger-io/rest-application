package com.jongsoft.finance.exporter;

import com.jongsoft.finance.RestTestSetup;
import com.jongsoft.finance.extension.PledgerContext;
import com.jongsoft.finance.extension.PledgerRequests;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

@DisplayName("Regression - No remote banking")
class NoRemoteBankingTest extends RestTestSetup {
    @Test
    @DisplayName("Remote banking should be disabled by default")
    void bankDiscoveryIsDisabledByDefault(PledgerContext context, PledgerRequests requests) {
        var owner = "bank-disabled@account.local";
        context.withUser(owner);
        requests.authenticate(owner);
        requests.bankConnections()
            .get("/accounts")
            .then()
            .statusCode(403);
    }
}
