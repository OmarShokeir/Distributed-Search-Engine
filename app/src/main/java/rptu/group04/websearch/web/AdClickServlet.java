package rptu.group04.websearch.web;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.*;
import rptu.group04.websearch.app.ConfigLoader;
import rptu.group04.websearch.storage.AdDAO;

import java.io.IOException;
import java.sql.SQLException;

@WebServlet("/ad-click")
public class AdClickServlet extends HttpServlet {

    private AdDAO adDAO;

    @Override
    public void init() throws ServletException {
        try {
            Class.forName("org.postgresql.Driver");

            ConfigLoader config = ConfigLoader.getInstance();
            adDAO = new AdDAO(
                    config.getProperty("db.url"),
                    config.getProperty("db.user"),
                    config.getProperty("db.password")
            );
        } catch (ClassNotFoundException e) {
            throw new ServletException(e);
        }
    }

    @Override
    protected void doGet(HttpServletRequest req, HttpServletResponse resp)
            throws IOException, ServletException {

        String adIdParam = req.getParameter("adId");
        if (adIdParam == null) {
            resp.sendError(HttpServletResponse.SC_BAD_REQUEST);
            return;
        }

        int adId = Integer.parseInt(adIdParam);
        String query = req.getHeader("Referer");

        try {
            String targetUrl = adDAO.registerClickAndGetTargetUrl(adId, query);

            if (targetUrl == null) {
                // budget exceeded or invalid ad
                resp.sendError(HttpServletResponse.SC_GONE, "Advertisement no longer available");
                return;
            }

            resp.sendRedirect(targetUrl);

        } catch (SQLException e) {
            throw new ServletException("Failed to process ad click", e);
        }
    }
}
