# IS Project 2025/26 - Group 04

Wir verwenden folgende Bibliotheken:

- Gradle
- JUnit Jupiter
- Java 21
- PostgreSQL 18.0.2
- Tomcat 11.0.13

## Database initialisieren

Die Nutzerdaten sind in der Datei `src/main/resources/db.properties` gespeichert.
Bei anderen Anmeldedaten etc. muss diese angepasst werden.

```bash
.\gradlew dbReset
```

## Crawler Ausführen (app > Main.java)

```bash
.\gradlew runCrawler
```

**Wichtig:** tf.idf wird erst berechnet, wenn der Crawler fertig ist. Dadurch können die Scores nur richtig berechnet
werden, wenn der Crawler richtig beendet wurde.

## CLI Ausführen (queries > SearchCLI.java)

Die Syntax unserer Search CLI:

```bash
.\gradlew :app:runSearchCLI -PcliArgs="<k> <mode> <terms...>"
```

Beispiele:

```bash
.\gradlew :app:runSearchCLI -PcliArgs="5 and Database Information"
```

```bash
.\gradlew :app:runSearchCLI -PcliArgs="5 or Database Kaiserslautern"
```

## Windows Installation Guide

### PostgreSQL 18.0.2

#### Installieren

[Installer](https://www.enterprisedb.com/downloads/postgres-postgresql-downloads) ausführen.

#### Erstellung des Benutzers

Beispiel mit diesen Daten:

- Name der Datenbank: websearch
- Benutzername: webuser
- Passwort: webpass

#### Nutzer erstellen

```bash
psql -U postgres
```

Adminpasswort eingeben (Bei Installation festgelegt)

```sql
-- Datenbank erstellen
CREATE
DATABASE websearch;

-- Benutzer erstellen
CREATE
USER webuser WITH PASSWORD 'webpass';
       
-- Berechtigungen geben
GRANT ALL PRIVILEGES ON DATABASE
websearch TO webuser;

ALTER
SCHEMA public OWNER TO webuser;
-- wieder rausgehen
\q
```

### Tomcat

[Tomcat 11.0.13 Installer](https://tomcat.apache.org/download-11.cgi#11.0.13)

## 🧩 Q&A

### 1.2 TF*IDF Score Computation

**1. Where did you add the additional columns to accommodate the above frequency counts and scores, and why?**

Additional columns were added to the **`features`** table schema: `score_model_tf`, `score_model_idf` and
`score_model_tfidf`.

The score_model is computed/re-computed when that particular document is crawled.

score_model_idf & score_model_tfidf is computed/re-computed whenever a document is crawled.

---

**2. Why could it be useful to introduce a bit of redundancy in the database schema/data?**

Redundancy is used to increase read performance and therefor query speed at the cost of of write performance and storage
space.\
In our schema, the `scpre_model_tfidf` is an example of redundancy. The value could be calculated at runtime by
multiplying `score_model_tf * score_model_idf.`

---

**3. Why do additionally added documents generally require the scores (TF–IDF) to be recomputed?**

`TF` wouldn't ever change for a given document unless its re-crawled and the `HTML` code changed.
`IDF` and therefore `TF-IDF` are however dependent on the whole table or a set of documents so is most likely affected
by any
change.

### 3.3 Indices

**1. What kind of indices are required?**

We require indices on the `features` table to speed up term-based lookups and ranking operations.  
Specifically:

- An index on `(term, docid)` for fast retrieval of all documents containing a given term.
- An index on `score_model_tfidf` to optimize sorting by TF-IDF scores when ranking search results.

---

**2. Why are the indices that you have created required?**

- The **`idx_features_term_docid`** index allows efficient filtering based on terms, which is the most common operation
  in keyword search queries (e.g., finding all documents containing a given term). Without it, PostgreSQL would have to
  perform a full table scan for every query term.
- The **`idx_features_tfidf`** index speeds up result ranking since search results are typically ordered by TF-IDF
  score. This helps the database quickly retrieve the top-k results without scanning or sorting the entire table.

---

**3. When is a good time to create these indices?**

The indices should be created **after the table is first created or after the first crawl**, once the initial data has
been inserted.  
However, the index creation can safely be executed after every crawl using an `IF NOT EXISTS` clause to ensure the
indices are present without causing duplication or overhead. This ensures performance benefits as the dataset grows
while avoiding redundant index recreation.

### 2.1 PageRank

**How did you choose the initial probability distribution vector and why?**

We started with a uniform distribution matrix (every single page has initial score of 1/N, where N is total number of
crawled documents). It's the standard unbiased approach.

---

**Which stopping criteria did you choose for the iterative PageRank computation and why?**

There are two stopping criterias:

1. We stop, when the score stabilizes with a threshold, so if the total change (norm of the difference) is less than the
   `convergenceThreshold` of 0.0001.
2. We chose a maximum amount of iterations, set to 1000.

## 2.2.1 Okapi BM25

**1. What is the basic difference between the TF*IDF and the BM25 scoring model?**

TF-IDF linearly increases with term frequency,
while BM25 prevents overly long documents or extremely frequent terms from dominating.
BM25 is generally considered a more realistic retrieval model
because it includes document-length normalization and term-frequency saturation.

---

**2. What is the significance of the smoothing factors k1 and b in the BM25 scoring model?**

- k1: How quickly term frequency saturates, higher values allow Term Frequency to contribute more, lower decreases its
  impact.

- b: How strongly document length is normalized (Unfair advantage for long documents),
  b = 1 fully normalizes by length, b = 0 disables length normalization entirely.

---

## 2.2.2 Integration with PageRank

**Proposed Algorithm:**

- Normalize BM25 score and PageRank using Min/Max normalization.
- CombinedScore = 0.7 * BM25 Score (Normalized) + 0.3 * PageRank Score (Normalized).
- This adds more emphasis on term matching.
- Also ensures a smaller but yet obvious global advantage for quantity and quality of page's backlinks.

---

## 2.4.1

**How did you realize the language detection?**

Query: When receiving the query, we added a new language parameter. If the parameter is given, we just use this
language.
If the parameter is not given, we first try to "understand" the query. We simply count the appearance of the 50 most
used words in english and german. If we find more english than german words, we assume that the query is english etc.
If we don't find any of those most used words, we check the language parameter of the request and set the language.

Parser: TODO.

---

## 3.2

**How is the performance of the query answering affected? Why?**

The query answering performance is negatively affected, it becomes slower, due to the additional post-processing
required for the snippet generation.

1. Increased Data Transfer: We now have to fetch the full_text column from the database for every result in the top_k
   list. This is a significantly larger amount of text data compared to just fetching URLs and Titles.
2. CPU-Intensive Post-Processing: For each result, the SnippetGenerator must
    - Tokenize the entire document
    - Stem every word in the text to find matches with the stemmed query terms
    - Calculate scores for multiple windows and sort them. This happens sequentially for every single result before the
      page can be rendered

**For a given query and a document, more than one snippet can be found to be presented to the user. How do you choose
the snippet that is shown to the user? Why?**

We choose the snippet using a scoring model based on term coverage and density.