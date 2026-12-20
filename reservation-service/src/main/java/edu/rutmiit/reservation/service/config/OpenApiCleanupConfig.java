package edu.rutmiit.reservation.service.config;

import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.parameters.Parameter;
import io.swagger.v3.oas.models.responses.ApiResponse;
import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.Map;

/**
 * Настройка OpenAPI, которая убирает техническое значение "##default" из Swagger UI.
 *
 * Swagger-аннотации используют "##default" как внутреннюю заглушку, когда defaultValue не задан.
 * В нашей версии springdoc эта заглушка иногда попадает в итоговую OpenAPI-схему и Swagger UI
 * подставляет ее в параметры запроса. Для пользователя это выглядит как настоящее значение,
 * хотя в бизнес-логике такого статуса или ID не существует.
 */
@Configuration
public class OpenApiCleanupConfig {

    private static final String SWAGGER_INTERNAL_DEFAULT = "##default";

    @Bean
    public OpenApiCustomizer removeSwaggerInternalDefaults() {
        return openApi -> {
            cleanComponentSchemas(openApi);
            cleanOperationSchemas(openApi);
        };
    }

    private void cleanComponentSchemas(OpenAPI openApi) {
        if (openApi.getComponents() == null || openApi.getComponents().getSchemas() == null) {
            return;
        }
        openApi.getComponents().getSchemas().values().forEach(this::cleanSchema);
    }

    private void cleanOperationSchemas(OpenAPI openApi) {
        if (openApi.getPaths() == null) {
            return;
        }
        openApi.getPaths().values().forEach(pathItem ->
                pathItem.readOperations().forEach(this::cleanOperation)
        );
    }

    private void cleanOperation(Operation operation) {
        if (operation.getParameters() != null) {
            operation.getParameters().forEach(this::cleanParameter);
        }
        if (operation.getRequestBody() != null) {
            cleanContent(operation.getRequestBody().getContent());
        }
        if (operation.getResponses() != null) {
            operation.getResponses().values().forEach(this::cleanResponse);
        }
    }

    private void cleanParameter(Parameter parameter) {
        cleanSchema(parameter.getSchema());
    }

    private void cleanResponse(ApiResponse response) {
        cleanContent(response.getContent());
    }

    private void cleanContent(Content content) {
        if (content == null) {
            return;
        }
        for (MediaType mediaType : content.values()) {
            cleanSchema(mediaType.getSchema());
        }
    }

    private void cleanSchema(Schema<?> schema) {
        if (schema == null) {
            return;
        }
        if (SWAGGER_INTERNAL_DEFAULT.equals(schema.getDefault())) {
            schema.setDefault(null);
        }
        cleanSchema(schema.getItems());
        Object additionalProperties = schema.getAdditionalProperties();
        if (additionalProperties instanceof Schema<?> additionalPropertiesSchema) {
            cleanSchema(additionalPropertiesSchema);
        }
        Map<String, Schema> properties = schema.getProperties();
        if (properties != null) {
            properties.values().forEach(this::cleanSchema);
        }
        if (schema.getAllOf() != null) {
            schema.getAllOf().forEach(this::cleanSchema);
        }
        if (schema.getAnyOf() != null) {
            schema.getAnyOf().forEach(this::cleanSchema);
        }
        if (schema.getOneOf() != null) {
            schema.getOneOf().forEach(this::cleanSchema);
        }
        cleanSchema(schema.getNot());
    }
}
