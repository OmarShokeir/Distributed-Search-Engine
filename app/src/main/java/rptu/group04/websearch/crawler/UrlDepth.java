package rptu.group04.websearch.crawler;

import java.io.Serializable;
import java.util.Objects;

public final class UrlDepth implements Serializable {
    private final String url;
    private final int depth;

    public UrlDepth(String url, int depth) {
        this.url = url;
        this.depth = depth;
    }

    public String getUrl() {
        return url;
    }

    public int getDepth() {
        return depth;
    }
    
    // Omar: Avoids cycles?
    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof UrlDepth)) return false;
        UrlDepth that = (UrlDepth) o;
        return depth == that.depth && Objects.equals(url, that.url);
    }

    @Override
    public String toString() {
        return "UrlDepth {" + url + ", depth=" + depth + "}";
    }
}
