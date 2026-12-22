package ticketagent.application;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import ticketagent.application.port.DecisionModel;
import ticketagent.application.port.LanguageModel;
import ticketagent.application.port.Observation;
import ticketagent.application.port.PromptRepository;
import ticketagent.application.port.Shop;
import ticketagent.domain.Event;
import ticketagent.domain.Models;
import ticketagent.domain.ReviewAnswer;
import ticketagent.infrastructure.langfuse.LangfuseOff;
import ticketagent.infrastructure.shop.DemoShop;

/** The application layer assembled without Spring, network and models. */
public class TestKit {
    public static final Models LLM = new Models("w", "j", "");
    public static final Models WITH_DECIDER = new Models("w", "j", "google/fake");

    public final Shop shop = new DemoShop();
    public final Prompts prompts;
    public final Judges judges;
    public final Deciders deciders;
    public final TicketSteps steps;
    public final List<Event> events = new ArrayList<>();

    public TestKit(LanguageModel worker, LanguageModel judge) {
        this(worker, judge, answering(Map.of()), new LangfuseOff());
    }

    public TestKit(LanguageModel worker, LanguageModel judge, DecisionModel decider, PromptRepository repository) {
        prompts = new Prompts(repository);
        judges = new Judges(judge, prompts);
        deciders = new Deciders(decider);
        Facts facts = new Facts(shop, (query, limit) -> shop.articles().subList(0, limit));
        steps = new TicketSteps(new Agent(worker, prompts, facts), judges, deciders, shop);
    }

    public RunContext context(Models models, ReviewAnswer answer) {
        return new RunContext(models, Prompts.PRODUCTION, Observation.NONE, events::add, answer);
    }

    /** Answers from the script and “no” to other questions. Without a script the model is unavailable. */
    static DecisionModel answering(Map<String, DecisionModel.Answer> script) {
        return (context, input, questions) -> {
            if (script.isEmpty()) {
                throw new DecisionModel.UnavailableException("503", null);
            }
            context.log("decision", "decided", "");
            Map<String, DecisionModel.Answer> answers = new LinkedHashMap<>();
            questions.keySet().forEach(name -> answers.put(
                    name, script.getOrDefault(name, new DecisionModel.Answer(null, null, 0.0))));
            return answers;
        };
    }

    static DecisionModel.Answer choice(String value, double confidence) {
        return new DecisionModel.Answer(value, confidence, null);
    }

    static DecisionModel.Answer yes(double probability) {
        return new DecisionModel.Answer(null, null, probability);
    }
}
