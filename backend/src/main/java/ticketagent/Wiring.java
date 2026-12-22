package ticketagent;

import com.langfuse.client.LangfuseClient;
import io.opentelemetry.exporter.otlp.http.trace.OtlpHttpSpanExporter;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Base64;
import java.util.concurrent.Executors;
import javax.sql.DataSource;
import org.bsc.langgraph4j.checkpoint.MemorySaver;
import org.bsc.langgraph4j.checkpoint.SQLiteSaver;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.ApplicationListener;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.converter.json.JacksonJsonHttpMessageConverter;
import org.springframework.web.client.RestClient;
import ticketagent.application.Agent;
import ticketagent.application.Deciders;
import ticketagent.application.EvaluationService;
import ticketagent.application.Facts;
import ticketagent.application.Judges;
import ticketagent.application.ModelChoice;
import ticketagent.application.Prompts;
import ticketagent.application.TicketService;
import ticketagent.application.TicketSteps;
import ticketagent.application.port.DecisionModel;
import ticketagent.application.port.LanguageModel;
import ticketagent.application.port.ModelCatalog;
import ticketagent.application.port.PolicySearch;
import ticketagent.application.port.PromptRepository;
import ticketagent.application.port.Shop;
import ticketagent.application.port.TicketRepository;
import ticketagent.application.port.Tracing;
import ticketagent.application.port.Workflow;
import ticketagent.infrastructure.Json;
import ticketagent.infrastructure.ai.GeminiDecisionModel;
import ticketagent.infrastructure.ai.LiteLlmCatalog;
import ticketagent.infrastructure.ai.SpringAiLanguageModel;
import ticketagent.infrastructure.ai.VectorPolicySearch;
import ticketagent.infrastructure.graph.LangGraphWorkflow;
import ticketagent.infrastructure.langfuse.LangfuseOff;
import ticketagent.infrastructure.langfuse.LangfusePrompts;
import ticketagent.infrastructure.langfuse.LangfuseTracing;
import ticketagent.infrastructure.shop.DemoShop;
import ticketagent.infrastructure.storage.SqliteTicketRepository;
import tools.jackson.databind.json.JsonMapper;

/**
 * The only place where the layers meet. The domain and the application layer know nothing about Spring,
 * so they are assembled here and not by annotations inside them.
 */
@Configuration
class Wiring {

    @Bean
    JsonMapper jsonMapper() {
        return Json.MAPPER;
    }

    // --- infrastructure ---

    @Bean
    Shop shop() {
        return new DemoShop();
    }

    @Bean
    DataSource dataSource(Settings settings) {
        return SqliteTicketRepository.open(settings.database());
    }

    @Bean
    TicketRepository ticketRepository(DataSource dataSource) {
        return new SqliteTicketRepository(dataSource);
    }

    @Bean
    LanguageModel languageModel(Settings settings) {
        return new SpringAiLanguageModel(settings.gateway().url(), settings.gateway().key());
    }

    @Bean
    DecisionModel decisionModel(Settings settings) {
        return new GeminiDecisionModel(
                gateway(settings, Duration.ofSeconds(15), "x-goog-api-key", settings.gateway().key()));
    }

    @Bean
    ModelCatalog modelCatalog(Settings settings) {
        return new LiteLlmCatalog(gateway(
                settings, Duration.ofSeconds(5), "Authorization", "Bearer " + settings.gateway().key()));
    }

    @Bean
    PolicySearch policySearch(Settings settings, Shop shop) {
        return new VectorPolicySearch(settings.ollamaUrl(), shop.articles());
    }

    @Bean
    PromptRepository promptRepository(Settings settings) {
        return settings.langfuse().enabled()
                ? new LangfusePrompts(langfuse(settings.langfuse()))
                : new LangfuseOff();
    }

