package com.experio.core.post;

import com.experio.core.common.text.TextLists;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UuidGenerator;
import org.hibernate.type.SqlTypes;

import java.util.Collections;
import java.util.List;
import java.util.UUID;

/**
 * One interview round of a {@link Post}. Rounds are part of the post aggregate: they are created,
 * replaced and deleted only through their post (cascade + orphanRemoval).
 */
@Entity
@Table(name = "post_rounds")
public class PostRound {

    @Id
    @UuidGenerator(style = UuidGenerator.Style.VERSION_7)
    private UUID id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "post_id")
    private Post post;

    private short position;

    @Enumerated(EnumType.STRING)
    private RoundType roundType;

    private String duration;

    @Enumerated(EnumType.STRING)
    private Difficulty difficulty;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> topicsCovered;

    @JdbcTypeCode(SqlTypes.ARRAY)
    private List<String> questionsAsked;

    private String experienceAndTips;

    @Column(name = "is_most_important")
    private boolean mostImportant;

    protected PostRound() {
        // Required by JPA
    }

    PostRound(Post post, short position, RoundDetails details) {
        this.post = post;
        this.position = position;
        this.roundType = details.roundType();
        this.duration = details.duration();
        this.difficulty = details.difficulty();
        this.topicsCovered = TextLists.clean(details.topicsCovered());
        this.questionsAsked = TextLists.clean(details.questionsAsked());
        this.experienceAndTips = details.experienceAndTips();
        this.mostImportant = details.mostImportant();
    }

    public UUID getId() {
        return id;
    }

    public short getPosition() {
        return position;
    }

    public RoundType getRoundType() {
        return roundType;
    }

    public String getDuration() {
        return duration;
    }

    public Difficulty getDifficulty() {
        return difficulty;
    }

    public List<String> getTopicsCovered() {
        return Collections.unmodifiableList(topicsCovered);
    }

    public List<String> getQuestionsAsked() {
        return Collections.unmodifiableList(questionsAsked);
    }

    public String getExperienceAndTips() {
        return experienceAndTips;
    }

    public boolean isMostImportant() {
        return mostImportant;
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof PostRound other)) return false;
        return id != null && id.equals(other.getId());
    }

    @Override
    public int hashCode() {
        return getClass().hashCode();
    }
}
