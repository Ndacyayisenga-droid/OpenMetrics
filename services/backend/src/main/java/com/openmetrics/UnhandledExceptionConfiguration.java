package com.openmetrics;

import java.util.List;
import java.util.Objects;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import tools.jackson.databind.json.JsonMapper;

/** Adds {@link UnhandledExceptionResolver} at the end of Spring MVC's exception resolvers. */
@Configuration(proxyBeanMethods = false)
class UnhandledExceptionConfiguration implements WebMvcConfigurer {

    private final JsonMapper jsonMapper;

    UnhandledExceptionConfiguration(final JsonMapper jsonMapper) {
        this.jsonMapper = Objects.requireNonNull(jsonMapper, "jsonMapper must not be null");
    }

    @Override
    public void extendHandlerExceptionResolvers(final List<HandlerExceptionResolver> resolvers) {
        resolvers.add(new UnhandledExceptionResolver(jsonMapper));
    }
}
