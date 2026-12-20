package com.experio.core.company;

import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Inserts a company in its own, independent transaction.
 * <p>
 * If two requests create the same company at the same moment, one INSERT hits the unique slug
 * constraint. In PostgreSQL a failed statement aborts the whole transaction, so the insert must not
 * run inside the caller's transaction: REQUIRES_NEW isolates the failure and the caller can simply
 * read the row the other request committed. This is a separate bean because a {@code @Transactional}
 * method called from the same class would bypass the Spring proxy (self-invocation).
 */
@Component
class CompanyCreator {

    private final CompanyRepository companyRepository;

    CompanyCreator(CompanyRepository companyRepository) {
        this.companyRepository = companyRepository;
    }

    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public Company create(String name) {
        return companyRepository.saveAndFlush(new Company(name));
    }
}
