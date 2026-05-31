package rptu.group04.websearch.storage;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.SQLException;
import java.sql.ResultSet;
import java.util.HashMap;
import java.util.Map;
import java.util.Set;

public class ShingleDAO {

    private final String url;
    private final String user;
    private final String password;

    public ShingleDAO(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    // JDBC connection
    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    /**
     * Inserts shingles for a document. Shingles are treated as a SET (docid, shingle).
     */
    public void insertShingles(int docId, Set<String> shingles) {

        if (shingles == null || shingles.isEmpty()) {
            return;
        }

        String sql = """
            INSERT INTO shingles (docid, shingle)
            VALUES (?, ?)
            ON CONFLICT (docid, shingle) DO NOTHING
        """;

        try (Connection conn = connect();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            for (String shingle : shingles) {
                if (shingle != null) {
                    shingle = shingle.replace("\u0000", "");
                }

                pstmt.setInt(1, docId);
                pstmt.setString(2, shingle);
                pstmt.addBatch();
            }

            pstmt.executeBatch();
            System.out.println("[ShingleDAO] Inserted " + shingles.size() + " shingles for docid " + docId);

        } catch (SQLException e) {
            System.err.println("Error inserting shingles: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Computes exact Jaccard similarity for document pairs.
     * Old results are cleared before recomputation.
     */
    public void computeJaccardExact(int limitPairs) {

        String jaccardSQL = """
            WITH shingle_count AS (
                SELECT docid,
                       COUNT(DISTINCT shingle) AS cnt
                FROM shingles
                GROUP BY docid
            ),
            intersections AS (
                SELECT s1.docid AS doc1,
                       s2.docid AS doc2,
                       COUNT(DISTINCT s1.shingle) AS intersection
                FROM shingles s1
                JOIN shingles s2
                  ON s1.shingle = s2.shingle
                 AND s1.docid < s2.docid
                GROUP BY s1.docid, s2.docid
                LIMIT ?
            )
            INSERT INTO jaccard_exact (doc_id_1, doc_id_2, jaccard)
            SELECT i.doc1,
                   i.doc2,
                   i.intersection::float
                     / (c1.cnt + c2.cnt - i.intersection) AS jaccard
            FROM intersections i
            JOIN shingle_count c1 ON i.doc1 = c1.docid
            JOIN shingle_count c2 ON i.doc2 = c2.docid;
        """;

        try (Connection conn = connect();
             Statement stmt = conn.createStatement();
             PreparedStatement pstmt = conn.prepareStatement(jaccardSQL)) {

            // Clear old results to avoid duplicate-key violations
            stmt.executeUpdate("DELETE FROM jaccard_exact;");

            pstmt.setInt(1, limitPairs);
            pstmt.executeUpdate();

            System.out.println("[ShingleDAO] Computed exact Jaccard for document pairs");

        } catch (SQLException e) {
            System.err.println("Error computing Jaccard: " + e.getMessage());
            e.printStackTrace();
        }
    }
    
    
    public void computeMinHashSignatures(int n) {

        String sql = """
            INSERT INTO minhash_signatures (docid, hash_rank, hash_value)
            SELECT docid, hash_rank, hash_value
            FROM (
                SELECT
                    docid,
                    hash_value,
                    ROW_NUMBER() OVER (PARTITION BY docid ORDER BY hash_value) AS hash_rank
                FROM (
                    SELECT
                        docid,
                        (('x' || substr(md5(shingle), 1, 16))::bit(64)::bigint) AS hash_value
                    FROM shingles
                ) hashed
            ) ranked
            WHERE hash_rank <= ?;
        """;

        try (Connection conn = connect();
             Statement stmt = conn.createStatement();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            // Clear old signatures (important for re-runs)
            stmt.executeUpdate("DELETE FROM minhash_signatures;");

            pstmt.setInt(1, n);
            pstmt.executeUpdate();

            System.out.println("[ShingleDAO] Computed MinHash signatures with n = " + n);

        } catch (SQLException e) {
            System.err.println("Error computing MinHash signatures: " + e.getMessage());
            e.printStackTrace();
        }
    }


    public void runMinHashEvaluation() {

        int[] nValues = {1, 4, 16, 32};

        String statsSQL = """
            SELECT
                AVG(error) AS avg_error,
                PERCENTILE_CONT(0.5) WITHIN GROUP (ORDER BY error) AS median,
                PERCENTILE_CONT(0.25) WITHIN GROUP (ORDER BY error) AS q1,
                PERCENTILE_CONT(0.75) WITHIN GROUP (ORDER BY error) AS q3
            FROM (
                SELECT
                    ABS(je.jaccard - COALESCE(je2.jaccard_est, 0)) AS error
                FROM jaccard_exact je
                LEFT JOIN jaccard_estimated je2
                  ON je.doc_id_1 = je2.doc_id_1
                 AND je.doc_id_2 = je2.doc_id_2
            ) t;
        """;

        try (Connection conn = connect()) {

            System.out.println("n | avg | median | Q1 | Q3");
            System.out.println("----------------------------");

            for (int n : nValues) {

                // 1️ compute MinHash signatures
                computeMinHashSignatures(n);

                // 2️ compute statistics
                try (PreparedStatement ps = conn.prepareStatement(statsSQL);
                     ResultSet rs = ps.executeQuery()) {

                    if (rs.next()) {
                        System.out.printf(
                            "%2d | %.4f | %.4f | %.4f | %.4f%n",
                            n,
                            rs.getDouble("avg_error"),
                            rs.getDouble("median"),
                            rs.getDouble("q1"),
                            rs.getDouble("q3")
                        );
                    }
                }
            }

        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    
    /**
     * Uses the PostgreSQL UDF to fetch similar documents above a threshold.
     */
    public Map<Integer, Double> getSimilarDocuments(int docId, double theta) {
        Map<Integer, Double> results = new HashMap<>();

        String sql = "SELECT docid, jaccard FROM get_similar_documents(?, ?)";

        try (Connection conn = connect();
             PreparedStatement ps = conn.prepareStatement(sql)) {

            ps.setInt(1, docId);
            ps.setDouble(2, theta);

            try (ResultSet rs = ps.executeQuery()) {
                while (rs.next()) {
                    int similarDoc = rs.getInt("docid");
                    double sim = rs.getDouble("jaccard");
                    results.put(similarDoc, sim);
                }
            }

        } catch (SQLException e) {
            System.err.println("Error fetching similar documents: " + e.getMessage());
            e.printStackTrace();
        }

        return results;
    }
}














