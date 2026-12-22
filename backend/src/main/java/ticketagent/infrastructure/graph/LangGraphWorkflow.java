package ticketagent.infrastructure.graph;

import static org.bsc.langgraph4j.action.AsyncEdgeAction.edge_async;
import static org.bsc.langgraph4j.action.AsyncNodeActionWithConfig.node_async;
import static ticketagent.domain.Node.CLOSE_SPAM;
import static ticketagent.domain.Node.DECIDE;
import static ticketagent.domain.Node.DRAFT;
import static ticketagent.domain.Node.END;
import static ticketagent.domain.Node.HUMAN_REVIEW;
import static ticketagent.domain.Node.INVESTIGATE;
import static ticketagent.domain.Node.JUDGE_DECISION;
import static ticketagent.domain.Node.JUDGE_REPLY;
import static ticketagent.domain.Node.SEND;
import static ticketagent.domain.Node.TRIAGE;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.bsc.langgraph4j.CompileConfig;
import org.bsc.langgraph4j.CompiledGraph;
import org.bsc.langgraph4j.GraphInput;
import org.bsc.langgraph4j.GraphResult;
import org.bsc.langgraph4j.GraphStateException;
import org.bsc.langgraph4j.RunnableConfig;
import org.bsc.langgraph4j.StateGraph;
import org.bsc.langgraph4j.action.InterruptibleAction;
import org.bsc.langgraph4j.action.InterruptionMetadata;
import org.bsc.langgraph4j.action.NodeActionWithConfig;
import org.bsc.langgraph4j.checkpoint.BaseCheckpointSaver;
import org.bsc.langgraph4j.serializer.StateSerializer;
import org.bsc.langgraph4j.serializer.plain_text.jackson.JacksonStateSerializer;
import ticketagent.application.RunContext;
import ticketagent.application.TicketSteps;
import ticketagent.application.port.Observation;
import ticketagent.application.port.Workflow;
import ticketagent.domain.Node;
import ticketagent.domain.Progress;
import ticketagent.domain.ReviewRequest;
import ticketagent.domain.Routing;

/** The workflow as a LangGraph4j graph. The state is saved after every step, so it survives a restart and a wait. */
public class LangGraphWorkflow implements Workflow {
    private static final String RUN = "run";

    /** What belongs to the run and not to the stored state. */
    private record Run(RunContext context, Listener listener) {}

    private final CompiledGraph<GraphState> graph;

    public LangGraphWorkflow(TicketSteps steps, BaseCheckpointSaver saver) {
        try {
            StateGraph<GraphState> workflow = new StateGraph<>(serializer());
            for (Node node : Node.values()) {
                if (node != END) {
                    workflow.addNode(node.toString(), node_async(
                            node == HUMAN_REVIEW ? new HumanReview(steps) : new StepAction(node, steps)));
                }
            }
            workflow.addEdge(StateGraph.START, TRIAGE.toString());
            route(workflow, TRIAGE, Routing::afterTriage, INVESTIGATE, HUMAN_REVIEW, CLOSE_SPAM);
            workflow.addEdge(INVESTIGATE.toString(), DECIDE.toString());
            workflow.addEdge(DECIDE.toString(), JUDGE_DECISION.toString());
            route(workflow, JUDGE_DECISION, Routing::afterDecisionJudge, DECIDE, DRAFT, HUMAN_REVIEW);
            workflow.addEdge(DRAFT.toString(), JUDGE_REPLY.toString());
            route(workflow, JUDGE_REPLY, Routing::afterReplyJudge, DRAFT, HUMAN_REVIEW, SEND);
            route(workflow, HUMAN_REVIEW, Routing::afterHuman, SEND, END);
            workflow.addEdge(SEND.toString(), StateGraph.END);
            workflow.addEdge(CLOSE_SPAM.toString(), StateGraph.END);
            graph = workflow.compile(
                    CompileConfig.builder().checkpointSaver(saver).releaseThread(false).build());
        } catch (GraphStateException error) {
            throw new IllegalStateException("The graph is built incorrectly", error);
        }
    }

