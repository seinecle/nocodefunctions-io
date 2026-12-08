package net.clementlevallois.io.io_html;

import java.io.IOException;
import java.io.StringReader;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.time.Duration;
import java.util.regex.Pattern;
import java.util.Set;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import jakarta.json.Json;
import jakarta.json.JsonArray;
import jakarta.json.JsonObject;
import jakarta.json.JsonReader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;

public class WikipediaClient {

    private static final Logger LOGGER = LoggerFactory.getLogger(WikipediaClient.class);
    private static final String API_ENDPOINT = "https://%s.wikipedia.org/w/api.php";
    private static final Pattern LANGUAGE_CODE = Pattern.compile("[a-zA-Z0-9]+(?:-[a-zA-Z0-9]+)*");
    private final String endpointFormat;
    private final HttpClient httpClient;
    private final Semaphore semaphore = new Semaphore(10);
    
    // I8: Caching to save API calls
    private final Cache<String, List<SearchResult>> searchCache;
    private final Cache<String, String> contentCache;
    private final Cache<String, Set<String>> linksCache;
    private final Cache<String, List<String>> backlinksCache;
    private final Cache<String, String> introCache;
    
    private static WikipediaClient instance;

    public record SearchResult(String title, String snippet) {}

    WikipediaClient(String endpointFormat) {
        this.endpointFormat = endpointFormat;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NORMAL)
                .build();
                
        this.searchCache = CacheBuilder.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(24, TimeUnit.HOURS)
                .build();
                
        this.contentCache = CacheBuilder.newBuilder()
                .maximumSize(500)
                .expireAfterWrite(24, TimeUnit.HOURS)
                .build();

        this.linksCache = CacheBuilder.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(24, TimeUnit.HOURS)
                .build();

        this.backlinksCache = CacheBuilder.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(24, TimeUnit.HOURS)
                .build();

