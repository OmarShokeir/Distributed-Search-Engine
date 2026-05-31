package rptu.group04.websearch.crawler;

import com.shekhargulati.urlcleaner.UrlCleaner;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class CrawlerTest {
	@Disabled
    void testExtractLinksSimple() {
        String baseUrl = "https://example.com";
        String testPage = """
                <!DOCTYPE html>
                <html lang="en">
                <head>
                    <meta charset="UTF-8">
                    <meta name="description" content="Sample HTML page for testing">
                    <meta name="keywords" content="HTML, Java, Test">
                    <title>Test Page</title>
                </head>
                <body>
                    <h1>Welcome to the Test Page</h1>
                    <p>This is a simple paragraph with some <strong>bold text</strong> and <em>italic text</em>.</p>
                    <p>Here is a list:</p>
                    <ul>
                        <li>First item</li>
                        <li>Second item</li>
                        <li>Third item</li>
                    </ul>
                    <p>Some links:</p>
                    <a href="https://www.example.com">Example.com</a><br>
                    <a href="https://www.google.com">Google</a>
                    <a href="#anchor">bla</a>
                </body>
                </html>""";

        // when
        List<String> links = Crawler.extractLinks(testPage, baseUrl);

        // then
        assertEquals(2, links.size(), "Should find 2 valid links (absolute + relative)");
        assertTrue(links.contains("https://www.example.com"));
        assertTrue(links.contains("https://www.google.com"));
        assertFalse(links.contains("#anchor"), "Anchor-only links should be ignored");
    }

    @Disabled
    private String loadHtmlFromResource(String fileName) throws IOException {
        InputStream inputStream = getClass().getClassLoader().getResourceAsStream(fileName);

        if (inputStream == null) {
            throw new FileNotFoundException(fileName);
        }

        try (InputStream is = inputStream) {
            byte[] bytes = is.readAllBytes();
            return new String(bytes, StandardCharsets.UTF_8);
        }
    }

    @Disabled
    void testExtractLinksComplex() throws IOException {
        String baseUrl = "https://dbis.cs.rptu.de/";

        // read html from file out of ressources
        String testPage = loadHtmlFromResource("Implementation of a Web Search Engine _ DBIS Lab.html");

        Crawler.extractLinks(testPage, baseUrl);
        assertEquals(24, Crawler.extractLinks(testPage, baseUrl).size());
    }

    @Disabled
    void normalizeUrl() {
        // when
        String normalizedNull = Crawler.normalizeUrl(null);
        String normalizedEmpty = Crawler.normalizeUrl("");
        // Beispiele aus der Doku von UrlCleaner
        String normalizedExampleOne = Crawler.normalizeUrl("shekhargulati.com");
        String normalizedExampleTwo = Crawler.normalizeUrl("http://shekhargulati.com/%7Eabout/");

        //then
        assertNull(normalizedNull);
        assertNull(normalizedEmpty);
        assertEquals(normalizedExampleOne, "http://shekhargulati.com");
        assertEquals(normalizedExampleTwo, "http://shekhargulati.com/~about");

    }

    @Disabled
    void urlCleaner() {
        String normalizedExampleOne = UrlCleaner.normalizeUrl("shekhargulati.com");
//        String normalizedExampleTwo = UrlCleaner.normalizeUrl("http://shekhargulati.com/%7Eabout/");
        String normalizedExampleThree = UrlCleaner.normalizeUrl("http://shekhargulati.com/hello%5Fabout/");

        assertEquals("http://shekhargulati.com", normalizedExampleOne);
//        assertEquals("http://shekhargulati.com/~about", normalizedExampleTwo);
        assertEquals("http://shekhargulati.com/hello_about", normalizedExampleThree);
    }
}