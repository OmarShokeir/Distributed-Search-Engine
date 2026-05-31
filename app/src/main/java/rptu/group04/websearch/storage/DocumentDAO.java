package rptu.group04.websearch.storage;

import rptu.group04.websearch.model.SearchResult;

import java.sql.*;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class DocumentDAO {
    private final String url;
    private final String user;
    private final String password;

    public DocumentDAO(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    // JDBC connection to PostreSQL
    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    /**
     * Inserts a new document into the documents table and returns its
     * auto-generated docid.
     *
     * @param url the URL of the document
     * @return the generated docid
     */
    public int findOrInsertDocument(String url) {
        String insertSql = """
                    INSERT INTO documents (url)
                    VALUES (?)
                    ON CONFLICT (url) DO NOTHING
                    RETURNING docid
                """;

        String selectSql = "SELECT docid FROM documents WHERE url = ?";

        try (Connection conn = connect();
             PreparedStatement insertStmt = conn.prepareStatement(insertSql);
             PreparedStatement selectStmt = conn.prepareStatement(selectSql)) {

            insertStmt.setString(1, url);

            ResultSet insertRs = insertStmt.executeQuery();

            // New doc.
            if (insertRs.next())
                return insertRs.getInt("docid");

            // If no insert occurred (duplicate), fetch existing docid
            selectStmt.setString(1, url);
            ResultSet selectRs = selectStmt.executeQuery();
            if (selectRs.next())
                return selectRs.getInt("docid");

        } catch (SQLException e) {
            System.err.println("Error inserting document: " + e.getMessage());
            e.printStackTrace();
        }
        return -1; // indicates failure
    }

    /**
     * Sets the crawled_on_date for a document to mark as crawled
     *
     * @param docId id of the document that should be marked
     */
    public void markAsCrawled(int docId) {
        String sql = "UPDATE documents SET crawled_on_date = CURRENT_TIMESTAMP WHERE docid = ?";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, docId);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Error marking docid " + docId + " as crawled: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Updates the title, description, and language fields of a document.
     *
     * @param docId       the document ID
     * @param title       the extracted title (nullable)
     * @param description the extracted description (nullable)
     * @param language    the detected language code (nullable)
     */
    public void updateMetadata(int docId, String title, String description, String language) {
        String sql = """
                    UPDATE documents
                    SET title = ?, description = ?, language = ?
                    WHERE docid = ?
                """;

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setString(1, title);
            pstmt.setString(2, description);
            pstmt.setString(3, language);
            pstmt.setInt(4, docId);

            pstmt.executeUpdate();

        } catch (SQLException e) {
            System.err.println("Error updating metadata for docid " + docId + ": " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Returns total number of documents which is useful for scorer.
     */
    public int getDocumentCount() {
        String sql = "SELECT COUNT(*) FROM documents WHERE crawled_on_date IS NOT NULL";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            ResultSet rs = pstmt.executeQuery();
            if (rs.next()) {
                return rs.getInt(1); // total number of crawled documents
            }
        } catch (SQLException e) {
            System.err.println("Error counting documents: " + e.getMessage());
            e.printStackTrace();
        }
        return 0; // fallback
    }

    /**
     * Helper method: fetch the URL for a given document ID.
     *
     * @param docId the document ID
     * @return the URL as a String, or "(unknown)" if not found
     */
    public String getUrlByDocId(int docId) {
        String urlResult = "(unknown)";
        String sql = "SELECT url FROM documents WHERE docid = ?";

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setInt(1, docId);
            ResultSet rs = pstmt.executeQuery();

            if (rs.next()) {
                urlResult = rs.getString("url");
            }

        } catch (SQLException e) {
            System.err.println("Error fetching URL for docid " + docId + ": " + e.getMessage());
        }

        return urlResult;
    }

    public Map<Integer, SearchResult> getResultsByIds(List<Integer> docIds) {
        Map<Integer, SearchResult> results = new HashMap<>();
        if (docIds == null || docIds.isEmpty()) {
            return results;
        }

        String sql = "SELECT docid, url, title, full_text FROM documents WHERE docid = ANY(?);";

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {

            Array sqlArray = conn.createArrayOf("integer", docIds.toArray());
            pstmt.setArray(1, sqlArray);

            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    int docId = rs.getInt("docid");
                    String url = rs.getString("url");
                    String title = rs.getString("title");
                    String text = rs.getString("full_text");

                    SearchResult result = new SearchResult(docId, url, title);
                    result.setFullText(text);
                    results.put(docId, result);
                }
            }
            sqlArray.free();

        } catch (SQLException e) {
            System.err.println("Error fetching documents by IDs: " + e.getMessage());
            e.printStackTrace();
        }
        return results;
    }

    /**
     * Returns the average total_features across all documents. If there are no
     * documents, returns 0.0.
     */
    public double getAverageTotalFeatures() {
        String sql = "SELECT AVG(document_length) AS avg_len FROM documents";
        try (Connection conn = connect();
             PreparedStatement pstmt = conn.prepareStatement(sql);
             ResultSet rs = pstmt.executeQuery()) {

            if (rs.next()) {
                // AVG() returns null if no rows; getDouble yields 0.0 then wasNull() can be
                // checked
                double avg = rs.getDouble("avg_len");
                if (rs.wasNull()) {
                    return 0.0;
                }
                return avg;
            }
        } catch (SQLException e) {
            System.err.println("Error getting average total_features: " + e.getMessage());
            e.printStackTrace();
        }
        return 0.0;
    }

    /**
     * Updates the total_features and document_length fields for a document.
     *
     * @param docId          the document ID
     * @param documentLength the new document_length value
     */
    public void updateDocumentStats(int docId, int documentLength) {
        String sql = """
                    UPDATE documents
                    SET document_length = ?
                    WHERE docid = ?
                """;

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {

            pstmt.setInt(1, documentLength);
            pstmt.setInt(2, docId);

            pstmt.executeUpdate();

        } catch (SQLException e) {
            System.err.println("Error updating stats for docid " + docId + ": " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * Updates the full text of a document saved in database
     *
     * @param docId    id of the document
     * @param fullText full text to be saved
     */
    public void updateFullText(int docId, String fullText) {
        String sql = "UPDATE documents SET full_text = ? WHERE docid = ?";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setString(1, fullText);
            pstmt.setInt(2, docId);
            pstmt.executeUpdate();
        } catch (SQLException e) {
            System.err.println("Error updating full_text for docid " + docId + ": " + e.getMessage());
        }
    }

}
