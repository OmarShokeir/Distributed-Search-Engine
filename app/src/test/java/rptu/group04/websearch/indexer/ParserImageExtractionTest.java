package rptu.group04.websearch.indexer;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import rptu.group04.websearch.storage.DocumentDAO;
import rptu.group04.websearch.storage.DocumentTermsDAO;
import rptu.group04.websearch.storage.FeatureDAO;
import rptu.group04.websearch.storage.ImageFeatureDAO;
import rptu.group04.websearch.storage.LinkDAO;

import rptu.group04.websearch.app.ConfigLoader;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.Set;
import java.util.List;
import java.util.Map;


import static org.junit.jupiter.api.Assertions.*;

class ParserImageExtractionTest {	
	
	
    private static DocumentDAO documentDAO;
    private static DocumentTermsDAO documentTermsDAO;
    private static FeatureDAO featureDAO;
    private static ImageFeatureDAO imageFeatureDAO;
    private static Indexer indexer;

    @BeforeAll
    static void setup() {
        ConfigLoader config = ConfigLoader.getInstance();
        String dbUrl = config.getProperty("db.url");
        String user = config.getProperty("db.user");
        String password = config.getProperty("db.password");
        
        indexer = new Indexer(dbUrl, user, password);

        documentDAO = new DocumentDAO(dbUrl, user, password);
        documentTermsDAO = new DocumentTermsDAO(dbUrl, user, password);
        featureDAO = new FeatureDAO(dbUrl, user, password);
        imageFeatureDAO = new ImageFeatureDAO(dbUrl, user, password);
    }

    @Disabled
    void testImageScoring() {
    	
        ArrayList<String> queryTerms = new ArrayList<>();

        // Add some example links
        queryTerms.add("describ");
        
        double lambda = 0.1; //Related to number of words in vicnicity
        double altWeight = 0.5; //Alt may be unavaiable sometimes.
      
        // Compute scores
        Map<String, Double> scores = imageFeatureDAO.computeScoresFromQuery(queryTerms, lambda, altWeight);

        // Print outcome
        System.out.println("Image scoring results for query: " + queryTerms);
        for (Map.Entry<String, Double> entry : scores.entrySet()) {
            System.out.println("Image: " + entry.getKey() + ", Score: " + entry.getValue());
        }


    }
    
    @Disabled
    void testVicinityExtractionWithTwoImagesAndParagraphs() {

        String html = """
                <html>
                  <body>

                    <p>
                      This is the first big paragraph before the first image.
                      It talks about cats animals pets and fluffy things.
                    </p>

                    <img src="https://images.pexels.com/photos/104827/cat-pet-animal-domestic-104827.jpeg" alt="cat image">

                    <p>
                      This is the middle paragraph between the two images.
                      It describes dogs animals pets and loyalty.
                    </p>

                    <img src="https://images.pexels.com/photos/1108099/pexels-photo-1108099.jpeg" alt="dog image">

                    <p>
                      This is the final paragraph after the second image.
                      It mentions birds animals flying and freedom.
                    </p>

                  </body>
                </html>
                """;

               
                // Create a set of links
                Set<String> extractedLinks = new HashSet<>();

                // Add some example links
                extractedLinks.add("https://example.com/page1");
                extractedLinks.add("https://example.com/page2");

                
                indexer.indexPage(html, "Url.com", extractedLinks);

    }
    
    



}
