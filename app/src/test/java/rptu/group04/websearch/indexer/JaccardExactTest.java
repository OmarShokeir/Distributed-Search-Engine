import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.HashSet;
import java.util.Map;

import rptu.group04.websearch.storage.DatabaseManager;
import rptu.group04.websearch.storage.ShingleDAO;
import rptu.group04.websearch.indexer.Indexer;
import rptu.group04.websearch.app.ConfigLoader;

import static org.junit.jupiter.api.Assertions.*;

public class JaccardExactTest {

	private static ShingleDAO shingleDAO;
	private static String dbUrl;
	private static String user;
	private static String password;

	@BeforeAll
	static void setup() throws Exception {
		ConfigLoader config = ConfigLoader.getInstance();

		dbUrl = config.getProperty("db.url");
		user = config.getProperty("db.user");
		password = config.getProperty("db.password");

		shingleDAO = new ShingleDAO(dbUrl, user, password);
	}

	@Test
	void testRunMinHashEvaluation() throws Exception {
		System.out.println("starting test");
		Indexer indexer = new Indexer(dbUrl, user, password);
		ShingleDAO shingleDAO = new ShingleDAO(dbUrl, user, password);
		
		shingleDAO.computeJaccardExact(10000);
		shingleDAO.runMinHashEvaluation();

	}
	
	@Disabled
	void giant50DocumentMinHashValidationTest() throws Exception {

		Indexer indexer = new Indexer(dbUrl, user, password);
		ShingleDAO shingleDAO = new ShingleDAO(dbUrl, user, password);

		Set<String> links = Set.of("https://example.com/a", "https://example.com/b");

		int docCounter = 1;

		// ---------- GROUP 1: Exact duplicates (10 docs) ----------
		String duplicateBase = "<html><body>" + "The quick brown fox jumps over the lazy dog. "
				+ "Dogs are jumping happily in the park every day. " + "Foxes jump and dogs run together."
				+ "</body></html>";

		for (int i = 0; i < 10; i++) {
			indexer.indexPage(duplicateBase, "dup" + docCounter++ + ".com", links);
		}

		// ---------- GROUP 2: Near duplicates (15 docs) ----------
		for (int i = 0; i < 15; i++) {
			indexer.indexPage(
					"<html><body>" + "A quick brown fox jumped over a lazy dog. "
							+ "Dogs were jumping in parks while foxes jump high. "
							+ "Animals run and jump every morning." + "</body></html>",
					"near" + docCounter++ + ".com", links);
		}

		// ---------- GROUP 3: Thematic overlap (15 docs) ----------
		for (int i = 0; i < 15; i++) {
			indexer.indexPage(
					"<html><body>" + "Dogs bark loudly in the park. " + "Animals run fast and jump often. "
							+ "Nature parks contain many animals." + "</body></html>",
					"theme" + docCounter++ + ".com", links);
		}

		// ---------- GROUP 4: Completely unrelated (20 docs) ----------
		String[] unrelatedTexts = { "Quantum mechanics studies particles and wave duality.",
				"Relational databases store tuples and relations.",
				"Operating systems schedule processes and manage memory.",
				"Computer networks transmit packets across routers.",
				"Artificial intelligence studies learning agents." };

		for (int i = 0; i < 20; i++) {
			indexer.indexPage(
					"<html><body>" + unrelatedTexts[i % unrelatedTexts.length] + " "
							+ "This document discusses theoretical concepts in depth. "
							+ "Technical terminology is used extensively." + "</body></html>",
					"unrel" + docCounter++ + ".com", links);
		}

		// ---------- Compute similarities ----------
		shingleDAO.computeJaccardExact(10000);
		shingleDAO.runMinHashEvaluation();
	}

	@Disabled
	void testGetSimilarDocuments() throws Exception {

		shingleDAO.computeJaccardExact(10000);

		Map<Integer, Double> results = shingleDAO.getSimilarDocuments(1, 0.2);

		if (results.isEmpty()) {
			System.out.println("  (no similar documents found)");
		} else {
			results.forEach(
					(similarDoc, jaccard) -> System.out.printf("  doc %d -> jaccard = %.4f%n", similarDoc, jaccard));
		}

	}

	@Disabled
	void testComputeJaccardExact() throws Exception {

		shingleDAO.computeJaccardExact(10000);

	}

	@Disabled
	void testExactJaccardWithFourDocuments() throws Exception {

		String html1 = "<html><body>The quick brown fox jumps over the lazy dog</body></html>";
		String html2 = "<html><body>The quick brown fox jumps over a lazy dog</body></html>";
		String html3 = "<html><body>Lorem ipsum dolor sit amet consectetur adipiscing elit</body></html>";
		String html4 = "<html><body>The quick brown fox jumps very high</body></html>";

		Indexer indexer = new Indexer(dbUrl, user, password);

		// Create a set of links
		Set<String> extractedLinks = new HashSet<>();

		// Add some example links
		extractedLinks.add("https://example.com/page1");
		extractedLinks.add("https://example.com/page2");

		indexer.indexPage(html1, "website1.com", extractedLinks);
		indexer.indexPage(html2, "website2.com", extractedLinks);
		indexer.indexPage(html3, "website3.com", extractedLinks);
		indexer.indexPage(html4, "website4.com", extractedLinks);

	}
}
