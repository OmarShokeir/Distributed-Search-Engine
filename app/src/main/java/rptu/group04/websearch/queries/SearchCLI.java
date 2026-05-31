package rptu.group04.websearch.queries;

import rptu.group04.websearch.app.ConfigLoader;
import rptu.group04.websearch.indexer.Stemmer;
import rptu.group04.websearch.storage.DocumentDAO;

import java.sql.*;
import java.util.*;

public class SearchCLI {

    private static final Stemmer stemmer = new Stemmer();

    public static void main(String[] args) {
        ConfigLoader config = ConfigLoader.getInstance();

        String dbUrl = config.getProperty("db.url");
        String user = config.getProperty("db.user");
        String password = config.getProperty("db.password");

        // Default parameters
        int topK = 5;
        boolean conjunctive = false; // false = disjunctive (OR)

        // Parse topK
        if (args.length > 0) {
            try {
                topK = Integer.parseInt(args[0]);
                if (topK <= 0) topK = 5;
            } catch (NumberFormatException e) {
                System.out.println("Invalid topK argument. Using default (5).");
            }
        }

        // Parse mode
        if (args.length > 1) {
            String modeArg = args[1].toLowerCase();
            if (modeArg.equals("and")) {
                conjunctive = true;
            } else if (!modeArg.equals("or")) {
                System.out.println("Invalid mode argument. Using default: OR.");
            }
        }

        // Parse query terms (everything from args[2] onward)
        List<String> terms = new ArrayList<>();
        if (args.length > 2) {
            for (int i = 2; i < args.length; i++) {
                String rawTerm = args[i].toLowerCase();
                String stemmedTerm = stemWord(rawTerm);
                terms.add(stemmedTerm);
            }
        }

        if (terms.isEmpty()) {
            System.out.println("No search terms provided. Exiting.");
            return;
        }

        QueryProcessor queryProcessor = new QueryProcessor(dbUrl, user, password);
        DocumentDAO documentDAO = new DocumentDAO(dbUrl, user, password);

        System.out.println("Connected to 'websearch' database as " + user);
        System.out.println("Search mode: " + (conjunctive ? "Conjunctive (AND)" : "Disjunctive (OR)"));
        System.out.println("Top " + topK + " results will be shown.\n");

        try {
            // TODO: language parameter?
            List<Map.Entry<Integer, Double>> results = queryProcessor.queryDocuments(terms, topK, conjunctive);

            if (results.isEmpty()) {
                System.out.println("No matching documents found.");
                return;
            }

            System.out.println("Top results:");
            int rank = 1;
            for (Map.Entry<Integer, Double> entry : results) {
                int docId = entry.getKey();
                double score = entry.getValue();
                String url = documentDAO.getUrlByDocId(docId);
                System.out.printf("%d. %s (score: %.4f)%n", rank++, url, score);
            }
        } catch (Exception e) {
            System.err.println("Error executing query: " + e.getMessage());
            e.printStackTrace();
        }
    }

    private static synchronized String stemWord(String word) {
        for (char c : word.toCharArray()) {
            stemmer.add(c);
        }
        stemmer.stem();

        return stemmer.toString();
    }
}
