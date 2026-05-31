package rptu.group04.websearch.storage;

import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class StatsDAO {
    private final String url;
    private final String user;
    private final String password;

    public StatsDAO(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    // --- Search Engine Management ---
    public void addSearchEngine(String engineUrl, String name) {
        String sql = "INSERT INTO search_engines (url, name) VALUES (?, ?) ON CONFLICT (url) DO NOTHING";
        try (Connection conn = connect();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, engineUrl);
            pstmt.setString(2, name);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public void toggleEngineStatus(int id, boolean isActive) {
        String sql = "UPDATE search_engines SET is_active = ? WHERE id = ?";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setBoolean(1, isActive);
            pstmt.setInt(2, id);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public void removeEngine(int id) {
        String sql = "DELETE FROM search_engines WHERE id = ?";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, id);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public List<PeerEngine> getAllEngines() {
        List<PeerEngine> engines = new ArrayList<>();
        String sql = "SELECT id, url, name, is_active, total_cw FROM search_engines";
        try (Connection conn = connect(); Statement stmt = conn.createStatement(); ResultSet rs = stmt.executeQuery(sql)) {
            while (rs.next()) {
                engines.add(new PeerEngine(
                        rs.getInt("id"),
                        rs.getString("url"),
                        rs.getString("name"),
                        rs.getBoolean("is_active"),
                        rs.getInt("total_cw")
                ));
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return engines;
    }
    // ---------------------------------

    // --- Config Management ---
    public void setConfigValue(String key, String value) {
        String sql = "INSERT INTO config (key, value) VALUES (?, ?) ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, key);
            pstmt.setString(2, value);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    public String getConfigValue(String key, String defaultValue) {
        String sql = "SELECT value FROM config WHERE key = ?";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, key);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) return rs.getString("value");
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return defaultValue;
    }
    // -------------------------

    // --- CORI Statistics Management ---
    public void updateStats(int engineId, int cw, Map<String, Integer> termDfs) {
        // update cw of the engine
        String updateCwSql = "UPDATE search_engines SET total_cw = ? WHERE id = ?";

        // insert/update term df's
        String insertStatSql = """
                    INSERT INTO term_stats (engine_id, term, df) VALUES (?, ?, ?)
                    ON CONFLICT (engine_id, term) DO UPDATE SET df = EXCLUDED.df
                """;

        try (Connection conn = connect()) {
            conn.setAutoCommit(false); // start transaction

            try (PreparedStatement pstmtCw = conn.prepareStatement(updateCwSql)) {
                pstmtCw.setInt(1, cw);
                pstmtCw.setInt(2, engineId);
                pstmtCw.executeUpdate();
            }

            if (termDfs != null && !termDfs.isEmpty()) {
                try (PreparedStatement pstmtStat = conn.prepareStatement(insertStatSql)) {
                    for (Map.Entry<String, Integer> entry : termDfs.entrySet()) {
                        pstmtStat.setInt(1, engineId);
                        pstmtStat.setString(2, entry.getKey());
                        pstmtStat.setInt(3, entry.getValue());
                        pstmtStat.addBatch();
                    }
                    pstmtStat.executeBatch();
                }
            }

            conn.commit();
        } catch (SQLException e) {
            e.printStackTrace();
        }

    }

    /**
     * Gets stats for CORI for a list of terms
     *
     * @return Map < EngineID, Map< Term, DF > >
     */
    public Map<Integer, Map<String, Integer>> getTermStatsForEngines(List<String> terms) {
        Map<Integer, Map<String, Integer>> stats = new HashMap<>();
        if (terms == null || terms.isEmpty()) return stats;

        String placeholders = String.join(",", java.util.Collections.nCopies(terms.size(), "?"));
        String sql = "SELECT engine_id, term, df FROM term_stats WHERE term IN (" + placeholders + ")";

        try (Connection conn = connect();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {
            int idx = 1;
            for (String t : terms) pstmt.setString(idx++, t);

            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    int eid = rs.getInt("engine_id");
                    String term = rs.getString("term");
                    int df = rs.getInt("df");

                    stats.computeIfAbsent(eid, k -> new HashMap<>()).put(term, df);
                }
            }
        } catch (SQLException e) {
            throw new RuntimeException(e);
        }

        return stats;
    }

    public static class PeerEngine {
        public int id;
        public String url;
        public String name;
        public boolean isActive;
        public int cw;

        public PeerEngine(int id, String url, String name, boolean isActive, int cw) {
            this.id = id;
            this.url = url;
            this.name = name;
            this.isActive = isActive;
            this.cw = cw;
        }
    }
}
