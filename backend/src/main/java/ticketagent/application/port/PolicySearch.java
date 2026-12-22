package ticketagent.application.port;

import java.util.List;
import ticketagent.domain.Article;

/** Search for rules by meaning. */
public interface PolicySearch {
    List<Article> search(String query, int limit);
}
