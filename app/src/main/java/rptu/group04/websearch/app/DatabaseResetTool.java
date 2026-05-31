package rptu.group04.websearch.app;

import rptu.group04.websearch.storage.DatabaseManager;

import java.sql.SQLException;

public class DatabaseResetTool {

    public static void main(String[] args) {
        System.out.println("-- Database Reset Tool --");

        ConfigLoader config = ConfigLoader.getInstance();

        String dbUrl = config.getProperty("db.url");
        String user = config.getProperty("db.user");
        String password = config.getProperty("db.password");

        DatabaseManager db = new DatabaseManager(dbUrl, user, password);

        try {
            System.out.println("Deleting tables.");
            db.dropTables();
            System.out.println("Successfully deleted tables.");

            System.out.println("Initializing database scheme...");
            db.initializeDatabase();
            System.out.println("Database reset done.");
        } catch (SQLException e) {
            System.err.println("Error while deleting tables:");
            e.printStackTrace();
        }
    }
}
