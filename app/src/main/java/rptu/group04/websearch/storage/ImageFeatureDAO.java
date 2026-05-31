package rptu.group04.websearch.storage;

import java.sql.*;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class ImageFeatureDAO {
    private final String url;
    private final String user;
    private final String password;

    public ImageFeatureDAO(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    // Connect to PostgreSQL
    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    public void insertImageFeaturesBatch(int docId, List<ImageFeature> features) {
        if (features == null || features.isEmpty()) return;

        // in-memory deduplication
        Map<String, ImageFeature> uniqueImages = new HashMap<>();
        for (ImageFeature f : features) {
            if (f.src != null) {
                uniqueImages.put(f.src, f);
            }
        }

        String sql = """
                INSERT INTO image_features (docid, src, alt, vicinity_text)
                VALUES (?, ?, ?, ?)
                ON CONFLICT (docid, src)
                DO UPDATE SET alt = EXCLUDED.alt,
                              vicinity_text = EXCLUDED.vicinity_text
                """;

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {

            for (ImageFeature f : uniqueImages.values()) {
                pstmt.setInt(1, docId);
                pstmt.setString(2, f.src);
                pstmt.setString(3, f.alt);
                pstmt.setString(4, f.vicinityText);
                pstmt.addBatch(); // add batch
            }

            pstmt.executeBatch(); // send all at once

            // only one log per site
            System.out.println("[ImageFeatureDAO] Batch inserted " + uniqueImages.size() + " unique images for docid " + docId);

        } catch (SQLException e) {
            System.err.println("Error batch inserting image features: " + e.getMessage());
            e.printStackTrace();
        }
    }

    // Retrieve all image features for a document
    public ArrayList<ImageFeature> getImageFeaturesByDocId(int docId) {
        ArrayList<ImageFeature> images = new ArrayList<>();
        String sql = "SELECT src, alt, vicinity_text FROM image_features WHERE docid = ?";

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            pstmt.setInt(1, docId);
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    String src = rs.getString("src");
                    String alt = rs.getString("alt");
                    String vicinity = rs.getString("vicinity_text");
                    images.add(new ImageFeature(src, alt, vicinity));
                }
            }
        } catch (SQLException e) {
            System.err.println("Error retrieving image features: " + e.getMessage());
            e.printStackTrace();
        }

        return images;
    }

    // Simple POJO to store image features
    public static class ImageFeature {
        public String src;
        public String alt;
        public String vicinityText;

        public ImageFeature(String src, String alt, String vicinityText) {
            this.src = src;
            this.alt = alt;
            this.vicinityText = vicinityText;
        }
    }


    /**
     * Compute a simple relevance score for images based on a query term.
     * Searches the database directly for matching vicinity_text or alt text.
     *
     * @param queryTerms list of query terms
     * @param lambda     decay factor for exponential weighting
     * @param altWeight  weight for matches in alt text
     * @return map of image src to computed score
     */
    public java.util.Map<String, Double> computeScoresFromQuery(List<String> queryTerms, double lambda, double altWeight) {

        java.util.Map<String, Double> scores = new java.util.HashMap<>();

        String sql = "SELECT src, alt, vicinity_text FROM image_features";

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql); ResultSet rs = pstmt.executeQuery()) {

            while (rs.next()) {
                String src = rs.getString("src");
                String alt = rs.getString("alt");
                String vicinity = rs.getString("vicinity_text");

                double score = 0.0;

                // Vicinity scoring
                if (vicinity != null && !vicinity.isEmpty()) {
                    String[] terms = vicinity.split("\\s+");
                    int center = terms.length / 2;
                    for (int i = 0; i < terms.length; i++) {
                        String term = terms[i].toLowerCase();
                        if (queryTerms.contains(term)) {
                            score += Math.exp(-lambda * Math.abs(i - center));
                        }
                    }
                }

                // Alt text scoring
                if (alt != null && !alt.isEmpty()) {
                    String altLower = alt.toLowerCase();
                    for (String q : queryTerms) {
                        if (altLower.contains(q.toLowerCase())) {
                            score += altWeight;
                        }
                    }
                }

                if (score > 0) {
                    scores.put(src, score);
                }
            }

        } catch (SQLException e) {
            System.err.println("Error computing image scores: " + e.getMessage());
            e.printStackTrace();
        }

        return scores;
    }

}
