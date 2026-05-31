package rptu.group04.websearch.storage;

import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;

public class FeatureDAO {
    private final String url;
    private final String user;
    private final String password;

    public FeatureDAO(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    // JDBC connection to PostgreSQL
    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    /**
     * Inserts features (terms and their frequencies) for a given document ID. Takes
     * care of re-crawling, updating frequencies.
     *
     * @param docId        the document ID (foreign key referencing documents table)
     * @param stemmedWords list of stemmed words extracted from the document
     */
    public int insertFeatures(int docId, ArrayList<String> stemmedWords) {
        // Count term frequencies
        Map<String, Integer> termFrequencyMap = new HashMap<>();
        for (String word : stemmedWords) {
            termFrequencyMap.put(word, termFrequencyMap.getOrDefault(word, 0) + 1);
        }

        // Compute total features (sum of term frequencies)
        int totalFeatures = termFrequencyMap.values().stream().mapToInt(Integer::intValue).sum();

        String sql = """
                INSERT INTO features (docid, term, term_frequency, score_model_tf, score_model_idf, score_model_tfidf, score_model_bm25)
                VALUES (?, ?, ?, ?, 0, 0, 0)
                ON CONFLICT (docid, term)
                DO UPDATE SET
                    term_frequency = EXCLUDED.term_frequency,
                    score_model_tf = EXCLUDED.score_model_tf
                """;

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            for (Map.Entry<String, Integer> entry : termFrequencyMap.entrySet()) {
                String term = entry.getKey();
                if (term != null) {
                    // Remove null bytes
                    term = term.replace("\u0000", "");
                }

                int freq = entry.getValue();
                double scoreModelTf = 1 + Math.log(freq);

                pstmt.setInt(1, docId);
                pstmt.setString(2, entry.getKey());
                pstmt.setInt(3, entry.getValue());
                pstmt.setDouble(4, scoreModelTf);
                pstmt.addBatch();
            }
            pstmt.executeBatch();
            System.out.println("[FeatureDAO] [insertFeatures] Inserted features for docid " + docId);

        } catch (SQLException e) {
            System.err.println("Error inserting features: " + e.getMessage());
            e.printStackTrace();
        }

        // Return total features
        return totalFeatures;
    }

