package rptu.group04.websearch.web;

import rptu.group04.websearch.indexer.Stemmer;

import java.util.*;

public class SnippetGenerator {
    private static final int MAX_SNIPPET_TERMS = 32;
    private static final int MIN_SUB_SNIPPET = 8;
    private static final int RADIUS = 8;

    private final Stemmer stemmer = new Stemmer();

    public SnippetResult generateSnippet(String fullText, List<String> queryTerms) {
        if (fullText == null || fullText.isBlank()) return new SnippetResult("", new HashSet<>());

        String[] tokens = fullText.split("\\s+");
        Set<Integer> hitIndices = new HashSet<>();

        Set<String> foundTerms = new HashSet<>();

        // find hits after stemming
        for (int i = 0; i < tokens.length; i++) {
            String tokenStemmed = stem(tokens[i].toLowerCase().replaceAll("[^a-z0-9]", ""));
            if (queryTerms.contains(tokenStemmed)) {
                hitIndices.add(i);
                foundTerms.add(tokenStemmed);
            }
        }

        // no hits -> return first words
        if (hitIndices.isEmpty()) {
            int end = Math.min(tokens.length, MAX_SNIPPET_TERMS);
            return new SnippetResult(join(tokens, 0, end), new HashSet<>());
        }

        List<Window> windows = new ArrayList<>();
        for (int hitIndex : hitIndices) {
            int start = Math.max(0, hitIndex - RADIUS);
            int end = Math.min(tokens.length, hitIndex + RADIUS + 1);
            windows.add(new Window(start, end, scoreWindow(tokens, start, end, queryTerms)));
        }

        // sort by score descending
        windows.sort((w1, w2) -> Double.compare(w2.score, w1.score));

        List<Window> selected = new ArrayList<>();
        int currentLen = 0;

        for (Window w : windows) {
            int len = w.end - w.start;
            if (currentLen + len > MAX_SNIPPET_TERMS) continue;

            boolean overlap = false;
            for (Window s : selected) {
                if (w.start < s.end && s.start < w.end) overlap = true;
            }
            if (!overlap) {
                selected.add(w);
                currentLen += len;
            }
        }
        selected.sort(Comparator.comparingInt(w -> w.start));

        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < selected.size(); i++) {
            if (i > 0) sb.append(" ... ");
            sb.append(join(tokens,selected.get(i).start,selected.get(i).end));
        }

        return new SnippetResult(sb.toString(), foundTerms);
    }

    private String stem(String w) {
        synchronized (stemmer) {
            for (char c : w.toCharArray()) stemmer.add(c);
            stemmer.stem();
            return stemmer.toString();
        }
    }

    private double scoreWindow(String[] tokens, int start, int end, List<String> queryTerms) {
        Set<String> uniqueFound = new HashSet<>();
        int totalFound = 0;

        for (int i = start; i < end; i++) {
            String s = stem(tokens[i].toLowerCase().replaceAll("[^a-z0-9]", ""));
            if (queryTerms.contains(s)) {
                uniqueFound.add(s);
                totalFound++;
            }
        }

        int length = end - start;
        if (length == 0) return 0.0;

        return (Math.pow(uniqueFound.size(), 2) * 10) + totalFound - (length * 0.05);
    }

    private String join(String[] t, int s, int e) {
        StringBuilder sb = new StringBuilder();
        for (int i = s; i < e; i++) {
            if (i > s) sb.append(' ');
            sb.append(t[i]);
        }
        return sb.toString();
    }

    private static class Window {
        int start;
        int end;
        double score;

        Window(int s, int e, double sc) {
            start = s;
            end = e;
            score = sc;
        }
    }

    public static class SnippetResult {
        public String text;
        public Set<String> foundTerms;

        SnippetResult(String t, Set<String> f) {
            text = t;
            foundTerms = f;
        }
    }
}