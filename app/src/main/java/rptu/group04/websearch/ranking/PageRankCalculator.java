package rptu.group04.websearch.ranking;

import org.ejml.simple.SimpleMatrix;
import rptu.group04.websearch.storage.DatabaseManager;

import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

public class PageRankCalculator {

    private DatabaseManager databaseManager;

    // Map DB docid -> matrix index
    private Map<Integer, Integer> docIdToIndex;

    // matrix index (0 to N-1)
    private int[] indexToDocId;

    private int n;  // count of crawled documents

    private final double alpha = 0.1;

    private final int maxIterations = 1000;

    private final double convergenceThreshold = 0.0001;

    public PageRankCalculator(String dbUrl, String username, String password) {
        databaseManager = new DatabaseManager(dbUrl, username, password);
    }

    public void calculateAndStorePageRank() throws SQLException {

        // load all crawled documents and builds mappings
        if (!loadDocumentMapping()) {
            System.err.println("[PageRank] No crawled documents found, aborting");
            return;
        }

        System.out.println("[PageRank] Building matrix M (N=" + n + ")...");
        SimpleMatrix M = buildTransitionMatrix();

        System.out.println("[PageRank] Starting power iteration with " + maxIterations + " max iterations...");
        SimpleMatrix p_vector = runPowerIteration(M);

        System.out.println("[PageRank] Storing page rank scores...");
        storePageRankScores(p_vector);

        System.out.println("[PageRank] Ranking finished and stored.");
    }

    private boolean loadDocumentMapping() throws SQLException {
        String sql = "SELECT docid FROM documents WHERE crawled_on_date IS NOT NULL ORDER BY docid";

        List<Integer> docIds = new ArrayList<>();
        docIdToIndex = new HashMap<>();

        try (Connection conn = databaseManager.connect(); PreparedStatement pstmt = conn.prepareStatement(sql); ResultSet rs = pstmt.executeQuery();) {
            while (rs.next()) {
                docIds.add(rs.getInt("docid"));
            }
        }

        this.n = docIds.size();
        if (n == 0) {
            return false;
        }

        indexToDocId = new int[n];

        for (int i = 0; i < n; i++) {
            int docId = docIds.get(i);
            docIdToIndex.put(docId, i);
            indexToDocId[i] = docId;
        }

        return true;
    }

    private SimpleMatrix buildTransitionMatrix() throws SQLException {
        SimpleMatrix A = new SimpleMatrix(n, n);

        Map<Integer, Integer> outLinkCounts = new HashMap<>();

        String sql = "SELECT from_docid, to_docid FROM links";

        try (Connection conn = databaseManager.connect(); PreparedStatement pstmt = conn.prepareStatement(sql); ResultSet rs = pstmt.executeQuery();) {
            while (rs.next()) {
                Integer fromIndex = docIdToIndex.get(rs.getInt("from_docid"));
                Integer toIndex = docIdToIndex.get(rs.getInt("to_docid"));

                // only links between already crawled docs
                if (fromIndex != null && toIndex != null) {
                    // A[i][j] = 1 <=> j -> i
                    A.set(toIndex, fromIndex, 1.0);
                    outLinkCounts.put(fromIndex, outLinkCounts.getOrDefault(fromIndex, 0) + 1);
                }
            }
        }

        // normalized matrix A = S
        SimpleMatrix S = A;
        for (int j = 0; j < n; j++) {
            int L_j = outLinkCounts.getOrDefault(j, 0);

            if (L_j > 0) {
                for (int i = 0; i < n; i++) {
                    S.set(i, j, S.get(i, j) / L_j);
                }
            } else {
                // dangling-node -> random jump
                for (int i = 0; i < n; i++) {
                    S.set(i, j, 1.0 / n);
                }
            }
        }

        // damp matrix for random jumps
        SimpleMatrix M = S.scale(1.0 - alpha);

        // add random jumps
        M = M.plus(SimpleMatrix.filled(n, n, (alpha / n)));

        return M;
    }

    private SimpleMatrix runPowerIteration(SimpleMatrix M) {
        SimpleMatrix p_vector = SimpleMatrix.filled(n, 1, 1.0 / n);

        for (int iter = 0; iter < maxIterations; iter++) {
            SimpleMatrix p_vector_new = M.mult(p_vector);

            double diff = p_vector_new.minus(p_vector).normF();

            p_vector = p_vector_new;

            if (diff < convergenceThreshold) {
                System.out.println("[PageRank] Converged to a diff of " + diff + "after " + iter + " iterations.");
                break;
            }
        }

        return p_vector;
    }

    private void storePageRankScores(SimpleMatrix p_vector) throws SQLException {
        String sql = "UPDATE documents SET pagerank_score = ? WHERE docid = ?";

        try (Connection conn = databaseManager.connect();
             PreparedStatement pstmt = conn.prepareStatement(sql);
        ) {
            for (int i = 0; i < n; i++) {
                int docId = indexToDocId[i];
                double score = p_vector.get(i, 0);

                pstmt.setDouble(1, score);
                pstmt.setInt(2, docId);
                pstmt.addBatch();
            }
            pstmt.executeBatch();
        }
    }
}
