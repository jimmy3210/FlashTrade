package com.tradex.flashtrade.config;

import static org.assertj.core.api.Assertions.assertThat;

import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.media.StringSchema;
import org.junit.jupiter.api.Test;

import java.util.Map;

class ApiJsonConfigTest {

    @Test
    void apiMapperUsesSnakeCaseForDtoAndMapKeysWithoutChangingDefaultMapper() throws Exception {
        ObjectMapper defaultMapper = new ObjectMapper();
        ObjectMapper apiMapper = ApiJsonConfig.apiObjectMapper(defaultMapper);
        ApiPayload payload = new ApiPayload("trader-1", "Alice", "token", "admin");

        String apiJson = apiMapper.writeValueAsString(payload);

        assertThat(apiJson)
                .contains("\"user_id\"")
                .contains("\"user_name\"")
                .contains("\"access_token\"")
                .contains("\"operator_user_name\"");
        assertThat(defaultMapper.writeValueAsString(payload)).contains("\"accessToken\"");

        ApiPayload decoded = apiMapper.readValue(
                """
                {"user_id":"trader-1","user_name":"Alice","access_token":"token","operator_user_name":"admin"}
                """,
                ApiPayload.class);
        assertThat(decoded).isEqualTo(payload);

        String mapJson = apiMapper.writeValueAsString(
                Map.of(
                        "userId", "trader-1",
                        "nestedData", Map.of("traceId", "trace-1"),
                        "AAPL", Map.of("marketValue", 10)));
        assertThat(mapJson).contains("\"user_id\"").contains("\"nested_data\"")
                .contains("\"trace_id\"").contains("\"AAPL\"").contains("\"market_value\"");

        Map<?, ?> decodedMap = apiMapper.readValue(
                """
                {"user_id":"trader-1","nested_data":{"trace_id":"trace-1"}}
                """,
                Map.class);
        assertThat(decodedMap.get("user_id")).isEqualTo("trader-1");
        assertThat(decodedMap.get("nested_data")).isEqualTo(Map.of("trace_id", "trace-1"));
    }

    @Test
    void validationFieldNamesUseApiSnakeCase() {
        assertThat(ApiJsonConfig.toApiFieldName("username")).isEqualTo("user_name");
        assertThat(ApiJsonConfig.toApiFieldName("operatorUsername")).isEqualTo("operator_user_name");
    }

    @Test
    void openApiSchemasUseTheSameSnakeCaseFieldNames() {
        Schema<?> schema = new Schema<>()
                .addProperty("userId", new StringSchema())
                .addProperty("username", new StringSchema())
                .addRequiredItem("username");
        OpenAPI openApi = new OpenAPI().components(
                new Components().addSchemas("Profile", schema));

        new ApiJsonConfig().apiSnakeCaseSchemaCustomizer().customise(openApi);

        assertThat(schema.getProperties()).containsKeys("user_id", "user_name");
        assertThat(schema.getRequired()).containsExactly("user_name");
    }

    private record ApiPayload(
            String userId,
            String username,
            String accessToken,
            String operatorUsername) {}
}
