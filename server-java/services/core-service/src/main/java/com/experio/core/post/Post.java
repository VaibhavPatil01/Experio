package com.experio.core.post;

import com.experio.core.common.text.TextLists;
import com.experio.core.company.Company;
import com.experio.core.user.User;
import jakarta.persistence.CascadeType;
import jakarta.persistence.Column;
import jakarta.persistence.Embedded;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.Generated;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.generator.EventType;
import org.hibernate.type.SqlTypes;

import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * An interview experience (or discussion) shared by a user. Aggregate root of its rounds.
 */
@Entity
@Table(name = "posts")
public class Post {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    /** Null when the author's account was deleted: the post stays for the community. */
    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "author_id")
    private User author;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "company_id")
    private Company company;

    private String role;

    @Enumerated(EnumType.STRING)
    private PostType postType;

    private String title;

    /** Sanitized HTML, safe to render. */
    private String content;

    /** Plain text of {@link #content}; feeds the generated full-text search column. */
    private String contentText;

    private String summary;

    private String domain;

    @Enumerated(EnumType.STRING)
    private HiringType hiringType;

    @Enumerated(EnumType.STRING)
    private InterviewMode interviewMode;

    @Enumerated(EnumType.STRING)
    private InterviewResult interviewResult;

    @Enumerated(EnumType.STRING)
    private Difficulty difficulty;

    private Short rating;

    private LocalDate interviewDate;

    @Embedded
    private Salary salary;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> technologies = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> dsaTopics = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> coreSubjects = new ArrayList<>();

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> tags = new ArrayList<>();

    private String preparationDuration;

    private String preparationResources;

    private String overallTips;

    @Column(name = "is_anonymous")
    private boolean anonymous;

    // Counters are read-only for the entity. They change only through atomic SQL updates
    // ("SET upvote_count = upvote_count + 1"), so a stale in-memory value loaded before a
    // concurrent vote can never be written back over the real count by dirty checking.
    @Column(insertable = false, updatable = false)
    private int upvoteCount;

    @Column(insertable = false, updatable = false)
    private int downvoteCount;

    @Column(insertable = false, updatable = false)
    private int commentCount;

    @Column(insertable = false, updatable = false)
    private long viewCount;

    /** Computed by PostgreSQL (upvote_count - downvote_count); re-read after every insert/update. */
    @Generated(event = {EventType.INSERT, EventType.UPDATE})
    private Integer score;

    @OneToMany(mappedBy = "post", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("position")
    private List<PostRound> rounds = new ArrayList<>();

    @CreationTimestamp
    private Instant createdAt;

    @UpdateTimestamp
    private Instant updatedAt;

    @Version
    private Long version;

    protected Post() {
        // Required by JPA
    }

    public Post(User author, Company company, PostDetails details, List<RoundDetails> rounds) {
        this.author = author;
        update(company, details, rounds);
    }

    /** Applies a full edit. Rounds are replaced as a whole; removed rounds are deleted (orphanRemoval). */
    public void update(Company company, PostDetails details, List<RoundDetails> roundDetails) {
        this.company = company;
        this.role = details.role();
        this.postType = details.postType();
        this.title = details.title();
        this.content = details.contentHtml();
        this.contentText = details.contentText();
        this.domain = details.domain();
        this.hiringType = details.hiringType();
        this.interviewMode = details.interviewMode();
        this.interviewResult = details.interviewResult();
        this.difficulty = details.difficulty();
        this.rating = details.rating();
        this.interviewDate = details.interviewDate();
        this.salary = details.salary();
        this.technologies = TextLists.clean(details.technologies());
        this.dsaTopics = TextLists.clean(details.dsaTopics());
        this.coreSubjects = TextLists.clean(details.coreSubjects());
        this.tags = TextLists.clean(details.tags());
        this.preparationDuration = details.preparationDuration();
        this.preparationResources = details.preparationResources();
        this.overallTips = details.overallTips();
        this.anonymous = details.anonymous();
        replaceRounds(roundDetails);
    }

    private void replaceRounds(List<RoundDetails> roundDetails) {
        // Mutate the managed collection instead of assigning a new list: Hibernate tracks this
        // exact collection instance to work out which rows to delete (orphanRemoval).
        rounds.clear();
        List<RoundDetails> source = roundDetails == null ? List.of() : roundDetails;
        for (int i = 0; i < source.size(); i++) {
            rounds.add(new PostRound(this, (short) i, source.get(i)));
        }
    }

    public boolean isAuthoredBy(UUID userId) {
        return author != null && userId != null && userId.equals(author.getId());
    }

    public UUID getId() {
        return id;
    }

    public User getAuthor() {
        return author;
    }

    public Company getCompany() {
        return company;
    }

    public String getRole() {
        return role;
    }

    public PostType getPostType() {
        return postType;
    }

    public String getTitle() {
        return title;
    }

    public String getContent() {
        return content;
    }

    public String getContentText() {
        return contentText;
    }

    public String getSummary() {
        return summary;
    }

    public String getDomain() {
        return domain;
    }

    public HiringType getHiringType() {
        return hiringType;
    }

    public InterviewMode getInterviewMode() {
        return interviewMode;
    }

    public InterviewResult getInterviewResult() {
        return interviewResult;
    }

    public Difficulty getDifficulty() {
        return difficulty;
    }

    public Short getRating() {
        return rating;
    }

    public LocalDate getInterviewDate() {
        return interviewDate;
    }

    public Salary getSalary() {
        return salary;
    }

    public List<String> getTechnologies() {
        return Collections.unmodifiableList(technologies);
    }

    public List<String> getDsaTopics() {
        return Collections.unmodifiableList(dsaTopics);
    }

    public List<String> getCoreSubjects() {
        return Collections.unmodifiableList(coreSubjects);
    }

    public List<String> getTags() {
        return Collections.unmodifiableList(tags);
    }

    public String getPreparationDuration() {
        return preparationDuration;
    }

    public String getPreparationResources() {
        return preparationResources;
    }

    public String getOverallTips() {
        return overallTips;
    }

    public boolean isAnonymous() {
        return anonymous;
    }

    public int getUpvoteCount() {
        return upvoteCount;
    }

    public int getDownvoteCount() {
        return downvoteCount;
    }

    public int getCommentCount() {
        return commentCount;
    }

    public long getViewCount() {
        return viewCount;
    }

    public Integer getScore() {
        return score;
    }

    public List<PostRound> getRounds() {
        return Collections.unmodifiableList(rounds);
    }

    public Instant getCreatedAt() {
        return createdAt;
    }

    public Instant getUpdatedAt() {
        return updatedAt;
    }

    public Long getVersion() {
        return version;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof Post other)) return false;
        return id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
