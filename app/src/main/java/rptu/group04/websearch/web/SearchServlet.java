package rptu.group04.websearch.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import rptu.group04.websearch.app.ConfigLoader;
import rptu.group04.websearch.model.SearchResult;
import rptu.group04.websearch.queries.QueryProcessor;
import rptu.group04.websearch.storage.AdDAO;
import rptu.group04.websearch.storage.DocumentDAO;
import rptu.group04.websearch.storage.DocumentTermsDAO;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.util.*;
import java.util.stream.Collectors;

public class SearchServlet extends HttpServlet {
    private QueryParser parser;
    private QueryProcessor processor;
    private DocumentDAO documentDAO;
    private AdDAO adDAO;
    private DocumentTermsDAO documentTermsDAO;
    private SnippetGenerator snippetGenerator;
    private SynonymService synonymService;

    // -- language detection --
    private Set<String> englishBagOfWords;
    private Set<String> germanBagOfWords;

    private static final int TOP_N_WORDS = 50;
    // ------------------------


    @Override
    public void init() throws ServletException {
        super.init();
        try { // Forces the loading and registration of the postgresql jdbc driver
            Class.forName("org.postgresql.Driver");
            System.out.println("PostgreSQL-Treiber manuell geladen.");

            ConfigLoader config = ConfigLoader.getInstance();

            String dbUrl = config.getProperty("db.url");
            String user = config.getProperty("db.user");
            String password = config.getProperty("db.password");

            // load bags of words
            this.englishBagOfWords = loadTopWords("english_counts.txt", TOP_N_WORDS);
            this.germanBagOfWords = loadTopWords("german_counts.txt", TOP_N_WORDS);

            this.synonymService = new SynonymService();
            this.parser = new QueryParser(synonymService);
            this.processor = new QueryProcessor(dbUrl, user, password);
            this.documentDAO = new DocumentDAO(dbUrl, user, password);
            this.adDAO = new AdDAO(dbUrl, user, password);
            this.documentTermsDAO = new DocumentTermsDAO(dbUrl, user, password);
            this.snippetGenerator = new SnippetGenerator();
            System.out.println("Initialized SearchServlet");
        } catch (ClassNotFoundException e) {
            e.printStackTrace();
            throw new ServletException("PostgreSQL JDBC Driver not found", e);
        }
    }

