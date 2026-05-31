package rptu.group04.websearch.storage;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;

public class AdDAO {

    private final String url;
    private final String user;
    private final String password;

    public AdDAO(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    // JDBC connection
    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    /* ============================================================
       CUSTOMER
       ============================================================ */

    public int createCustomer(String name, String email) throws SQLException {
        String sql = """
            INSERT INTO ad_customers (name, email)
            VALUES (?, ?)
            RETURNING customer_id
        """;

        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setString(1, name);
            ps.setString(2, email);

            ResultSet rs = ps.executeQuery();
            rs.next();
            return rs.getInt(1);
        }
    }

    /* ============================================================
       ADS
       ============================================================ */

    public int createAd(
            int customerId,
            String targetUrl,
            String displayText,
            String imageUrl,
            double costPerClick,
            double totalBudget,
            List<String> ngrams
    ) throws SQLException {

        String adSql = """
            INSERT INTO ads (
                customer_id, target_url, display_text, image_url,
                cost_per_click, total_budget
            )
            VALUES (?, ?, ?, ?, ?, ?)
            RETURNING ad_id
        """;

        String ngramSql = """
            INSERT INTO ad_ngrams (ad_id, ngram)
            VALUES (?, ?)
        """;

        try (Connection conn = connect()) {
            conn.setAutoCommit(false);

            int adId;
            try (PreparedStatement ps = conn.prepareStatement(adSql)) {
                ps.setInt(1, customerId);
                ps.setString(2, targetUrl);
                ps.setString(3, displayText);
                ps.setString(4, imageUrl);
                ps.setDouble(5, costPerClick);
                ps.setDouble(6, totalBudget);

                ResultSet rs = ps.executeQuery();
                rs.next();
                adId = rs.getInt(1);
            }

            try (PreparedStatement ps = conn.prepareStatement(ngramSql)) {
                for (String ngram : ngrams) {
                    ps.setInt(1, adId);
                    ps.setString(2, ngram.toLowerCase());
                    ps.addBatch();
                }
                ps.executeBatch();
            }

            conn.commit();
            return adId;
        }
    }

    /* ============================================================
       AD RETRIEVAL & SCORING
       ============================================================ */

    public List<AdResult> findBestAds(List<String> queryNgrams, int k) throws SQLException {

        if (queryNgrams.isEmpty()) {
            return List.of();
        }

        String placeholders = String.join(",", queryNgrams.stream().map(q -> "?").toList());

        String sql = """
            SELECT
                a.ad_id,
                a.target_url,
                a.display_text,
                a.image_url,
                a.cost_per_click,
                COUNT(ag.ngram) AS match_count
            FROM ads a
            JOIN ad_ngrams ag ON a.ad_id = ag.ad_id
            WHERE
                a.is_active = TRUE
                AND a.spent_budget + a.cost_per_click <= a.total_budget
                AND ag.ngram IN (%s)
            GROUP BY a.ad_id
            ORDER BY match_count DESC, a.cost_per_click DESC
            LIMIT ?
        """.formatted(placeholders);

        List<AdResult> results = new ArrayList<>();

        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            int idx = 1;
            for (String q : queryNgrams) {
                ps.setString(idx++, q.toLowerCase());
            }
            ps.setInt(idx, k);

            ResultSet rs = ps.executeQuery();
            while (rs.next()) {
                results.add(new AdResult(
                        rs.getInt("ad_id"),
                        rs.getString("target_url"),
                        rs.getString("display_text"),
                        rs.getString("image_url"),
                        rs.getDouble("cost_per_click"),
                        rs.getInt("match_count")
                ));
            }
        }

        return results;
    }

    /* ============================================================
       CLICK TRACKING & BILLING (TRANSACTION SAFE)
       ============================================================ */

    public void registerClick(int adId, String query) throws SQLException {

        String insertClick = """
            INSERT INTO ad_clicks (ad_id, query)
            VALUES (?, ?)
        """;

        String updateBudget = """
            UPDATE ads
            SET spent_budget = spent_budget + cost_per_click
            WHERE ad_id = ?
              AND spent_budget + cost_per_click <= total_budget
        """;

        try (Connection conn = connect()) {
            conn.setAutoCommit(false);

            try (PreparedStatement ps1 = conn.prepareStatement(insertClick);
                 PreparedStatement ps2 = conn.prepareStatement(updateBudget)) {

                ps1.setInt(1, adId);
                ps1.setString(2, query);
                ps1.executeUpdate();

                ps2.setInt(1, adId);
                int updated = ps2.executeUpdate();

                if (updated == 0) {
                    conn.rollback();
                    throw new SQLException("Budget exceeded, click not billed.");
                }

                conn.commit();
            }
        }
    }

    /* ============================================================
       DTO
       ============================================================ */

    public static class AdResult {
        public final int adId;
        public final String targetUrl;
        public final String displayText;
        public final String imageUrl;
        public final double costPerClick;
        public final int score;

        public AdResult(int adId, String targetUrl, String displayText,
                        String imageUrl, double costPerClick, int score) {
            this.adId = adId;
            this.targetUrl = targetUrl;
            this.displayText = displayText;
            this.imageUrl = imageUrl;
            this.costPerClick = costPerClick;
            this.score = score;
        }
    }
    
    
    /* ============================================================
    Clicks and Re-targeting
    ============================================================ */
    public String registerClickAndGetTargetUrl(int adId, String query) throws SQLException {

        String selectSql = """
            SELECT target_url, cost_per_click, spent_budget, total_budget
            FROM ads
            WHERE ad_id = ?
            FOR UPDATE
        """;

        String insertClickSql = """
            INSERT INTO ad_clicks (ad_id, query)
            VALUES (?, ?)
        """;

        String updateBudgetSql = """
            UPDATE ads
            SET spent_budget = spent_budget + ?
            WHERE ad_id = ?
        """;

        try (Connection conn = connect()) {
            conn.setAutoCommit(false);

            String targetUrl;
            double cpc;
            double spent;
            double total;

            // lock ad row
            try (PreparedStatement ps = conn.prepareStatement(selectSql)) {
                ps.setInt(1, adId);
                ResultSet rs = ps.executeQuery();

                if (!rs.next()) {
                    conn.rollback();
                    return null;
                }

                targetUrl = rs.getString("target_url");
                cpc = rs.getDouble("cost_per_click");
                spent = rs.getDouble("spent_budget");
                total = rs.getDouble("total_budget");
            }

            // budget check
            if (spent + cpc > total) {
                conn.rollback();
                return null;
            }

            // insert click
            try (PreparedStatement ps = conn.prepareStatement(insertClickSql)) {
                ps.setInt(1, adId);
                ps.setString(2, query);
                ps.executeUpdate();
            }

            // deduct budget
            try (PreparedStatement ps = conn.prepareStatement(updateBudgetSql)) {
                ps.setDouble(1, cpc);
                ps.setInt(2, adId);
                ps.executeUpdate();
            }

            conn.commit();
            return targetUrl;
        }
    }

}
