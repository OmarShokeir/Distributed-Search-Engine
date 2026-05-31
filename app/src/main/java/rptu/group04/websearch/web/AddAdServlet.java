package rptu.group04.websearch.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import rptu.group04.websearch.app.ConfigLoader;
import rptu.group04.websearch.storage.AdDAO;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@WebServlet("/add-ad")
public class AddAdServlet extends HttpServlet {

    private AdDAO adDAO;

    @Override
    public void init() throws ServletException {
        super.init();
        try {
            // Force JDBC driver loading (same as SearchServlet)
            Class.forName("org.postgresql.Driver");

            ConfigLoader config = ConfigLoader.getInstance();

            String dbUrl = config.getProperty("db.url");
            String user = config.getProperty("db.user");
            String password = config.getProperty("db.password");

            this.adDAO = new AdDAO(dbUrl, user, password);

            System.out.println("Initialized AddAdServlet");
        } catch (ClassNotFoundException e) {
            throw new ServletException("PostgreSQL JDBC Driver not found", e);
        }
    }

    @Override
    protected void doPost(HttpServletRequest req, HttpServletResponse resp)
            throws ServletException, IOException {

        try {
            // ---- customer ----
            String customerName = req.getParameter("customerName");
            String customerEmail = req.getParameter("customerEmail");

            // ---- ad ----
            String targetUrl = req.getParameter("targetUrl");
            String displayText = req.getParameter("displayText");
            String imageUrl = req.getParameter("imageUrl");

            double cpc = Double.parseDouble(req.getParameter("cpc"));
            double budget = Double.parseDouble(req.getParameter("budget"));

            // ---- n-grams ----
            List<String> ngrams = Arrays.stream(req.getParameter("ngrams").split(","))
                    .map(String::trim)
                    .map(String::toLowerCase)
                    .filter(s -> !s.isBlank())
                    .collect(Collectors.toList());

            // ---- DB operations ----
            int customerId = adDAO.createCustomer(customerName, customerEmail);

            adDAO.createAd(
                    customerId,
                    targetUrl,
                    displayText,
                    imageUrl,
                    cpc,
                    budget,
                    ngrams
            );

            resp.sendRedirect("add-ad-success.html");

        } catch (SQLException e) {
            e.printStackTrace();
            throw new ServletException("Failed to create advertisement", e);
        }
    }
}
