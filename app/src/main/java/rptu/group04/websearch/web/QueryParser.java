package rptu.group04.websearch.web;

import rptu.group04.websearch.indexer.Stemmer;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class QueryParser {

    private static final Pattern SITE_PATTERN = Pattern.compile("site:([\\w.-]+)", Pattern.CASE_INSENSITIVE);
    private static final Pattern QUOTE_PATTERN = Pattern.compile("\"([^\"]+)\"");

    private final SynonymService synonymService;

    public QueryParser(SynonymService synonymService) {
        this.synonymService = synonymService;
    }

    public ParsedQuery parse(String rawQuery) {
        return parse(rawQuery, "ALL");
    }

    /**
     * Parses the query, expands synonyms, stems words and builds the map
     */
    public ParsedQuery parse(String rawQuery, String language) {
        if (rawQuery == null) rawQuery = "";

        List<Set<String>> termGroups = new ArrayList<>();
        Set<String> requiredPhrases = new HashSet<>();
        String site = null;
        Map<String, String> stemmedToOriginal = new HashMap<>();

        String tempQuery = rawQuery;

        // extract site filter and remove it from the temp query
        Matcher sm = SITE_PATTERN.matcher(tempQuery);
        if (sm.find()) {
            site = sm.group(1).toLowerCase();
            tempQuery = sm.replaceFirst("");
        }

        // local stemmer (stemmer not thread safe)
        final Stemmer stemmer = new Stemmer();

        // extract quoted terms
        Matcher qm = QUOTE_PATTERN.matcher(tempQuery);
        while (qm.find()) {
            String content = qm.group(1);
            // parse content of the quote, mark stemmed term as mandatory
            processTerms(content, requiredPhrases, null, stemmedToOriginal, stemmer, false, language);
        }

        // replace quotes for the rest
        tempQuery = qm.replaceAll(" ");

        processTerms(tempQuery, null, termGroups, stemmedToOriginal, stemmer, true, language);

        return new ParsedQuery(termGroups, requiredPhrases, site, stemmedToOriginal);
    }

    /**
     * tokenize, get synonyms, stem, map
     */
    private void processTerms(String text, Set<String> targetFlatSet, List<Set<String>> targetGroups,
                              Map<String, String> map, Stemmer stemmer, boolean expandSynonyms, String language) {

        String[] tokens = text.toLowerCase().split("[^a-z0-9äöüß~]+");

        for (String token : tokens) {
            if (token.isBlank()) continue;

            boolean doExpand = false;
            String cleanToken = token;

            if (expandSynonyms && token.startsWith("~") && token.length() > 1) {
                doExpand = true;
                cleanToken = token.substring(1);
            } else if (token.equals("~")) {
                continue;
            }

            Set<String> wordsToProcess = new HashSet<>();
            if (doExpand) {
                // get synonyms
                wordsToProcess.addAll(synonymService.getSynonyms(cleanToken, language));
            } else {
                wordsToProcess.add(cleanToken);
            }
            
            System.out.println(
            	    "[SynonymService] language=" + language +
            	    " input=" + cleanToken +
            	    " output=" + wordsToProcess
            	);
            


            Set<String> currentGroup = new HashSet<>();

            for (String w : wordsToProcess) {
                String stemmed = stemWord(stemmer, w);

                // fill map: stemmed -> original
                map.putIfAbsent(stemmed, cleanToken);

                if (targetFlatSet != null) targetFlatSet.add(stemmed);
                if (targetGroups != null) currentGroup.add(stemmed);
            }

            if (targetGroups != null && !currentGroup.isEmpty()) {
                targetGroups.add(currentGroup);
            }
        }
    }

    /**
     * helper method to stem single terms
     * has to be synchronized, Stemmer class is stateful
     *
     * @param stemmer local stemmer
     * @param word word to stem
     * @return stemmed word
     */
    private synchronized String stemWord(Stemmer stemmer, String word) {
        for (char c : word.toCharArray()) stemmer.add(c);
        stemmer.stem();
        return stemmer.toString();
    }
}
