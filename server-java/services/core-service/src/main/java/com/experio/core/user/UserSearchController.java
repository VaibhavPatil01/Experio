package com.experio.core.user;

import com.experio.core.common.pagination.CursorPage;
import com.experio.core.common.pagination.InvalidCursorException;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.UUID;

/**
 * {@code GET /api/v1/users?q=asha}: people search by name ("contains", case-insensitive), alphabetical,
 * keyset-paginated. Public data only (name, headline, picture), and only verified accounts: an
 * unverified one may be someone else's address and is not shown to strangers.
 */
@RestController
@RequestMapping("/api/{version}/users")
class UserSearchController {

    static final int DEFAULT_LIMIT = 20;

    record UserSummary(UUID id, String displayName, String headline, String avatarUrl) {
    }

    private final JdbcClient jdbc;

    UserSearchController(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    @GetMapping(version = "1")
    CursorPage<UserSummary> search(@RequestParam @NotBlank @Size(min = 2, max = 100) String q,
                                   @RequestParam(required = false) @Min(1) @Max(50) Integer limit,
                                   @RequestParam(required = false) @Size(max = 300) String cursor) {
        int size = limit == null ? DEFAULT_LIMIT : limit;
        Cursor after = Cursor.decode(cursor);
        // lower(display_name) LIKE '%...%' is answered by the trigram index (V13). The user's text is
        // a bound parameter with LIKE wildcards escaped, so "%" or "_" in a name match literally.
        List<Row> rows = jdbc.sql("""
                        SELECT u.id, u.display_name, lower(u.display_name) AS sort_name, p.headline, u.avatar_url
                        FROM users u
                        LEFT JOIN user_profiles p ON p.user_id = u.id
                        WHERE u.email_verified_at IS NOT NULL
                          AND lower(u.display_name) LIKE '%' || :pattern || '%' ESCAPE '\\'
                          AND (CAST(:afterName AS text) IS NULL
                               OR (lower(u.display_name), u.id) > (CAST(:afterName AS text), CAST(:afterId AS uuid)))
                        ORDER BY lower(u.display_name), u.id
                        LIMIT :limit
                        """)
                .param("pattern", escapeLike(q.strip().toLowerCase()))
                .param("afterName", after == null ? null : after.name())
                .param("afterId", after == null ? null : after.id())
                .param("limit", size + 1)
                .query((rs, n) -> new Row(new UserSummary(rs.getObject("id", UUID.class), rs.getString("display_name"),
                        rs.getString("headline"), rs.getString("avatar_url")), rs.getString("sort_name")))
                .list();
        boolean more = rows.size() > size;
        List<Row> page = more ? rows.subList(0, size) : rows;
        return new CursorPage<>(page.stream().map(Row::user).toList(),
                more ? new Cursor(page.getLast().sortName(), page.getLast().user().id()).encode() : null);
    }

    private record Row(UserSummary user, String sortName) {
    }

    static String escapeLike(String text) {
        return text.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /** Position after the last row of the previous page: (lower-cased name, id), opaque to clients. */
    private record Cursor(String name, UUID id) {

        String encode() {
            return Base64.getUrlEncoder().withoutPadding().encodeToString((id + "|" + name).getBytes(StandardCharsets.UTF_8));
        }

        static Cursor decode(String token) {
            if (token == null || token.isBlank()) {
                return null;
            }
            try {
                String raw = new String(Base64.getUrlDecoder().decode(token.trim()), StandardCharsets.UTF_8);
                int separator = raw.indexOf('|'); // the id comes first: a name may itself contain "|"
                return new Cursor(raw.substring(separator + 1), UUID.fromString(raw.substring(0, separator)));
            } catch (RuntimeException e) {
                throw new InvalidCursorException("Malformed user search cursor: " + e.getMessage());
            }
        }
    }
}
