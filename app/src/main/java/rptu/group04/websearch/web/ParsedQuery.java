package rptu.group04.websearch.web;

import java.util.List;
import java.util.Map;
import java.util.Set;

public record ParsedQuery(
        List<Set<String>> termGroups,
        Set<String> requiredPhrases,
        String site,
        Map<String, String> stemmedToOriginalMap) {
}