    /** The storage must use the same state format. */
    public static StateSerializer<?> stateSerializer() {
        return serializer();
    }

    @Override
    public Result run(String ticketId, Message message, RunContext context, Listener listener) {
        RunnableConfig config = RunnableConfig.builder()
                .threadId(ticketId)
                .putMetadata(RUN, new Run(context, listener))
                .build();
        boolean started = graph.lastStateOf(config).isPresent();
        if (!started && context.answer() != null) {
            // Without the stored state the approval would apply to a newly made-up reply.
            throw new IllegalStateException("The saved ticket state is missing, the approval cannot be completed.");
        }
        GraphInput input = started ? GraphInput.resume() : GraphInput.args(GraphState.start(message));
        try {
            GraphResult result = graph.invokeSync(input, config);
            if (result.isInterruptionMetadata()) {
                InterruptionMetadata<GraphState> waiting = result.asInterruptionMetadata();
                Progress state = waiting.state().progress();
                return new Result(state, ReviewRequest.of(state));
            }
            GraphState last = result.asState();
            return new Result(last.progress(), null);
        } catch (RuntimeException error) {
            throw cause(error);
        }
    }

    private static class StepAction implements NodeActionWithConfig<GraphState> {
        private final Node node;
        private final TicketSteps steps;

        StepAction(Node node, TicketSteps steps) {
            this.node = node;
            this.steps = steps;
        }

        @Override
        public Map<String, Object> apply(GraphState state, RunnableConfig config) {
            Run run = runOf(config);
            run.listener().started(node);
            try (Observation span = run.context().observation().child(
                    Observation.Kind.SPAN, node.toString(), null)) {
                try {
                    Progress changes =
                            steps.run(node, run.context().within(span), state.ticket(), state.progress());
                    span.output(changes);
                    run.listener().finished(node, changes);
                    return GraphState.toMap(changes);
                } catch (RuntimeException error) {
                    span.failed(error.getMessage());
                    throw error;
                }
            }
        }
    }

    /** Until a human answers, the graph stops here and the state stays stored. */
    private static class HumanReview extends StepAction implements InterruptibleAction<GraphState> {
        HumanReview(TicketSteps steps) {
            super(HUMAN_REVIEW, steps);
        }

        @Override
        public Optional<InterruptionMetadata<GraphState>> interrupt(
                String nodeId, GraphState state, RunnableConfig config) {
            Run run = runOf(config);
            if (run.context().answer() != null) {
                return Optional.empty();
            }
            run.listener().started(HUMAN_REVIEW);
            return Optional.of(InterruptionMetadata.builder(HUMAN_REVIEW.toString(), state).build());
        }
    }

    private static Run runOf(RunnableConfig config) {
        return (Run) config.metadata(RUN).orElseThrow();
    }

    private static StateSerializer<GraphState> serializer() {
        return new JacksonStateSerializer<>(GraphState::new);
    }

    private static void route(
            StateGraph<GraphState> workflow, Node from, Function<Progress, Node> next, Node... targets)
            throws GraphStateException {
        Map<String, String> mappings = Arrays.stream(targets)
                .collect(Collectors.toMap(Node::toString, to -> to == END ? StateGraph.END : to.toString()));
        workflow.addConditionalEdges(
                from.toString(), edge_async(state -> next.apply(state.progress()).toString()), mappings);
    }

    /** The library wraps errors from steps. We want the original one. */
    private static RuntimeException cause(RuntimeException error) {
        Throwable cause = error;
        while (cause.getCause() != null
                && (cause instanceof java.util.concurrent.CompletionException
                        || cause instanceof java.util.concurrent.ExecutionException
                        || cause instanceof org.bsc.langgraph4j.GraphRunnerException)) {
            cause = cause.getCause();
        }
        return cause instanceof RuntimeException original ? original : new IllegalStateException(cause);
    }
}
