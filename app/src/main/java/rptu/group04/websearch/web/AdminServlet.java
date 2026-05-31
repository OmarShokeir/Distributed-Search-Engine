package rptu.group04.websearch.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import rptu.group04.websearch.app.ConfigLoader;
import rptu.group04.websearch.storage.StatsDAO;
import rptu.group04.websearch.storage.StatsDAO.PeerEngine;

import java.io.IOException;
import java.io.PrintWriter;
import java.util.List;

public class AdminServlet extends HttpServlet {
    private StatsDAO statsDAO;

    @Override
    public void init() throws ServletException {
        try {
            Class.forName("org.postgresql.Driver");
            ConfigLoader config = ConfigLoader.getInstance();
            String dbUrl = config.getProperty("db.url");
            String user = config.getProperty("db.user");
            String password = config.getProperty("db.password");

            this.statsDAO = new StatsDAO(dbUrl, user, password);
            System.out.println("AdminServlet initialized.");
        } catch (Exception e) {
            throw new ServletException("Failed to initialize AdminServlet", e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        resp.setContentType("text/html; charset=UTF-8");
        PrintWriter out = resp.getWriter();

        List<PeerEngine> engines = statsDAO.getAllEngines();

        // load value from db
        String percentageStr = statsDAO.getConfigValue("selection_percentage", "0.5");
        double selectionPercentage = Double.parseDouble(percentageStr);

        out.println("<html><head><title>Meta-Search Admin</title>");
        out.println("""
                    <style>
                        body {
                            font-family: Arial, Helvetica, sans-serif;
                            background-color: lightgray;
                            padding: 20px;
                        }
                        h1, h2 { color: #151515; }
                        .container {
                            max-width: 800px;
                            margin: 0 auto;
                            background: white;
                            padding: 20px;
                            border-radius: 8px;
                            box-shadow: 0 2px 5px rgba(0,0,0,0.1);
                        }
                        table {
                            width: 100%;
                            border-collapse: collapse;
                            margin-top: 10px;
                        }
                        th, td {
                            padding: 10px;
                            border-bottom: 1px solid #ddd;
                            text-align: left;
                        }
                        th { background-color: #f1f1f1; }
                        .status-active { color: green; font-weight: bold; }
                        .status-inactive { color: red; font-weight: bold; }
                        .form-group { margin-bottom: 15px; }
                        input[type="text"], input[type="number"] {
                            padding: 8px;
                            width: 300px;
                            border: 1px solid #ccc;
                            border-radius: 4px;
                        }
                        button {
                            padding: 8px 15px;
                            background-color: #007bff;
                            color: white;
                            border: none;
                            border-radius: 4px;
                            cursor: pointer;
                        }
                        button:hover { background-color: #0056b3; }
                        button.delete { background-color: #dc3545; }
                        button.delete:hover { background-color: #a71d2a; }
                        .nav { margin-bottom: 20px; }
                        .nav a {
                        margin-right: 15px;
                        text-decoration: none;
                        color: #007bff;
                        }
                    </style>
                """);
        out.println("</head><body>");

        out.println("<div class='container'>");
        out.println("<div class='nav'><a href='search'>&larr; Back to Search</a></div>");
        out.println("<h1>Meta-Search Administration</h1>");

        // GLOBAL CONFIG
        out.println("<h2>Configuration</h2>");
        out.println("<form method='post' action='admin'>");
        out.println("<input type='hidden' name='action' value='updateConfig'>");
        out.println("<div class='form-group'>");
        out.println("<label>Selection Percentage (0.1 - 1.0): </label>");
        out.println("<input type='number' name='percentage' step='0.1' min='0.1' max='1.0' value='" + selectionPercentage + "'>");
        out.println("<button type='submit'>Save Config</button>");
        out.println("</div>");
        out.println("</form>");

        // ADD ENGINE
        out.println("<h2>Add Peer Engine</h2>");
        out.println("<form method='post' action='admin'>");
        out.println("<input type='hidden' name='action' value='add'>");
        out.println("<div class='form-group'>");
        out.println("<input type='text' name='name' placeholder='Name (e.g. Group 01)' required> ");
        out.println("<input type='text' name='url' placeholder='URL (e.g. http://192.168.1.5:8080/is-project)' required>");
        out.println("<button type='submit'>Add Engine</button>");
        out.println("</div>");
        out.println("</form>");

        // LIST ENGINES
        out.println("<h2>Registered Search Engines</h2>");
        if (engines.isEmpty()) {
            out.println("<p>No peer engines registered yet.</p>");
        } else {
            out.println("<table><thead><tr><th>Name</th><th>URL</th><th>Status</th><th>CW (Stats)</th><th>Actions</th></tr></thead><tbody>");
            for (PeerEngine pe : engines) {
                out.println("<tr>");
                out.println("<td>" + pe.name + "</td>");
                out.println("<td>" + pe.url + "</td>");
                out.println("<td>" + (pe.isActive ? "<span class='status-active'>Active</span>" : "<span class='status-inactive'>Inactive</span>") + "</td>");
                out.println("<td>" + pe.cw + "</td>");
                out.println("<td>");

                // Toggle Button
                out.println("<form method='post' action='admin' style='display:inline;'>");
                out.println("<input type='hidden' name='action' value='toggle'>");
                out.println("<input type='hidden' name='id' value='" + pe.id + "'>");
                out.println("<input type='hidden' name='currentStatus' value='" + pe.isActive + "'>");
                out.println("<button type='submit' style='background-color: " + (pe.isActive ? "#ffc107; color:black" : "#28a745") + "'>" + (pe.isActive ? "Deactivate" : "Activate") + "</button>");
                out.println("</form> ");

                // Delete Button
                out.println("<form method='post' action='admin' style='display:inline;'>");
                out.println("<input type='hidden' name='action' value='delete'>");
                out.println("<input type='hidden' name='id' value='" + pe.id + "'>");
                out.println("<button type='submit' class='delete'>Delete</button>");
                out.println("</form>");

                out.println("</td>");
                out.println("</tr>");
            }
            out.println("</tbody></table>");
        }

        out.println("</div></body></html>");
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp) throws IOException {
        String action = req.getParameter("action");

        if ("add".equals(action)) {
            String name = req.getParameter("name");
            String url = req.getParameter("url");
            if (name != null && url != null && !url.isBlank()) {
                // normalize url: remove "/" at the end
                if (url.endsWith("/")) url = url.substring(0, url.length() - 1);
                statsDAO.addSearchEngine(url, name);
            }
        } else if ("delete".equals(action)) {
            try {
                int id = Integer.parseInt(req.getParameter("id"));
                statsDAO.removeEngine(id);
            } catch (NumberFormatException e) { /* ignore */ }
        } else if ("toggle".equals(action)) {
            try {
                int id = Integer.parseInt(req.getParameter("id"));
                boolean current = Boolean.parseBoolean(req.getParameter("currentStatus"));
                statsDAO.toggleEngineStatus(id, !current);
            } catch (NumberFormatException e) { /* ignore */ }
        } else if ("updateConfig".equals(action)) {
            try {
                double val = Double.parseDouble(req.getParameter("percentage"));
                if (val > 0 && val <= 1.0) {
                    // store value in db
                    statsDAO.setConfigValue("selection_percentage", String.valueOf(val));
                }
            } catch (NumberFormatException e) { /* ignore */ }
        }

        // redirect to admin page (Post-Redirect-Get Pattern)
        resp.sendRedirect("admin");
    }

}
