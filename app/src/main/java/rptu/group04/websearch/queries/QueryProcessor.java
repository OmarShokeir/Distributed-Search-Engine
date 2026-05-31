package rptu.group04.websearch.queries;

import java.sql.*;
import java.util.*;

public class QueryProcessor {
    // NOTE ON SQL-INJECTION SAFETY:
    // This query is safe from SQL injection because all user-controlled values
    // (search terms, term count, and limit 'k') are bound using parameterized
    // placeholders (?) (Which means its a data not a code) in a PreparedStatement.
    // The only dynamic SQL constructed is the number of placeholders in the
    // IN (...) clause, which is derived from terms.size() and never from
    // raw user input. No SQL keywords, operators, or identifiers are ever
    // constructed using untrusted data. As a result, all user input is treated
    // strictly as data rather than executable SQL.

    private final String url;
    private final String user;
    private final String password;

    public QueryProcessor(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    // JDBC connection to PostgreSQL
    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    // public interface (List<String>)

    /**
     * CLI helper: combined score, language "ALL"
     */
    public List<Map.Entry<Integer, Double>> queryDocuments(List<String> terms, int k, boolean conjunctive) {
        return queryExpanded(toGroups(terms), k, 3, conjunctive, "ALL");
    }

    /**
     * JSON Api helper: selects view by id
     */
    public List<Map.Entry<Integer, Double>> queryDocuments(List<String> terms, int k, int scoreType, boolean conjunctive, String language) {
        return queryExpanded(toGroups(terms), k, scoreType, conjunctive, language);
    }

    /**
     * Executes a search query on a specified scoring view (TF*IDF, BM25, or
     * combined score) and returns the top-k documents with their aggregated scores.
     *
     * @param termGroups  the list of query terms to search for
     * @param k           the maximum number of results to return
     * @param conjunctive if true, only documents containing all query terms are
     *                    returned (AND query); if false, documents containing any
     *                    of the terms are returned (OR query)
     * @param scoreType   score type (1->tfidf, 2->bm25, 3->combined)
     * @param language    language the website should be
     * @return a list of document IDs and their corresponding scores, ordered by
     * descending score
     */
    public List<Map.Entry<Integer, Double>> queryExpanded(List<Set<String>> termGroups, int k, int scoreType,
                                                          boolean conjunctive, String language) {

        System.out.println("termGroups:     " + termGroups);
        System.out.println("k:              " + k);
        System.out.println("conjunctive:    " + conjunctive);
        System.out.println("scoreType:      " + scoreType);
        System.out.println("language:       " + language);

        // Map scoreType to View Name
        String viewName = getViewName(scoreType);

        List<Map.Entry<Integer, Double>> results = new ArrayList<>();

        // validation
        if (termGroups == null || termGroups.isEmpty()) {
            return results;
        }
        // validate view name (using the function now, can't occur)
        if (!Set.of("features_tfidf", "features_bm25", "features_combined").contains(viewName)) {
            System.err.println("Invalid view name: " + viewName);
            return results;
        }
        // validate k
        if (k <= 0) k = 20;
        // validate language
        if (language != null && !language.isBlank() && !Set.of("DE", "EN", "ALL").contains(language.toUpperCase())) {
            System.err.println("Invalid language " + language);
            return results;
        }

        // flatten groups
        Set<String> allUniqueTerms = new HashSet<>();
        for (Set<String> group : termGroups) {
            allUniqueTerms.addAll(group);
        }
        if (allUniqueTerms.isEmpty()) return results;

        List<String> flatTermList = new ArrayList<>(allUniqueTerms);
        String wherePlaceholders = String.join(", ", Collections.nCopies(flatTermList.size(), "?"));

        StringBuilder sql = new StringBuilder();
        sql.append("SELECT v.docid, SUM(score) AS score ")
                .append("FROM ").append(viewName).append(" v ")
                .append("JOIN documents d ON v.docid = d.docid ")
                .append("WHERE term IN (").append(wherePlaceholders).append(") ")
                .append("AND d.crawled_on_date IS NOT NULL ");

        // -- Language parameter --
        boolean filterByLang = language != null && !language.equalsIgnoreCase("ALL") && !language.isBlank();
        if (filterByLang) {
            sql.append("AND d.language ILIKE ? ");
        }
        // ------------------------

        sql.append("GROUP BY v.docid ");

        // FILTER: CONJUNCTIVE (CNF Logic)
        if (conjunctive) {
            sql.append("HAVING ");
            boolean firstGroup = true;
            for (Set<String> group : termGroups) {
                if (group.isEmpty()) continue;

                if (!firstGroup) sql.append(" AND ");

                // one of the group has to be present
                String groupPlaceholders = String.join(", ", Collections.nCopies(group.size(), "?"));

                sql.append("MAX(CASE WHEN v.term IN (")
                        .append(groupPlaceholders)
                        .append(") THEN 1 ELSE 0 END) = 1 ");

                firstGroup = false;
            }
        }

        sql.append("ORDER BY score DESC LIMIT ?");

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql.toString())) {
            int index = 1;

            // WHERE
            for (String term : flatTermList) {
                pstmt.setString(index++, term);
            }

            // language
            if (filterByLang) pstmt.setString(index++, language);

            // having
            if (conjunctive) {
                for (Set<String> group : termGroups) {
                    if (group.isEmpty()) continue;
                    for (String term : group) {
                        pstmt.setString(index++, term);
                    }
                }
            }

            // limit
            pstmt.setInt(index, k);

            System.out.println("Query: " + sql);

            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    int docid = rs.getInt("docid");
                    double score = rs.getDouble("score");
                    System.out.println("Score for " + docid + ": " + score);
                    results.add(Map.entry(docid, score));
                }
            }

            System.out.printf("[QueryProcessor] CNF Query executed (View=%s, Lang=%s, Conj=%b, Groups=%d). Returned %d results.%n",
                    viewName, language, conjunctive, termGroups.size(), results.size());

        } catch (SQLException e) {
            System.err.println("Error executing CNF query: " + e.getMessage());
            e.printStackTrace();
        }

        return results;
    }

    // --- HELPER ---

    private List<Set<String>> toGroups(List<String> terms) {
        List<Set<String>> groups = new ArrayList<>();
        if (terms != null) {
            for (String term : terms) {
                groups.add(Collections.singleton(term));
            }
        }
        return groups;
    }

    private String getViewName(int scoreType) {
        return switch (scoreType) {
            case 2 -> "features_bm25";
            case 1 -> "features_tfidf";
            default -> "features_combined";
        };
    }

    /**
     * Gets document frequency df for a list of terms
     *
     * @param terms list of terms ti get the stats
     * @return Map<String, Integer> for term to its df
     */
    public Map<String, Integer> getTermStats(List<String> terms) {
        Map<String, Integer> stats = new HashMap<>();
        if (terms == null || terms.isEmpty()) {
            return stats;
        }

        String sql = """
                SELECT term, COUNT(DISTINCT docid) as df
                FROM features
                WHERE term = ANY(?)
                GROUP BY term
                """;

        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {
            Array sqlArray = conn.createArrayOf("VARCHAR", terms.toArray());
            pstmt.setArray(1, sqlArray);

            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    stats.put(rs.getString("term"), rs.getInt("df"));
                }
            }
            sqlArray.free();

        } catch (SQLException e) {
            System.err.println("Error fetching term stats: " + e.getMessage());
            e.printStackTrace();
        }

        return stats;
    }

    /**
     * Gets collection with cw, count of distinct terms in collection
     *
     * @return
     */
    public int getCollectionTermCount() {
        String sql = "SELECT COUNT(DISTINCT term) FROM features";
        try (Connection conn = connect(); PreparedStatement pstmt = conn.prepareStatement(sql)) {

            try (ResultSet rs = pstmt.executeQuery()) {
                if (rs.next()) {
                    return rs.getInt(1);
                }
            }
        } catch (SQLException e) {
            System.err.println("Error counting collection terms: " + e.getMessage());
            e.printStackTrace();
        }
        return 0;
    }
}
