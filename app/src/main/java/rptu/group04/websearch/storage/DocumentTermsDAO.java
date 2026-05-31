package rptu.group04.websearch.storage;

import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

public class DocumentTermsDAO {

    private final String url;
    private final String user;
    private final String password;

    // Configuration rare word logic
    private static final int RARE_TERM_THRESHOLD = 3;
    private static final int FREQUENCY_MULTIPLIER = 5;


    public DocumentTermsDAO(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    private Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    /**
     * Save original terms as individual rows
     */
    public void saveOriginalTerms(int docId, ArrayList<String> words) {
        String sql = """
                    INSERT INTO document_terms (docid, term)
                    VALUES (?, ?)
                    ON CONFLICT (docid, term) DO NOTHING
                """;

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            for (String word : words) {
                pstmt.setInt(1, docId);
                pstmt.setString(2, word);
                pstmt.addBatch();
            }
            pstmt.executeBatch();
        } catch (SQLException e) {
            e.printStackTrace();
        }
    }

    /**
     * Get all terms for a document
     */
    public ArrayList<String> getOriginalTerms(int docId) {
        ArrayList<String> result = new ArrayList<>();
        String sql = "SELECT term FROM document_terms WHERE docid = ? ORDER BY term";

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, docId);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    result.add(rs.getString("term"));
                }
            }
        } catch (SQLException e) {
            e.printStackTrace();
        }
        return result;
    }

    /**
     * Suggest the single most likely corrected query based on original terms
     */
    public String suggestBestSpelling(List<String> keywords, int maxDistance) {
        ArrayList<String> bestTerms = new ArrayList<>();

        try (Connection conn = connect()) {
            for (String term : keywords) {
                int currentFreq = getTermFrequency(conn, term);

                if (currentFreq >= RARE_TERM_THRESHOLD) {
                    bestTerms.add(term);
                    continue;
                }

                String bestAlternative = findBetterAlternative(conn, term, currentFreq, maxDistance);

                bestTerms.add(Objects.requireNonNullElse(bestAlternative, term));
            }

        } catch (SQLException e) {
            e.printStackTrace();
            return String.join(" ", keywords); // Fallback
        }

        return String.join(" ", bestTerms);
    }

    /**
     * Gets number of documents a term is occurring in (document frequency)
     */
    private int getTermFrequency(Connection conn, String term) throws SQLException {
        // COUNT(*) gets count of terms, because (docid, term) is primary key
        String sql = "SELECT COUNT(*) FROM document_terms WHERE term = ?";
        try (PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, term);
            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        }
        return 0;
    }

    /**
     * Finds alternative similar to term, but much more often occurring
     */
    private String findBetterAlternative(Connection conn, String term, int currentFreq, int maxDistance) throws SQLException {
        String sql = """
                    SELECT term, COUNT(*) AS frequency
                    FROM document_terms
                    WHERE length(term) BETWEEN ? AND ? 
                    AND levenshtein(term, ?) <= ?
                    GROUP BY term
                    HAVING COUNT(*) > ?
                    ORDER BY frequency DESC, levenshtein(term, ?) ASC
                    LIMIT 1
                """;

        // Adjustment: If current term is not found in database, set min frequence theshold to 0 (always use similar term)
        int minFreqThreshold;

        if (currentFreq == 0) minFreqThreshold = 0;
        else minFreqThreshold = Math.max(RARE_TERM_THRESHOLD, currentFreq * FREQUENCY_MULTIPLIER);

        int len = term.length();

        try (PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, Math.max(0, len - maxDistance));
            pstmt.setInt(2, len + maxDistance);

            // Levenshtein parameter
            pstmt.setString(3, term);
            pstmt.setInt(4, maxDistance);

            pstmt.setInt(5, minFreqThreshold);
            pstmt.setString(6, term);

            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getString("term");
                }
            }
        }

        return null;
    }
}