    private Set<String> loadTopWords(String fileName, int limit) {
        Set<String> words = new HashSet<>();
        try (InputStream is = getClass().getClassLoader().getResourceAsStream(fileName)) {
            if (is == null) {
                System.err.println("File " + fileName + " not found");
                return words;
            }
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(is, StandardCharsets.UTF_8))) {
                String line;
                int count = 0;
                while ((line = reader.readLine()) != null && count < limit) {
                    line = line.trim();
                    if (line.isBlank()) continue;

                    String[] parts = line.split(" ");
                    if (parts.length > 0) {
                        String word = parts[0].toLowerCase();
                        words.add(word);
                        count++;
                    }
                }
            }
        } catch (IOException e) {
            System.err.println("Error reading file " + fileName + ": " + e.getMessage());
            e.printStackTrace();
        }
        return words;
    }

    /**
     * handles search request passed inside the q parameter
     *
     * @param req
     * @param resp
     * @throws IOException
     */
    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {

        String query = req.getParameter("q");
        String langParam = req.getParameter("lang");

        // -- Language Detection --
        String selectedLang;
        if (langParam != null && !langParam.isBlank()) {
            // user selected language -> use it
            selectedLang = langParam;
        } else if (query != null && !query.isBlank()) {
            // try to detect from query
            selectedLang = detectLanguageFromQuery(query);

            if (selectedLang.equals("ALL")) {
                // browser language
                Locale browserLocale = req.getLocale();
                if (browserLocale != null) {
                    String code = browserLocale.getLanguage();
                    if ("de".equalsIgnoreCase(code)) selectedLang = "de";
                    else if ("en".equalsIgnoreCase(code)) selectedLang = "en";
                }
            }
        } else {
            Locale browserLocale = req.getLocale();
            if (browserLocale != null && "de".equalsIgnoreCase(browserLocale.getLanguage())) {
                selectedLang = "de";
            } else if (browserLocale != null && "en".equalsIgnoreCase(browserLocale.getLanguage())) {
                selectedLang = "en";
            } else {
                selectedLang = "ALL";
            }
        }
        // ------------------------

        resp.setContentType("text/html; charset=UTF-8");
        PrintWriter out = resp.getWriter();

        out.println("<html><head><title>Search Results</title>");

        out.println("""
                <style>
                    body {
                        font-family: Arial, Helvetica, sans-serif;
                        background-color: lightgray;
                        text-align: center;
                        margin: 0;
                        padding: 0;
                        display: block;
                        min-height: 90vh;
                    }
                
                    h1 {
                        color: #151515;
                        font-weight: 300;
                        font-size: 3.5rem;
                        margin-bottom: 2rem;
                        margin-top: 2rem;
                    }
                
                    form {
                        display: flex;
                        width: 600px;
                        margin: 0 auto 2rem auto;
                
                        border: 1px solid #dfe1e5;
                        border-radius: 24px;
                        box-shadow: 0 2px 5px rgba(0, 0, 0, 0.1);
                        overflow: hidden;
                    }
                
                    /* Navigation Bar Style */
                    .nav { margin-bottom: 20px; font-size: 14px; }
                    .nav a { text-decoration: none; color: #5f6368; margin: 0 10px; padding-bottom: 5px; }
                    .nav a.active { color: #1a73e8; border-bottom: 3px solid #1a73e8; font-weight: bold; }
                
                    select {
                        border: none;
                        border-left: 1px solid #dfe1e5;
                        background-color: transparent;
                        font-size: 14px;
                        padding: 0 10px;
                        color: #555;
                        outline: none;
                        cursor: pointer;
                    }
                
                    input[type="text"] {
                        flex-grow: 1;
                        border: none;
                        padding: 14px 22px;
                        font-size: 16px;
                        outline: none;
                        background-color: transparent;
                        border-top-left-radius: 24px;
                        border-bottom-left-radius: 24px;
                    }
                
                    button[type="submit"] {
                        border: none;
                        border-top-right-radius: 24px;
                        border-bottom-right-radius: 24px;
                        background-color: #2680e0;
                        color: white;
                        padding: 0 25px;
                        font-size: 16px;
                        font-weight: bold;
                        cursor: pointer;
                        outline: none;
                    }
                
                    button[type="submit"]:hover {
                        background-color: #246ebd;
                    }
                
                    ol {
                        width: 600px;
                        margin: 0 auto;
                        padding: 0;
                        list-style-type: decimal;
                        text-align: left;
                    }
                
                    li {
                       margin-bottom: 15px;
                       border: 1px solid #dfe1e5;
                       padding: 12px 18px;
                       border-radius: 8px;
                       background-color: #fff;
                       box-shadow: 0 1px 3px rgba(0,0,0,0.05);
                    }
                
                    li a {
                       font-size: 1.2em;
                       color: #0056b3;
                       text-decoration: none;
                    }
                
                    li a:hover {
                       text-decoration: underline;
                    }
                
                    li small {
                       color: #555;
                       display: block;
                       margin-top: 4px;
                    }
                
                    hr {
                        border: 0;
                        border-top: 1px solid #dfe1e5;
                        width: 600px;
                        margin: 2rem auto;
                    }
                
                    p {
                        width: 600px;
                        margin: 1rem auto;
                        text-align: left;
                    }
                
                </style>
                """);

        out.println("</head><body>");
        out.println("<h1>Group 04 Web Search</h1>");

        String qVal = (query != null ? query.replace("\"", "&quot;") : "");


        out.println("<div class='search-container'><form action='search' method='get'>");
        out.println("<input type='text' name='q' value='" + qVal + "' placeholder='Enter your query...'>");

        // language dropdown
        out.println("<select name='lang'>");
        out.println("<option value='ALL'" + (selectedLang.equals("ALL") ? "selected" : "") + ">All Languages</option>");
        out.println("<option value='en'" + (selectedLang.equals("en") ? "selected" : "") + ">English</option>");
        out.println("<option value='de'" + (selectedLang.equals("de") ? "selected" : "") + ">German</option>");
        out.println("</select>");

        out.println("<button type='submit'>Search</button></form>");

        // --- NAVIGATION LINKS ---
        out.println("<div class='nav'>");
        out.println("<a href='search?q=" + qVal + "&lang=" + selectedLang + "' class='active'>Web</a>");
        out.println("<a href='images?q=" + qVal + "'>Images</a>");
        out.println("<a href='meta?q=" + qVal + "'>Meta</a>");
        out.println("</div>");
        // ------------------------

        if (query == null || query.isBlank()) {
            out.println("<p>No query provided.</p>");
            out.println("</body></html>");
            return;
        }


        // Raw query terms for ads
        Set<String> adQueryTerms = new HashSet<>();
        for (String token : query.toLowerCase().split("\\s+")) {
            token = token.replaceAll("[^a-z0-9äöüß]", "");
            if (!token.isBlank()) adQueryTerms.add(token);
        }

//        out.println(
//        	    "<p style='width:600px;margin:10px auto;color:#b00020;'>"
//        	  + "<b>[DEBUG]</b> Ad query terms: "
//        	  + adQueryTerms
//        	  + "</p>"
//        	);

        List<AdDAO.AdResult> ads = Collections.emptyList();


        try {
            ads = adDAO.findBestAds(
                    new ArrayList<>(adQueryTerms),
                    4
            );
        } catch (SQLException e) {
            System.err.println("Ad lookup failed: " + e.getMessage());
            e.printStackTrace();
        }

//        out.println(
//        	    "<p style='width:600px;margin:10px auto;color:#b00020;'>"
//        	  + "<b>[DEBUG]</b> Ads returned: "
//        	  + ads.size()
//        	  + "</p>"
//        	);


        // 1. Parse query
        ParsedQuery pq = parser.parse(query, selectedLang);

        // DEBUG
        System.out.println("=============================================");
        System.out.println("Neue Suche empfangen: " + query);
        System.out.println("Geparste Abfrage (optional): " + pq.termGroups());
        System.out.println("Geparste Abfrage (Pflicht): " + pq.requiredPhrases());
        System.out.println("Geparste Abfrage (Site): " + pq.site());

        List<Set<String>> termGroups = pq.termGroups();
        List<String> mandatoryTerms = new ArrayList<>(pq.requiredPhrases());

        // collect all terms for snippet highlighting
        List<String> allSnippetTerms = new ArrayList<>();
        for (Set<String> g : termGroups) allSnippetTerms.addAll(g);
        allSnippetTerms.addAll(mandatoryTerms);

        // --- SEARCH ---
        List<Map.Entry<Integer, Double>> baseResults;

        if (mandatoryTerms.isEmpty()) {
            // CASE 1: no mandatory terms
            // -> only OR-search
            if (termGroups.isEmpty()) {
                baseResults = new ArrayList<>();
            } else {
                baseResults = processor.queryExpanded(termGroups, 100, 3, false, selectedLang);
            }
        } else {
            // CASE 2: There are mandatory terms -> conjunctive search
            List<Set<String>> mandatoryGroups = new ArrayList<>();
            for (String term : mandatoryTerms) mandatoryGroups.add(Collections.singleton(term));

            // search for documents containing ALL mandatory terms
            baseResults = processor.queryExpanded(mandatoryGroups, 100, 3, true, selectedLang);

            // if we have results and there are optional terms
            if (!baseResults.isEmpty() && !termGroups.isEmpty()) {
                // get scores for optional terms
                List<Map.Entry<Integer, Double>> optionalScores =
                        processor.queryExpanded(termGroups, 100, 3, false, selectedLang);

                Map<Integer, Double> optionalScoreMap = optionalScores.stream()
                        .collect(Collectors.toMap(Map.Entry::getKey, Map.Entry::getValue));

                // add scores (base + optional)
                Map<Integer, Double> combinedMap = new HashMap<>();
                for (Map.Entry<Integer, Double> entry : baseResults) {
                    double baseScore = entry.getValue();
                    double boost = optionalScoreMap.getOrDefault(entry.getKey(), 0.0);
                    combinedMap.put(entry.getKey(), baseScore + boost);
                }

                // sort by score
                baseResults = combinedMap.entrySet().stream()
                        .sorted(Map.Entry.<Integer, Double>comparingByValue().reversed())
                        .collect(Collectors.toList());
            }
        }

        // -- Spellchecker --
        String[] tokens = query.trim().split("\\s+");
        List<String> termsToCheck = new ArrayList<>();

        for (int i = 0; i < tokens.length; i++) {
            String t = tokens[i];

            // ignore site filter
            if (t.toLowerCase().startsWith("site:")) continue;

            // check for quotation marks
            boolean quoted = t.length() > 2 && t.startsWith("\"") && t.endsWith("\"");
            String cleanTerm = t;
            if (quoted) {
                // Anführungszeichen entfernen für den Check
                cleanTerm = t.substring(1, t.length() - 1);
            }

            if (!cleanTerm.isBlank()) {
                termsToCheck.add(cleanTerm.toLowerCase());
            }
        }

        if (!termsToCheck.isEmpty()) {
            // get suggestions
            String suggestionResult = documentTermsDAO.suggestBestSpelling(termsToCheck, 2);
            String[] suggestions = suggestionResult.split("\\s+");

            boolean modified = false;
            StringBuilder sb = new StringBuilder();

            int checkCursor = 0;
            for (int i = 0; i < tokens.length; i++) {
                if (i > 0) sb.append(" ");

                // is the current token corrected?
                if (checkCursor < suggestions.length && !tokens[i].startsWith("site:") && !tokens[i].startsWith("~")) {
                    String orig = termsToCheck.get(checkCursor);
                    String sugg = suggestions[checkCursor];
                    if (!orig.equalsIgnoreCase(sugg)) modified = true;

                    boolean q = tokens[i].startsWith("\"");
                    sb.append(q ? "\"" + sugg + "\"" : sugg);
                    checkCursor++;
                } else {
                    // token is not corrected
                    sb.append(tokens[i]);
                }
            }

            if (modified) {
                String enc = java.net.URLEncoder.encode(sb.toString(), StandardCharsets.UTF_8);
                out.println("<p>Did you mean: <a href='" + req.getRequestURL() + "?q=" + enc + "&lang=ALL'>" + sb.toString() + "</a>?</p>");
            }
        }

        // ------------------------

        out.println("<hr>");

        // ===================== ADS SECTION =====================
        if (ads != null && !ads.isEmpty()) {

            out.println("<div style='width:600px;margin:0 auto 20px auto;'>");

            out.println("""
                        <div style='
                            font-size: 14px;
                            color: #555;
                            margin-bottom: 8px;
                            font-weight: bold;
                        '>
                            Advertisements
                        </div>
                    """);

            for (AdDAO.AdResult ad : ads) {

                out.println("<div style='"
                        + "border:1px solid #dfe1e5;"
                        + "padding:12px;"
                        + "margin-bottom:10px;"
                        + "border-radius:8px;"
                        + "background-color:#fff;"
                        + "box-shadow:0 1px 3px rgba(0,0,0,0.05);"
                        + "'>");

                // optional image
                if (ad.imageUrl != null && !ad.imageUrl.isBlank()) {
                    out.println("<img src='" + ad.imageUrl + "' "
                            + "style='max-width:80px;float:right;margin-left:10px;'>");
                }

                // clickable ad (redirect servlet later)
                out.println("<a href='ad-click?adId=" + ad.adId + "' "
                        + "style='font-size:1.1em;color:#1a73e8;text-decoration:none;'>");
                out.println(ad.displayText);
                out.println("</a>");

                out.println("<div style='color:#006621;font-size:12px;'>"
                        + ad.targetUrl
                        + "</div>");

                out.println("<div style='clear:both'></div>");

                out.println("<div style='font-size:11px;color:#888;margin-top:6px;'>"
                        + "<b>Advertisement</b>"
                        + "</div>");

                out.println("</div>");
            }

            out.println("</div>");
        }
        // =================== END ADS SECTION ===================


        out.println("<h2>Results for: " + (query != null ? query : "") + "</h2>");

        if (baseResults.isEmpty()) {
            out.println("<p>No results found for these terms</p>");
        } else {
            List<Integer> docIds = baseResults.stream().map(Map.Entry::getKey).toList();
            Map<Integer, SearchResult> fullResultsMap = documentDAO.getResultsByIds(docIds);

            List<SearchResult> finalResults = new ArrayList<>();
            for (Map.Entry<Integer, Double> rankedEntry : baseResults) {
                SearchResult result = fullResultsMap.get(rankedEntry.getKey());
                if (result == null) continue;
                if (pq.site() != null && !result.getUrl().contains(pq.site())) continue;

                result.setScore(rankedEntry.getValue());

                var snippet = snippetGenerator.generateSnippet(result.getFullText(), allSnippetTerms);
                result.setSnippet(snippet.text);

                // -- Missing terms mapping --
                Set<String> missingOriginalTerms = new HashSet<>();
                Set<String> foundTerms = snippet.foundTerms; // stemmed, found words

                // 1. Check optional groups (~-Extension)
                if (pq.termGroups() != null) {
                    for (Set<String> group : pq.termGroups()) {
                        // Check: Has any word from this group (original or synonym) been found?
                        // Collections.disjoint returns true if there is NO commonality.
                        boolean groupFound = !Collections.disjoint(group, foundTerms);

                        if (!groupFound) {
                            // Wenn nichts aus der Gruppe gefunden wurde, markieren wir den *ursprünglichen* Begriff als fehlend.
                            // Wir holen uns irgendein Wort aus der Gruppe (z.B. das erste) und schauen in der Map nach dem Original.
                            if (!group.isEmpty()) {
                                String representative = group.iterator().next();
                                String original = pq.stemmedToOriginalMap().get(representative);
                                if (original != null) missingOriginalTerms.add(original);
                            }
                        }
                    }
                }

                // 2. Check required phrases (treated as exact matches)
                if (pq.requiredPhrases() != null) {
                    for (String phrase : pq.requiredPhrases()) {
                        if (!foundTerms.contains(phrase)) {
                            String original = pq.stemmedToOriginalMap().getOrDefault(phrase, phrase);
                            missingOriginalTerms.add(original);
                        }
                    }
                }

                result.setMissingTerms(missingOriginalTerms);
                // ----------------------------

                finalResults.add(result);
            }

            out.println("<ol>");
            finalResults.stream().limit(20).forEach(r -> {
                String missing = String.join(", ", r.getMissingTerms());
                if (!missing.isEmpty()) {
                    out.printf("<li><small><a href=\"%s\">%s</a><br></small><a href=\"%s\">%s</a><br>%s</br><small>(Score: %.4f) Missing: %s</small></li>",
                            r.getUrl(), r.getUrl(), r.getUrl(), r.getTitle(), r.getSnippet(), r.getScore(), missing);
                } else {
                    out.printf("<li><small><a href=\"%s\">%s</a><br></small><a href=\"%s\">%s</a><br>%s</br><small>(Score: %.4f)</small></li>",
                            r.getUrl(), r.getUrl(), r.getUrl(), r.getTitle(), r.getSnippet(), r.getScore());
                }

            });
            out.println("</ol>");

            if (finalResults.isEmpty()) {
                out.println("<p>No results found after applying the 'site:' filter.</p>");
            }
        }

        out.println("</body></html>");
    }

    private String detectLanguageFromQuery(String query) {
        String[] words = query.toLowerCase().split("[^a-zäöüß]+");

        int scoreDe = 0;
        int scoreEn = 0;

        for (String word : words) {
            if (word.isBlank()) continue;
            if (this.englishBagOfWords.contains(word)) scoreEn++;
            if (this.germanBagOfWords.contains(word)) scoreDe++;
        }

        if (scoreDe > scoreEn) return "de";
        if (scoreDe < scoreEn) return "en";
        return "ALL";
    }
}
