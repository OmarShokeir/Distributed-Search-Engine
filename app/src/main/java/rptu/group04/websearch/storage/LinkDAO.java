package rptu.group04.websearch.storage;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.util.Set;

public class LinkDAO {
    private final String url;
    private final String user;
    private final String password;

    public LinkDAO(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    public void insertLinks(int fromDocId, Set<Integer> toDocIds) {
        if (toDocIds == null || toDocIds.isEmpty()) {
            return;
        }

        String sql = "INSERT INTO links (from_docid, to_docid) VALUES (?, ?) ON CONFLICT (from_docid, to_docid) DO NOTHING";

        try (Connection conn = connect();
             PreparedStatement pstmt = conn.prepareStatement(sql)) {

            for (Integer toDocId : toDocIds) {
                if (fromDocId == toDocId) {
                    continue;
                }

                pstmt.setInt(1, fromDocId);
                pstmt.setInt(2, toDocId);
                pstmt.addBatch();
            }

            // execute batch all at once
            pstmt.executeBatch();

        } catch (SQLException e) {
            throw new RuntimeException(e);
        }
    }
}
