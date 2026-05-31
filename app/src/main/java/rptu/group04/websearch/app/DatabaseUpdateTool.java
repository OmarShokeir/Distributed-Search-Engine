package rptu.group04.websearch.app;

import rptu.group04.websearch.storage.DatabaseManager;

public class DatabaseUpdateTool {
    public static void main(String[] args) {
        System.out.println("-- Database Update Tool --");

        ConfigLoader config = ConfigLoader.getInstance();

        String dbUrl = config.getProperty("db.url");
        String user = config.getProperty("db.user");
        String password = config.getProperty("db.password");

        DatabaseManager db = new DatabaseManager(dbUrl, user, password);

        System.out.println("Initializing database scheme...");
        db.initializeDatabase();
        System.out.println("Database update done.");
    }
}
