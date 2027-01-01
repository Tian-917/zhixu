package com.zhixu.overview;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.List;

import com.zhixu.course.CourseService;
import com.zhixu.paper.PaperService;
import com.zhixu.practice.PracticeService;
import com.zhixu.practice.PracticeService.Practice;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.zhixu.common.UtcTime.*;
import static com.zhixu.common.web.ApiError.*;
import static com.zhixu.course.AcademicSupport.id;

@Service
public class StatisticsService {
    public record Statistics(boolean hasData, long submittedPractices, long answeredItems, long gradedItems,
                             long fullScoreItems, BigDecimal correctRate, long wrongItems, long pendingSelfItems,
                             long unansweredItems, Practice latestPaperPractice, List<Practice> paperProgress) {}

    private final JdbcTemplate jdbc;
    private final CourseService courses;
    private final PaperService papers;
    private final PracticeService practices;

    StatisticsService(JdbcTemplate jdbc, CourseService courses, PaperService papers, PracticeService practices) {
        this.jdbc = jdbc;
        this.courses = courses;
        this.papers = papers;
        this.practices = practices;
    }

    @Transactional(readOnly = true)
    public Statistics read(long owner, String course, String paper, String from, String to) {
        var start = parse(from);
        var end = parse(to);
        if (start != null && end != null && !start.isBefore(end)) throw VALIDATION_ERROR.failure();
        var args = new ArrayList<Object>();
        args.add(owner);
        String filters = "";
        if (course != null) {
            courses.get(owner, id(course));
            filters += " AND p.course_id=?";
            args.add(id(course));
        }
        if (paper != null) {
            var selected = papers.get(owner, id(paper));
            if (course != null && !course.equals(selected.courseId())) throw NOT_FOUND.failure();
            filters += " AND p.paper_id=?";
            args.add(id(paper));
        }
        if (start != null) { filters += " AND s.submitted_at>=?"; args.add(utc(start)); }
        if (end != null) { filters += " AND s.submitted_at<?"; args.add(utc(end)); }
        var progress = practices.progress(owner, course, paper, false);
        // One row per submitted item. Manual removal from the wrong book cannot rewrite history.
        return jdbc.queryForObject("""
                SELECT COUNT(DISTINCT s.practice_id) attempts,COUNT(a.payload) answered,COUNT(*) total,
                       COUNT(g.score) graded, SUM(g.score=q.max_score) perfect,
                       COUNT(DISTINCT IF(g.score<q.max_score,i.question_version_id,NULL)) wrong
                FROM submission s
                JOIN practice p ON p.user_id=s.user_id AND p.id=s.practice_id
                JOIN grade g ON g.user_id=s.user_id AND g.practice_id=s.practice_id
                JOIN practice_item i ON i.user_id=g.user_id AND i.id=g.practice_item_id AND i.practice_id=g.practice_id
                JOIN question_version q ON q.user_id=i.user_id AND q.id=i.question_version_id
                LEFT JOIN answer a ON a.user_id=i.user_id AND a.practice_item_id=i.id
                WHERE s.user_id=? AND p.status='SUBMITTED'
                """ + filters, (r, index) -> {
            long attempts = r.getLong("attempts"), total = r.getLong("total"), answered = r.getLong("answered");
            long graded = r.getLong("graded"), full = r.getLong("perfect");
            BigDecimal rate = graded == 0 ? null
                    : BigDecimal.valueOf(full).divide(BigDecimal.valueOf(graded), 4, RoundingMode.HALF_UP);
            return new Statistics(attempts > 0, attempts, answered, graded, full, rate, r.getLong("wrong"),
                    total - graded, total - answered, progress.isEmpty() ? null : progress.get(0), progress);
        }, args.toArray());
    }
}
