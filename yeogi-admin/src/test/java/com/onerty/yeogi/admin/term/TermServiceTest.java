package com.onerty.yeogi.admin.term;

import com.onerty.yeogi.admin.term.dto.RegisterTermRequest;
import com.onerty.yeogi.admin.term.dto.TermResponse;
import com.onerty.yeogi.admin.term.dto.UpdateTermRequest;
import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import com.onerty.yeogi.common.term.Term;
import com.onerty.yeogi.common.term.TermTitle;
import jakarta.persistence.OptimisticLockException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

@ExtendWith(MockitoExtension.class)
class TermServiceTest {

    @Mock
    private TermRepository termRepository;

    @InjectMocks
    private TermService termService;

    private RegisterTermRequest registerTermRequest;
    private UpdateTermRequest updateTermRequest;
    private Term savedTerm;

    @BeforeEach
    void setUp() {
        registerTermRequest = new RegisterTermRequest(TermTitle.PRIVACY_POLICY.name(), true, "개인정보 보호 약관입니다.");
        updateTermRequest = new UpdateTermRequest(TermTitle.PRIVACY_POLICY.name(), "개인정보 보호 약관이 변경되었습니다.");

        savedTerm = Term.builder()
                .termId(1L)
                .title(TermTitle.PRIVACY_POLICY.name())
                .isRequired(true)
                .content("개인정보 보호 약관입니다.")
                .version(1)
                .jpaVersion(0)
                .build();
    }

    @Test
    void registerTerm() {

        // given
        when(termRepository.existsByTitle(registerTermRequest.title())).thenReturn(false);
        when(termRepository.save(any(Term.class))).thenReturn(savedTerm);

        // when
        TermResponse response = termService.registerTerm(registerTermRequest);

        // then
        assertNotNull(response);
        assertEquals(TermTitle.PRIVACY_POLICY.name(), response.title());
        assertEquals("개인정보 보호 약관입니다.", response.content());
        assertEquals(1, response.version());

        verify(termRepository, times(1)).save(any(Term.class));
    }

    @Test
    void updateTermContent_Success() {

        // given
        when(termRepository.findTopByTitleOrderByVersionDesc(updateTermRequest.title()))
                .thenReturn(Optional.of(savedTerm));
        when(termRepository.save(any(Term.class))).thenReturn(Term.builder()
                .termId(2L)
                .title(TermTitle.PRIVACY_POLICY.name())
                .isRequired(true)
                .content(updateTermRequest.content())
                .version(2)
                .build());

        // when
        TermResponse response = termService.updateTermContent(updateTermRequest);

        // then
        assertNotNull(response);
        assertEquals(TermTitle.PRIVACY_POLICY.name(), response.title());
        assertEquals("개인정보 보호 약관이 변경되었습니다.", response.content());
        assertEquals(2, response.version());

        verify(termRepository, times(1)).save(any(Term.class));
    }

    /**
     * 동시 수정 시 한쪽만 성공하고 다른 쪽은 TERM_CONFLICT(#65). 두 요청이 같은 최신 버전을 읽은 뒤 저장하도록 장벽으로 맞추고,
     * 저장소는 먼저 저장한 쪽만 성공시키고 나중 쪽에 OptimisticLockException을 던집니다(저장소가 낙관적 잠금 충돌을 알리는 경우).
     * 모든 stub은 스레드 시작 전에 한 번만 두고, 결과와 예외는 Future로 받아 주 스레드에서 확인합니다.
     */
    @Test
    void updateTermContent_OptimisticLocking() throws Exception {
        final int numberOfThreads = 2;
        CyclicBarrier bothRead = new CyclicBarrier(numberOfThreads);
        AtomicBoolean firstSaveDone = new AtomicBoolean(false);
        AtomicInteger saveCalls = new AtomicInteger();

        when(termRepository.findTopByTitleOrderByVersionDesc(updateTermRequest.title())).thenAnswer(invocation -> {
            bothRead.await(5, TimeUnit.SECONDS); // 두 요청 모두 버전 1을 읽은 뒤에야 저장으로 넘어갑니다
            return Optional.of(savedTerm);
        });
        when(termRepository.save(any(Term.class))).thenAnswer(invocation -> {
            saveCalls.incrementAndGet();
            Term toSave = invocation.getArgument(0);
            if (!firstSaveDone.compareAndSet(false, true)) {
                throw new OptimisticLockException("concurrent update");
            }
            return Term.builder()
                    .termId(2L)
                    .title(toSave.getTitle())
                    .isRequired(toSave.isRequired())
                    .content(toSave.getContent())
                    .version(toSave.getVersion())
                    .jpaVersion(0)
                    .build();
        });

        ExecutorService executorService = Executors.newFixedThreadPool(numberOfThreads);
        List<Future<TermResponse>> futures = new ArrayList<>();
        try {
            for (int i = 0; i < numberOfThreads; i++) {
                futures.add(executorService.submit(() -> termService.updateTermContent(updateTermRequest)));
            }
            List<TermResponse> successes = new ArrayList<>();
            List<Throwable> failures = new ArrayList<>();
            for (Future<TermResponse> future : futures) {
                try {
                    successes.add(future.get(10, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    failures.add(e.getCause());
                }
            }

            assertEquals(1, successes.size(), "한쪽만 성공해야 합니다");
            assertEquals(2, successes.get(0).version());
            assertEquals("개인정보 보호 약관이 변경되었습니다.", successes.get(0).content());
            assertEquals(1, failures.size(), "다른 쪽은 실패해야 합니다");
            YeogiException conflict = assertInstanceOf(YeogiException.class, failures.get(0));
            assertEquals(ErrorType.TERM_CONFLICT, conflict.getErrorType());
            assertEquals(2, saveCalls.get(), "두 요청 모두 같은 버전(2)으로 저장을 시도합니다");
            verify(termRepository, times(2)).findTopByTitleOrderByVersionDesc(updateTermRequest.title());
        } finally {
            executorService.shutdownNow();
        }
    }

    @Test
    void updateTermContent_UniqueViolationBecomesTermConflict() {
        when(termRepository.findTopByTitleOrderByVersionDesc(updateTermRequest.title())).thenReturn(Optional.of(savedTerm));
        when(termRepository.save(any(Term.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for key 'terms.uk_terms_title_version'"));

        YeogiException conflict = assertThrows(YeogiException.class, () -> termService.updateTermContent(updateTermRequest));
        assertEquals(ErrorType.TERM_CONFLICT, conflict.getErrorType());
    }

    @Test
    void registerTerm_UniqueViolationBecomesAlreadyExists() {
        when(termRepository.existsByTitle(registerTermRequest.title())).thenReturn(false);
        when(termRepository.save(any(Term.class)))
                .thenThrow(new DataIntegrityViolationException("Duplicate entry for key 'terms.uk_terms_title_version'"));

        YeogiException exists = assertThrows(YeogiException.class, () -> termService.registerTerm(registerTermRequest));
        assertEquals(ErrorType.ALREADY_EXIST_TERM, exists.getErrorType());
    }
}
