package ticketagent.application;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;
import ticketagent.application.port.LanguageModel;
import ticketagent.application.port.Observation;
import ticketagent.domain.Action;
import ticketagent.domain.Category;
import ticketagent.domain.Decision;
import ticketagent.domain.Triage;

/** A model that answers from a script instead of thinking. An exception in the script is thrown. */
public class ScriptedModel implements LanguageModel {
    private final Deque<Object> structured = new ArrayDeque<>();
    private final Deque<String> texts = new ArrayDeque<>();
    public final List<Request> requests = new ArrayList<>();

    public static ScriptedModel answering(Object... structured) {
        ScriptedModel model = new ScriptedModel();
        model.structured.addAll(Arrays.asList(structured));
        return model;
    }

    public ScriptedModel writing(String... replies) {
        texts.addAll(Arrays.asList(replies));
        return this;
    }

    public static Triage triage(Category category) {
        return new Triage("r", category);
    }

    public static Decision decision(Action action, int refund) {
        return new Decision("r", action, "1001", refund);
    }

    public static Decision justReply() {
        return decision(Action.REPLY_ONLY, 0);
    }

    public static Object judged(Action action) {
        return new Judges.IndependentDecision("r", "c", "e", action);
    }

    public static Object replyJudged(boolean ok, Action action) {
        Judges.Support support = ok ? Judges.Support.SUPPORTED : Judges.Support.CONTRADICTED;
        return new Judges.ReplyVerdict(List.of(new Judges.Claim("c", support)), action, Judges.YesNo.YES);
    }

    @Override
    public String text(RunContext context, Request request) {
        observe(context, request);
        return texts.remove();
    }

    @Override
    public <T> T structured(RunContext context, Request request, Class<T> type) {
        observe(context, request);
        Object next = structured.remove();
        if (next instanceof RuntimeException error) {
            throw error;
        }
        return type.cast(next);
    }

    /** An agent that always asks about order 1001. */
    @Override
    public List<ToolOutput> useTools(RunContext context, Request request, List<Tool> tools, int maxCalls) {
        observe(context, request);
        Tool tool = tools.stream().filter(t -> t.name().equals("get_order")).findFirst().orElseThrow();
        context.log("tool", "Calling tool get_order", "");
        return List.of(new ToolOutput(tool.name(), tool.run().apply("1001")));
    }

    private void observe(RunContext context, Request request) {
        requests.add(request);
        try (Observation span = context.observation().child(
                Observation.Kind.GENERATION, request.model(), request.system().text())) {
            span.prompt(request.system());
            Thread.sleep(2); // graph states are ordered by time with millisecond precision
        } catch (InterruptedException error) {
            throw new IllegalStateException(error);
        }
    }
}
