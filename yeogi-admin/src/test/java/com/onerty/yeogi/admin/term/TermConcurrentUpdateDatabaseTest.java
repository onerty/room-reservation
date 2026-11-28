package com.onerty.yeogi.admin.term;

import com.onerty.yeogi.admin.term.dto.RegisterTermRequest;
import com.onerty.yeogi.admin.term.dto.TermResponse;
import com.onerty.yeogi.admin.term.dto.UpdateTermRequest;
import com.onerty.yeogi.common.exception.ErrorType;
import com.onerty.yeogi.common.exception.YeogiException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * #72 실제 DB(검증 격리 스키마)의 (title, version) 고유 제약으로 동시 수정·등록 중 한쪽만 성공하는지 확인합니다.
 * 실제 저장소 빈을 감싼 대리 객체가 조회 직후 두 요청을 장벽에서 맞춰, 둘 다 같은 최신 상태를 읽고 저장하게 합니다(순서 고정).
 * 시험이 만든 약관 행만 지웁니다.
 */
@SpringBootTest
class TermConcurrentUpdateDatabaseTest {

    @Autowired
    private TermRepository termRepository;
    @Autowired
    private TermService termService;
    @Autowired
    private JdbcTemplate jdbc;

    private String title;

    @BeforeEach
    void uniqueTitle() {
        title = "b72-" + UUID.randomUUID().toString().substring(0, 8);
    }

    @AfterEach
    void cleanUp() {
        jdbc.update("DELETE FROM terms WHERE title = ?", title);
    }

    /** 조회 메서드({@code methods}) 호출 뒤 두 요청이 모두 조회를 마칠 때까지 기다리는 저장소 대리 객체. */
    private TermRepository barrierAfter(CyclicBarrier barrier, Set<String> methods) {
        return (TermRepository) Proxy.newProxyInstance(TermRepository.class.getClassLoader(),
                new Class<?>[]{TermRepository.class}, (proxy, method, args) -> {
                    Object result;
                    try {
                        result = method.invoke(termRepository, args);
                    } catch (InvocationTargetException e) {
                        throw e.getCause();
                    }
                    if (methods.contains(method.getName())) {
                        barrier.await(10, TimeUnit.SECONDS);
                    }
                    return result;
                });
    }

    private List<Object> runTogether(Callable<TermResponse> first, Callable<TermResponse> second) throws Exception {
        ExecutorService pool = Executors.newFixedThreadPool(2);
        try {
            List<Future<TermResponse>> futures = List.of(pool.submit(first), pool.submit(second));
            List<Object> outcomes = new ArrayList<>();
            for (Future<TermResponse> future : futures) {
                try {
                    outcomes.add(future.get(20, TimeUnit.SECONDS));
                } catch (ExecutionException e) {
                    outcomes.add(e.getCause());
                }
            }
            return outcomes;
        } finally {
            pool.shutdownNow();
        }
    }

    private List<Integer> versions() {
        return jdbc.queryForList("SELECT version FROM terms WHERE title = ? ORDER BY version", Integer.class, title);
    }

    private static long count(List<Object> outcomes, Class<?> type) {
        return outcomes.stream().filter(type::isInstance).count();
    }

    private static ErrorType errorType(List<Object> outcomes) {
        return outcomes.stream().filter(YeogiException.class::isInstance).map(o -> ((YeogiException) o).getErrorType())
                .findFirst().orElseThrow();
    }

    @Test
    void concurrentUpdatesLeaveOneNewVersionAndOneConflict() throws Exception {
        termService.registerTerm(new RegisterTermRequest(title, true, "v1"));
        TermService racing = new TermService(barrierAfter(new CyclicBarrier(2), Set.of("findTopByTitleOrderByVersionDesc")));

        List<Object> outcomes = runTogether(
                () -> racing.updateTermContent(new UpdateTermRequest(title, "edit A")),
                () -> racing.updateTermContent(new UpdateTermRequest(title, "edit B")));

        assertThat(count(outcomes, TermResponse.class)).as(outcomes.toString()).isEqualTo(1);
        assertThat(count(outcomes, YeogiException.class)).as(outcomes.toString()).isEqualTo(1);
        assertThat(errorType(outcomes)).isEqualTo(ErrorType.TERM_CONFLICT);
        assertThat(versions()).containsExactly(1, 2); // 같은 버전 행은 하나뿐
        TermResponse winner = (TermResponse) outcomes.stream().filter(TermResponse.class::isInstance).findFirst().orElseThrow();
        assertThat(winner.version()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT content FROM terms WHERE title = ? AND version = 2", String.class, title))
                .isEqualTo(winner.content());
    }

    @Test
    void concurrentFirstRegistrationsLeaveOneRowAndOneAlreadyExists() throws Exception {
        TermService racing = new TermService(barrierAfter(new CyclicBarrier(2), Set.of("existsByTitle")));

        List<Object> outcomes = runTogether(
                () -> racing.registerTerm(new RegisterTermRequest(title, true, "A")),
                () -> racing.registerTerm(new RegisterTermRequest(title, false, "B")));

        assertThat(count(outcomes, TermResponse.class)).as(outcomes.toString()).isEqualTo(1);
        assertThat(errorType(outcomes)).isEqualTo(ErrorType.ALREADY_EXIST_TERM);
        assertThat(versions()).containsExactly(1);
    }

    @Test
    void sequentialUpdatesKeepCreatingNextVersions() {
        termService.registerTerm(new RegisterTermRequest(title, true, "v1"));
        assertThat(termService.updateTermContent(new UpdateTermRequest(title, "v2")).version()).isEqualTo(2);
        assertThat(termService.updateTermContent(new UpdateTermRequest(title, "v3")).version()).isEqualTo(3);
        assertThat(versions()).containsExactly(1, 2, 3);
    }

    @Test
    void databaseRejectsDuplicateTitleAndVersionDirectly() {
        termService.registerTerm(new RegisterTermRequest(title, true, "v1"));
        org.assertj.core.api.Assertions.assertThatThrownBy(() -> jdbc.update(
                        "INSERT INTO terms (is_required, title, version, content) VALUES (1, ?, 1, 'dup')", title))
                .isInstanceOf(org.springframework.dao.DataIntegrityViolationException.class)
                .hasMessageContaining("uk_terms_title_version");
    }
}
