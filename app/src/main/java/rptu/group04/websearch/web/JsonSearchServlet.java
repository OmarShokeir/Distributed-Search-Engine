package rptu.group04.websearch.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import rptu.group04.websearch.app.ConfigLoader;
import rptu.group04.websearch.model.SearchResult;
import rptu.group04.websearch.queries.QueryProcessor;
import rptu.group04.websearch.storage.DocumentDAO;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.*;
import java.util.stream.Collectors;

public class JsonSearchServlet extends HttpServlet {

    private QueryParser parser;
    private QueryProcessor processor;
    private DocumentDAO documentDAO;
    private SynonymService synonymService;

    @Override
    public void init() throws ServletException {
        super.init();
        try {
            // Erzwingt das Laden und Registrieren des postgresql jdbc Treibers
            Class.forName("org.postgresql.Driver");
            System.out.println("PostgreSQL-Treiber manuell geladen.");

            ConfigLoader config = ConfigLoader.getInstance();

            String dbUrl = config.getProperty("db.url");
            String user = config.getProperty("db.user");
            String password = config.getProperty("db.password");

            this.synonymService = new SynonymService();
            this.parser = new QueryParser(this.synonymService);
            this.processor = new QueryProcessor(dbUrl, user, password);
            this.documentDAO = new DocumentDAO(dbUrl, user, password);
            System.out.println("JsonSearchServlet initialized.");
        } catch (Exception e) {
            throw new ServletException("Failed to initialize JsonSearchServlet backend", e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String query = req.getParameter("query");
        String kParam = req.getParameter("k");
        String scoreParam = req.getParameter("score");
        String langParam = req.getParameter("lang");

        // Default params
        int k = 20;
        int scoreType = 3;
        String lang = "ALL";

        // parse k
        if (kParam != null && !kParam.isBlank()) {
            try {
                k = Integer.parseInt(kParam);
            } catch (NumberFormatException e) {
                System.out.println("error while trying to parse k (using default): " + e.getMessage());
            }
        }

        // parse score
        if (scoreParam != null && !scoreParam.isBlank()) {
            try {
                scoreType = Integer.parseInt(scoreParam);
            } catch (NumberFormatException e) {
                System.out.println("error while trying to parse score type (using default): " + e.getMessage());
            }
        }

        // map scoreType -> view name
        String viewName = switch (scoreType) {
            case 1 -> "features_tfidf";
            case 2 -> "features_bm25";
            default -> "features_combined";
        };

        // parse lang param
        List<String> possibleLangs = Arrays.asList("ALL", "en", "de");
        if (possibleLangs.contains(lang)) {
            lang = langParam;
        }

        resp.setContentType("application/json");
        resp.setCharacterEncoding("UTF-8");
        PrintWriter out = resp.getWriter();

        // check query, if not provided -> error
        if (query == null || query.isBlank()) {
            query = req.getParameter("q");
            if (query == null || query.isBlank()) {
                resp.setStatus(HttpServletResponse.SC_BAD_REQUEST);
                out.print("{\"error\": \"Parameter 'query' is missing or empty.\"}");
                return;
            }
        }

        // parse query
        ParsedQuery pq = parser.parse(query);
        List<Set<String>> optionalGroups = pq.termGroups();
        List<String> requiredTerms = new ArrayList<>(pq.requiredPhrases());

        List<Set<String>> mandatoryGroups = new ArrayList<>();
        for (String term : requiredTerms) {
            mandatoryGroups.add(Collections.singleton(term));
        }

        List<Map.Entry<Integer, Double>> baseResults;

        // for intern requests, to get better results when merging mandatory and optional results
        int internalK = Math.max(k * 5, 100);

        if (mandatoryGroups.isEmpty() && optionalGroups.isEmpty()) {
            baseResults = new ArrayList<>();
        } else if (mandatoryGroups.isEmpty()) {
            // only optional Terms
            baseResults = processor.queryExpanded(optionalGroups, k, scoreType, false, lang);
        } else {
            // there are mandatory terms
            baseResults = processor.queryExpanded(mandatoryGroups, internalK, scoreType, true, lang);

            // if there are results AND there are optional terms
            if (!baseResults.isEmpty() && !optionalGroups.isEmpty()) {
                // OR-Search for optional terms (using internalK)
                List<Map.Entry<Integer, Double>> optionalScores = processor.queryExpanded(optionalGroups, internalK, scoreType, false, lang);

                // map docid -> optional score
                Map<Integer, Double> optionalScoreMap = optionalScores.stream()
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

                // add optional score to mandatory-scores
                Map<Integer, Double> combinedScores = baseResults.stream()
                        .collect(Collectors.toMap(
                                Map.Entry::getKey,
                                entry -> entry.getValue() + optionalScoreMap.getOrDefault(entry.getKey(), 0.0)
                        ));

                // sort
                baseResults = combinedScores.entrySet().stream()
                        .sorted(Map.Entry.<Integer, Double>comparingByValue().reversed())
                        .collect(Collectors.toList());
            }
        }

        List<SearchResult> finalResults = new ArrayList<>();
        if (!baseResults.isEmpty()) {
            List<Integer> docIds = baseResults.stream().map(Map.Entry::getKey).toList();
            Map<Integer, SearchResult> fullResultsMap = documentDAO.getResultsByIds(docIds);

            for (Map.Entry<Integer, Double> rankedEntry : baseResults) {
                SearchResult result = fullResultsMap.get(rankedEntry.getKey());
                if (result == null) continue;

                // apply site filter
                if (pq.site() != null && !result.getUrl().contains(pq.site())) {
                    continue;
                }

                result.setScore(rankedEntry.getValue());
                finalResults.add(result);
            }
        }

        // form json object
        out.print("{\"resultList\": [");
        List<SearchResult> limitedResults = finalResults.stream().limit(k).toList();
        for (int i = 0; i < limitedResults.size(); i++) {
            SearchResult r = limitedResults.get(i);
            out.print("{");
            out.print("\"rank\": " + (i + 1) + ",");
            out.print("\"url\": \"" + escapeJson(r.getUrl()) + "\",");
            out.print("\"score\": " + r.getScore());
            out.print("}");
            if (i < limitedResults.size() - 1) {
                out.print(",");
            }
        }
        out.print("],");

        // "query"
        out.print("\"query\": {");
        out.print("\"k\": " + k + ",");
        out.print("\"score\": " + scoreType + ",");
        out.print("\"query\": \"" + escapeJson(query) + "\"");
        out.print("},");

        // "stat"
        out.print("\"stat\": [");
        List<String> allTerms = new ArrayList<>();
        for (Set<String> g : optionalGroups) allTerms.addAll(g);
        allTerms.addAll(requiredTerms);
        // remove duplicates
        List<String> distinctTerms = allTerms.stream().distinct().toList();
        Map<String, Integer> dfMap = processor.getTermStats(distinctTerms);

        int i = 0;
        for (Map.Entry<String, Integer> entry : dfMap.entrySet()) {
            out.print("{");
            out.print("\"term\": \"" + escapeJson(entry.getKey()) + "\",");
            out.print("\"df\": " + entry.getValue());
            out.print("}");
            if (i < dfMap.size() - 1) {
                out.print(",");
            }
            i++;
        }
        out.print("],");

        // "cw"
        int cw = processor.getCollectionTermCount();
        out.print("\"cw\": " + cw);

        out.print("}");
    }

    /**
     * helper function to escape jsons
     *
     * @param input as (unescaped) string
     * @return string with escaped special characters
     */
    private String escapeJson(String input) {
        if (input == null) {
            return "";
        }
        return input.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\b", "\\b")
                .replace("\f", "\\f")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
