package com.zhixu.question;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import com.zhixu.common.web.ApiError;
import tools.jackson.databind.JsonNode;

import static com.zhixu.common.web.ApiError.INVALID_CONTENT;
import static com.zhixu.course.AcademicSupport.*;

public record Question(String id, int position, String type, String stem, BigDecimal maxScore,
                       List<Option> options, JsonNode referenceAnswer, String autoRule,
                       String explanation, JsonNode source) {
    public record Option(String key, String body) {}

    public static List<Question> parse(JsonNode items) {
        if (items == null || !items.isArray() || items.size() > 500) throw INVALID_CONTENT.failure();
        var questions = new ArrayList<Question>();
        for (var item : items) {
            int position = questions.size() + 1;
            fields(item, "position", "type", "stem", "maxScore", "options", "referenceAnswer",
                    "autoRule", "explanation", "source");
            var order = item.get("position");
            if (order != null && (!order.isIntegralNumber() || !order.canConvertToInt()
                    || order.intValue() != position)) throw INVALID_CONTENT.failure();
            var score = item.get("maxScore");
            var choices = item.get("options");
            if (score == null || !score.isNumber() || choices == null || !choices.isArray()
                    || choices.size() > 30) throw INVALID_CONTENT.failure();
            var options = new ArrayList<Option>();
            for (var option : choices) {
                fields(option, "key", "body");
                options.add(new Option(field(option, "key", null, 32), field(option, "body", null, 10000)));
            }
            var type = field(item, "type", null, 16);
            var answer = nullable(item.get("referenceAnswer"));
            var rule = field(item, "autoRule", null, 16);
            if (answer != null && rule == null) rule = defaultRule(type);
            var source = nullable(item.get("source"));
            if (source != null) validateSource(source);
            var question = new Question(null, position, type, field(item, "stem", null, 10000),
                    score.decimalValue(), options, answer, rule, field(item, "explanation", null, 10000), source);
            question.validate(position);
            questions.add(question);
        }
        return questions;
    }

    private static JsonNode nullable(JsonNode node) {
        return node == null || node.isNull() ? null : node;
    }

    private static String defaultRule(String type) {
        if ("SINGLE".equals(type) || "TRUE_FALSE".equals(type)) return "EXACT";
        return "MULTIPLE".equals(type) ? "SET_EQUAL" : null;
    }

    private static void validateSource(JsonNode source) {
        fields(source, "kind", "section", "originalNumber", "excerpt", "firstPage", "lastPage",
                "firstParagraph", "lastParagraph", "firstLine", "lastLine", "firstAnswerLine", "lastAnswerLine");
        if (!source.has("section") || !source.has("originalNumber")
                || !Set.of("TEXT", "PDF", "DOCX").contains(source.path("kind").asString("")))
            throw INVALID_CONTENT.failure();
        field(source, "section", null, 160);
        field(source, "originalNumber", null, 60);
        field(source, "excerpt", null, 10000);
        for (String unit : List.of("Page", "Paragraph", "Line", "AnswerLine")) {
            int min = 1;
            for (String prefix : List.of("first", "last")) {
                var n = nullable(source.get(prefix + unit));
                if (n == null) continue;
                if (!n.isIntegralNumber() || !n.canConvertToInt() || n.intValue() < min) throw INVALID_CONTENT.failure();
                min = n.intValue();
            }
        }
    }

    public void validate(int expected) {
        if (position != expected || type == null || stem == null || stem.isBlank()
                || maxScore.signum() <= 0 || maxScore.stripTrailingZeros().scale() > 2
                || maxScore.compareTo(new BigDecimal("99999.99")) > 0) throw invalid("请检查题序、题干与分值");
        boolean choice = type.equals("SINGLE") || type.equals("MULTIPLE");
        if (!Set.of("SINGLE", "MULTIPLE", "TRUE_FALSE", "FILL", "SHORT", "CALCULATION", "ESSAY").contains(type)
                || (choice ? options.size() < 2 || options.size() > 30 : !options.isEmpty()))
            throw invalid("题型与选项数量不符");
        var keys = new HashSet<String>();
        for (Option option : options) {
            if (option.key == null || !option.key.matches("[A-Za-z0-9_-]{1,32}") || !keys.add(option.key)
                    || option.body == null || option.body.isBlank()) throw invalid("请检查选项内容及重复标识");
        }
        if (referenceAnswer != null) validateAnswer(referenceAnswer);
        if (autoRule != null && (referenceAnswer == null || !autoRule.equals(
                type.equals("FILL") ? "EXACT" : defaultRule(type)))) throw invalid("判分规则与答案不符");
    }

    private static boolean blank(String text) {
        return text.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0xfeff);
    }

    public boolean needsSelfReview() {
        if (referenceAnswer == null || autoRule == null) return true;
        if ("FILL".equals(type)) {
            for (var entry : referenceAnswer.path("blanks")) if (blank(entry.asString())) return true;
        }
        return false;
    }

    public void validateAnswer(JsonNode answer) {
        if (!answer.isObject() || answer.size() != 1) throw invalid("答案格式无效");
        switch (type) {
            case "SINGLE", "MULTIPLE" -> {
                var keys = answer.path("optionKeys");
                if (!keys.isArray() || keys.isEmpty() || keys.size() > options.size()
                        || (type.equals("SINGLE") && keys.size() != 1)) throw invalid("请检查答案个数");
                var allowed = new HashSet<String>();
                options.forEach(option -> allowed.add(option.key));
                for (var key : keys) {
                    if (!key.isString() || !allowed.remove(key.asString())) throw invalid("答案重复或超出选项范围");
                }
            }
            case "TRUE_FALSE" -> {
                if (!answer.path("value").isBoolean()) throw invalid("判断题答案应为对或错");
            }
            case "FILL" -> {
                var blanks = answer.path("blanks");
                if (!blanks.isArray() || blanks.isEmpty() || blanks.size() > 30) throw invalid("请检查填空数量");
                boolean filled = false;
                for (var entry : blanks) {
                    if (!entry.isString() || entry.asString().codePoints().count() > 4000) throw invalid("填空内容无效");
                    filled |= !blank(entry.asString());
                }
                if (!filled) throw invalid("请填写答案或标记无答案");
            }
            default -> {
                var text = answer.path("text");
                if (!text.isString() || blank(text.asString()) || text.asString().codePoints().count() > 10000)
                    throw invalid("请检查文字答案");
            }
        }
    }

    private ApiError.Failure invalid(String reason) {
        return INVALID_CONTENT.failure(List.of(new ApiError.Detail("questions", "第 " + position + " 题，" + reason, null)));
    }
}
