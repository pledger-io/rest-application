package com.jongsoft.finance.exporter.domain.service;

import com.jongsoft.finance.core.adapter.api.StorageService;
import com.jongsoft.finance.exporter.domain.model.BatchImportConfig;
import com.jongsoft.finance.exporter.domain.model.ImportPreferences;

import io.micronaut.serde.ObjectMapper;

import java.io.IOException;

/// Bank jobs use the configuration saved for the link instead of requesting CSV settings.
public abstract class BankImportProvider implements ImporterProvider<ImportPreferences> {
    private final StorageService storage;
    private final ObjectMapper objectMapper;

    protected BankImportProvider(StorageService storage, ObjectMapper objectMapper) {
        this.storage = storage;
        this.objectMapper = objectMapper;
    }

    @Override
    public String getImporterType() {
        return "Bank";
    }

    @Override
    public ImportPreferences loadConfiguration(BatchImportConfig config) {
        var data = storage.read(config.getFileCode())
                .getOrThrow(() -> new IllegalStateException("Missing bank import preferences."));
        try {
            return objectMapper.readValue(data, ImportPreferences.class);
        } catch (IOException e) {
            throw new IllegalStateException("Invalid bank import preferences.", e);
        }
    }
}
