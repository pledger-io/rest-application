package com.jongsoft.finance.suggestion.domain.service.ai;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

public record ClassificationDTO(
        @JsonProperty(required = true) String budget,
        @JsonProperty(required = true) String category,
        @JsonProperty(required = true) List<String> tags) {}
