package com.zhixu.practice;

import java.math.BigDecimal;
import java.util.List;

import com.zhixu.common.web.ApiError;
import com.zhixu.question.Question;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

import static com.zhixu.practice.GradingService.*;
import static org.junit.jupiter.api.Assertions.*;

class GradingServiceTest {
    private final JsonMapper json = JsonMapper.builder().build();
    private static final BigDecimal MAX = new BigDecimal("1.25");

    @Test
    void multipleRequiresAnExactSetOfUniqueStableKeys() {
        var question = new Question("1", 1, "MULTIPLE", "选择", MAX,
                List.of(new Question.Option("a", "甲"), new Question.Option("b", "乙"), new Question.Option("c", "丙")),
                json.readTree("{\"optionKeys\":[\"a\",\"c\"]}"), "SET_EQUAL", null, null);
        assertEquals(new Mark(State.AUTO, MAX), mark(question, json.readTree("{\"optionKeys\":[\"c\",\"a\"]}")));
        for (String keys : List.of("[\"c\"]", "[\"a\",\"b\",\"c\"]", "[\"a\",\"b\"]"))
            assertEquals(new Mark(State.AUTO, BigDecimal.ZERO), mark(question, json.readTree("{\"optionKeys\":" + keys + "}")));
        for (String keys : List.of("[]", "[\"a\",\"a\",\"c\"]", "[\"A\",\"c\"]"))
            assertThrows(ApiError.Failure.class, () -> mark(question, json.readTree("{\"optionKeys\":" + keys + "}")));
        assertEquals(new Mark(State.UNANSWERED, BigDecimal.ZERO), mark(question, null));
    }

    @Test
    void exactBlanksRetainWhitespaceCaseAndOrderAndIncompleteKeyIsPending() {
        var answer = json.readTree("{\"blanks\":[\"a\",\"b\"]}");
        var question = new Question("1", 1, "FILL", "逐空", MAX, List.of(), answer, "EXACT", null, null);
        assertEquals(new Mark(State.AUTO, MAX), mark(question, answer));
        for (String blanks : List.of("[\"a\",\" \"]", "[\"a\"]", "[\"a\",\"B\"]", "[\"a \",\"b\"]", "[\"b\",\"a\"]"))
            assertEquals(new Mark(State.AUTO, BigDecimal.ZERO), mark(question, json.readTree("{\"blanks\":" + blanks + "}")));
        var incomplete = new Question("2", 1, "FILL", "缺少一空的答案", MAX, List.of(),
                json.readTree("{\"blanks\":[\"a\",\"　\"]}"), "EXACT", null, null);
        assertEquals(new Mark(State.PENDING_SELF, null), mark(incomplete, answer));
        assertEquals(new Mark(State.PENDING_SELF, null), mark(incomplete, null));
    }
}