        this.introCache = CacheBuilder.newBuilder()
                .maximumSize(1000)
                .expireAfterWrite(24, TimeUnit.HOURS)
                .build();
    }
    
    private HttpResponse<String> query(String language, String query) throws IOException, InterruptedException {
        if (language == null || !LANGUAGE_CODE.matcher(language).matches() || language.length() > 63) {
            throw new IllegalArgumentException("Expected a Wikipedia language code");
        }
        URI uri = URI.create(String.format(endpointFormat, language) + query);
        HttpRequest request = HttpRequest.newBuilder(uri)
                .timeout(Duration.ofSeconds(30))
                .header("User-Agent", "NocodeFunctions/1.0 (https://nocodefunctions.com; clement@clementlevallois.net)")
                .GET()
                .build();
        semaphore.acquire();
        try {
            return httpClient.send(request, HttpResponse.BodyHandlers.ofString());
        } finally {
            semaphore.release();
        }
    }

    public static synchronized WikipediaClient getInstance() {
        if (instance == null) {
            instance = new WikipediaClient(API_ENDPOINT);
        }
        return instance;
    }

    public List<SearchResult> search(String query, String language, int limit) throws IOException, InterruptedException {
        String cacheKey = language + ":" + query + ":" + limit;
        List<SearchResult> cached = searchCache.getIfPresent(cacheKey);
        if (cached != null) {
            LOGGER.debug("Cache hit for search: {}", query);
            return cached;
        }

        HttpResponse<String> response = query(language,
                "?action=query&list=search&format=json&srprop=snippet&srsearch="
                + URLEncoder.encode(query, StandardCharsets.UTF_8)
                + "&srlimit=" + limit);

        List<SearchResult> results = new ArrayList<>();
        if (response.statusCode() == 200) {
            try (JsonReader reader = Json.createReader(new StringReader(response.body()))) {
                JsonObject root = reader.readObject();
                JsonObject queryObj = root.getJsonObject("query");
                if (queryObj != null) {
                    JsonArray searchArr = queryObj.getJsonArray("search");
                    for (int i = 0; i < searchArr.size(); i++) {
                        JsonObject obj = searchArr.getJsonObject(i);
                        results.add(new SearchResult(obj.getString("title"), obj.getString("snippet", "")));
                    }
                    searchCache.put(cacheKey, results);
                }
            }
        }
        
        return results;
    }

    public String getPageContent(String title, String language) throws IOException, InterruptedException {
        String cacheKey = language + ":" + title;
        String cached = contentCache.getIfPresent(cacheKey);
        if (cached != null) {
            LOGGER.debug("Cache hit for content: {}", title);
            return cached;
        }

        HttpResponse<String> response = query(language,
                "?action=query&prop=extracts&explaintext=true&format=json&titles="
                + URLEncoder.encode(title, StandardCharsets.UTF_8));

        if (response.statusCode() == 200) {
            try (JsonReader reader = Json.createReader(new StringReader(response.body()))) {
                JsonObject root = reader.readObject();
                JsonObject queryObj = root.getJsonObject("query");
                if (queryObj != null) {
                    JsonObject pagesObj = queryObj.getJsonObject("pages");
                    for (String key : pagesObj.keySet()) {
                        JsonObject page = pagesObj.getJsonObject(key);
                        if (page.containsKey("extract")) {
                            String extract = page.getString("extract");
                            contentCache.put(cacheKey, extract);
                            return extract;
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * Horizon Scan: Fetch outgoing wikilinks from a page.
     * MediaWiki API: prop=links, pllimit=500, plnamespace=0 (main namespace only)
     */
    public Set<String> getPageLinks(String title, String language) throws IOException, InterruptedException {
        String cacheKey = language + ":links:" + title;
        Set<String> cached = linksCache.getIfPresent(cacheKey);
        if (cached != null) return cached;

        HttpResponse<String> response = query(language,
                "?action=query&prop=links&format=json&pllimit=500&plnamespace=0&titles="
                + URLEncoder.encode(title, StandardCharsets.UTF_8));

        Set<String> results = new HashSet<>();
        if (response.statusCode() == 200) {
            try (JsonReader reader = Json.createReader(new StringReader(response.body()))) {
                JsonObject root = reader.readObject();
                JsonObject queryObj = root.getJsonObject("query");
                if (queryObj != null) {
                    JsonObject pagesObj = queryObj.getJsonObject("pages");
                    for (String key : pagesObj.keySet()) {
                        JsonObject page = pagesObj.getJsonObject(key);
                        if (page.containsKey("links")) {
                            JsonArray linksArr = page.getJsonArray("links");
                            for (int i = 0; i < linksArr.size(); i++) {
                                results.add(linksArr.getJsonObject(i).getString("title"));
                            }
                        }
                    }
                    linksCache.put(cacheKey, results);
                }
            }
        }
        return results;
    }

    /**
     * Horizon Scan: Fetch categories a page belongs to.
     * MediaWiki API: prop=categories, cllimit=100
     */
    public Set<String> getPageCategories(String title, String language) throws IOException, InterruptedException {
        HttpResponse<String> response = query(language,
                "?action=query&prop=categories&format=json&cllimit=100&titles="
                + URLEncoder.encode(title, StandardCharsets.UTF_8));

        Set<String> results = new HashSet<>();
        if (response.statusCode() == 200) {
            try (JsonReader reader = Json.createReader(new StringReader(response.body()))) {
                JsonObject root = reader.readObject();
                JsonObject queryObj = root.getJsonObject("query");
                if (queryObj != null) {
                    JsonObject pagesObj = queryObj.getJsonObject("pages");
                    for (String key : pagesObj.keySet()) {
                        JsonObject page = pagesObj.getJsonObject(key);
                        if (page.containsKey("categories")) {
                            JsonArray catsArr = page.getJsonArray("categories");
                            for (int i = 0; i < catsArr.size(); i++) {
                                results.add(catsArr.getJsonObject(i).getString("title"));
                            }
                        }
                    }
                }
            }
        }
        return results;
    }

    /**
     * Horizon Scan: Fetch members of a category.
     * MediaWiki API: list=categorymembers, cmlimit=50, cmnamespace=0
     */
    public List<String> getCategoryMembers(String categoryTitle, String language) throws IOException, InterruptedException {
        HttpResponse<String> response = query(language,
                "?action=query&list=categorymembers&format=json&cmlimit=50&cmnamespace=0&cmtitle="
                + URLEncoder.encode(categoryTitle, StandardCharsets.UTF_8));

        List<String> results = new ArrayList<>();
        if (response.statusCode() == 200) {
            try (JsonReader reader = Json.createReader(new StringReader(response.body()))) {
                JsonObject root = reader.readObject();
                JsonObject queryObj = root.getJsonObject("query");
                if (queryObj != null) {
                    JsonArray membersArr = queryObj.getJsonArray("categorymembers");
                    for (int i = 0; i < membersArr.size(); i++) {
                        results.add(membersArr.getJsonObject(i).getString("title"));
                    }
                }
            }
        }
        return results;
    }

    /**
     * P9: Interlanguage Link Fetcher.
     * MediaWiki API: prop=langlinks, lllang=en
     */
    public String getEnglishVersionTitle(String title, String fromLanguage) throws IOException, InterruptedException {
        if ("en".equalsIgnoreCase(fromLanguage)) return title;

        HttpResponse<String> response = query(fromLanguage,
                "?action=query&prop=langlinks&format=json&lllang=en&titles="
                + URLEncoder.encode(title, StandardCharsets.UTF_8));

        if (response.statusCode() == 200) {
            try (JsonReader reader = Json.createReader(new StringReader(response.body()))) {
                JsonObject root = reader.readObject();
                JsonObject queryObj = root.getJsonObject("query");
                if (queryObj != null) {
                    JsonObject pagesObj = queryObj.getJsonObject("pages");
                    for (String key : pagesObj.keySet()) {
                        JsonObject page = pagesObj.getJsonObject(key);
                        if (page.containsKey("langlinks")) {
                            JsonArray linksArr = page.getJsonArray("langlinks");
                            if (linksArr.size() > 0) {
                                return linksArr.getJsonObject(0).getString("*");
                            }
                        }
                    }
                }
            }
        }
        return null;
    }

    /**
     * Discovery mechanism: article titles that link back to the given page.
     * MediaWiki API: list=backlinks, blnamespace=0 (main namespace only)
     * @param title the page to find backlinks for
     * @param language the language of Wikipedia (e.g. "fr", "en")
     * @return a list of article titles linking to the title
     * @throws IOException
     * @throws InterruptedException 
     */
    public List<String> getBacklinks(String title, String language) throws IOException, InterruptedException {
        String cacheKey = language + ":backlinks:" + title;
        List<String> cached = backlinksCache.getIfPresent(cacheKey);
        if (cached != null) {
            return cached;
        }

        HttpResponse<String> response = query(language,
                "?action=query&list=backlinks&format=json&blnamespace=0&bllimit=500&bltitle="
                + URLEncoder.encode(title, StandardCharsets.UTF_8));

        List<String> results = new ArrayList<>();
        if (response.statusCode() == 200) {
            try (JsonReader reader = Json.createReader(new StringReader(response.body()))) {
                JsonObject root = reader.readObject();
                JsonObject queryObj = root.getJsonObject("query");
                if (queryObj != null) {
                    JsonArray backlinksArr = queryObj.getJsonArray("backlinks");
                    if (backlinksArr != null) {
                        for (int i = 0; i < backlinksArr.size(); i++) {
                            results.add(backlinksArr.getJsonObject(i).getString("title"));
                        }
                    }
                    backlinksCache.put(cacheKey, results);
                }
            }
        }
        return results;
    }

    /**
     * Round 8: Fetch the first paragraph (~800 chars) of each candidate via the Wikipedia extract API.
     * Uses Wikipedia extract API action=query&prop=extracts&exintro&exsentences=3&titles={title}&explaintext.
     * @param title the page title
     * @param language the language of Wikipedia (e.g. "fr", "en")
     * @return plain-text first paragraph only (~300-800 chars)
     * @throws java.io.IOException
     * @throws java.lang.InterruptedException
     */
    public String getPageIntro(String title, String language) throws IOException, InterruptedException {
        String cacheKey = language + ":intro:" + title;
        String cached = introCache.getIfPresent(cacheKey);
        if (cached != null) {
            return cached;
        }

        HttpResponse<String> response = query(language,
                "?action=query&prop=extracts&format=json&exintro&exsentences=3&explaintext&titles="
                + URLEncoder.encode(title, StandardCharsets.UTF_8));

        if (response.statusCode() == 200) {
            try (JsonReader reader = Json.createReader(new StringReader(response.body()))) {
                JsonObject root = reader.readObject();
                JsonObject queryObj = root.getJsonObject("query");
                if (queryObj != null) {
                    JsonObject pagesObj = queryObj.getJsonObject("pages");
                    for (String key : pagesObj.keySet()) {
                        JsonObject page = pagesObj.getJsonObject(key);
                        if (page.containsKey("extract")) {
                            String extract = page.getString("extract");
                            introCache.put(cacheKey, extract);
                            return extract;
                        }
                    }
                }
            }
        }
        return null;
    }
}
