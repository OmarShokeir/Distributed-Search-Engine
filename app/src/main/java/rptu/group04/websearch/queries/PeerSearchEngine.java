package rptu.group04.websearch.queries;

import rptu.group04.websearch.model.SearchResult;
import rptu.group04.websearch.storage.StatsDAO;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class PeerSearchEngine {

    private final StatsDAO.PeerEngine engineInfo;
    private final HttpClient client;

    public PeerSearchEngine(StatsDAO.PeerEngine engineInfo) {
        this.engineInfo = engineInfo;
        this.client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    public StatsDAO.PeerEngine getEngineInfo() {
        return engineInfo;
    }

    public PeerResponse search(String query, int k) {
        try {
            // build url: url/json?query=...&k=...&score=3
            String encodedQuery = URLEncoder.encode(query, StandardCharsets.UTF_8);
            String targetUrl = String.format("%s/json?query=%s&k=%d&score=3&lang=ALL",
                    engineInfo.url, encodedQuery, k);
            HttpRequest request = HttpRequest.newBuilder()
                    .uri(URI.create(targetUrl))
                    .timeout(Duration.ofSeconds(3))
                    .GET()
                    .build();

            HttpResponse<String> response = client.send(request, HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() == 200) {
                return parseJson(response.body());
            } else {
                System.err.println("Peer " + engineInfo.name + " returned status " + response.statusCode());
            }
        } catch (Exception e) {
            System.err.println("Error calling peer " + engineInfo.name + ": " + e.getMessage());
        }
        return new PeerResponse(new ArrayList<>(), new HashMap<>(), 0);
    }

    private PeerResponse parseJson(String json) {
        List<SearchResult> results = new ArrayList<>();
        Map<String, Integer> stats = new HashMap<>();
        int cw = 0;

        try {
            // extract cw -> search for "cw": 1234
            Matcher mCw = Pattern.compile("\"cw\"\\s*:\\s*(\\d+)").matcher(json);
            if (mCw.find()) {
                cw = Integer.parseInt(mCw.group(1));
            }

            // extract result list
            // search for blocks in resultList
            Matcher mResList = Pattern.compile("\"resultList\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL).matcher(json);
            while (mResList.find()) {
                String listContent = mResList.group(1);
                // split "}, {"
                String[] items = listContent.split("},\\s*\\{");

                for (String item : items) {
                    String url = extractString(item, "url");
                    double score = extractDouble(item, "score");

                    String title = extractString(item, "title");
                    if (title == null) title = url;

                    if (url != null) {
                        SearchResult sr = new SearchResult(url.hashCode(), url, title);
                        sr.setScore(score);
                        results.add(sr);
                    }
                }
            }

            // extract stats
            Matcher mStatList = Pattern.compile("\"stat\"\\s*:\\s*\\[(.*?)]", Pattern.DOTALL).matcher(json);
            if (mStatList.find()) {
                String listContent = mStatList.group(1);
                String[] items = listContent.split("\\},\\s*\\{");
                for (String item : items) {
                    String term = extractString(item, "term");
                    int df = extractInt(item, "df");
                    if (term != null) {
                        stats.put(term, df);
                    }
                }
            }
        } catch (Exception e) {
            System.err.println("JSON Parsing error for " + engineInfo.name + ": " + e.getMessage());
        }

        return new PeerResponse(results, stats, cw);
    }

    // Regex Helper
    private String extractString(String src, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*\"([^\"]+)\"").matcher(src);
        return m.find() ? m.group(1) : null;
    }

    private double extractDouble(String src, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*([\\d.]+)").matcher(src);
        return m.find() ? Double.parseDouble(m.group(1)) : 0.0;
    }

    private int extractInt(String src, String key) {
        Matcher m = Pattern.compile("\"" + key + "\"\\s*:\\s*(\\d+)").matcher(src);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    // Response Record
    public static record PeerResponse(
            List<SearchResult> results,
            Map<String, Integer> termStats,
            int cw
    ) {
    }
}
