package rptu.group04.websearch.web;

import net.sf.extjwnl.JWNLException;
import net.sf.extjwnl.data.IndexWord;
import net.sf.extjwnl.data.IndexWordSet;
import net.sf.extjwnl.data.Synset;
import net.sf.extjwnl.data.Word;
import net.sf.extjwnl.dictionary.Dictionary;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class SynonymService {
    // wordnet for english synonyms
    private Dictionary wordNetDictionary;
    // Map: word -> Set of synonyms (german only)
    private final Map<String, Set<String>> germanThesaurus = new HashMap<>();

    public SynonymService() {
        try {
            // init wordnet
            this.wordNetDictionary = Dictionary.getDefaultResourceInstance();
            System.out.println("[SynonymService] WordNet dictionary loaded.");

            // load OpenThesaurus
            loadGermanThesaurus("openthesaurus.txt");
        } catch (JWNLException e) {
            System.err.println("Error while initializing SynonymService: " + e.getMessage());
            e.printStackTrace();
        }
    }

    public Set<String> getSynonyms(String term, String language) {
        Set<String> synonyms = new HashSet<>();
        String lowerTerm = term.toLowerCase();
        synonyms.add(lowerTerm); // keep original

        // german synonyms
        if ("de".equalsIgnoreCase(language) || "ALL".equalsIgnoreCase(language)) {
            Set<String> deSyns = germanThesaurus.get(lowerTerm);
            if (deSyns != null) {
                synonyms.addAll(deSyns);
            }
        }

        // english synonyms
        if (("en".equalsIgnoreCase(language) || "ALL".equalsIgnoreCase(language)) && wordNetDictionary != null) {
            try {
                // Searches for word in all forms (NOUN, VERB, ADJECTIVE, ADVERB)
                IndexWordSet indexWordSet = wordNetDictionary.lookupAllIndexWords(lowerTerm);

                // iterate over all forms of the word
                for (IndexWord indexWord : indexWordSet.getIndexWordArray()) {
                    // iterate over all "Senses"
                    for (Synset synset : indexWord.getSenses()) {
                        // iterate over all words in the sense
                        for (Word word : synset.getWords()) {
                            // lemma is the "basic" shape
                            String lemma = word.getLemma().replace("_", " ");
                            synonyms.add(lemma.toLowerCase());
                        }
                    }
                }
            } catch (Exception e) {
                System.err.println("Fehler beim WordNet-Lookup für '" + term + "': " + e.getMessage());
            }
        }

        return synonyms;
    }

    private void loadGermanThesaurus(String fileName) {
        System.out.println("[SynonymService] Loading German thesaurus from file: " + fileName);
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(fileName)) {
            if (is == null) {
                System.err.println("[SynonymService] Could not load thesaurus from file: " + fileName);
                return;
            }

            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                // regex to delete brackets and content of it: "Bank (Sitzmöbel)" -> "Bank"
                Pattern bracketPattern = Pattern.compile("\\s*\\([^)]*\\)");

                while ((line = reader.readLine()) != null) {
                    // ignore comments
                    if (line.startsWith("#") || line.isBlank()) continue;

                    // split line on semicolon
                    Set<String> cleanTermGroup = getCleanTermGroup(line, bracketPattern);

                    // build index: each word points to whole group
                    // "Auto" -> ["PKW", "Wagen"...]
                    for (String term : cleanTermGroup) {
                        germanThesaurus.computeIfAbsent(term, k -> new HashSet<>()).addAll(cleanTermGroup);
                    }
                }
            }

            System.out.println("[SynonymService] German thesaurus loaded (" + germanThesaurus.size() + " entries).");
        } catch (IOException e) {
            System.err.println("Error while loading German thesaurus " + fileName);
            e.printStackTrace();
        }
    }

    private static Set<String> getCleanTermGroup(String line, Pattern bracketPattern) {
        String[] rawTerms = line.split(";");
        Set<String> cleanTermGroup = new HashSet<>();

        // clean terms
        for (String t : rawTerms) {
            // delete brackets
            Matcher m = bracketPattern.matcher(t);
            String clean = m.replaceAll("").trim().toLowerCase();
            if (!clean.isEmpty()) {
                cleanTermGroup.add(clean);
            }
        }
        return cleanTermGroup;
    }
}
