package com.zhixu.parser;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

class TextParserTest {
    private static String sample(String name) throws Exception {
        return Files.readString(Path.of("../experiments/exam-parser/samples", name + ".txt"));
    }

    @Test
    void originalTemplateAndReversedAnswers() throws Exception {
        String text = sample("standard");
        var items = TextParser.parse(text);
        assertEquals(items, TextParser.parse(text));
        assertEquals(2, items.size());
        var first = items.get(0);
        assertEquals("READY", first.status());
        assertTrue(first.question().stem().contains("\n3.14"));
        assertTrue(first.question().options().get(0).body().contains("\nThis option"));
        assertEquals(2, first.source().firstLine());
        assertEquals(6, first.source().lastLine());
        assertEquals(12, first.answerSource().firstLine());
        assertEquals(Map.of("optionKeys", List.of("B")), first.question().referenceAnswer());
        assertEquals(Map.of("optionKeys", List.of("A")), items.get(1).question().referenceAnswer());
    }

    @Test
    void sameNumbersRequireMatchingSections() throws Exception {
        var items = TextParser.parse(sample("sections"));
        assertEquals(2, items.size());
        assertEquals("甲", items.get(0).source().section());
        assertEquals("乙", items.get(1).answerSource().section());
        assertEquals(List.of("B"), items.get(0).question().referenceAnswer().get("optionKeys"));
        assertEquals(List.of("A"), items.get(1).question().referenceAnswer().get("optionKeys"));
        assertEquals("READY", TextParser.parse("一、单选题\n1、甲\nA、蓝\nB、红\n答案\n一、单选题\n1、B").get(0).status());
    }

    @Test
    void uncertainNumberingNeverFallsBackToPosition() throws Exception {
        for (String name : List.of("unscoped", "ambiguous-number", "missing-answer", "conflicting-answers")) {
            var rows = TextParser.parse(sample(name));
            assertFalse(rows.isEmpty());
            for (var row : rows) {
                assertEquals("REVIEW", row.status(), name);
                assertFalse(row.issues().isEmpty());
                if (row.question() != null) assertNull(row.question().referenceAnswer(), name);
            }
        }
        var rows = TextParser.parse(sample("missing-answer"));
        assertNull(rows.get(0).answerSource());
        assertEquals(8, rows.get(1).answerSource().firstLine());
        assertTrue(rows.get(1).issues().toString().contains("数量"));
    }

    @Test
    void chinesePunctuationAndMixedTypes() {
        String text = """
                1．【单选题】甲
                续行
                A．一
                续行
                B、二
                2）[多选题] 乙
                A、一
                B、二
                3、[判断题] 丙
                4、[填空题] 丁
                5、[简答题] 戊
                6、[计算题] 己
                7、[论述题] 庚
                参考答案：
                2、B、A
                1、A
                3、错误
                4、甲；乙
                5、文字
                6、42
                7、论述
                """;
        var rows = TextParser.parse(text.replace("\n", "\r\n"));
        assertEquals(List.of("SINGLE","MULTIPLE","TRUE_FALSE","FILL","SHORT","CALCULATION","ESSAY"),
                rows.stream().map(r -> r.question().type()).toList());
        assertTrue(rows.stream().allMatch(r -> r.status().equals("READY")));
        assertEquals("甲\n续行", rows.get(0).question().stem());
        assertEquals("一\n续行", rows.get(0).question().options().get(0).body());
        assertEquals(List.of("B", "A"), rows.get(1).question().referenceAnswer().get("optionKeys"));
        assertEquals(false, rows.get(2).question().referenceAnswer().get("value"));
        assertEquals(List.of("甲", "乙"), rows.get(3).question().referenceAnswer().get("blanks"));
        assertNull(rows.get(3).question().autoRule());
        assertEquals("42", rows.get(5).question().referenceAnswer().get("text"));
    }

    @Test
    void malformedAndUnnumberedTextRetainsEvidence() {
        var row = TextParser.parse("表格\n\n无题号").get(0);
        assertNull(row.question());
        assertEquals(3, row.source().lastLine());
        for (String tail : List.of("A B", "1. B\n1. A", "1. C", "1. A\n2. A", "1. AA")) {
            row = TextParser.parse("1. 问题\nA. 甲\nB. 乙\n答案\n" + tail).get(0);
            assertEquals("REVIEW", row.status());
            assertNull(row.question().referenceAnswer());
        }
    }
}
