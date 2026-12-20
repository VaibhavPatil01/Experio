package com.experio.core.company;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

/**
 * Lists for the filter dropdowns and the home page, counted from the posts:
 * <ul>
 *   <li>{@code GET /companies?q=goo}: companies with posts, most written-about first (autocomplete)</li>
 *   <li>{@code GET /companies/top}: the same, for "top companies"</li>
 *   <li>{@code GET /roles?q=back}: roles people wrote about</li>
 * </ul>
 * Public, and cacheable for a minute: counts that are a minute old are fine here, and a popular
 * page then costs one query per minute per cache instead of one per visitor.
 */
@RestController
@RequestMapping("/api/{version}")
class CompanyController {

    record CompanyCount(UUID id, String name, String slug, long postCount) {
    }

    record RoleCount(String name, long postCount) {
    }

    private static final CacheControl ONE_MINUTE = CacheControl.maxAge(Duration.ofMinutes(1)).cachePublic();

    private final JdbcClient jdbc;

    CompanyController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping(path = "/companies", version = "1")
    ResponseEntity<List<CompanyCount>> companies(@RequestParam(required = false) @Size(max = 100) String q,
                                                 @RequestParam(required = false) @Min(1) @Max(200) Integer limit) {
        return cached(jdbc.sql("""
                        SELECT c.id, c.name, c.slug, count(p.id) AS post_count
                        FROM companies c JOIN posts p ON p.company_id = c.id
                        WHERE CAST(:pattern AS text) IS NULL OR lower(c.name) LIKE '%' || CAST(:pattern AS text) || '%' ESCAPE '\\'
                        GROUP BY c.id, c.name, c.slug
                        ORDER BY post_count DESC, c.name
                        LIMIT :limit
                        """)
                .param("pattern", pattern(q))
                .param("limit", limit == null ? 50 : limit)
                .query((rs, n) -> new CompanyCount(rs.getObject("id", UUID.class), rs.getString("name"),
                        rs.getString("slug"), rs.getLong("post_count")))
                .list());
    }

    @GetMapping(path = "/companies/top", version = "1")
    ResponseEntity<List<CompanyCount>> topCompanies(@RequestParam(required = false) @Min(1) @Max(50) Integer limit) {
        return companies(null, limit == null ? 10 : limit);
    }

    @GetMapping(path = "/roles", version = "1")
    ResponseEntity<List<RoleCount>> roles(@RequestParam(required = false) @Size(max = 100) String q,
                                          @RequestParam(required = false) @Min(1) @Max(200) Integer limit) {
        return cached(jdbc.sql("""
                        SELECT min(p.role) AS name, count(*) AS post_count
                        FROM posts p
                        WHERE CAST(:pattern AS text) IS NULL OR lower(p.role) LIKE '%' || CAST(:pattern AS text) || '%' ESCAPE '\\'
                        GROUP BY lower(p.role)
                        ORDER BY post_count DESC, name
                        LIMIT :limit
                        """)
                .param("pattern", pattern(q))
                .param("limit", limit == null ? 50 : limit)
                .query((rs, n) -> new RoleCount(rs.getString("name"), rs.getLong("post_count")))
                .list());
    }

    /** User text inside LIKE, with its own wildcards escaped; null when there is no filter. */
    private static String pattern(String q) {
        if (q == null || q.isBlank()) {
            return null;
        }
        return q.strip().toLowerCase().replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private static <T> ResponseEntity<T> cached(T body) {
        return ResponseEntity.ok().cacheControl(ONE_MINUTE).body(body);
    }
}