    /**
     * Retrieves all features (terms and their frequencies) for a given document ID.
     * TODO: NOT-USED
     *
     * @param docId the document ID
     * @return a Map where keys are terms and values are their frequencies
     */
    public Map<String, Integer> getFeaturesByDocId(int docId) {
        Map<String, Integer> features = new HashMap<>();
        String sql = "SELECT term, term_frequency FROM features WHERE docid = ?";

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, docId);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    String term = rs.getString("term");
                    int frequency = rs.getInt("term_frequency");
                    features.put(term, frequency);
                }
            }
        } catch (SQLException e) {
            System.err.println("Error retrieving features for docid " + docId + ": " + e.getMessage());
            e.printStackTrace();
        }

        return features;
    }

    /**
     * Updates IDF after crawling.
     *
     * @param totalDocs the number of documents.
     */
    public void updateScores(int totalDocs) {
        if (totalDocs <= 0) {
            System.err.println("[FeatureDAO] updateScores: totalDocs <= 0.");
            return;
        }

        // Now using Common Table Expression (CTE)
        String sql = """
                    WITH TermCounts AS (
                        SELECT term, COUNT(DISTINCT docid) as df
                        FROM features
                        GROUP BY term
                    )
                    UPDATE features f
                    SET 
                        score_model_idf = 1.0 + LN(?::decimal / (tc.df + 1)),
                        score_model_tfidf = score_model_tf * (1.0 + LN(?::decimal / (tc.df + 1)))
                    FROM TermCounts tc
                    WHERE f.term = tc.term
                """;

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setInt(1, totalDocs);
            pstmt.setInt(2, totalDocs);

            int updatedRows = pstmt.executeUpdate();
            System.out.println("[FeatureDAO] [updateScores] Updated IDF and TF-IDF for " + updatedRows + " terms.");

        } catch (SQLException e) {
            System.err.println("Error updating scores: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Updates BM25 score crawling.
     *
     * @param totalDocs the number of documents.
     */
    public void updateScoresBM25(double k, double b, double averageTotalFeature, int totalDocs) {
        if (averageTotalFeature <= 0.0001) {
            System.err.println("[FeatureDAO] updateScoresBM25: averageTotalFeature <= 0.0001. Set to 1.0.");
            averageTotalFeature = 1.0;
        }

        String sql = """
            WITH TermStats AS (
                SELECT term, COUNT(DISTINCT docid) as df
                FROM features
                GROUP BY term
            )
            UPDATE features f
            SET score_model_bm25 = 
                GREATEST(LN( (?::decimal - ts.df + 0.5) / (ts.df + 0.5) ), 0.00001) * ( (f.term_frequency * (? + 1)) / (f.term_frequency + ? * (1 - ? + ? * (d.document_length / ?::decimal))) )
            FROM TermStats ts, documents d
            WHERE f.term = ts.term AND f.docid = d.docid
        """;

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            // bind parameters
            int idx = 1;
            pstmt.setInt(idx++, totalDocs);    // N (for IDF)
            pstmt.setDouble(idx++, k);         // k (for Zähler)
            pstmt.setDouble(idx++, k);         // k (for Nenner)
            pstmt.setDouble(idx++, b);         // b
            pstmt.setDouble(idx++, b);         // b
            pstmt.setDouble(idx++, averageTotalFeature); // avgdl

            int updated = pstmt.executeUpdate();
            System.out.println("[FeatureDAO] [updateScoresBM25] Updated BM25 via SQL for " + updated + " rows.");

        } catch (SQLException e) {
            System.err.println("Error updating BM25 scores: " + e.getMessage());
            e.printStackTrace();
        }

    }

    /**
     * Updates combined score using normalized (min/max normalization) BM25 and
     * PageRank.
     *
     * @param weightBM25 weight for BM25 (e.g., 0.7)
     * @param weightPR   weight for PageRank (e.g., 0.3)
     */
    public void updateScoresCombined(double weightBM25, double weightPR) {
        try (Connection conn = connect(); Statement stmt = conn.createStatement()) {
            // Fetch min/max for BM25
            ResultSet rsBM25 = stmt.executeQuery(
                    "SELECT MIN(score_model_bm25) AS min_bm25, MAX(score_model_bm25) AS max_bm25 FROM features");
            double minBM25 = 0, maxBM25 = 1;
            if (rsBM25.next()) {
                minBM25 = rsBM25.getDouble("min_bm25");
                maxBM25 = rsBM25.getDouble("max_bm25");
            }

            // Fetch min/max for PageRank
            ResultSet rsPR = stmt
                    .executeQuery("SELECT MIN(pagerank_score) AS min_pr, MAX(pagerank_score) AS max_pr FROM documents");
            double minPR = 0, maxPR = 1;
            if (rsPR.next()) {
                minPR = rsPR.getDouble("min_pr");
                maxPR = rsPR.getDouble("max_pr");
            }

            // Update combined score for each feature
            String sqlUpdate = """
                        UPDATE features f
                        SET score_model_combined =
                            ? * ((f.score_model_bm25 - ?) / NULLIF(? - ?, 0))
                            + ? * ((d.pagerank_score - ?) / NULLIF(? - ?, 0))
                        FROM documents d
                        WHERE f.docid = d.docid
                    """;

            try (PreparedStatement pstmt = conn.prepareStatement(sqlUpdate)) {
                pstmt.setDouble(1, weightBM25); // BM25 weight
                pstmt.setDouble(2, minBM25); // BM25 min
                pstmt.setDouble(3, maxBM25); // BM25 max
                pstmt.setDouble(4, minBM25); // BM25 min
                pstmt.setDouble(5, weightPR); // PageRank weight
                pstmt.setDouble(6, minPR); // PR min
                pstmt.setDouble(7, maxPR); // PR max
                pstmt.setDouble(8, minPR); // PR min

                int updated = pstmt.executeUpdate();
                System.out.println(
                        "[FeatureDAO] [updateScoresCombined] Updated combined score for " + updated + " features.");
            }

        } catch (SQLException e) {
            System.err.println("Error updating combined scores: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Ensures all important indexes exist (safe to call after every crawl). This
     * will not recreate existing indexes.
     */
    public void ensureIndexesExist() {
        String[] indexStatements = {
                // Index for term-based lookups (used by search queries)
                "CREATE INDEX IF NOT EXISTS idx_features_term_docid ON features(term, docid)",
                // Index to optimize sorting or filtering by TF-IDF
                "CREATE INDEX IF NOT EXISTS idx_features_tfidf ON features(score_model_tfidf DESC)"};

        try (Connection conn = connect(); Statement stmt = conn.createStatement()) {
            for (String sql : indexStatements) {
                stmt.execute(sql);
            }
            System.out.println("[FeatureDAO] [ensureIndexesExist] Verified or created indexes.");
        } catch (SQLException e) {
            System.err.println("Error ensuring indexes: " + e.getMessage());
            e.printStackTrace();
        }
    }


}
