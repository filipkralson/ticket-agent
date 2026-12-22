package ticketagent.infrastructure.ai;

import java.util.List;
import java.util.Map;
import org.springframework.ai.document.Document;
import org.springframework.ai.embedding.EmbeddingModel;
import org.springframework.ai.ollama.OllamaEmbeddingModel;
import org.springframework.ai.ollama.api.OllamaApi;
import org.springframework.ai.ollama.api.OllamaEmbeddingOptions;
import org.springframework.ai.vectorstore.SearchRequest;
import org.springframework.ai.vectorstore.SimpleVectorStore;
import ticketagent.application.port.PolicySearch;
import ticketagent.domain.Article;

/** Rules in memory, searched by embeddings from the local Ollama. */
public class VectorPolicySearch implements PolicySearch {
    private final EmbeddingModel embeddings;
    private final List<Article> articles;
    private SimpleVectorStore store;

    public VectorPolicySearch(String ollamaUrl, List<Article> articles) {
        this.articles = articles;
        this.embeddings = OllamaEmbeddingModel.builder()
                .ollamaApi(OllamaApi.builder().baseUrl(ollamaUrl).build())
                // Runs on the CPU so that it does not push the chat model out of a small GPU.
                .options(OllamaEmbeddingOptions.builder().model("bge-m3").numGPU(0).build())
                .build();
    }

    @Override
    public List<Article> search(String query, int limit) {
        return store().similaritySearch(SearchRequest.builder().query(query).topK(limit).build()).stream()
                .map(document -> new Article(document.getId(), document.getText()))
                .toList();
    }

    /** Filled on the first search so that the application starts even without Ollama. */
    private synchronized SimpleVectorStore store() {
        if (store == null) {
            SimpleVectorStore filled = SimpleVectorStore.builder(embeddings).build();
            filled.add(articles.stream()
                    .map(article -> new Document(article.id(), article.text(), Map.of()))
                    .toList());
            store = filled;
        }
        return store;
    }
}
