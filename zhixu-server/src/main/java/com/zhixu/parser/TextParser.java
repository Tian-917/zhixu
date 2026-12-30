package com.zhixu.parser;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/** Stateless, one-based inclusive line ranges. No persistence, web or file dependencies. */
public final class TextParser {
    private TextParser() {}

    public record Location(String kind, String section, String originalNumber, int firstLine, int lastLine) {}
    public record Option(String key, String body) {}
    public record Input(String type, String stem, int maxScore, List<Option> options,
                        Map<String, ?> referenceAnswer, String autoRule, String explanation) {}
    public record Candidate(String key, Input question, Location source, Location answerSource,
                            String status, List<String> issues) {}
    private record Id(String section, String number) {
        Location at(int first, int last) { return new Location("TEXT", section, number, first, last); }
    }
    private record Answer(String value, int line) {}

    private static final Pattern NUMBER = Pattern.compile("^([1-9][0-9]{0,3})(?:[.．](?![0-9])|[、)）：:])\\h*(.*)$");
    private static final Pattern OPTION = Pattern.compile("^([A-Z])[.．、)）：:]\\h*(.*)$");
    private static final Pattern HEADER = Pattern.compile("(?i)(?:Answers|参考答案|答案)[：:]?");
    private static final Pattern SECTION = Pattern.compile("[\\[【]([^\\]】]{1,150})[\\]】]|[一二三四五六七八九十]+[、.．].{1,140}");
    private static final Pattern TAG = Pattern.compile("^[\\[【]([^\\]】]+)[\\]】]\\h*");
    private static final Pattern INLINE = Pattern.compile("\\h[A-Z][.．、)）]\\h*");
    private static final Map<String, String> TYPES = Map.of("单选", "SINGLE", "多选", "MULTIPLE",
            "判断", "TRUE_FALSE", "填空", "FILL", "简答", "SHORT", "计算", "CALCULATION", "论述", "ESSAY");

    private static String kind(String label) {
        return TYPES.get(label.replaceFirst("^[一二三四五六七八九十]+[、.．]\\h*", "").replaceFirst("题$", ""));
    }

    public static List<Candidate> parse(String text) {
        var lines = text.split("\\R", -1);
        var blocks = new ArrayList<Block>();
        var numbers = new HashSet<Id>();
        var keys = new HashMap<Id, Answer>();
        var sections = new HashSet<String>();
        var answerSections = new HashSet<String>();
        var warnings = new LinkedHashSet<String>();
        String section = null;
        int next = 1;
        boolean tail = false;
        Block current = null;
        for (int i = 0; i < lines.length; i++) {
            int line = i + 1;
            String s = lines[i].strip();
            if (s.isEmpty()) continue;
            var heading = SECTION.matcher(s);
            var numbered = NUMBER.matcher(s);
            if (HEADER.matcher(s).matches()) {
                if (tail || blocks.isEmpty()) warnings.add("答案标题重复或位置异常");
                tail = true;
                section = null;
                current = null;
            } else if (heading.matches()) {
                section = heading.group(1) == null ? s : heading.group(1).strip();
                if (section.isEmpty() || !(tail ? answerSections : sections).add(section)) {
                    warnings.add("分节名称为空或重复");
                    if (section.isEmpty()) section = null;
                }
                if (!tail && sections.size() == 1 && !blocks.isEmpty() && blocks.get(0).id.section() == null)
                    warnings.add("具名分节与无分节题目混用");
                if (tail && !sections.contains(section)) warnings.add("答案分节与题目不符");
                next = 1;
                current = null;
            } else if (numbered.matches()) {
                var id = new Id(section, numbered.group(1));
                String body = numbered.group(2).strip();
                if (tail) {
                    if (!numbers.contains(id)) warnings.add("答案缺少对应分节或题号");
                    if (keys.putIfAbsent(id, new Answer(body, line)) != null) warnings.add("同一题号有多条答案");
                } else {
                    if (blocks.size() == 500) return List.of(unparsed(1, lines.length, "超过 500 题，请分批导入"));
                    if (!numbers.add(id)) warnings.add("同一分节题号重复");
                    int n = Integer.parseInt(id.number());
                    if (n != next) warnings.add("题号不连续，请核对断题");
                    next = n + 1;
                    current = new Block(id, line, body);
                    blocks.add(current);
                }
            } else if (tail) {
                warnings.add("答案格式无法识别，请逐行注明题号");
            } else if (current != null) {
                current.append(s, line);
            } else if (!(blocks.isEmpty() && (s.matches("(?:Paper|试卷)[：:].+") || s.endsWith("卷")))) {
                warnings.add("题目之外还有未识别内容，请查看全文");
            }
        }
        if (blocks.isEmpty()) return List.of(unparsed(1, lines.length, "未识别到题号，请对照原文手动录入"));
        if (tail && keys.size() != blocks.size()) warnings.add("答案数量与题数不一致，未自动填充");
        var result = new ArrayList<Candidate>();
        for (var block : blocks) {
            result.add(block.build("q" + (result.size() + 1), keys.get(block.id), warnings));
        }
        return List.copyOf(result);
    }

