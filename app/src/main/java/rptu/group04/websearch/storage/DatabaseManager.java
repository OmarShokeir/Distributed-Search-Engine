package rptu.group04.websearch.storage;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;

public class DatabaseManager {
    private final String url;
    private final String user;
    private final String password;

    public DatabaseManager(String url, String user, String password) {
        this.url = url;
        this.user = user;
        this.password = password;
    }

    // JDBC connection to PostreSQL
    public Connection connect() throws SQLException {
        return DriverManager.getConnection(url, user, password);
    }

    // create schema if not exists
    public void initializeDatabase() {
        try (Connection conn = connect(); Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("""
                    CREATE EXTENSION IF NOT EXISTS fuzzystrmatch;
                    """);

            stmt.executeUpdate("""
                    		CREATE TABLE IF NOT EXISTS jaccard_exact (
                    	    doc_id_1 INT,
                    	    doc_id_2 INT,
                    	    jaccard FLOAT,
                    	    PRIMARY KEY (doc_id_1, doc_id_2)
                    	);
                    """);

            stmt.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS documents (
                            docid SERIAL PRIMARY KEY,
                            url TEXT UNIQUE NOT NULL,
                            crawled_on_date TIMESTAMP,
                            pagerank_score DOUBLE PRECISION DEFAULT 0.0,
                            document_length INTEGER DEFAULT 0,
                            title TEXT,
                            description TEXT,
                            language VARCHAR(10),
                            full_text TEXT
                        )
                    """);

            stmt.executeUpdate("""
                       CREATE TABLE IF NOT EXISTS minhash_signatures (
                       	    docid INT,
                       	    hash_rank INT,
                       	    hash_value BIGINT,
                       	    PRIMARY KEY (docid, hash_rank)
                       	);
                    """);

            stmt.executeUpdate("""
                    	CREATE TABLE IF NOT EXISTS shingles (
                    	    docid INTEGER REFERENCES documents(docid) ON DELETE CASCADE,
                    	    shingle TEXT,
                    	    PRIMARY KEY (docid, shingle)
                    );
                    """);

            stmt.executeUpdate("""
                    	CREATE TABLE IF NOT EXISTS document_terms (
                    	    docid INTEGER REFERENCES documents(docid) ON DELETE CASCADE,
                    	    term TEXT NOT NULL,
                    	    PRIMARY KEY (docid, term)
                    	);
                    """);

            stmt.executeUpdate("""
                    		CREATE TABLE IF NOT EXISTS image_features (
                    		    docid INTEGER REFERENCES documents(docid) ON DELETE CASCADE,
                    		    src TEXT NOT NULL,
                    		    alt TEXT,
                    		    vicinity_text TEXT,
                    		    PRIMARY KEY (docid, src)
                    		);
                    """);

            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS features (
                        docid INTEGER REFERENCES documents(docid) ON DELETE CASCADE,
                        term TEXT NOT NULL,
                        term_frequency INTEGER NOT NULL,
                        score_model_tf DOUBLE PRECISION NOT NULL,
                        score_model_idf DOUBLE PRECISION NOT NULL,
                        score_model_tfidf DOUBLE PRECISION NOT NULL,
                        score_model_bm25 DOUBLE PRECISION NOT NULL,
                        score_model_combined DOUBLE PRECISION DEFAULT 0.0,
                        PRIMARY KEY (docid, term)
                    )
                    """);

            // Creation of the views for tf*idf and BM25 methods.
            stmt.executeUpdate("""
                        CREATE OR REPLACE VIEW features_tfidf AS
                        SELECT
                            docid,
                            term,
                            term_frequency,
                            score_model_tfidf AS score
                        FROM features
                    """);

            stmt.executeUpdate("""
                        CREATE OR REPLACE VIEW features_bm25 AS
                        SELECT
                            docid,
                            term,
                            term_frequency,
                            score_model_bm25 AS score
                        FROM features
                    """);

            stmt.executeUpdate("""
                        CREATE OR REPLACE VIEW features_combined AS
                        SELECT
                            docid,
                            term,
                            term_frequency,
                            score_model_combined AS score
                        FROM features
                    """);

            stmt.executeUpdate("""
                                        CREATE TABLE IF NOT EXISTS links (
                                            from_docid INTEGER REFERENCES documents(docid) ON DELETE CASCADE,
                                            to_docid INTEGER REFERENCES documents(docid) ON DELETE CASCADE,
                                            PRIMARY KEY (from_docid, to_docid)
                                        )
                    """);

            stmt.executeUpdate(
                    """
                            CREATE TABLE IF NOT EXISTS crawl_queue (
                                id SERIAL PRIMARY KEY,
                                url TEXT NOT NULL UNIQUE,
                                depth INTEGER NOT NULL,
                                status TEXT NOT NULL DEFAULT 'queued' CHECK (status IN ('queued','in_progress','done')), -- queued, in_progress, done, failed
                                enqueued_at TIMESTAMP WITH TIME ZONE DEFAULT now(),
                                claimed_by TEXT,
                                claimed_at TIMESTAMP WITH TIME ZONE
                            )
                            """);

            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS visited_urls (
                        url TEXT PRIMARY KEY,
                        discovered_at TIMESTAMP WITH TIME ZONE DEFAULT now()
                    );
                    """);

            stmt.executeUpdate("""
                                        CREATE INDEX IF NOT EXISTS idx_crawl_queue_status ON crawl_queue(status);
                    """);

            stmt.executeUpdate("""
                    		CREATE OR REPLACE FUNCTION get_similar_documents(
                    	    di INT,
                    	    theta FLOAT
                    	)
                    	RETURNS TABLE (
                    	    docid INT,
                    	    jaccard FLOAT
                    	)
                    	AS $$
                    	BEGIN
                    	    RETURN QUERY
                    	    SELECT
                    	        CASE
                    	            WHEN je.doc_id_1 = di THEN je.doc_id_2
                    	            ELSE je.doc_id_1
                    	        END AS docid,
                    	        je.jaccard AS jaccard
                    	    FROM jaccard_exact je
                    	    WHERE (je.doc_id_1 = di OR je.doc_id_2 = di)
                    	      AND je.jaccard >= theta;
                    	END;
                    	$$ LANGUAGE plpgsql;
                    """);

            stmt.executeUpdate("""
                        CREATE INDEX IF NOT EXISTS idx_shingles_shingle
                        ON shingles(shingle);
                    """);

            stmt.executeUpdate("""
                        CREATE INDEX IF NOT EXISTS idx_jaccard_doc1
                        ON jaccard_exact(doc_id_1);
                    """);

            stmt.executeUpdate("""
                        CREATE INDEX IF NOT EXISTS idx_jaccard_doc2
                        ON jaccard_exact(doc_id_2);
                    """);

            stmt.executeUpdate("""
                        CREATE OR REPLACE VIEW jaccard_estimated AS
                        SELECT
                            m1.docid AS doc_id_1,
                            m2.docid AS doc_id_2,
                            COUNT(*)::float / MAX(m1.hash_rank) AS jaccard_est
                        FROM minhash_signatures m1
                        JOIN minhash_signatures m2
                          ON m1.docid < m2.docid
                         AND m1.hash_rank = m2.hash_rank
                         AND m1.hash_value = m2.hash_value
                        GROUP BY m1.docid, m2.docid;
                    """);

            // -- NEW FOR PEER-SEARCH-ENGINES --
            // Table for storing search engines
            stmt.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS search_engines (
                            id SERIAL PRIMARY KEY,
                            url TEXT NOT NULL UNIQUE, -- e.g. "http://192.168.1.5:8080/is-project"
                            name TEXT, -- e.g. "Group 01"
                            is_active BOOLEAN DEFAULT TRUE,
                            total_cw INTEGER DEFAULT 0, -- Cache for collection width (cw) of this engine
                            avg_cw_cache DOUBLE PRECISION DEFAULT 0.0 -- Cache for average cw
                        );
                    """);

