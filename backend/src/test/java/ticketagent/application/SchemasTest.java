package ticketagent.application;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import ticketagent.domain.Action;
import ticketagent.domain.Category;
import ticketagent.domain.Decision;
import ticketagent.domain.Triage;
import ticketagent.infrastructure.Json;
import tools.jackson.databind.JsonNode;

/** The schema tells the model what to return and the type then reads it. They must not drift apart. */
class SchemasTest {

    @Test
    void schemasMatchTheTypes() {
        assertFields("triage", Triage.class);
        assertFields("decision", Decision.class);
        assertFields("independent_decision", Judges.IndependentDecision.class);
        assertFields("reply_verdict", Judges.ReplyVerdict.class);
        assertOptions(schema("triage").at("/properties/category"), Category.values());
        assertOptions(schema("decision").at("/properties/action"), Action.values());
        assertOptions(schema("independent_decision").at("/properties/correct_action"), Action.values());
        assertOptions(schema("reply_verdict").at("/properties/announced_action"), Action.values());
        assertOptions(schema("reply_verdict").at("/properties/answers_question"), Judges.YesNo.values());
        assertOptions(schema("reply_verdict").at("/$defs/Claim/properties/support"), Judges.Support.values());
    }

    private static JsonNode schema(String name) {
        return Json.MAPPER.readTree(SchemasTest.class.getResourceAsStream("/schemas/" + name + ".json"));
    }

    private static void assertFields(String name, Class<?> type) {
        List<String> fields = Arrays.stream(type.getRecordComponents())
                .map(field -> field.getName().replaceAll("([A-Z])", "_$1").toLowerCase())
                .toList();
        assertThat(schema(name).path("properties").propertyNames()).containsExactlyInAnyOrderElementsOf(fields);
    }

    private static void assertOptions(JsonNode field, Enum<?>... values) {
        assertThat(field.path("enum").valueStream().map(JsonNode::asString))
                .containsExactlyInAnyOrderElementsOf(Stream.of(values).map(Enum::toString).toList());
    }
}
