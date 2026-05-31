package rptu.group04.websearch.spellcheck;

import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import rptu.group04.websearch.app.ConfigLoader;
import rptu.group04.websearch.storage.DocumentTermsDAO;

import java.util.ArrayList;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SpellCheckTest {

    private static DocumentTermsDAO dao;

    @BeforeAll
    static void setup() {
        ConfigLoader config = ConfigLoader.getInstance();
        String dbUrl = config.getProperty("db.url");
        String user = config.getProperty("db.user");
        String password = config.getProperty("db.password");
        dao = new DocumentTermsDAO(dbUrl, user, password);
    }

    @Disabled
    void testSpelling() {
        ArrayList<String> query = new ArrayList<>();
        query.add("information");
        query.add("examplee");
        query.add("page");

        String corrected = dao.suggestBestSpelling(query, 2);
        assertEquals("information example page", corrected, "Correct query should stay the same");
    }
}
