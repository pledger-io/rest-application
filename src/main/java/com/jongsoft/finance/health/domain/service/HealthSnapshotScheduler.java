package com.jongsoft.finance.health.domain.service;

import com.jongsoft.finance.core.adapter.api.SettingProvider;
import com.jongsoft.finance.core.adapter.api.UserProvider;
import com.jongsoft.finance.core.domain.commands.InternalAuthenticationEvent;
import com.jongsoft.finance.health.domain.commands.ComputeHealth;

import io.micronaut.scheduling.annotation.Scheduled;

import jakarta.inject.Singleton;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.YearMonth;

@Singleton
class HealthSnapshotScheduler {

    private final Logger logger;
    private final UserProvider userProvider;
    private final SettingProvider settingProvider;

    HealthSnapshotScheduler(UserProvider userProvider, SettingProvider settingProvider) {
        this.userProvider = userProvider;
        this.settingProvider = settingProvider;
        logger = LoggerFactory.getLogger(HealthSnapshotCalculator.class);
    }

    @Scheduled(cron = "${application.schedules.finance-health.previous.cron}")
    void analyzePreviousMonth() {
        YearMonth targetMonth =
                YearMonth.now().minusMonths(settingProvider.getFinancialHealthLag());

        logger.info("Running financial health computations for {}.", targetMonth);
        for (var user : userProvider.lookup()) {
            InternalAuthenticationEvent.authenticate(user.getUsername().email());
            ComputeHealth.computeHealth(targetMonth);
        }
    }
}
