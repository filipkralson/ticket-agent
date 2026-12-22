package ticketagent.infrastructure.graph;

import java.util.Map;
import org.bsc.langgraph4j.state.AgentState;
import ticketagent.application.port.Workflow.Message;
import ticketagent.domain.Progress;
import ticketagent.infrastructure.Json;
import tools.jackson.core.type.TypeReference;

/** The graph state. The map holds only JSON values, so it can be stored and read back completely after a restart. */
class GraphState extends AgentState {
    private static final String TICKET = "ticket";

    GraphState(Map<String, Object> data) {
        super(data);
    }

    static Map<String, Object> start(Message ticket) {
        return Map.of(TICKET, toMap(ticket));
    }

    static Map<String, Object> toMap(Object value) {
        return Json.MAPPER.convertValue(value, new TypeReference<>() {});
    }

    Message ticket() {
        return Json.MAPPER.convertValue(data().get(TICKET), Message.class);
    }

    Progress progress() {
        return Json.MAPPER.convertValue(data(), Progress.class);
    }
}