            // Table for CORI-stats (term frequency per engine)
            // saves, hof often a term is appearing on a specific engine
            stmt.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS term_stats (
                            engine_id INTEGER REFERENCES search_engines(id) ON DELETE CASCADE,
                            term TEXT NOT NULL,
                            df INTEGER NOT NULL, -- document frequency on this engine
                            PRIMARY KEY (engine_id, term)
                        );
                    """);

            // Tables for ads:
            // ---- ADVERTISEMENT SYSTEM ----

            stmt.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS ad_customers (
                            customer_id SERIAL PRIMARY KEY,
                            name TEXT NOT NULL,
                            email TEXT UNIQUE,
                            created_at TIMESTAMP DEFAULT now()
                        );
                    """);

            stmt.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS ads (
                            ad_id SERIAL PRIMARY KEY,
                            customer_id INTEGER REFERENCES ad_customers(customer_id) ON DELETE CASCADE,
                    
                            target_url TEXT NOT NULL,
                            display_text TEXT NOT NULL,
                            image_url TEXT,
                    
                            cost_per_click DOUBLE PRECISION NOT NULL CHECK (cost_per_click > 0),
                            total_budget DOUBLE PRECISION NOT NULL CHECK (total_budget >= 0),
                            spent_budget DOUBLE PRECISION DEFAULT 0,
                    
                            is_active BOOLEAN DEFAULT TRUE,
                            created_at TIMESTAMP DEFAULT now()
                        );
                    """);

            stmt.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS ad_ngrams (
                            ad_id INTEGER REFERENCES ads(ad_id) ON DELETE CASCADE,
                            ngram TEXT NOT NULL,
                            PRIMARY KEY (ad_id, ngram)
                        );
                    """);

            stmt.executeUpdate("""
                        CREATE TABLE IF NOT EXISTS ad_clicks (
                            click_id SERIAL PRIMARY KEY,
                            ad_id INTEGER REFERENCES ads(ad_id) ON DELETE CASCADE,
                            clicked_at TIMESTAMP DEFAULT now(),
                            query TEXT
                        );
                    """);

            // helpful indexes
            stmt.executeUpdate("""
                        CREATE INDEX IF NOT EXISTS idx_ad_ngrams_ngram ON ad_ngrams(ngram);
                    """);

            stmt.executeUpdate("""
                        CREATE INDEX IF NOT EXISTS idx_ads_active ON ads(is_active);
                    """);

            // index for term_stats over all engines
            stmt.executeUpdate("""
                          CREATE INDEX IF NOT EXISTS idx_term_stats_term ON term_stats(term);
                    """);

            // Database seeding for ads:
            // ===================== AD SEEDING =====================

            // --- Customers ---
            stmt.executeUpdate("""
                        INSERT INTO ad_customers (name, email)
                        VALUES
                            ('IKEA', 'ads@ikea.com'),
                            ('HomeDesign GmbH', 'ads@homedesign.de'),
                            ('FurniShop', 'ads@furnishop.com'),
                            ('LivingSpace', 'ads@livingspace.com'),
                    
                            ('RPTU DBIS Lab', 'dbis@rptu.de'),
                            ('University Courses', 'courses@uni.example'),
                            ('Research Group AI', 'ai@research.example'),
                            ('Data Science School', 'ds@school.example'),
                    
                            ('TechJobs', 'jobs@techjobs.example'),
                            ('Startup Careers', 'careers@startup.example')
                        ON CONFLICT DO NOTHING;
                    """);

            // --- Ads ---
            stmt.executeUpdate("""
                        INSERT INTO ads (customer_id, target_url, display_text, image_url, cost_per_click, total_budget)
                        VALUES
                            -- Furniture / IKEA-like (4)
                            (1, 'https://www.ikea.com', 'IKEA – Affordable furniture for every room.', NULL, 0.50, 20.00),
                            (2, 'https://www.homedesign.de', 'Modern furniture and home decor ideas.', NULL, 0.40, 15.00),
                            (3, 'https://www.furnishop.com', 'Buy furniture online – sofas, beds & more.', NULL, 0.35, 15.00),
                            (4, 'https://www.livingspace.com', 'LivingSpace – Furniture for modern living.', NULL, 0.30, 12.00),
                    
                            -- University / Database / Research (4)
                            (5, 'https://dbis.cs.rptu.de', 'DBIS Lab RPTU – Databases research and thesis topics.', NULL, 0.10, 10.00),
                            (6, 'https://www.uni.example/courses', 'University courses in computer science.', NULL, 0.08, 8.00),
                            (7, 'https://www.research.example/ai', 'AI research group – projects and publications.', NULL, 0.12, 10.00),
                            (8, 'https://www.school.example/datascience', 'Study Data Science – Bachelor & Master.', NULL, 0.09, 9.00),
                    
                            -- Jobs / Tech (2)
                            (9, 'https://www.techjobs.example', 'TechJobs – Find your next software job.', NULL, 0.25, 12.00),
                            (10, 'https://www.startup.example/careers', 'Startup careers – Join innovative teams.', NULL, 0.20, 10.00)
                        ON CONFLICT DO NOTHING;
                    
                    
                        UPDATE ads
                        SET image_url = 'https://upload.wikimedia.org/wikipedia/commons/thumb/c/c5/Ikea_logo.svg/1280px-Ikea_logo.svg.png'
                        WHERE ad_id = 1;
                    
                        UPDATE ads
                        SET image_url = 'https://dbis.cs.rptu.de/assets/images/dbislogo_default_nobg.svg'
                        WHERE ad_id = 5;
                    """);

            // --- Ad n-grams ---

            stmt.executeUpdate("""
                        INSERT INTO ad_ngrams (ad_id, ngram)
                        VALUES
                            -- Furniture ads (similar group)
                            (1, 'furniture'), (1, 'ikea'), (1, 'ikea furniture'), (1, 'sofa'), (1, 'bed'),
                            (2, 'furniture'), (2, 'home decor'), (2, 'modern furniture'), (2, 'living room'),
                            (3, 'furniture'), (3, 'buy furniture'), (3, 'sofa'), (3, 'bed'),
                            (4, 'furniture'), (4, 'living space'), (4, 'home furniture'),
                    
                            -- University / database / research ads (similar group)
                            (5, 'database'), (5, 'databases'), (5, 'dbis'), (5, 'rptu'), (5, 'thesis'),
                            (6, 'university'), (6, 'computer science'), (6, 'courses'), (6, 'study'),
                            (7, 'ai'), (7, 'artificial intelligence'), (7, 'research'), (7, 'machine learning'),
                            (8, 'data science'), (8, 'study data science'), (8, 'master'), (8, 'bachelor'),
                    
                            -- Job / tech ads (similar group)
                            (9, 'software jobs'), (9, 'tech jobs'), (9, 'developer'),
                            (10, 'startup'), (10, 'careers'), (10, 'jobs')
                        ON CONFLICT DO NOTHING;
                    """);

            // =================== END AD SEEDING ===================

            stmt.executeUpdate("""
                    CREATE TABLE IF NOT EXISTS config (
                        key TEXT PRIMARY KEY,
                        value TEXT
                    );
                    """);

            // set default value
            stmt.executeUpdate("""
                    INSERT INTO config (key, value) VALUES ('selection_percentage', '0.5') 
                    ON CONFLICT DO NOTHING;
                    """);

            System.out.println("Database schema initialized successfully");
        } catch (SQLException e) {
            System.err.println("Error while initializing database: " + e.getMessage());
            e.printStackTrace();
        }
    }

    /**
     * For development: drop existing tables
     *
     * @throws SQLException sql exception
     */
    public void dropTables() throws SQLException {
        try (Connection conn = connect(); Statement stmt = conn.createStatement()) {
            stmt.executeUpdate("DROP INDEX IF EXISTS idx_term_stats_term;");
            stmt.executeUpdate("DROP TABLE IF EXISTS term_stats CASCADE;");
            stmt.executeUpdate("DROP TABLE IF EXISTS search_engines CASCADE;");

            stmt.executeUpdate("DROP VIEW IF EXISTS features_combined CASCADE;");
            stmt.executeUpdate("DROP VIEW IF EXISTS features_bm25 CASCADE;");
            stmt.executeUpdate("DROP VIEW IF EXISTS features_tfidf CASCADE;");

            stmt.executeUpdate("DROP INDEX IF EXISTS idx_crawl_queue_status;");
            stmt.executeUpdate("DROP TABLE IF EXISTS visited_urls;");
            stmt.executeUpdate("DROP TABLE IF EXISTS crawl_queue;");
            stmt.executeUpdate("DROP TABLE IF EXISTS links;");
            stmt.executeUpdate("DROP TABLE IF EXISTS image_features CASCADE;");
            stmt.executeUpdate("DROP TABLE IF EXISTS features CASCADE;");
            stmt.executeUpdate("DROP TABLE IF EXISTS document_terms;");
            stmt.executeUpdate("DROP TABLE IF EXISTS shingles CASCADE;");
            stmt.executeUpdate("DROP TABLE IF EXISTS documents CASCADE;");
            stmt.executeUpdate("DROP TABLE IF EXISTS jaccard_exact CASCADE;");
            stmt.executeUpdate("DROP TABLE IF EXISTS config;");
        }
    }
}
