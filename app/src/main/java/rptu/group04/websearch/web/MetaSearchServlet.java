package rptu.group04.websearch.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import rptu.group04.websearch.app.ConfigLoader;
import rptu.group04.websearch.model.SearchResult;
import rptu.group04.websearch.queries.MetaQueryProcessor;
import rptu.group04.websearch.storage.StatsDAO;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;

public class MetaSearchServlet extends HttpServlet {
    private MetaQueryProcessor metaProcessor;

    @Override
    public void init() throws ServletException {
        try {
            Class.forName("org.postgresql.Driver");
            ConfigLoader config = ConfigLoader.getInstance();
            String dbUrl = config.getProperty("db.url");
            String user = config.getProperty("db.user");
            String password = config.getProperty("db.password");

            StatsDAO statsDAO = new StatsDAO(dbUrl, user, password);
            this.metaProcessor = new MetaQueryProcessor(statsDAO);

            System.out.println("MetaSearchServlet initialized.");
        } catch (Exception e) {
            throw new ServletException("Failed to initialize MetaSearch", e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String query = req.getParameter("q");
        String qVal = (query != null ? query.replace("\"", "&quot;") : "");

        resp.setContentType("text/html; charset=UTF-8");
        PrintWriter out = resp.getWriter();

        out.println("<html><head><title>Meta Search</title>");

        out.println("""
                    <style>
                                            body {
                                                font-family: Arial, Helvetica, sans-serif;
                                                background-color: lightgray;
                                                text-align: center;
                                                margin: 0;
                                                padding: 0;
                                                display: flex;
                                                flex-direction: column;
                                                align-items: center;
                                                min-height: 90vh;
                                            }
                
                                            h1 {
                                                color: #151515;
                                                font-weight: 300;
                                                font-size: 3.5rem;
                                                margin-bottom: 2rem;
                                                margin-top: 2rem;
                                            }
                
                                            /* Suchleiste */
                                            form {
                                                display: flex;
                                                width: 600px;
                                                margin: 0 auto 2rem auto;
                                                border: 1px solid #dfe1e5;
                                                border-radius: 24px;
                                                box-shadow: 0 2px 5px rgba(0, 0, 0, 0.1);
                                                overflow: hidden;
                                                background-color: white;
                                            }
                
                                            input[type="text"] {
                                                flex-grow: 1;
                                                border: none;
                                                padding: 14px 22px;
                                                font-size: 16px;
                                                outline: none;
                                                background-color: transparent;
                                            }
                
                                            button {
                                                border: none;
                                                background-color: #2680e0;
                                                color: white;
                                                padding: 0 25px;
                                                font-size: 16px;
                                                font-weight: bold;
                                                cursor: pointer;
                                                outline: none;
                                            }
                
                                            button:hover {
                                                background-color: #246ebd;
                                            }
                
                                            h2 { font-weight: 300; }
                
                                            /* Ergebnisliste */
                                            ol {
                                                width: 600px;
                                                margin: 0 auto;
                                                padding: 0;
                                                list-style-type: none; /* Keine Nummern für Meta-Results, da gemischt */
                                                text-align: left;
                                            }
                
                                            li {
                                                margin-bottom: 15px;
                                                border: 1px solid #dfe1e5;
                                                padding: 15px;
                                                border-radius: 8px;
                                                background-color: #fff;
                                                box-shadow: 0 1px 3px rgba(0,0,0,0.05);
                                            }
                
                                            /* Link Titel */
                                            li a {
                                                font-size: 1.2em;
                                                color: #1a0dab;
                                                text-decoration: none;
                                            }
                
                                            li a:hover {
                                                text-decoration: underline;
                                            }
                
                                            /* Grüne URL */
                                            .url-text {
                                                color: #006621;
                                                font-size: 14px;
                                                display: block;
                                                margin-bottom: 4px;
                                            }
                
                                            /* Meta Infos (Source Badge, Score) */
                                            .meta-info {
                                                font-size: 12px;
                                                color: #666;
                                                margin-top: 8px;
                                                display: flex;
                                                align-items: center;
                                                flex-direction: column;
                                                gap: 4px;
                                            }
                
                                            .source-badge {
                                                background-color: #e8f0fe;
                                                color: #1967d2;
                                                padding: 2px 8px;
                                                border-radius: 12px;
                                                font-weight: bold;
                                                margin-right: 10px;
                                                font-size: 11px;
                                                border: 1px solid #d2e3fc;
                                            }
                
                                            .admin-link {
                                                margin-top: 40px;
                                                font-size: 12px;
                                                margin-bottom: 40px;
                                            }
                                            .admin-link a { color: #555; text-decoration: none; }
                                            .admin-link a:hover { text-decoration: underline; }
                
                                            /* Navigation Bar Style */
                                            .nav { margin-bottom: 20px; font-size: 14px; }
                                            .nav a { text-decoration: none; color: #5f6368; margin: 0 10px; padding-bottom: 5px; }
                                            .nav a.active { color: #1a73e8; border-bottom: 3px solid #1a73e8; font-weight: bold; }
                                        
                
                                        </style>
                """);
        out.println("</head><body>");

        out.println("<h1>Meta Search Engine</h1>");

        out.println("<form action='meta' method='get'>");
        out.println("<input type='text' name='q' value='" + qVal + "' placeholder='Search across multiple engines...' required>");
        out.println("<button type='submit'>Search</button>");
        out.println("</form>");

        // --- NAVIGATION LINKS ---
        out.println("<div class='nav'>");
        out.println("<a href='search?q=" + qVal + "'>Web</a>");
        out.println("<a href='images?q=" + qVal + "'>Images</a>");
        out.println("<a href='meta?q=" + qVal + "' class='active'>Meta</a>");
        out.println("</div>");
        // ------------------------

        if (query != null && !query.isBlank()) {
            out.println("<h2>Results for: " + qVal + "</h2>");

            // Meta-Suche ausführen (Standard: 20 Ergebnisse)
            List<SearchResult> results = metaProcessor.search(query, 20);

            if (results.isEmpty()) {
                out.println("<p>No results found from peer engines.</p>");
            } else {
                out.println("<ol>");
                for (SearchResult r : results) {
                    out.println("<li>");
                    // Title
                    String displayTitle = r.getTitle();
                    if (displayTitle == null || displayTitle.isBlank()) displayTitle = r.getUrl();

                    out.println("<a href='" + r.getUrl() + "'>" + displayTitle + "</a>");

                    // URL
                    out.println("<span class='url-text'>" + r.getUrl() + "</span>");

                    // Meta Infos (Source & Score)
                    out.println("<div class='meta-info'>");
                    out.println("<span class='source-badge'>" + r.getSource() + "</span>");
                    out.printf("Score: %.4f", r.getScore());
                    out.println("</div>");

                    out.println("</li>");
                }
                out.println("</ol>");
            }
        }

        out.println("<div class='admin-link'><a href='admin'>Admin Configuration</a></div>");
        out.println("</body></html>");
    }

    @Override
    public void destroy() {
        if (metaProcessor != null) {
            metaProcessor.shutdown();
        }
    }
}
