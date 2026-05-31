package rptu.group04.websearch.indexer;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.Scanner;

public class Parser {

	public HashSet<String> stopWords = new HashSet<>();

	public Parser() {
		loadStopWords("english_stopwords.txt");
	}

	/**
	 * Loads the stopwords out of txt file
	 *
	 * @param fileName file with stopwords
	 */
	private void loadStopWords(String fileName) {
		try (InputStream is = getClass().getClassLoader().getResourceAsStream(fileName)) {
			if (is == null) {
				throw new FileNotFoundException("Couldn't find resource file " + fileName);
			}

			try (Scanner myReader = new Scanner(is)) {
				while (myReader.hasNextLine()) {
					String data = myReader.nextLine();
					stopWords.add(data);
				}

			}
		} catch (IOException e) {
			throw new RuntimeException(e);
		}
	}

	// Extract metadata (title, description, language)
	public Metadata extractMetadata(String html) {
		String title = "NA";
		String description = "NA";
		String language = "NA";

		// Extract <title>
		java.util.regex.Matcher titleMatcher = java.util.regex.Pattern.compile("(?i)<title>(.*?)</title>")
				.matcher(html);
		if (titleMatcher.find()) {
			title = titleMatcher.group(1).trim();
		}

		// Extract <meta name="description" content="...">
		java.util.regex.Matcher descMatcher = java.util.regex.Pattern
				.compile("(?i)<meta\\s+name=[\"']description[\"']\\s+content=[\"'](.*?)[\"']").matcher(html);
		if (descMatcher.find()) {
			description = descMatcher.group(1).trim();
		}

		// Extract <html lang="...">
		java.util.regex.Matcher langMatcher = java.util.regex.Pattern.compile("(?i)<html[^>]*lang=[\"'](.*?)[\"']")
				.matcher(html);
		if (langMatcher.find()) {
			String langRaw = langMatcher.group(1).toLowerCase();
			if (langRaw.startsWith("en"))
				language = "en";
			else if (langRaw.startsWith("de"))
				language = "de";
		}

		return new Metadata(title, description, language);
	}

	private String removeStyleTags(String html) {
		if (html == null)
			return null;

		// Remove layout / formatting / meta tags explicitly
		String[] tagsToRemove = { "html", "head", "body", "div", "header", "nav", "footer", "section", "article",
				"aside", "main", "figure", "figcaption", "br", "ul", "li", "ol", "p", "b", "strong", "i", "em", "u",
				"span", "mark", "small", "sub", "sup", "code", "style", "title", "meta", "link", "form", "input",
				"button", "label" };

		for (String tag : tagsToRemove) {
			html = html.replaceAll("(?i)<" + tag + "(\\s[^>]*)?>", " ");
			html = html.replaceAll("(?i)</" + tag + ">", " ");
		}

		// Clean up remaining whitespace
		return html.replaceAll("\\s+", " ").trim();
	}

	private String removeSkeletonTags(String html) {
		if (html == null)
			return null;

		// Remove <!DOCTYPE ...> and XML declarations
		html = html.replaceAll("(?i)<!DOCTYPE[^>]*>", " ");
		html = html.replaceAll("(?i)<\\?xml[^>]*>", " ");

		// Remove <head> ... </head>, <script> ... </script>, and <style> ... </style>
		html = html.replaceAll("(?is)<head.*?</head>", " ");
		html = html.replaceAll("(?is)<script.*?</script>", " ");
		html = html.replaceAll("(?is)<style.*?</style>", " ");

		// Remove HTML comments <!-- ... -->
		html = html.replaceAll("(?s)<!--.*?-->", " ");

		// Remove all HTML tags (anything inside < >)
		html = html.replaceAll("(?s)<[^>]*>", " ");

		// Replace punctuation and symbols with spaces
		html = html.replaceAll("[\\p{Punct}]", " ");

		// Clean up extra whitespace
		return html.replaceAll("\\s+", " ").trim();
	}

