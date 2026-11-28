package com.onerty.yeogi.common.settlement.outbox;

import org.junit.jupiter.api.Test;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.Arrays;

import static org.assertj.core.api.Assertions.assertThat;

/** 공개 인터페이스에 수정·삭제 경로가 없음(NFR7.3, BR4.1). DB 없이 실행합니다. */
class SettlementEventApiSurfaceTest {

    @Test
    void publicInterfacesOnlyRecordAndRead() {
        assertThat(abstractMethodNames(SettlementEventRecorder.class)).containsExactly("record");
        assertThat(abstractMethodNames(SettlementEventReader.class)).containsExactlyInAnyOrder("findAfter", "findByAggregate");
    }

    @Test
    void storeHasNoUpdateOrDeleteMethod() {
        assertThat(Arrays.stream(JdbcSettlementEventStore.class.getDeclaredMethods())
                .filter(method -> Modifier.isPublic(method.getModifiers()))
                .map(Method::getName))
                .containsExactlyInAnyOrder("record", "findAfter", "findByAggregate");
    }

    private static String[] abstractMethodNames(Class<?> type) {
        return Arrays.stream(type.getDeclaredMethods())
                .filter(method -> Modifier.isAbstract(method.getModifiers()))
                .map(Method::getName)
                .toArray(String[]::new);
    }
}
