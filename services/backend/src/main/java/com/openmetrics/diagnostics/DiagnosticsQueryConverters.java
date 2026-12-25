package com.openmetrics.diagnostics;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.model.DiagnosticOutcome;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Binds the Diagnostics API's {@code outcome} query parameter by its contract values ({@code rejected},
 * {@code warned}) rather than by the generated constant names. An unknown value fails the conversion, which the API
 * answers with {@code 422 validation_failed} for that parameter.
 */
@Configuration(proxyBeanMethods = false)
@OnlyInRoles(Role.APP)
class DiagnosticsQueryConverters implements WebMvcConfigurer {

    @Override
    public void addFormatters(final FormatterRegistry registry) {
        registry.addConverter(String.class, DiagnosticOutcome.class,
                (Converter<String, DiagnosticOutcome>) DiagnosticOutcome::fromValue);
    }
}
