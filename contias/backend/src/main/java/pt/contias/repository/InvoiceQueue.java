package pt.contias.repository;

import java.sql.SQLException;
import java.util.Optional;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.support.TransactionTemplate;

@Repository
public class InvoiceQueue {
    private final DataSource source;

    public InvoiceQueue(DataSource source) {
        this.source = source;
    }

    public void withNextJob(Consumer<InvoiceJob> process) throws SQLException {
        // A session lock spans independent commits and disappears on disconnect.
        try (var connection = source.getConnection()) {
            var session = new SingleConnectionDataSource(connection, true);
            var db = JdbcClient.create(session);
            var transaction = new TransactionTemplate(new JdbcTransactionManager(session));
            if (!db.sql("select pg_try_advisory_lock('invoice'::regclass::bigint)").query(Boolean.class).single()) {
                return;
            }
            try {
                claim(db, transaction).ifPresent(process);
            } finally {
                releaseLock(db);
            }
        }
    }

    private void releaseLock(JdbcClient db) {
        // An interrupted JDBC write can close the socket before the unlock completes.
        boolean interrupted = Thread.interrupted();
        try {
            db.sql("select pg_advisory_unlock('invoice'::regclass::bigint)").query(Boolean.class).single();
        } finally {
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private Optional<InvoiceJob> claim(JdbcClient db, TransactionTemplate transaction) {
        return db.sql("""
                update invoice i set status = 'PROCESSING'
                from (select id, status from invoice where status in ('PROCESSING', 'WAITING')
                      order by (status = 'PROCESSING') desc, created_at, id limit 1) candidate
                where i.id = candidate.id
                returning i.id, candidate.status = 'PROCESSING' as retry, i.extract_text
                """).query((row, index) -> new InvoiceJob(db, transaction, row.getLong("id"), row.getBoolean("retry"),
                        row.getString("extract_text"))).optional();
    }
}
