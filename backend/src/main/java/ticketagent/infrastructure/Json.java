package ticketagent.infrastructure;

import com.fasterxml.jackson.annotation.JsonInclude;
import ticketagent.application.port.DecisionModel.Answer;
import ticketagent.application.port.DecisionModel.Question;
import ticketagent.domain.Progress;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.PropertyNamingStrategies;
import tools.jackson.databind.json.JsonMapper;

/** One format for the API, the database, the graph state and the models: snake_case and lower-case enum values. */
public final class Json {
    public static final JsonMapper MAPPER = JsonMapper.builder()
            .propertyNamingStrategy(PropertyNamingStrategies.SNAKE_CASE)
            .disable(DeserializationFeature.FAIL_ON_NULL_FOR_PRIMITIVES)
            // What a step did not change is not stored.
            .withConfigOverride(Progress.class, Json::skipNulls)
            .withConfigOverride(Question.class, Json::skipNulls)
            .withConfigOverride(Answer.class, Json::skipNulls)
            .build();

    private Json() {}

    private static void skipNulls(tools.jackson.databind.cfg.MutableConfigOverride type) {
        type.setInclude(JsonInclude.Value.construct(JsonInclude.Include.NON_NULL, JsonInclude.Include.NON_NULL));
    }
}
