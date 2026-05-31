package rptu.group04.websearch.model;

import java.util.Set;

public class SearchResult {
    private int docId;
    private String url;
    private double score;
    private String title;
    private String fullText;
    private String snippet;
    private Set<String> missingTerms;

    private String source;


    public SearchResult(int docId, String url, String title) {
        this.docId = docId;
        this.url = url;
        this.title = title;
        this.source = "Local";
    }

    public int getDocId() {
        return docId;
    }

    public String getUrl() {
        return url;
    }

    public double getScore() {
        return score;
    }

    public String getTitle() {
        return title;
    }

    public void setScore(double score) {
        this.score = score;
    }

    public String getFullText() {
        return fullText;
    }

    public void setFullText(String fullText) {
        this.fullText = fullText;
    }

    public String getSnippet() {
        return snippet;
    }

    public void setSnippet(String snippet) {
        this.snippet = snippet;
    }

    public Set<String> getMissingTerms() {
        return missingTerms;
    }

    public void setMissingTerms(Set<String> missingTerms) {
        this.missingTerms = missingTerms;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }

    @Override
    public String toString() {
        return "SearchResult{" +
                "url='" + url + "'" +
                ", title='" + title + "', score=" + score +
                '}';
    }
}