	public ArrayList<String> lineScanner(String html) {
		ArrayList<String> parsedWords = new ArrayList<>();
		
        
        
		html = removeSkeletonTags(html);

		html = removeStyleTags(html);

		// Remove all HTML tags completely
		html = html.replaceAll("(?s)<[^>]*>", " ");

		// Normalize whitespace
		html = html.replaceAll("\\s+", " ").trim();

		// Split into words
		String[] words = html.split("\\s+");
		for (String word : words) {
			// Lowercase and remove unwanted characters
			word = word.toLowerCase();
			if (!word.isEmpty() && !stopWords.contains(word)) {
				parsedWords.add(word);
			}
		}


		return parsedWords;
	}
	
	private String removeScriptTags(String html) {
	    if (html == null) return null;
	    return html.replaceAll("(?is)<script.*?</script>", " ");
	}

    public String getCleanText(String html) {
        if (html == null) return "";
//      html = removeSkeletonTags(html);
        html = removeScriptTags(html);
        html = removeStyleTags(html);
        // remove remaining tags
        html = html.replaceAll("(?s)<[^>]*>", " ");
        // normalize whitespace and return
        return html.replaceAll("\\s+", " ").trim();
    }
    
    
    // Assignment 3
    public ArrayList<ImageInfo> extractImagesWithPosition(String html) {
        ArrayList<ImageInfo> images = new ArrayList<>();
        if (html == null) return images;

        // Regex patterns (compiled once)
        java.util.regex.Pattern imgPattern = java.util.regex.Pattern.compile("(?i)<img[^>]*>");
        java.util.regex.Pattern srcPattern = java.util.regex.Pattern.compile("(?i)src\\s*=\\s*['\"]([^'\"]+)['\"]");
        java.util.regex.Pattern altPattern = java.util.regex.Pattern.compile("(?i)alt\\s*=\\s*['\"]([^'\"]*)['\"]");

        java.util.regex.Matcher imgMatcher = imgPattern.matcher(html);

        while (imgMatcher.find()) {
            String imgTag = imgMatcher.group();

            // Extract src
            String src = "NA";
            java.util.regex.Matcher srcMatcher = srcPattern.matcher(imgTag);
            if (srcMatcher.find()) {
                src = srcMatcher.group(1);
            }

            // Extract alt
            String alt = "NA";
            java.util.regex.Matcher altMatcher = altPattern.matcher(imgTag);
            if (altMatcher.find()) {
                alt = altMatcher.group(1);
            }

            // Use the starting index of the tag as a unique "position"
            int position = imgMatcher.start();

            images.add(new ImageInfo(src, alt, position));
        }

        return images;
    }
    
    public ArrayList<ImageTerm> extractVicinity(String html, ImageInfo image, int windowSize) {
        ArrayList<ImageTerm> terms = new ArrayList<>();
        if (html == null || image == null) return terms;

        // 1️ Get clean text without tags
        String cleanText = getCleanText(html);

        // 2️ Split into words
        String[] words = cleanText.split("\\s+");

        // 3️ Map image.position (char index) to nearest word index
        int charPos = image.position;
        int wordIndex = 0;
        int charCounter = 0;

        for (int i = 0; i < words.length; i++) {
            charCounter += words[i].length() + 1; // +1 for space
            if (charCounter > charPos) {
                wordIndex = i;
                break;
            }
        }

        // 4️ Collect words around the image
        int start = Math.max(0, wordIndex - windowSize);
        int end = Math.min(words.length - 1, wordIndex + windowSize);

        for (int i = start; i <= end; i++) {
            int distance = Math.abs(i - wordIndex);
            terms.add(new ImageTerm(words[i].toLowerCase(), distance));
        }

        return terms;
    }

}





class Metadata {
    public String title;
    public String description;
    public String language;

    public Metadata(String title, String description, String language) {
        this.title = title;
        this.description = description;
        this.language = language;
    }
}

// Assignment 3
class ImageInfo {
    public String src;
    public String alt;
    public int position; // token index in document

    public ImageInfo(String src, String alt, int position) {
        this.src = src;
        this.alt = alt;
        this.position = position;
    }
}

// Assignment 3
class ImageTerm {
    public String term;
    public int distance;

    public ImageTerm(String term, int distance) {
        this.term = term;
        this.distance = distance;
    }
}

