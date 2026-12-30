package com.jongsoft.finance.exporter.domain.service.remotebank;

import com.jongsoft.finance.exporter.domain.model.ImporterConfiguration;

import io.micronaut.serde.annotation.Serdeable;

@Serdeable
public record RemoteBankConfiguration(long bankConnectionId, long bankLinkId)
        implements ImporterConfiguration {}
