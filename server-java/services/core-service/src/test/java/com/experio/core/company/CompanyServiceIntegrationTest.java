package com.experio.core.company;

import com.experio.core.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class CompanyServiceIntegrationTest {

    @Autowired
    private CompanyService companyService;

    @Autowired
    private CompanyRepository companyRepository;

    @MockitoBean
    private JavaMailSender mailSender;

    @Test
    void findOrCreate_reusesTheSameCompanyRegardlessOfCaseAndSpacing() {
        String unique = "Acme " + UUID.randomUUID().toString().substring(0, 8);

        Company first = companyService.findOrCreate(unique);
        Company second = companyService.findOrCreate("  " + unique.toUpperCase() + "  ");

        assertThat(second.getId()).isEqualTo(first.getId());
        assertThat(first.getName()).isEqualTo(unique);
    }

    @Test
    void findOrCreate_isSafeUnderConcurrentRequestsForTheSameCompany() throws Exception {
        String name = "Race Corp " + UUID.randomUUID().toString().substring(0, 8);
        int threads = 8;
        CountDownLatch startTogether = new CountDownLatch(1);

        List<UUID> ids;
        try (ExecutorService executor = Executors.newFixedThreadPool(threads)) {
            List<Future<UUID>> futures = IntStream.range(0, threads)
                    .mapToObj(i -> executor.submit((Callable<UUID>) () -> {
                        startTogether.await();
                        return companyService.findOrCreate(name).getId();
                    }))
                    .toList();
            startTogether.countDown();

            ids = futures.stream().map(future -> {
                try {
                    return future.get();
                } catch (Exception e) {
                    throw new IllegalStateException(e);
                }
            }).toList();
        }

        assertThat(ids).hasSize(threads).containsOnly(ids.getFirst());
        assertThat(companyRepository.findBySlug(new Company(name).getSlug())).isPresent();
    }
}
