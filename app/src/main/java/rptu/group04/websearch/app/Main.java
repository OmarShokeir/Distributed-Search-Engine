package rptu.group04.websearch.app;

import rptu.group04.websearch.crawler.Crawler;
import rptu.group04.websearch.indexer.Indexer;
import rptu.group04.websearch.ranking.PageRankCalculator;
import rptu.group04.websearch.storage.CrawlerStateDAO;
import rptu.group04.websearch.storage.DocumentDAO;
import rptu.group04.websearch.storage.FeatureDAO;

import java.sql.SQLException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;

public class Main {
    public static void main(String[] args) throws SQLException {

        ConfigLoader config = ConfigLoader.getInstance();

        // DB Config
        String dbUrl = config.getProperty("db.url");
        String user = config.getProperty("db.user");
        String password = config.getProperty("db.password");

        // Crawler Config
        int maxDepth = config.getIntProperty("crawler.maxDepth", 3);
        int maxDocs = config.getIntProperty("crawler.maxDocs", 40);
        boolean stayOnDomain = config.getBooleanProperty("crawler.stayOnDomain", true);
        long minDelay = config.getLongProperty("crawler.minDelay", 1500);
        int threadPoolSize = config.getIntProperty("crawler.threadPoolSize", 4);
        String seedUrlsRaw = config.getProperty("crawler.seedUrls", "https://dbis.cs.rptu.de/teaching/25ws/isproject.html");

        System.out.println("--- Web Search Engine: Group 04 ---");
        System.out.println("Crawler Configuration:");
        System.out.println("  Max Depth: " + maxDepth);
        System.out.println("  Max Docs:  " + maxDocs);
        System.out.println("  Threads:   " + threadPoolSize);
        System.out.println("  Stay On Domain: " + stayOnDomain);
        System.out.println("  Min Delay: " + minDelay);
        System.out.println("-----------------------------------");

        Indexer indexer = new Indexer(dbUrl, user, password);
        CrawlerStateDAO crawlerStateDAO = new CrawlerStateDAO(dbUrl, user, password);

        // Parse SeedUrls
        List<String> startingList = new ArrayList<>();
        if (seedUrlsRaw != null && !seedUrlsRaw.isBlank()) {
            String[] urls = seedUrlsRaw.split(",");
            for (String url : urls) {
                startingList.add(url.trim());
            }
        }

        CountDownLatch crawlerFinishLatch = new CountDownLatch(1);

        // Test using local server, check test > nodejs-test-app
//        startingList.add("http://localhost:3000/page1");
        Crawler crawler = new Crawler(maxDepth, maxDocs, stayOnDomain, minDelay, threadPoolSize, indexer, crawlerStateDAO, crawlerFinishLatch);

        crawler.start(startingList);

        try {
            System.out.println("[Main] Crawler started");
            crawlerFinishLatch.await();
            System.out.println("[Main] Crawler finished. Calculate scores");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            System.out.println("[Main] Crawler interrupted");
        }

        // Re-calculate idf
        DocumentDAO documentDAO = new DocumentDAO(dbUrl, user, password);
        FeatureDAO featureDAO = new FeatureDAO(dbUrl, user, password);
        int totalDocs = documentDAO.getDocumentCount();
        featureDAO.updateScores(totalDocs);
        double averageTotalFeature = documentDAO.getAverageTotalFeatures();
        featureDAO.updateScoresBM25(1.2, 0.75, averageTotalFeature, totalDocs);
        System.out.println("Total docs and scores updated: " + totalDocs);

        System.out.println("[Main] Starting PageRank...");
        try {
            PageRankCalculator pageRankCalculator = new PageRankCalculator(dbUrl, user, password);
            pageRankCalculator.calculateAndStorePageRank();
            System.out.println("[Main] PageRank calculated.");
            featureDAO.updateScoresCombined(0.7, 0.3);
            System.out.println("[Main] Combined Score calculated.");
        } catch (SQLException e) {
            System.out.println("[Main] PageRank failed.");
            e.printStackTrace();
        }
    }
}
