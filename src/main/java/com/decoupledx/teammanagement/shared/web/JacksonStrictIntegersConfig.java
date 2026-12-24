package com.decoupledx.teammanagement.shared.web;

import org.springframework.boot.jackson.autoconfigure.JsonMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import tools.jackson.databind.cfg.CoercionAction;
import tools.jackson.databind.cfg.CoercionInputShape;

/**
 * JSON numbers bound to Integer/Long must BE integers: a fractional value
 * fails binding (surfaced as 422 VALIDATION_FAILED) instead of silently
 * truncating to the nearest whole number.
 */
@Configuration
class JacksonStrictIntegersConfig {

    @Bean
    JsonMapperBuilderCustomizer strictIntegerCoercion() {
        return builder -> {
            builder.withCoercionConfig(Integer.class, config ->
                    config.setCoercion(CoercionInputShape.Float, CoercionAction.Fail));
            builder.withCoercionConfig(Long.class, config ->
                    config.setCoercion(CoercionInputShape.Float, CoercionAction.Fail));
        };
    }
}
