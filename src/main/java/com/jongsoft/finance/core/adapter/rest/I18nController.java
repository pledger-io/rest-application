package com.jongsoft.finance.core.adapter.rest;

import com.jongsoft.finance.rest.I18nApi;

import io.micronaut.http.annotation.Controller;

import jakarta.validation.constraints.NotNull;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.ResourceBundle;
import java.util.function.Function;
import java.util.stream.Collectors;

@Controller
class I18nController implements I18nApi {

    private final Logger logger = LoggerFactory.getLogger(I18nController.class);

    @Override
    public Map<String, @NotNull String> getTranslations(String languageCode) {
        logger.info("Get translations for language code {}.", languageCode);

        HashMap<String, String> translations = new HashMap<>();
        translations.putAll(loadBundle("i18n.messages", languageCode));
        translations.putAll(loadBundle("i18n.ValidationMessages", languageCode));

        return translations;
    }

    private Map<String, String> loadBundle(String bundle, String locale) {
        var resourceBundle = ResourceBundle.getBundle(
                bundle,
                Locale.forLanguageTag(locale),
                ResourceBundle.Control.getNoFallbackControl(
                        ResourceBundle.Control.FORMAT_PROPERTIES));

        return resourceBundle.keySet().stream()
                .collect(Collectors.toMap(Function.identity(), resourceBundle::getString));
    }
}
