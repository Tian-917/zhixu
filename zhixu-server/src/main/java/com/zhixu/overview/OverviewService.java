package com.zhixu.overview;

import java.time.Clock;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;

import com.zhixu.common.web.PageQuery;
import com.zhixu.course.*;
import com.zhixu.exam.ExamService;
import com.zhixu.paper.PaperService;
import com.zhixu.practice.PracticeService;
import com.zhixu.practice.WrongBookService;
import com.zhixu.todo.TodoService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import static com.zhixu.common.web.ApiError.NOT_FOUND;
import static com.zhixu.config.TimeConfiguration.CAMPUS_ZONE;
import static com.zhixu.course.AcademicSupport.id;

@Service
@Transactional
public class OverviewService {
    public record Home(LocalDate today, String semesterId, int week, List<ScheduleService.Lesson> lessons,
                       List<TodoService.Todo> todos, ExamService.Exam upcomingExam, List<ExamService.Exam> ongoingExams,
                       PracticeService.Practice resumePractice, List<PracticeService.Practice> paperProgress) {}
    public record Summary(CourseService.Course course, List<ScheduleService.Schedule> schedules,
                          List<PaperService.Paper> papers, WrongBookService.Summary wrongItems,
                          List<TodoService.Todo> todos, List<ExamService.Exam> exams,
                          ExamService.Exam focusExam, PaperService.Paper reviewPaper) {}

    private final Clock clock;
    private final AcademicSupport support;
    private final CourseService courses;
    private final SemesterService semesters;
    private final ScheduleService schedules;
    private final TodoService todos;
    private final ExamService exams;
    private final PaperService papers;
    private final PracticeService practices;
    private final WrongBookService wrong;

    OverviewService(Clock clock, AcademicSupport support, CourseService courses, SemesterService semesters,
                    ScheduleService schedules, TodoService todos, ExamService exams, PaperService papers,
                    PracticeService practices, WrongBookService wrong) {
        this.clock = clock;
        this.support = support;
        this.courses = courses;
        this.semesters = semesters;
        this.schedules = schedules;
        this.todos = todos;
        this.exams = exams;
        this.papers = papers;
        this.practices = practices;
        this.wrong = wrong;
    }

    public Home home(long owner) {
        support.lock(owner);
        var now = clock.instant().truncatedTo(ChronoUnit.MICROS);
        var today = now.atZone(CAMPUS_ZONE).toLocalDate();
        var table = schedules.today(owner, today);
        var next = exams.next(owner, now, true);
        return new Home(today, table.semesterId(), table.week(), table.lessons(), todos.preview(owner, null, now),
                next.upcomingExam(), next.ongoingExams(), practices.resume(owner),
                practices.progress(owner, null, null, true));
    }

    public Summary course(long owner, long courseId, String examId) {
        support.lock(owner);
        var course = courses.get(owner, courseId);
        var focus = examId == null ? null : exams.get(owner, id(examId));
        if (focus != null && !course.id().equals(focus.courseId())) throw NOT_FOUND.failure();
        PaperService.Paper review = null;
        if (focus != null && focus.reviewPaperId() != null && course.archivedAt() == null
                && !semesters.get(owner, id(course.semesterId())).archived()) {
            var paper = papers.get(owner, id(focus.reviewPaperId()));
            if (paper.status() == PaperService.Status.ACTIVE) review = paper;
        }
        var page = new PageQuery(10, null);
        return new Summary(course, schedules.forCourse(owner, courseId),
                papers.list(owner, course.id(), null, page).items(), wrong.summary(owner, course.id(), null),
                todos.preview(owner, courseId, clock.instant()),
                exams.list(owner, course.id(), null, null, page).items(), focus, review);
    }
}
