package rptu.group04.websearch.crawler;

import com.shekhargulati.urlcleaner.UrlCleaner;
import org.w3c.dom.Document;
import org.w3c.dom.NodeList;
import org.w3c.tidy.Tidy;
import rptu.group04.websearch.indexer.Indexer;
import rptu.group04.websearch.storage.CrawlerStateDAO;

import javax.xml.xpath.XPath;
import javax.xml.xpath.XPathConstants;
import javax.xml.xpath.XPathFactory;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.sql.SQLException;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

public class Crawler {

    // Parameters
    // maximum depth to crawl
    private final int maxDepth;
    // maximum number of documents to crawl
    private final int maxNumberOfDocuments;
    // boolean flag indicating if the crawler is allowed to leave domain(s) (e.g., cs.uni-kl.de) or has
    // to stay on it
    private final boolean stayOnDomain;
    private final long minDelayMillisPerHost;
    private final int threadPoolSize;

    private final Indexer indexer;

    private final CrawlerStateDAO crawlerStateDAO;

    //    private final BlockingQueue<UrlDepth> queue = new LinkedBlockingQueue<>();
//    private final Set<String> visited = ConcurrentHashMap.newKeySet();
    private final AtomicInteger crawledCount = new AtomicInteger(0);

    // counter of active workers to detect, whether a thread is working or all are sleeping
    private final AtomicInteger activeWorkers = new AtomicInteger(0);

    // for "nice" crawler - timeout for each host
    private final Map<String, Long> nextAvailableTimePerHost = new ConcurrentHashMap<>();
    private final HttpClient httpClient;

    private final CountDownLatch finishLatch;

    private volatile boolean running = true;
    private ExecutorService workers;

