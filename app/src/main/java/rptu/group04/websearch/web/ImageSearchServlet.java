package rptu.group04.websearch.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import rptu.group04.websearch.app.ConfigLoader;
import rptu.group04.websearch.storage.ImageFeatureDAO;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class ImageSearchServlet extends HttpServlet {
    private ImageFeatureDAO imageFeatureDAO;
    private QueryParser parser;
    private SynonymService synonymService;

    @Override
    public void init() throws ServletException {
        super.init();
        try {
            Class.forName("org.postgresql.Driver");
            ConfigLoader config = ConfigLoader.getInstance();
            String dbUrl = config.getProperty("db.url");
            String user = config.getProperty("db.user");
            String password = config.getProperty("db.password");

            this.imageFeatureDAO = new ImageFeatureDAO(dbUrl, user, password);
            this.synonymService = new SynonymService();
            this.parser = new QueryParser(this.synonymService);

            System.out.println("ImageSearchServlet initialized.");
        } catch (Exception e) {
            throw new ServletException("Failed to initialize ImageSearchServlet", e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String query = req.getParameter("q");
        String qVal = (query != null ? query.replace("\"", "&quot;") : "");

        resp.setContentType("text/html; charset=UTF-8");
        PrintWriter out = resp.getWriter();

        out.println("<html><head><title>Image Search</title>");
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
                        /* Image Grid */
                        .image-container {
                            display: grid;
                            grid-template-columns: repeat(auto-fill, minmax(200px, 1fr));
                            gap: 15px;
                        }
                        .image-item {
                            background: white;
                            border: 1px solid #ddd;
                            border-radius: 8px;
                            overflow: hidden;
                            text-align: center;
                            transition: transform 0.2s;
                        }
                        .image-item:hover {
                            transform: scale(1.02);
                            box-shadow: 0 4px 8px rgba(0,0,0,0.1);
                        }
                        .image-item img {
                            max-width: 100%;
                            height: 150px;
                            object-fit: cover;
                            background-color: #eee;
                        }
                        .image-info {
                            padding: 8px;
                            font-size: 12px;
                            color: #555;
                            text-overflow: ellipsis;
                            white-space: nowrap;
                            overflow: hidden;
                        }
                    </style>
                """);
        out.println("</head><body>");
        out.println("<h1>Group 04 Web Search</h1>");

        // --- HEADER & NAVIGATION ---
        out.println("<div class='header'>");

        out.println("<form action='images' method='get' class='search-box'>");
        out.println("<input type='text' name='q' value='" + qVal + "'>");
        out.println("<button type='submit'>Search</button>");
        out.println("</form>");

        // Navigation Tabs
        out.println("<div class='nav'>");
        out.println("<a href='search?q=" + qVal + "&lang=ALL'>Web</a>");
        out.println("<a href='images?q=" + qVal + "' class='active'>Images</a>");
        out.println("<a href='meta?q=" + qVal + "'>Meta</a>");
        out.println("</div>");

        out.println("</div>");
        // End Header

        if (query != null && !query.isBlank()) {
            ParsedQuery pq = parser.parse(query);

            List<String> allTerms = new ArrayList<>();
            if (pq.termGroups() != null) {
                for (Set<String> group : pq.termGroups()) {
                    allTerms.addAll(group);
                }
            }
            if (pq.requiredPhrases() != null) {
                allTerms.addAll(pq.requiredPhrases());
            }


            // Scoring parameters
            double lambda = 0.1;
            double altWeight = 0.5;

            // perform search
            Map<String, Double> scores = imageFeatureDAO.computeScoresFromQuery(allTerms, lambda, altWeight);

            if (scores.isEmpty()) {
                out.println("<p>No images found for: <b>" + qVal + "</b></p>");
            } else {
                // sort by score
                List<Map.Entry<String, Double>> sortedImages = scores.entrySet().stream()
                        .sorted(Map.Entry.<String, Double>comparingByValue().reversed())
                        .limit(50) // Limit für UI
                        .toList();

                out.println("<hr>");
                out.println("<div class='image-container'>");
                for (Map.Entry<String, Double> entry : sortedImages) {
                    String src = entry.getKey();
                    Double score = entry.getValue();

                    out.println("<div class='image-item'>");
                    // link to picture
                    out.println("<a href='" + src + "' target='_blank'>");
                    out.println("<img src='" + src + "' alt='Image'>");
                    out.println("</a>");
                    out.println("<div class='image-info'>");
                    out.printf("Score: %.4f", score);
                    out.println("</div>");
                    out.println("</div>");
                }
                out.println("</div>");
            }
        }

        out.println("</body></html>");
    }
}
