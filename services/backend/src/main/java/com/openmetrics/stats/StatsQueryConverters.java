package com.openmetrics.stats;

import com.openmetrics.OnlyInRoles;
import com.openmetrics.Role;
import com.openmetrics.api.model.AggregateMetric;
import com.openmetrics.api.model.Dimension;
import com.openmetrics.api.model.PageSort;
import com.openmetrics.api.model.RangePreset;
import com.openmetrics.api.model.TimeseriesMetric;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.convert.converter.Converter;
import org.springframework.format.FormatterRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

/**
 * Binds the Stats API's enum query parameters by their contract values ({@code 30d}, {@code custom_events}) rather
 * than by the generated constant names ({@code _30D}, {@code CUSTOM_EVENTS}). An unknown value fails the conversion,
 * which the API answers with {@code 422 validation_failed} for that parameter.
 */
@Configuration(proxyBeanMethods = false)
@OnlyInRoles(Role.APP)
class StatsQueryConverters implements WebMvcConfigurer {

    @Override
    public void addFormatters(final FormatterRegistry registry) {
        registry.addConverter(String.class, RangePreset.class, (Converter<String, RangePreset>) RangePreset::fromValue);
        registry.addConverter(String.class, AggregateMetric.class,
                (Converter<String, AggregateMetric>) AggregateMetric::fromValue);
        registry.addConverter(String.class, TimeseriesMetric.class,
                (Converter<String, TimeseriesMetric>) TimeseriesMetric::fromValue);
        registry.addConverter(String.class, Dimension.class, (Converter<String, Dimension>) Dimension::fromValue);
        registry.addConverter(String.class, PageSort.class, (Converter<String, PageSort>) PageSort::fromValue);
    }
}
