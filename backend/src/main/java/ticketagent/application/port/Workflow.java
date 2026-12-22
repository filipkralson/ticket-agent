package ticketagent.application.port;

import ticketagent.application.RunContext;
import ticketagent.domain.Node;
import ticketagent.domain.Progress;
import ticketagent.domain.ReviewRequest;

/** A graph that takes a ticket through all steps and saves its state after each one. */
public interface Workflow {

    interface Listener {
        void started(Node node);

        void finished(Node node, Progress changes);
    }

    /** @param review set when the graph stopped and waits for a human */
    record Result(Progress state, ReviewRequest review) {}

    /** Continues after the last finished step. If there is none, starts from the beginning. */
    Result run(String ticketId, Message message, RunContext context, Listener listener);

    record Message(String email, String text) {}
}
