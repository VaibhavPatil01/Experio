package com.experio.core.post;

import jakarta.persistence.Column;
import jakarta.persistence.Embeddable;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

import java.math.BigDecimal;

/**
 * Compensation offered for the role, stored in the salary_* columns of the posts table.
 * <p>
 * A value object mapped as a JPA {@code @Embeddable}: it has no identity or table of its own.
 * Money uses {@link BigDecimal} (NUMERIC in SQL); binary floating point (double) cannot represent
 * amounts like 0.1 exactly.
 */
@Embeddable
public record Salary(
        @Column(name = "salary_base") BigDecimal base,
        @Column(name = "salary_bonus") BigDecimal bonus,
        @Column(name = "salary_stocks") BigDecimal stocks,
        @Column(name = "salary_total_ctc") BigDecimal totalCtc,
        @Column(name = "salary_currency") @JdbcTypeCode(SqlTypes.CHAR) String currency
) {
}
