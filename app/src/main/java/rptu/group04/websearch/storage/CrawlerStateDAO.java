package rptu.group04.websearch.storage;

import rptu.group04.websearch.crawler.UrlDepth;

import java.sql.*;
import java.util.Optional;

public class CrawlerStateDAO {
    private final String url;
    private final String user;
    private final String password;

    public CrawlerStateDAO(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }


    private Connection getConnection() throws SQLException {
        Connection c = DriverManager.getConnection(url, user, password);
        c.setTransactionIsolation(Connection.TRANSACTION_READ_COMMITTED);
        return c;
    }

    /**
     * Claims next queued URL
     *
     * @param workerId
     * @return Optional<UrlDepth>
     * @throws SQLException
     */
    public Optional<UrlDepth> claimNext(String workerId) throws SQLException {
        String selectSql = """
                SELECT id, url, depth
                FROM crawl_queue
                WHERE status = 'queued'
                ORDER BY enqueued_at
                FOR UPDATE SKIP LOCKED
                LIMIT 1;
                """;

        try (Connection c = getConnection()) {
            c.setAutoCommit(false);
            try (PreparedStatement ps = c.prepareStatement(selectSql, ResultSet.TYPE_FORWARD_ONLY, ResultSet.CONCUR_UPDATABLE)) {
                ResultSet rs = ps.executeQuery();
                if (!rs.next()) {
                    c.commit();
                    return Optional.empty();
                }

                int id = rs.getInt("id");
                String url = rs.getString("url");
                int depth = rs.getInt("depth");

                // update status to "in_progress"
                try (PreparedStatement upd = c.prepareStatement("UPDATE crawl_queue SET status='in_progress', claimed_by=?, claimed_at=now() WHERE id = ?")) {
                    upd.setString(1, workerId);
                    upd.setInt(2, id);
                    upd.executeUpdate();
                }

                c.commit();
                return Optional.of(new UrlDepth(url, depth));
            } catch (SQLException ex) {
                c.rollback();
                throw ex;
            } finally {
                c.setAutoCommit(true);
            }
        }
    }

    /**
     * Mark queue entry as done
     *
     * @param url
     * @throws SQLException
     */
    public void markDone(String url) throws SQLException {
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement("UPDATE crawl_queue SET status='done' WHERE url=?")) {
            ps.setString(1, url);
            ps.executeUpdate();
        }
    }

    /**
     * Add url to queue if not already queued
     *
     * @param url
     * @param depth
     * @throws SQLException
     */
    public void enqueueIfNew(String url, int depth) throws SQLException {
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO crawl_queue(url, depth) VALUES (?, ?) ON CONFLICT (url) DO NOTHING")) {
            ps.setString(1, url);
            ps.setInt(2, depth);
            ps.executeUpdate();
        }
    }

    /**
     * Marks url as visited
     *
     * @param url
     * @throws SQLException
     */
    public void markAsVisited(String url) throws SQLException {
        try (Connection c = getConnection();
             PreparedStatement ps = c.prepareStatement("INSERT INTO visited_urls(url, discovered_at) VALUES (?, now()) ON CONFLICT DO NOTHING")) {
            ps.setString(1, url);
            ps.executeUpdate();
        }
    }


}
