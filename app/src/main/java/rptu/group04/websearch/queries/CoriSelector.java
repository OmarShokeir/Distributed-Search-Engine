package rptu.group04.websearch.queries;

import rptu.group04.websearch.storage.StatsDAO;
import rptu.group04.websearch.storage.StatsDAO.PeerEngine;

import java.util.*;

public class CoriSelector {

    private final StatsDAO statsDAO;
    private static final double B_PARAM = 0.4; // given parameter

    public CoriSelector(StatsDAO statsDAO) {
        this.statsDAO = statsDAO;
    }

    public static record CoriResult(
            List<PeerEngine> selectedEngines,
            Map<Integer, Double> engineScores,
            double rMin,
            double rMax
    ) {}

    public CoriResult selectEngines(List<String> queryTerms, double selectionRatio) {
        List<PeerEngine> allEngines = statsDAO.getAllEngines();

        // only active engines
        List<PeerEngine> activeEngines = allEngines.stream()
                .filter(e -> e.isActive)
                .toList();

        if (activeEngines.isEmpty()) {
            return new CoriResult(new ArrayList<>(), new HashMap<>(), 0, 0);
        }

        // load stats from db (Map: EngineID -> Map: Term -> DF)
        Map<Integer, Map<String, Integer>> stats = statsDAO.getTermStatsForEngines(queryTerms);

        // check if we have stats about these terms
        boolean hasAnyStats = stats.values().stream().anyMatch(m -> !m.isEmpty());

        // CASE 1: we dont know the terms -> broadcast to all
        if (!hasAnyStats) {
            System.out.println("[CORI] No stats found for " + queryTerms + ". Broadcasting!");
            return new CoriResult(activeEngines, new HashMap<>(), 0.0, 1.0);
        }

        // CASE 2: CORI calculation

        // calculate global values
        double C = activeEngines.size();
        double avg_cw = activeEngines.stream().mapToInt(e -> e.cw).average().orElse(1.0);
        if (avg_cw == 0) avg_cw = 1.0;

        // calculate cf and i-values
        Map<String, Double> termIValues = new HashMap<>();

        for (String term : queryTerms) {
            int cf = 0;
            for (PeerEngine e : activeEngines) {
                if (stats.getOrDefault(e.id, Collections.emptyMap()).containsKey(term)) {
                    cf++;
                }
            }
            // I = log((C + 0.5) / cf) / log(C + 1.0)
            // if cf=0 -> I=0
            double I = 0.0;
            if (cf > 0) {
                I = Math.log((C + 0.5) / cf) / Math.log(C + 1.0);
            }
            termIValues.put(term, I);
        }

        // calculate R_min and R_max
        double rMin = 0.0;
        double rMax = 0.0;
        for (String term : queryTerms) {
            double I = termIValues.getOrDefault(term, 0.0);
            rMin += B_PARAM;
            rMax += B_PARAM + (1.0 - B_PARAM) * I;
        }

        // calculate engine scores (R_i)
        Map<Integer, Double> engineScoresById = new HashMap<>();
        Map<PeerEngine, Double> engineScoresObj = new HashMap<>(); // for sorting

        for (PeerEngine engine : activeEngines) {
            double Ri = 0.0;
            Map<String, Integer> engineTermStats = stats.getOrDefault(engine.id, Collections.emptyMap());

            for (String term : queryTerms) {
                // default T=0 if term not in engine
                double T=0.0;
                double I=termIValues.getOrDefault(term, 0.0);

                if (engineTermStats.containsKey(term)) {
                    int df = engineTermStats.get(term);
                    int cw = engine.cw;
                    // T = df / (df + 50 + 150 * cw/avg_cw)
                    T = (double) df / (df + 50 + 150 * (cw / avg_cw));
                }

                double termScore = B_PARAM + (1.0 - B_PARAM) * T * I;
                Ri += termScore;
            }
            engineScoresById.put(engine.id, Ri);
            engineScoresObj.put(engine, Ri);
        }

        // sort by score (desc.)
        List<PeerEngine> sorted = new ArrayList<>(activeEngines);
        sorted.sort((e1, e2) -> Double.compare(engineScoresObj.get(e2), engineScoresObj.get(e1)));

        // select top N% (at least one)
        int numToSelect = (int) Math.ceil(activeEngines.size() * selectionRatio);
        numToSelect = Math.max(1, Math.min(numToSelect, activeEngines.size()));

        List<PeerEngine> selected = sorted.subList(0, numToSelect);

        System.out.println("[CORI] Selected " + selected.size() + "/" + activeEngines.size() + " engines. R_min=" + rMin + ", R_max=" + rMax);
        return new CoriResult(selected, engineScoresById, rMin, rMax);
    }
}