    /**
     * HTML crawler
     *
     * @param maxDepth              maximum depth
     * @param maxNumberOfDocuments  max number of documents to crawl
     * @param stayOnDomain          force crawler to stay on domain?
     * @param minDelayMillisPerHost minimum delay per host in ms
     * @param threadPoolSize        number of workers
     */
    public Crawler(int maxDepth, int maxNumberOfDocuments, boolean stayOnDomain, long minDelayMillisPerHost, int threadPoolSize, Indexer indexer, CrawlerStateDAO crawlerStateDAO, CountDownLatch finishLatch) {
        this.maxDepth = maxDepth;
        this.maxNumberOfDocuments = maxNumberOfDocuments;
        this.stayOnDomain = stayOnDomain;
        this.minDelayMillisPerHost = minDelayMillisPerHost;
        this.threadPoolSize = threadPoolSize;
        this.indexer = indexer;
        this.crawlerStateDAO = crawlerStateDAO;
        this.finishLatch = finishLatch;
        this.httpClient = HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(10)).version(HttpClient.Version.HTTP_1_1).build();
    }

    /**
     * Start the crawler
     *
     * @param seedUrls
     */
    public void start(Collection<String> seedUrls) {
        System.out.println("Starting Crawler");

        workers = Executors.newFixedThreadPool(threadPoolSize);

        // add all startingUrls to queue
        seedUrls.forEach(url -> {
            try {
                crawlerStateDAO.enqueueIfNew(url, 0);
            } catch (SQLException e) {
                throw new RuntimeException(e);
            }
        });

        // shutdown hook: persist state on termination
        Runtime.getRuntime().addShutdownHook(new Thread(() -> {
            try {
//                persistState();
                shutdownWorkers();
            } catch (Exception e) {
                e.printStackTrace();
            }
        }));

        for (int i = 0; i < threadPoolSize; i++) {
            final String workerId = "worker-" + i;
            Thread t = new Thread(() -> workerLoop(workerId));
            t.start();
        }
    }

    /**
     * loop for crawler worker
     *
     * @param workerId name of the worker
     */
    private void workerLoop(String workerId) {
        while (running && crawledCount.get() < maxNumberOfDocuments) {
            try {
                // try to get the next url to crawl
                Optional<UrlDepth> optUd = crawlerStateDAO.claimNext(workerId);

                if (optUd.isEmpty()) {
                    // queue is empty. check, if we should stop
                    // we stop, if no other thread is working

                    // no worker is active -> we can stop
                    if (activeWorkers.get() == 0) {
                        // short break to insure, that there's no race condition with db-commits
                        Thread.sleep(500);
                        if (activeWorkers.get() == 0 && crawlerStateDAO.claimNext(workerId).isEmpty()) {
                            System.out.println("[" + workerId + "] Queue is empty and no active workers -> Stopping crawler.");
                            shutdown();
                            break;
                        }
                    }

                    // wait 1s and try again
                    Thread.sleep(1000);
                    continue;
                }

                activeWorkers.incrementAndGet();

                try {
                    UrlDepth ud = optUd.get();

                    if (ud.getDepth() > maxDepth) {
                        System.out.println("[" + workerId + "] Url " + ud.getUrl() + "has too high depth " + ud.getDepth() + " > maxDepth " + maxDepth);
                        crawlerStateDAO.markDone(ud.getUrl());
                        continue;
                    }

                    long beforePoliteness = System.currentTimeMillis();

                    enforcePoliteness(ud.getUrl());

                    System.out.println("[" + workerId + "] Enforced politeness and waited" + (System.currentTimeMillis() - beforePoliteness) + "ms.");

                    System.out.println("[" + workerId + "] Fetching url " + ud.getUrl() + "with depth " + ud.getDepth());
                    String html = fetchUrl(ud.getUrl());

                    if (html == null) {
                        crawlerStateDAO.markDone(ud.getUrl());
                        continue;
                    }

                    // extract links
                    Set<String> links = new HashSet<>(Crawler.extractLinks(html, ud.getUrl()));
                    System.out.println("[" + workerId + "] Crawler found " + links.size() + " links on page: " + ud.getUrl());

                    indexer.indexPage(html, ud.getUrl(), links);
                    crawlerStateDAO.markAsVisited(ud.getUrl());

                    int done = crawledCount.incrementAndGet();

                    if (done >= maxNumberOfDocuments) {
                        System.out.println("[" + workerId + "] Reached max number of documents: " + done);
                        // Carry out the indexing.
                        indexer.featureDAO.ensureIndexesExist();
//                        // Computer Jaccard Disntance, Not sure if its correct place.
//                        shingleDAO.computeJaccardExact(10000);
                        shutdown();
                        break;
                    }

                    for (String link : links) {
                        String normalized = normalizeUrl(link);

                        if (normalized == null) continue;

                        if (stayOnDomain && !sameDomain(normalized, ud.getUrl())) {
//                            System.out.println("[" + workerId + "] Found link going out of domain: " + normalized + " (SKIPPING)");
                            continue;
                        }

//                        System.out.println("[" + workerId + "] Found link: " + normalized + " with depth: " + (ud.getDepth() + 1) + " (ENQUEUE IF NEW)");
                        crawlerStateDAO.enqueueIfNew(normalized, ud.getDepth() + 1);
                    }

                    crawlerStateDAO.markDone(ud.getUrl());

                } catch (Exception e) {
                    System.err.println("[" + workerId + "] Crawling/Indexing failed for url: " + optUd.get().getUrl() + e.getMessage());
                    e.printStackTrace();
                    crawlerStateDAO.markDone(optUd.get().getUrl());
                } finally {
                    activeWorkers.decrementAndGet();
                }

            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            } catch (SQLException e) {
                System.err.println("[" + workerId + "] DB error in worker " + workerId + ": " + e.getMessage());
            } catch (Exception e) {
                System.out.println("[" + workerId + "] Crawling interrupted with exception: " + e.getMessage());
                e.printStackTrace();
            }
        }
    }

    /**
     * Checks the last request time to host and enforces the min delay per host
     * Reserves a time slot in the map before sleeping to prevent race conditions
     *
     * @param url url to visit
     */
    private void enforcePoliteness(String url) {
        String host;
        try {
            host = URI.create(url).getHost();
            if (host == null) return;
//            System.out.println("Host: " + host);
        } catch (Exception e) {
            // Invalid URL
            return;
        }

        long waitTime = 0;

        synchronized (nextAvailableTimePerHost) {
            long now = System.currentTimeMillis();

            // use "next available time for this host"
            Long nextAvailableTime = nextAvailableTimePerHost.get(host);

            if (nextAvailableTime == null || nextAvailableTime < now) {
                // Host is available, book the slot
                // -> set next available time to now + delay
                nextAvailableTimePerHost.put(host, now + minDelayMillisPerHost);
            } else {
                waitTime = nextAvailableTime - now;

                // book the future slot
                // -> set next available time to nextAvailableTime + delay
                nextAvailableTimePerHost.put(host, nextAvailableTime + minDelayMillisPerHost);
            }
        }

        if (waitTime > 0) {
            try {
                Thread.sleep(waitTime);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

    /**
     * Fetches the body of the url
     *
     * @param url url to fetch
     * @return body as string
     */
    private String fetchUrl(String url) {
        try {
            HttpRequest request = HttpRequest.newBuilder()
                    .GET()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(10))
                    .build();
            HttpResponse<String> response = httpClient.send(request, HttpResponse.BodyHandlers.ofString());
            int statusCode = response.statusCode();

            // filter out non html sites
            Optional<String> contentType = response.headers().firstValue("Content-Type");
            if (contentType.isPresent()) {
                String type = contentType.get().toLowerCase();
                // only allow html or application/xhtml+xml
                if (!type.contains("text/html") && !type.contains("application/xhtml+xml")) {
                    System.err.println("Skipping non-HTML content type: " + type + "' for url: " + url);
                    return null;
                }
            }

            if (statusCode >= 200 && statusCode < 300) {
                return response.body();
            } else {
                System.err.println("Failed fetch " + url + ": " + statusCode);
                return null;
            }
        } catch (IOException | InterruptedException e) {
            System.err.println("Exception when trying to fetch url: " + url + ": " + e.getMessage());
            return null;
        }
    }

    /**
     * Extracts links of the fetched websites body
     *
     * @param html    body of fetched url as string
     * @param baseUrl baseUrl of fetched url
     * @return List of found links
     */
    public static List<String> extractLinks(String html, String baseUrl) {
        List<String> links = new ArrayList<>();

        try {
            Tidy tidy = new Tidy();
            tidy.setQuiet(true);
            tidy.setShowWarnings(false);

            // suppress warnings
            tidy.setShowErrors(0);
            tidy.setErrout(new java.io.PrintWriter(new java.io.StringWriter()));

            tidy.setInputEncoding("UTF-8");
            tidy.setOutputEncoding("UTF-8");
            tidy.setXHTML(true);
            tidy.setMakeClean(true);

            Document doc = tidy.parseDOM(new ByteArrayInputStream(html.getBytes(StandardCharsets.UTF_8)), null);

            XPath xpath = XPathFactory.newInstance().newXPath();
            NodeList nodes = (NodeList) xpath.evaluate("//a[@href]", doc, XPathConstants.NODESET);

            URI base = URI.create(baseUrl);

//            System.out.println("nr of nodes: " + nodes.getLength());

            for (int i = 0; i < nodes.getLength(); i++) {
                var attr = nodes.item(i).getAttributes().getNamedItem("href");
                if (attr == null) {
//                    System.out.println("no href attribute for node " + i);
                    continue;
                }

                String href = attr.getNodeValue();
                if (href == null) {
//                    System.out.println("no href text content for node " + i);
                    continue;
                }
                href = href.trim();

                if (href.isEmpty() || href.startsWith("#") || href.startsWith("mailto:") || href.startsWith("javascript:"))
                    continue;

                try {
                    URI resolved = base.resolve(href);
                    links.add(resolved.toString());
                } catch (Exception ignored) {
                }
            }

        } catch (Exception e) {
//            System.err.println("Error while parsing HTML: " + e.getMessage());
        }
        return links;
    }

    private boolean sameDomain(String a, String b) {
        try {
            URI ua = URI.create(a);
            URI ub = URI.create(b);
            String hostA = ua.getHost();
            String hostB = ub.getHost();
            if (hostA == null || hostB == null) return false;
            return hostA.equalsIgnoreCase(hostB);
        } catch (Exception e) {
            System.err.println("Error while checking domains a " + a + ", b " + b + e.getMessage());
            return false;
        }
    }

    public static String normalizeUrl(String url) {
        if (url == null || url.isBlank()) return null;

        try {
//            System.out.println("Trying to normalize url: " + url);
            String cleanUrl = url.replace('\\', '/');

            return UrlCleaner.normalizeUrl(cleanUrl);
        } catch (Exception e) {
//            System.err.println("Could not normalize URL: " + e.getMessage());
            return url; // windows os bug fix
        }
    }

    public synchronized void shutdown() {
        running = false;
        shutdownWorkers();

        if (finishLatch != null) {
            System.out.println("[Crawler] Shutting down. Signalizing 'finished' to main");
            finishLatch.countDown();
        }
    }

    private void shutdownWorkers() {
        if (workers != null) {
            workers.shutdownNow();
            try {
                if (!workers.awaitTermination(5, TimeUnit.SECONDS)) {
                    System.err.println("Workers did not terminate fast");
                }
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
        }
    }

}