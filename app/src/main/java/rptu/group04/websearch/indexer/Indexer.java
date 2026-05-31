package rptu.group04.websearch.indexer;

import rptu.group04.websearch.crawler.Crawler;
import rptu.group04.websearch.storage.*;

import java.net.URI;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

public class Indexer {

    public Stemmer stemmer;
    public Parser parser;
    public DocumentDAO documentDAO;
    public FeatureDAO featureDAO;
    public DocumentTermsDAO documentTermsDAO;
    public LinkDAO linkDAO;
    public ImageFeatureDAO imageFeatureDAO;
    public ShingleDAO shingleDAO;
    public LanguageClassifier classifier;

    public Indexer(String dbUrl, String user, String password) {
        stemmer = new Stemmer();
        parser = new Parser();
        documentDAO = new DocumentDAO(dbUrl, user, password);
        featureDAO = new FeatureDAO(dbUrl, user, password);
        documentTermsDAO = new DocumentTermsDAO(dbUrl, user, password);
        shingleDAO = new ShingleDAO(dbUrl, user, password);
        linkDAO = new LinkDAO(dbUrl, user, password);
        imageFeatureDAO = new ImageFeatureDAO(dbUrl, user, password);

        classifier = new LanguageClassifier();
        classifier.loadLanguage("EN", "english_counts.txt");
        classifier.loadLanguage("DE", "german_counts.txt");
    }

    /**
     * Returns language of document DE or EN
     */
    public String languageClassifier(ArrayList<String> parsedWords) {
        return classifier.classifyWords(parsedWords); // returns "DE" or "EN"
    }

    private void createAndInsertShingles(int docId, List<String> words, int k) {
        if (words == null || words.size() < k) {
            return;
        }

        Set<String> shingles = new HashSet<>();

        for (int i = 0; i <= words.size() - k; i++) {
            String shingle = String.join(" ", words.subList(i, i + k));
            shingles.add(shingle);
        }

        shingleDAO.insertShingles(docId, shingles);
    }

    /**
     * Indexes page, saves terms and outgoing links
     *
     * @param html
     * @param url
     * @param extractedLinks
     */
    public void indexPage(String html, String url, Set<String> extractedLinks) {
        int docId = documentDAO.findOrInsertDocument(url);
        if (docId == -1) return;

        // extract the complete and clean text and save it
        String cleanText = parser.getCleanText(html);
        documentDAO.updateFullText(docId, cleanText);

        ArrayList<String> parsedWords = parser.lineScanner(html);

        documentTermsDAO.saveOriginalTerms(docId, parsedWords);

        Metadata metadata = parser.extractMetadata(html);
        String language = metadata.language.equals("NA") ? languageClassifier(parsedWords) : metadata.language;

		if (language.equalsIgnoreCase("en"))
			parsedWords = stemParsedWords(parsedWords);
		
		// Assignment 3: Create Shingels
		createAndInsertShingles(docId, parsedWords, 4);
		
		int documentLength = featureDAO.insertFeatures(docId, parsedWords);
        documentDAO.updateMetadata(docId, metadata.title, metadata.description, language.toLowerCase());

        documentDAO.updateDocumentStats(docId, documentLength);

        // insert links of indexed page into link table
        Set<Integer> toDocIds = new HashSet<>();
        for (String linkUrl : extractedLinks) {
            String normalizedUrl = Crawler.normalizeUrl(linkUrl);
            if (normalizedUrl == null) {
                continue;
            }

            int toDocId = documentDAO.findOrInsertDocument(normalizedUrl);

            if (toDocId != -1) {
                toDocIds.add(toDocId);
            }
        }
        linkDAO.insertLinks(docId, toDocIds);

        // Assignment 3
        ArrayList<ImageInfo> images = parser.extractImagesWithPosition(html);
        int windowSize = 10; // 10 words left + 10 words right
        URI baseUrl = null;
        try {
            baseUrl = URI.create(url);
        } catch (Exception e) {
            System.err.println("Indexer Warning: Could not create base URI from " + url);
        }

        List<ImageFeatureDAO.ImageFeature> imageFeaturesBatch = new ArrayList<>();

        for (ImageInfo img : images) {
            if (baseUrl != null && img.src != null && !img.src.equals("NA")) {
                try {
                    URI resolved = baseUrl.resolve(img.src);
                    img.src = resolved.toString();
                } catch (Exception e) {
                    // ignore
                }
            }
            ArrayList<ImageTerm> vicinity = parser.extractVicinity(html, img, windowSize);

            String altText = img.alt;
            if (altText != null && language.equalsIgnoreCase("en")) {
                ArrayList<String> altWords = new ArrayList<>();
                for (String word : altText.split("\\s+")) {
                    altWords.add(word);
                }
                ArrayList<String> stemmedAlt = stemParsedWords(altWords);
                altText = String.join(" ", stemmedAlt);
            }


            String vicinityText = "";

            if (language.equalsIgnoreCase("en")) {
                ArrayList<String> vicinityWords = new ArrayList<>();
                for (ImageTerm t : vicinity) {
                    vicinityWords.add(t.term);
                }

                ArrayList<String> stemmedVicinity = stemParsedWords(vicinityWords);

                vicinityText = String.join(" ", stemmedVicinity);
            } else
                vicinityText = vicinity.stream().map(t -> t.term).collect(Collectors.joining(" "));

            imageFeaturesBatch.add(new ImageFeatureDAO.ImageFeature(img.src, img.alt, vicinityText));

//    		imageFeatureDAO.insertImageFeature(docId, img.src, img.alt, vicinityText);
        }

        imageFeatureDAO.insertImageFeaturesBatch(docId, imageFeaturesBatch);

        documentDAO.markAsCrawled(docId);
    }

    public String stemWord(String word) {
        for (char c : word.toCharArray()) {
            stemmer.add(c);
        }
        stemmer.stem();

        return stemmer.toString();
    }

    public ArrayList<String> stemParsedWords(ArrayList<String> parsedWords) {
        ArrayList<String> stemmedWords = new ArrayList<>();

        for (String word : parsedWords) {
            stemmedWords.add(stemWord(word));
        }

        return stemmedWords;
    }

}
