package com.experio.core.company;

import com.experio.core.common.text.Slugs;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class CompanyService {

    private final CompanyRepository companyRepository;
    private final CompanyCreator companyCreator;

    public CompanyService(CompanyRepository companyRepository, CompanyCreator companyCreator) {
        this.companyRepository = companyRepository;
        this.companyCreator = companyCreator;
    }

    /**
     * Returns the company whose slug matches {@code name}, creating it if needed.
     * "Google", "google " and "GOOGLE" all resolve to the same row.
     */
    @Transactional
    public Company findOrCreate(String name) {
        String slug = Slugs.of(Slugs.cleanDisplayName(name));
        return companyRepository.findBySlug(slug).orElseGet(() -> createOrReadConcurrent(name, slug));
    }

    private Company createOrReadConcurrent(String name, String slug) {
        try {
            return companyCreator.create(name);
        } catch (DataIntegrityViolationException concurrentInsert) {
            // Another request created the same company between our lookup and insert.
            return companyRepository.findBySlug(slug).orElseThrow(() -> concurrentInsert);
        }
    }
}
