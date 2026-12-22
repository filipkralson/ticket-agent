package ticketagent.application.port;

import java.util.Map;
import ticketagent.application.RunContext;

/** A model that writes no text: for every question it returns a choice and its probability. */
public interface DecisionModel {

    /** @param criteria options and their meaning; null for a yes/no question */
    record Question(String type, String instructions, Map<String, String> criteria) {
        public static Question choice(String instructions, Map<String, String> criteria) {
            return new Question("choice", instructions, criteria);
        }

        public static Question yesNo(String instructions) {
            return new Question("noul", instructions, null);
        }
    }

    /** @param noul probability of “yes” for a yes/no question, otherwise null */
    record Answer(String choice, Double confidence, Double noul) {}

    /** The model did not answer. The workflow uses the LLM instead. */
    class UnavailableException extends RuntimeException {
        public UnavailableException(String message, Throwable cause) {
            super(message, cause);
        }
    }

    /** Question names must be plain ASCII, otherwise the API returns 400. */
    Map<String, Answer> ask(RunContext context, String input, Map<String, Question> questions)
            throws UnavailableException;
}
