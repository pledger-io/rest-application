package com.jongsoft.finance.health.domain.service;

import static org.mockito.Mockito.*;
import static org.mockito.Mockito.mockStatic;

import com.jongsoft.finance.core.adapter.api.SettingProvider;
import com.jongsoft.finance.core.adapter.api.UserProvider;
import com.jongsoft.finance.core.domain.commands.InternalAuthenticationEvent;
import com.jongsoft.finance.core.domain.model.UserAccount;
import com.jongsoft.finance.core.value.UserIdentifier;
import com.jongsoft.finance.health.domain.commands.ComputeHealth;
import com.jongsoft.lang.Collections;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.mockito.MockedStatic;

import java.time.YearMonth;

@DisplayName("Unit - Financial health computation")
class HealthSnapshotSchedulerTest {

    @Test
    @DisplayName("Should create a financial health snapshot for the previous month")
    void analyzePreviousMonth() {
        UserProvider userProvider = mock(UserProvider.class);
        UserAccount user = mock(UserAccount.class);
        UserIdentifier userIdentifier = new UserIdentifier("user@example.com");
        SettingProvider settingProvider = mock(SettingProvider.class);

        when(settingProvider.getFinancialHealthLag()).thenReturn(2);
        when(user.getUsername()).thenReturn(userIdentifier);
        when(userProvider.lookup()).thenReturn(Collections.List(user));

        HealthSnapshotScheduler scheduler =
                new HealthSnapshotScheduler(userProvider, settingProvider);
        try (MockedStatic<InternalAuthenticationEvent> auth =
                        mockStatic(InternalAuthenticationEvent.class);
                MockedStatic<ComputeHealth> jobs = mockStatic(ComputeHealth.class)) {
            scheduler.analyzePreviousMonth();

            auth.verify(() -> InternalAuthenticationEvent.authenticate("user@example.com"));
            jobs.verify(() -> ComputeHealth.computeHealth(YearMonth.now().minusMonths(2)));
        }
    }
}
