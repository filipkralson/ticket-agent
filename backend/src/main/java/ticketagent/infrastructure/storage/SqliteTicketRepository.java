package ticketagent.infrastructure.storage;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.util.List;
import java.util.Optional;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.sqlite.SQLiteConfig;
import org.sqlite.SQLiteDataSource;
import ticketagent.application.port.TicketRepository;
import ticketagent.domain.Models;
import ticketagent.domain.Ticket;
import ticketagent.infrastructure.Json;

/** Tickets and settings in SQLite. LangGraph4j stores the graph state in the same file under the ticket ID. */
public class SqliteTicketRepository implements TicketRepository {
    private static final String MODELS = "models";

    private final JdbcClient db;

    public SqliteTicketRepository(DataSource dataSource) {
        db = JdbcClient.create(dataSource);
        db.sql("CREATE TABLE IF NOT EXISTS tickets (id TEXT PRIMARY KEY, record TEXT NOT NULL)").update();
        db.sql("CREATE TABLE IF NOT EXISTS settings (name TEXT PRIMARY KEY, value TEXT NOT NULL)").update();
    }

    public static HikariDataSource open(String path) {
        SQLiteConfig config = new SQLiteConfig();
        config.setJournalMode(SQLiteConfig.JournalMode.WAL);
        // Safe with WAL and does not wait for the disk on every write.
        config.setSynchronous(SQLiteConfig.SynchronousMode.NORMAL);
        config.setBusyTimeout(10_000);
        SQLiteDataSource dataSource = new SQLiteDataSource(config);
        dataSource.setUrl("jdbc:sqlite:" + path);
        // Closing the last connection flushes the WAL to disk. With a connection per operation every one would wait.
        HikariConfig pool = new HikariConfig();
        pool.setDataSource(dataSource);
        pool.setMaximumPoolSize(3);
        return new HikariDataSource(pool);
    }

    @Override
    public void save(Ticket ticket) {
        db.sql("INSERT OR REPLACE INTO tickets VALUES (?, ?)")
                .params(ticket.id(), Json.MAPPER.writeValueAsString(ticket))
                .update();
    }

    @Override
    public List<Ticket> all() {
        return db.sql("SELECT record FROM tickets").query(String.class).list().stream()
                .map(record -> Json.MAPPER.readValue(record, Ticket.class))
                .toList();
    }

    @Override
    public void saveModels(Models models) {
        db.sql("INSERT OR REPLACE INTO settings VALUES (?, ?)")
                .params(MODELS, Json.MAPPER.writeValueAsString(models))
                .update();
    }

    @Override
    public Optional<Models> models() {
        return db.sql("SELECT value FROM settings WHERE name = ?")
                .param(MODELS)
                .query(String.class)
                .optional()
                .map(value -> Json.MAPPER.readValue(value, Models.class));
    }
}
