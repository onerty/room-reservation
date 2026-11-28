package com.onerty.yeogi.common.settlement.outbox;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.json.JsonMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;

import java.nio.charset.StandardCharsets;
import java.util.Set;

/**
 * 사건 본문을 JSON 객체 문자열로 바꿉니다(BR1.4, BR3.1, BR3.2).
 *
 * <p>앱의 ObjectMapper 설정을 물려받지 않도록 전용 매퍼를 새로 만듭니다. 순간값은 ISO 8601 UTC(Z),
 * 날짜는 {@code yyyy-MM-dd} 문자열로 씁니다. 실패 메시지에는 본문 값을 넣지 않습니다(NFR7.6).
 */
final class SettlementEventPayloadWriter {

    /** 직렬화한 본문의 UTF-8 최대 크기(64KiB). */
    static final int MAX_PAYLOAD_BYTES = 65_536;

    /** 컬럼에만 두는 봉투 필드 이름. 본문 최상위에 두면 거부합니다(BR3.1). */
    static final Set<String> ENVELOPE_FIELDS = Set.of("eventId", "eventType", "schemaVersion", "occurredAt");

    private final ObjectMapper mapper = JsonMapper.builder()
            .addModule(new JavaTimeModule())
            .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
            .build();

    String write(Object payload) {
        if (payload == null) {
            throw new InvalidSettlementEventException("payload must not be null");
        }
        JsonNode tree;
        try {
            tree = mapper.valueToTree(payload);
        } catch (IllegalArgumentException serializationFailure) {
            // Jackson 메시지에 값 일부가 들어갈 수 있어 원인을 붙이지 않습니다(NFR7.6).
            throw new InvalidSettlementEventException(
                    "payload of type " + payload.getClass().getSimpleName() + " cannot be serialized to JSON");
        }
        if (tree == null || !tree.isObject()) {
            throw new InvalidSettlementEventException("payload must serialize to a JSON object");
        }
        for (String field : ENVELOPE_FIELDS) {
            if (tree.has(field)) {
                throw new InvalidSettlementEventException("payload must not contain envelope field " + field);
            }
        }
        String json;
        try {
            json = mapper.writeValueAsString(tree);
        } catch (JsonProcessingException serializationFailure) {
            throw new InvalidSettlementEventException("payload cannot be serialized to JSON");
        }
        if (json.getBytes(StandardCharsets.UTF_8).length > MAX_PAYLOAD_BYTES) {
            throw new InvalidSettlementEventException("payload exceeds " + MAX_PAYLOAD_BYTES + " bytes");
        }
        return json;
    }
}
