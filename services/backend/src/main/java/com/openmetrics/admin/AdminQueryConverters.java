package com.openmetrics.admin;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.admin.model.SupportRange;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Binds the Admin API's enum query parameters by their contract values ({@code 30d}) rather than by the generated
 * constant names ({@code _30D}). An unknown value fails the conversion, which is answered with
 * {@code 422 validation_failed} for that parameter.
 */
@Configuration(proxyBeanMethods = false)
@OnlyInRoles(Role.APP)
class AdminQueryConverters implements WebMvcConfigurer {

    @Override
    public void addFormatters(final FormatterRegistry registry) {
        registry.addConverter(String.class, SupportRange.class,
                (Converter<String, SupportRange>) SupportRange::fromValue);
    }
}
