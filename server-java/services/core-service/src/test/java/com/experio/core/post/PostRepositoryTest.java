package com.experio.core.post;

import com.experio.core.TestcontainersConfiguration;
import com.experio.core.company.Company;
import com.experio.core.company.CompanyRepository;
import com.experio.core.user.User;
import com.experio.core.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import(TestcontainersConfiguration.class)
class PostRepositoryTest {

    @Autowired
    private PostRepository postRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CompanyRepository companyRepository;

    @Autowired
    private TestEntityManager entityManager;

    private User author;
    private Company company;

    @BeforeEach
    void setUp() {
        author = userRepository.saveAndFlush(new User("author-" + UUID.randomUUID() + "@example.com", "Author"));
        company = companyRepository.saveAndFlush(new Company("Google " + UUID.randomUUID().toString().substring(0, 8)));
    }

    @Test
    void save_persistsPostWithRoundsArraysAndSalary() {
        Post post = postRepository.saveAndFlush(new Post(author, company, details("Google SDE experience"),
                List.of(round(RoundType.ONLINE_ASSESSMENT), round(RoundType.TECHNICAL_INTERVIEW))));
        entityManager.clear();

        Post loaded = postRepository.findWithDetailsById(post.getId()).orElseThrow();

        assertThat(loaded.getCompany().getId()).isEqualTo(company.getId());
        assertThat(loaded.getTechnologies()).containsExactly("Java", "Spring Boot");
        assertThat(loaded.getSalary().totalCtc()).isEqualByComparingTo(new BigDecimal("2400000.50"));
        assertThat(loaded.getSalary().currency()).isEqualTo("INR");
        assertThat(loaded.getInterviewDate()).isEqualTo(LocalDate.of(2026, 10, 15));
        assertThat(loaded.getRounds())
                .extracting(PostRound::getPosition, PostRound::getRoundType)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple((short) 0, RoundType.ONLINE_ASSESSMENT),
                        org.assertj.core.groups.Tuple.tuple((short) 1, RoundType.TECHNICAL_INTERVIEW));
        assertThat(loaded.getRounds().getFirst().getQuestionsAsked()).containsExactly("Reverse a linked list");
    }

    @Test
    void save_readsBackScoreGeneratedByDatabase() {
        Post post = postRepository.saveAndFlush(new Post(author, company, details("Score test"), List.of()));

        assertThat(post.getScore()).isZero();
        assertThat(post.getUpvoteCount()).isZero();
    }

    @Test
    void update_replacesRounds_andDeletesOrphans() {
        Post post = postRepository.saveAndFlush(new Post(author, company, details("Rounds test"),
                List.of(round(RoundType.ONLINE_ASSESSMENT), round(RoundType.HR_INTERVIEW))));

        post.update(company, details("Rounds test"), List.of(
                round(RoundType.TECHNICAL_INTERVIEW), round(RoundType.SYSTEM_DESIGN_ROUND), round(RoundType.HR_INTERVIEW)));
        // Same positions are re-used before the old rows are deleted: the DEFERRABLE unique
        // constraint is only checked at commit, so this flush must not fail.
        entityManager.flush();
        entityManager.clear();

        Post loaded = postRepository.findWithDetailsById(post.getId()).orElseThrow();
        assertThat(loaded.getRounds()).extracting(PostRound::getRoundType)
                .containsExactly(RoundType.TECHNICAL_INTERVIEW, RoundType.SYSTEM_DESIGN_ROUND, RoundType.HR_INTERVIEW);
        assertThat(countRoundRows(post.getId())).isEqualTo(3);
    }

    @Test
    void entityUpdate_neverOverwritesCountersChangedBySql() {
        Post post = postRepository.saveAndFlush(new Post(author, company, details("Counter test"), List.of()));

        // A concurrent vote increments the counter directly in SQL while this entity is loaded (stale: 0)
        entityManager.getEntityManager()
                .createNativeQuery("UPDATE posts SET upvote_count = upvote_count + 5 WHERE id = :id")
                .setParameter("id", post.getId())
                .executeUpdate();

        post.update(company, details("Counter test (edited)"), List.of());
        entityManager.flush();
        entityManager.clear();

        Post loaded = postRepository.findById(post.getId()).orElseThrow();
        assertThat(loaded.getTitle()).isEqualTo("Counter test (edited)");
        assertThat(loaded.getUpvoteCount()).isEqualTo(5);
        assertThat(loaded.getScore()).isEqualTo(5);
    }

    @Test
    void deletingAuthor_keepsThePostWithoutAnAuthor() {
        Post post = postRepository.saveAndFlush(new Post(author, company, details("Survivor"), List.of()));
        entityManager.clear();

        userRepository.deleteById(author.getId());
        entityManager.flush();
        entityManager.clear();

        Post loaded = postRepository.findWithDetailsById(post.getId()).orElseThrow();
        assertThat(loaded.getAuthor()).isNull();
        assertThat(loaded.isAuthoredBy(author.getId())).isFalse();
    }

    @Test
    void lists_areTrimmedDeduplicatedAndNeverNull() {
        PostDetails messy = new PostDetails("SDE 1", PostType.DISCUSSION, "Lists", null, null, null,
                null, null, null, null, null, null, null,
                List.of(" Java ", "Java", "", "Kafka"), null, List.of("  "), null,
                null, null, null, false);

        Post post = postRepository.saveAndFlush(new Post(author, company, messy, null));
        entityManager.clear();

        Post loaded = postRepository.findById(post.getId()).orElseThrow();
        assertThat(loaded.getTechnologies()).containsExactly("Java", "Kafka");
        assertThat(loaded.getDsaTopics()).isEmpty();
        assertThat(loaded.getCoreSubjects()).isEmpty();
        assertThat(loaded.getSalary()).isNull();
    }

    private long countRoundRows(UUID postId) {
        return ((Number) entityManager.getEntityManager()
                .createNativeQuery("SELECT count(*) FROM post_rounds WHERE post_id = :id")
                .setParameter("id", postId)
                .getSingleResult()).longValue();
    }

    private static PostDetails details(String title) {
        return new PostDetails(
                "SDE 1", PostType.INTERVIEW_EXPERIENCE, title,
                "<p>Three rounds</p>", "Three rounds", "Backend",
                HiringType.ON_CAMPUS, InterviewMode.ONLINE, InterviewResult.SELECTED, Difficulty.MEDIUM,
                (short) 4, LocalDate.of(2026, 10, 15),
                new Salary(new BigDecimal("2000000"), new BigDecimal("200000"), new BigDecimal("200000.50"),
                        new BigDecimal("2400000.50"), "INR"),
                List.of("Java", "Spring Boot"), List.of("Graphs"), List.of("DBMS"), List.of("faang"),
                "1-2 Months", "LeetCode", "Practice daily", false);
    }

    private static RoundDetails round(RoundType type) {
        return new RoundDetails(type, "45 min", Difficulty.MEDIUM, List.of("Arrays"),
                List.of("Reverse a linked list"), "Explain your approach first", false);
    }
}
