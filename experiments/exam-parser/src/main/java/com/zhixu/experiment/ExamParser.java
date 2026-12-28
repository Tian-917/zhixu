package com.zhixu.experiment;

import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

final class ExamParser {
    private static final String DEFAULT_SECTION = "";
    private static final String NUMBER = "([1-9][0-9]{0,3})[.．、)）]\\s+";
    private static final Pattern TITLE = Pattern.compile("(?:Paper:|试卷[：:])\\s*\\S.*");
    private static final Pattern SECTION = Pattern.compile("\\[([\\p{L}\\p{N}][\\p{L}\\p{N} _-]{0,39})]");
    private static final Pattern ANSWER_HEADER = Pattern.compile("(?:Answers|参考答案|答案)[：:]?",
            Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBERED = Pattern.compile(NUMBER + "(\\S.*)");
    private static final Pattern OPTION = Pattern.compile("([A-F])[.．、)）]\\s+(\\S.*)");
    private static final Pattern KEY = Pattern.compile(NUMBER + "([A-F])");
    private static final Pattern MARKER = Pattern.compile("^(?:[0-9]+|[A-Z])[、)）]|"
            + "^(?:[0-9]+|[A-Z])[.．](?:[^0-9]|$)|^\\[|^第\\s*[0-9]+\\s*题|"
            + "^(?:答案|参考答案|Answer)\\s*[：:]");
    private static final Pattern INLINE_OPTION = Pattern.compile("\\s[A-F][.．、)）]\\s");

    record Line(String text, String at) {}
    record Issue(String code, String at, String message) {}
    record Source(List<Line> lines, List<Issue> issues) {}
    record Option(String label, String text, String at) {}
    record Answer(String label, String at) {}
    record Span(String start, String end) {}
    record Question(String section, int number, String stem, List<Option> options, Span source,
                    Answer answer, String status) {}
    record Result(String status, List<Question> questions, List<Issue> issues) {}
    private record Id(String section, int number) {}

    static Result parse(Path path) throws IOException {
        String name = path.getFileName().toString().toLowerCase(Locale.ROOT);
        Source source;
        if (name.endsWith(".txt")) {
            source = ExamSources.text(path);
        } else if (name.endsWith(".pdf")) {
            source = ExamSources.pdf(path);
        } else if (name.endsWith(".docx")) {
            source = ExamSources.docx(path);
        } else {
            throw new IOException("Supported extensions: .txt, .pdf, .docx");
        }
        return new Draft(source).read();
    }

    private static final class Draft {
        private final Source source;
        private final List<Issue> issues;
        private final List<Candidate> candidates = new ArrayList<>();
        private final Set<Id> ids = new LinkedHashSet<>();
        private final Set<String> questionSections = new LinkedHashSet<>();
        private final Set<String> answerSections = new LinkedHashSet<>();
        private final Map<Id, Answer> answers = new LinkedHashMap<>();
        private final Set<Id> rejectedAnswers = new LinkedHashSet<>();
        private String section = DEFAULT_SECTION;
        private int nextNumber = 1;
        private boolean inAnswers;
        private boolean sawTitle;
        private boolean blocked;
        private Candidate current;

        Draft(Source source) {
            this.source = source;
            issues = new ArrayList<>(source.issues());
            blocked = !issues.isEmpty();
        }

        Result read() {
            source.lines().forEach(this::readLine);
            finishQuestion();
            if (candidates.isEmpty() && issues.isEmpty()) {
                block("NO_QUESTIONS", "document", "未识别到符合模板的题目，请粘贴文本或手动录入。");
            }
            List<Question> questions = candidates.stream().map(this::toQuestion).toList();
            return new Result(issues.isEmpty() ? "PARSED" : "REVIEW", questions, List.copyOf(issues));
        }

        private void readLine(Line line) {
            String text = line.text().strip();
            if (text.isEmpty()) {
                return;
            }
            var heading = SECTION.matcher(text);
            if (ANSWER_HEADER.matcher(text).matches()) {
                finishQuestion();
                if (inAnswers || candidates.isEmpty()) {
                    block("UNEXPECTED_ANSWER_HEADER", line.at(), "答案标题重复或出现在题目之前。");
                }
                inAnswers = true;
                section = DEFAULT_SECTION;
            } else if (heading.matches()) {
                startSection(heading.group(1).strip(), line.at());
            } else if (inAnswers) {
                readAnswer(text, line.at());
            } else {
                readBody(text, line.at());
            }
        }

        private void startSection(String name, String at) {
            finishQuestion();
            Set<String> sections = inAnswers ? answerSections : questionSections;
            if (!sections.add(name)) {
                block("DUPLICATE_SECTION", at, "分节标题重复，无法唯一定位题号。");
            }
            if (inAnswers && !questionSections.contains(name)) {
                block("UNKNOWN_ANSWER_SECTION", at, "答案分节没有同名的题目分节。");
            }
            if (!inAnswers && ids.stream().anyMatch(id -> id.section().isEmpty())) {
                block("MIXED_SECTION_STRUCTURE", at, "无分节题目与具名分节混用，请为每节标记名称。");
            }
            section = name;
            nextNumber = 1;
        }

        private void readBody(String text, String at) {
            var numbered = NUMBERED.matcher(text);
            var option = OPTION.matcher(text);
            if (numbered.matches()) {
                finishQuestion();
                int number = Integer.parseInt(numbered.group(1));
                Id id = new Id(section, number);
                if (!ids.add(id)) {
                    block("DUPLICATE_QUESTION", at, "同节题号重复，无法唯一绑定答案。");
                }
                if (number != nextNumber) {
                    block("QUESTION_SEQUENCE", at, "题号未按模板从 1 连续递增，请核对断题、漏题或版面。");
                }
                nextNumber = number + 1;
                current = new Candidate(id, numbered.group(2), at);
                checkInlineOptions(current.stem, at);
            } else if (option.matches() && current != null) {
                String label = option.group(1);
                String content = option.group(2);
                if (label.charAt(0) != 'A' + current.options.size()) {
                    block("OPTION_SEQUENCE", at, "选项应从 A 起逐项单行编号，请核对重复或遗漏。");
                }
                checkInlineOptions(content, at);
                current.options.add(new Option(label, content, at));
                current.end = at;
            } else if (!sawTitle && candidates.isEmpty() && current == null && section.isEmpty()
                    && TITLE.matcher(text).matches()) {
                sawTitle = true;
            } else if (current != null && !MARKER.matcher(text).find()) {
                checkInlineOptions(text, at);
                current.append(text, at);
            } else {
                block("UNSUPPORTED_BODY_LINE", at, "存在无法识别的题目、选项或行首标记，请核对原文。");
            }
        }

        private void checkInlineOptions(String text, String at) {
            if (INLINE_OPTION.matcher(text).find()) {
                block("INLINE_OPTIONS", at, "疑似同行多选项，请将每个选项拆成单独一行。");
            }
        }

        private void finishQuestion() {
            if (current == null) {
                return;
            }
            if (current.options.size() < 2) {
                block("INCOMPLETE_OPTIONS", current.start, "模板单选题至少需要两个可识别选项。");
            }
            candidates.add(current);
            current = null;
        }

        private void readAnswer(String text, String at) {
            var key = KEY.matcher(text);
            if (!key.matches()) {
                block("UNSUPPORTED_ANSWER_LINE", at, "答案需逐行写明题号和单个选项字母。");
                return;
            }
            int number = Integer.parseInt(key.group(1));
            Id id = new Id(section, number);
            if (!ids.contains(id)) {
                if (section.isEmpty() && !questionSections.isEmpty()) {
                    block("MISSING_ANSWER_SECTION", at, "卷尾答案缺对应分节，请核对后补充同名分节。");
                } else {
                    block("ORPHAN_ANSWER", at, "卷尾题号没有对应题目，请核对题目是否遗漏。");
                }
                return;
            }
            if (answers.putIfAbsent(id, new Answer(key.group(2), at)) != null) {
                rejectedAnswers.add(id);
                issues.add(new Issue("DUPLICATE_ANSWER", at, "同一分节和题号出现多条答案，需人工选择。"));
            }
        }

        private Question toQuestion(Candidate candidate) {
            Answer answer = blocked || rejectedAnswers.contains(candidate.id) ? null : answers.get(candidate.id);
            if (!blocked && !rejectedAnswers.contains(candidate.id) && answer == null) {
                issues.add(new Issue("MISSING_ANSWER", candidate.start, "卷尾缺少此题答案，可保留无参考答案。"));
            }
            if (answer != null && !candidate.hasOption(answer.label())) {
                issues.add(new Issue("ANSWER_OPTION_ABSENT", answer.at(), "答案字母在此题选项中不存在。"));
                answer = null;
            }
            return new Question(candidate.id.section(), candidate.id.number(), candidate.stem,
                    List.copyOf(candidate.options), new Span(candidate.start, candidate.end),
                    answer, answer == null ? "REVIEW" : "PARSED");
        }

        private void block(String code, String at, String message) {
            blocked = true;
            issues.add(new Issue(code, at, message));
        }
    }

    private static final class Candidate {
        private final Id id;
        private final String start;
        private final List<Option> options = new ArrayList<>();
        private String stem;
        private String end;

        Candidate(Id id, String stem, String start) {
            this.id = id;
            this.stem = stem;
            this.start = start;
            end = start;
        }

        void append(String text, String at) {
            end = at;
            if (options.isEmpty()) {
                stem += "\n" + text;
            } else {
                int index = options.size() - 1;
                Option previous = options.get(index);
                options.set(index, new Option(previous.label(), previous.text() + "\n" + text, previous.at()));
            }
        }

        boolean hasOption(String label) {
            return options.stream().anyMatch(option -> option.label().equals(label));
        }
    }
}
