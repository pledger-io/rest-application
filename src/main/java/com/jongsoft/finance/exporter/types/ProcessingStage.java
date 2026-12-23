package com.jongsoft.finance.exporter.types;

public enum ProcessingStage {
    CONFIGURATION,
    ACCOUNT_MAPPING,
    IMPORTING,
    MISSING_ACCOUNT,
    COMPLETED,
    FAILED
}
