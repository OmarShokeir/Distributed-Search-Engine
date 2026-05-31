package rptu.group04.websearch.indexer;

import java.io.*;
import java.util.*;

public class LanguageClassifier {

    public static class LanguageModel {
        Map<String, Integer> wordCounts = new HashMap<>();
        long totalCount = 0;

        public double getLogProb(String word, int vocabularySize) {
            int count = wordCounts.getOrDefault(word.toUpperCase(), 1); // +1 smoothing
            return Math.log((double) count / (totalCount + vocabularySize));
        }
    }

    private final Map<String, LanguageModel> models = new HashMap<>();
    private final Set<String> vocabulary = new HashSet<>();

    public void loadLanguage(String languageCode, String fileName) {
        LanguageModel model = new LanguageModel();

        try (InputStream is = getClass().getClassLoader().getResourceAsStream(fileName)) {

            if (is == null)
                throw new FileNotFoundException("Couldn't find resource file " + fileName);

            try (Scanner sc = new Scanner(is)) {
                while (sc.hasNextLine()) {
                    String line = sc.nextLine().trim();
                    if (line.isEmpty()) continue;

                    String[] parts = line.split("\\s+");
                    if (parts.length != 2) continue;

                    String word = parts[0].toUpperCase();
                    int count = Integer.parseInt(parts[1]);

                    model.wordCounts.put(word, count);
                    model.totalCount += count;
                    vocabulary.add(word);
                }
            }

        } catch (IOException e) {
            throw new RuntimeException("Error loading language file " + fileName, e);
        }

        models.put(languageCode.toUpperCase(), model);
    }

    /** Classify from tokenized words */
    public String classifyWords(List<String> words) {
        int vocabSize = vocabulary.size();

        double bestScore = Double.NEGATIVE_INFINITY;
        String bestLang = "EN";

        for (String lang : models.keySet()) {
            LanguageModel model = models.get(lang);

            double score = 0;
            for (String w : words) {
                score += model.getLogProb(w, vocabSize);
            }

            if (score > bestScore) {
                bestScore = score;
                bestLang = lang;
            }
        }

        return bestLang;
    }
}