    @Bean
    Tracing tracing(Settings settings) {
        Settings.Langfuse langfuse = settings.langfuse();
        if (!langfuse.enabled()) {
            return new LangfuseOff();
        }
        String keys = langfuse.publicKey() + ":" + langfuse.secretKey();
        OtlpHttpSpanExporter exporter = OtlpHttpSpanExporter.builder()
                .setEndpoint(langfuse.url() + "/api/public/otel/v1/traces")
                .addHeader("Authorization", "Basic "
                        + Base64.getEncoder().encodeToString(keys.getBytes(StandardCharsets.UTF_8)))
                .addHeader("x-langfuse-ingestion-version", "4")
                // While a model loads from disk Langfuse answers slowly and traces would be lost.
                .setTimeout(Duration.ofSeconds(30))
                .build();
        String projectUrl = langfuse.publicUrl().isBlank() ? null : langfuse.publicUrl() + "/project/ticket-agent";
        return new LangfuseTracing(langfuse(langfuse), exporter, projectUrl);
    }

    @Bean
    Workflow workflow(TicketSteps steps, DataSource dataSource) throws Exception {
        return new LangGraphWorkflow(steps, SQLiteSaver.builder()
                .datasource(dataSource)
                .stateSerializer(LangGraphWorkflow.stateSerializer())
                .createTables(true)
                .build());
    }

    // --- application layer ---

    @Bean
    Prompts prompts(PromptRepository repository) {
        return new Prompts(repository);
    }

    @Bean
    Facts facts(Shop shop, PolicySearch policies) {
        return new Facts(shop, policies);
    }

    @Bean
    Agent agent(LanguageModel model, Prompts prompts, Facts facts) {
        return new Agent(model, prompts, facts);
    }

    @Bean
    Judges judges(LanguageModel model, Prompts prompts) {
        return new Judges(model, prompts);
    }

    @Bean
    Deciders deciders(DecisionModel model) {
        return new Deciders(model);
    }

    @Bean
    TicketSteps ticketSteps(Agent agent, Judges judges, Deciders deciders, Shop shop) {
        return new TicketSteps(agent, judges, deciders, shop);
    }

    @Bean
    ModelChoice modelChoice(ModelCatalog catalog, TicketRepository repository, Settings settings) {
        return new ModelChoice(catalog, repository, settings.models(), settings.decisionModels());
    }

    @Bean
    TicketService ticketService(
            Workflow workflow,
            TicketRepository repository,
            Tracing tracing,
            Prompts prompts,
            ModelChoice models,
            Shop shop) {
        // One GPU: tickets go one at a time, the others wait in a queue. Shutdown does not wait for them,
        // after the start they continue from the stored state.
        var worker = Executors.newSingleThreadExecutor(
                Thread.ofPlatform().daemon().name("tickets").factory());
        return new TicketService(workflow, repository, tracing, prompts, models, shop, worker::execute);
    }

    @Bean
    EvaluationService evaluationService(
            Agent agent,
            Judges judges,
            Deciders deciders,
            Facts facts,
            Shop shop,
            Prompts prompts,
            Tracing tracing,
            TicketSteps steps) {
        return new EvaluationService(agent, judges, deciders, facts, shop, prompts, tracing,
                () -> new LangGraphWorkflow(steps, new MemorySaver()));
    }

    @Bean
    ApplicationListener<ApplicationReadyEvent> resumeAfterRestart(TicketService tickets) {
        return event -> tickets.resumeUnfinished();
    }

    private static LangfuseClient langfuse(Settings.Langfuse settings) {
        return LangfuseClient.builder()
                .url(settings.url())
                .credentials(settings.publicKey(), settings.secretKey())
                .timeout(30)
                .maxRetries(0)
                .build();
    }

    private static RestClient gateway(Settings settings, Duration timeout, String keyHeader, String key) {
        JdkClientHttpRequestFactory requests = new JdkClientHttpRequestFactory();
        requests.setReadTimeout(timeout);
        return RestClient.builder()
                .baseUrl(settings.gateway().url())
                .requestFactory(requests)
                .defaultHeader(keyHeader, key)
                .configureMessageConverters(converters ->
                        converters.registerDefaults()
                                .withJsonConverter(new JacksonJsonHttpMessageConverter(Json.MAPPER)))
                .build();
    }
}
