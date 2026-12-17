package com.tradex.flashtrade.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.PropertyNamingStrategies;
import com.fasterxml.jackson.databind.JsonSerializer;
import com.fasterxml.jackson.databind.SerializerProvider;
import com.fasterxml.jackson.core.JsonGenerator;
import com.fasterxml.jackson.databind.module.SimpleModule;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.converter.HttpMessageConverter;
import org.springframework.http.converter.json.Jackson2ObjectMapperBuilder;
import org.springframework.http.converter.json.MappingJackson2HttpMessageConverter;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

@Configuration
public class ApiJsonConfig {

    private static final Pattern USER_NAME_SUFFIX = Pattern.compile("(^|_)username$");
    private static final Pattern CAMEL_CASE_BOUNDARY = Pattern.compile("[a-z0-9][A-Z]");

    @Bean("objectMapper")
    @Primary
    static ObjectMapper objectMapper(Jackson2ObjectMapperBuilder builder) {
        return builder.build();
    }

    @Bean("apiObjectMapper")
    static ObjectMapper apiObjectMapper(@Qualifier("objectMapper") ObjectMapper objectMapper) {
        SimpleModule mapKeyModule = new SimpleModule();
        mapKeyModule.addKeySerializer(String.class, new JsonSerializer<>() {
            @Override
            public void serialize(String key, JsonGenerator generator, SerializerProvider serializers)
                    throws IOException {
                generator.writeFieldName(toApiMapKey(key));
            }
        });
        return objectMapper.copy()
                .setPropertyNamingStrategy(new ApiSnakeCaseStrategy())
                .registerModule(mapKeyModule);
    }

    @Bean
    OpenApiCustomizer apiSnakeCaseSchemaCustomizer() {
        return openApi -> {
            if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
                return;
            }
            openApi.getComponents().getSchemas().values().forEach(schema -> {
                Map<String, Schema> properties = schema.getProperties();
                if (properties == null || properties.isEmpty()) {
                    return;
                }
                Map<String, Schema> snakeCaseProperties = new LinkedHashMap<>();
                properties.forEach((name, property) ->
                        snakeCaseProperties.put(toApiFieldName(name), property));
                schema.setProperties(snakeCaseProperties);
                if (schema.getRequired() != null) {
                    List<String> snakeCaseRequired = new ArrayList<>();
                    for (Object name : schema.getRequired()) {
                        if (!(name instanceof String fieldName)) {
                            throw new IllegalStateException("OpenAPI required fields must be strings");
                        }
                        snakeCaseRequired.add(toApiFieldName(fieldName));
                    }
                    schema.setRequired(snakeCaseRequired);
                }
            });
        };
    }

    @Bean
    WebMvcConfigurer apiJsonWebMvcConfigurer(@Qualifier("apiObjectMapper") ObjectMapper apiObjectMapper) {
        return new WebMvcConfigurer() {
            @Override
            public void extendMessageConverters(List<HttpMessageConverter<?>> converters) {
                converters.stream()
                        .filter(MappingJackson2HttpMessageConverter.class::isInstance)
                        .map(MappingJackson2HttpMessageConverter.class::cast)
                        .forEach(converter -> converter.setObjectMapper(apiObjectMapper));
            }
        };
    }

    public static String toApiFieldName(String fieldName) {
        return new ApiSnakeCaseStrategy().translate(fieldName);
    }

    private static String toApiMapKey(String key) {
        if (!"username".equals(key) && !CAMEL_CASE_BOUNDARY.matcher(key).find()) {
            return key;
        }
        return toApiFieldName(key);
    }

    private static final class ApiSnakeCaseStrategy extends PropertyNamingStrategies.SnakeCaseStrategy {

        @Override
        public String translate(String input) {
            String snakeCase = super.translate(input);
            return USER_NAME_SUFFIX.matcher(snakeCase).replaceAll("$1user_name");
        }
    }
}