    private static Candidate unparsed(int first, int last, String reason) {
        return new Candidate("q1", null, new Id(null, null).at(first, last), null, "REVIEW", List.of(reason));
    }

    private static final class Block {
        final Id id;
        final int first;
        int last;
        String type;
        boolean badLabels;
        final StringBuilder stem = new StringBuilder();
        final List<StringBuilder> options = new ArrayList<>();
        final Set<String> issues = new LinkedHashSet<>();

        Block(Id id, int first, String body) {
            this.id = id;
            this.first = last = first;
            var tag = TAG.matcher(body);
            if (tag.find()) {
                type = kind(tag.group(1));
                if (type == null) issues.add("题型标记无法识别");
                else body = body.substring(tag.end());
            } else if (id.section() != null) type = kind(id.section());
            stem.append(body);
            if (INLINE.matcher(body).find()) issues.add("疑似同行选项，请拆行核对");
        }

        void append(String line, int at) {
            last = at;
            var option = OPTION.matcher(line);
            if (option.matches()) {
                if (option.group(1).charAt(0) != 'A' + options.size()) badLabels = true;
                options.add(new StringBuilder(option.group(2)));
            } else {
                var target = options.isEmpty() ? stem : options.get(options.size() - 1);
                if (!target.isEmpty()) target.append('\n');
                target.append(line);
                if (line.matches("^(?:第\\d+题|(?:参考)?答案[：:]|\\d+[、）]).*"))
                    issues.add("疑似未识别的题号或答案，请核对原文");
            }
            if (INLINE.matcher(line).find()) issues.add("疑似同行选项，请拆行核对");
        }

        Candidate build(String key, Answer answer, Set<String> warnings) {
            issues.addAll(warnings);
            if (answer == null) issues.add("缺少参考答案，可标为无答案");
            if (type == null) {
                if (options.isEmpty()) issues.add("题型不明，暂按简答显示");
                type = options.isEmpty() ? "SHORT" : "SINGLE";
            }
            boolean choice = type.equals("SINGLE") || type.equals("MULTIPLE");
            boolean invalidOptions = choice ? options.size() < 2 || options.size() > 26 : !options.isEmpty();
            if (invalidOptions) issues.add("选项数量与题型不符");
            if (badLabels) issues.add("选项编号重复或不连续");
            boolean invalidText = stem.isEmpty() || stem.length() > 10000
                    || options.stream().anyMatch(o -> o.isEmpty() || o.length() > 10000);
            if (invalidText) issues.add("题干或选项为空或过长");
            var source = id.at(first, last);
            var location = answer == null ? null : id.at(answer.line(), answer.line());
            List<Option> choices = new ArrayList<>();
            if (choice && options.size() >= 2 && options.size() <= 26) {
                for (var o : options) choices.add(new Option(String.valueOf((char) ('A' + choices.size())), o.toString()));
            }
            Map<String, ?> value = null;
            if (issues.isEmpty()) {
                value = decode(type, answer.value(), choices);
                if (value == null) issues.add("答案格式或选项范围有误");
            }
            String rule = value == null ? null : switch (type) {
                case "SINGLE", "TRUE_FALSE" -> "EXACT";
                case "MULTIPLE" -> "SET_EQUAL";
                default -> null;
            };
            Input input = invalidText || invalidOptions || badLabels ? null
                    : new Input(type, stem.toString(), 1, List.copyOf(choices), value, rule, null);
            return new Candidate(key, input, source, location, issues.isEmpty() ? "READY" : "REVIEW", List.copyOf(issues));
        }
    }

    private static Map<String, ?> decode(String type, String raw, List<Option> options) {
        if (raw.isBlank() || raw.length() > 10000) return null;
        return switch (type) {
            case "SINGLE", "MULTIPLE" -> {
                String keys = raw.toUpperCase(Locale.ROOT).replaceAll("[、，,\\h]", "");
                if (keys.isEmpty() || keys.length() > options.size() || type.equals("SINGLE") && keys.length() != 1)
                    yield null;
                var selected = new LinkedHashSet<String>();
                for (String key : keys.split("")) {
                    if (!selected.add(key) || options.stream().noneMatch(o -> o.key().equals(key))) yield null;
                }
                yield Map.of("optionKeys", List.copyOf(selected));
            }
            case "TRUE_FALSE" -> switch (raw) {
                case "对", "正确", "√" -> Map.of("value", true);
                case "错", "错误", "×" -> Map.of("value", false);
                default -> null;
            };
            case "FILL" -> {
                var blanks = Arrays.stream(raw.split("[;；]", -1)).map(String::strip).toList();
                yield blanks.size() > 30 || blanks.stream().anyMatch(s -> s.isEmpty() || s.length() > 4000)
                        ? null : Map.of("blanks", blanks);
            }
            default -> Map.of("text", raw);
        };
    }
}
