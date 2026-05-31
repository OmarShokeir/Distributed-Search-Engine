package rptu.group04.websearch.queries;

import rptu.group04.websearch.indexer.Stemmer;
import rptu.group04.websearch.model.SearchResult;
import rptu.group04.websearch.storage.StatsDAO;
import rptu.group04.websearch.storage.StatsDAO.PeerEngine;
import rptu.group04.websearch.web.AdminServlet;

import java.util.*;
import java.util.concurrent.*;

public class MetaQueryProcessor {

    private final StatsDAO statsDAO;
    private final CoriSelector coriSelector;
    private final ExecutorService executorService;
    private final Stemmer stemmer = new Stemmer(); // Stemmer for CORI-Matching

    public MetaQueryProcessor(StatsDAO statsDAO) {
        this.statsDAO = statsDAO;
        this.coriSelector = new CoriSelector(statsDAO);
        // Thread-Pool for parallel requests
        this.executorService = Executors.newCachedThreadPool();
    }

    /**
     * helper for stemming the words (synchronized, cause stemmer is not thread safe)
     */
    private synchronized String stemWord(String word) {
        for (char c : word.toCharArray()) {
            stemmer.add(c);
        }
        stemmer.stem();
        return stemmer.toString();
    }

    public List<SearchResult> search(String query, int k) {
        // prepare query terms for cori (stem!)
        List<String> coriTerms = new ArrayList<>();
        if (query != null) {
            String[] tokens = query.toLowerCase().split("\\s+");
            for (String token : tokens) {
                // simple cleaning (like in indexer)
                String clean = token.replaceAll("[^a-z0-9äöüß]", "");
                if (!clean.isEmpty()) {
                    coriTerms.add(stemWord(clean));
                }
            }
        }

        // select search machines
        // load value from db (default 0.5)
        String ratioStr = statsDAO.getConfigValue("selection_percentage", "0.5");
        double ratio = Double.parseDouble(ratioStr);

        // CORI selection
        CoriSelector.CoriResult coriResult = coriSelector.selectEngines(coriTerms, ratio);
        List<PeerEngine> targetEngines = coriResult.selectedEngines();

        // parallel requests
        List<Future<PeerSearchEngine.PeerResponse>> futures = new ArrayList<>();
        Map<Future<PeerSearchEngine.PeerResponse>, PeerEngine> futureMap = new HashMap<>();

        for (PeerEngine engine : targetEngines) {
            PeerSearchEngine client = new PeerSearchEngine(engine);

            // !! send original query terms, not the stemmed
            Callable<PeerSearchEngine.PeerResponse> task = () -> client.search(query, k);

            Future<PeerSearchEngine.PeerResponse> future = executorService.submit(task);
            futures.add(future);
            futureMap.put(future, engine);
        }

        // collect results & update stats
        List<SearchResult> allResults = new ArrayList<>();

        // prepare calculations for R_norm
        double rMin = coriResult.rMin();
        double rMax = coriResult.rMax();
        double rDivisor = (Math.abs(rMax - rMin) > 0.000001) ? (rMax - rMin) : 1.0;

        for (Future<PeerSearchEngine.PeerResponse> future : futures) {
            try {
                // wait for result with timeout
                PeerSearchEngine.PeerResponse response = future.get(5, TimeUnit.SECONDS);
                PeerEngine engine = futureMap.get(future);

                // merge logic (4.1.2)
                double Ri = coriResult.engineScores().getOrDefault(engine.id, 0.0);

                // R'_i = (R_i - R_min) / (R_max - R_min)
                double R_prime_i = (Ri - rMin) / rDivisor;
                R_prime_i = Math.max(0.0, Math.min(1.0, R_prime_i));

                // Add results to result list
                for (SearchResult r : response.results()) {
                    r.setSource("[" + engine.name + "] " + r.getTitle());

                    // D = Original Score
                    double D = r.getScore();

                    // D'' = (D + 0.4 * D * R'_i) / 1.4
                    double D_normalized = (D + 0.4 * D * R_prime_i) / 1.4;

                    r.setScore(D_normalized);
                    allResults.add(r);
                }

                if (response.cw() > 0) {
                    statsDAO.updateStats(engine.id, response.cw(), response.termStats());
                }
            } catch (Exception e) {
                System.err.println("MetaSearch timeout or error: " + e.getMessage());
            }
        }

        // simple re-ranking with score
        allResults.sort((r1, r2) -> Double.compare(r2.getScore(), r1.getScore()));

        if (allResults.size() > k) {
            return allResults.subList(0, k);
        }
        return allResults;
    }

    public void shutdown() {
        executorService.shutdown();
    }
}
