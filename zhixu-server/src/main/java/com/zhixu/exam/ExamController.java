package com.zhixu.exam;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.exam.ExamService.Exam;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.*;
import static org.springframework.web.bind.annotation.RequestMethod.*;

@RestController
@RequestMapping("/api/v1/exams")
public class ExamController {
    private final ExamService exams;

    ExamController(ExamService exams) {
        this.exams = exams;
    }

    @GetMapping
    PageQuery.Page<Exam> list(@RequestAttribute(SESSION) Session session,
            @RequestParam(required = false) String courseId, @RequestParam(required = false) String month,
            @RequestParam(required = false) ExamService.Status status, PageQuery page) {
        return exams.list(session.owner(), courseId, month, status, page);
    }

    @GetMapping("/next")
    ExamService.Next next(@RequestAttribute(SESSION) Session session) {
        return exams.next(session.owner());
    }

    @GetMapping("/{id}")
    ResponseEntity<Exam> get(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return response(exams.get(session.owner(), id(id)));
    }

    @PostMapping
    ResponseEntity<Exam> create(@RequestAttribute(SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return response(exams.create(session.owner(), key, body));
    }

    @RequestMapping(path = "/{id}", method = {PATCH, PUT})
    ResponseEntity<Exam> update(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag, @RequestBody JsonNode body) {
        return response(exams.update(session.owner(), id(id), tag, body));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String tag) {
        exams.delete(session.owner(), id(id), tag);
    }
}
