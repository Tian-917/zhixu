package com.zhixu.practice;

import com.zhixu.auth.SessionService.Session;
import com.zhixu.common.web.PageQuery;
import com.zhixu.common.web.Revision;
import com.zhixu.practice.PracticeService.*;
import com.zhixu.practice.GradingService.*;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import tools.jackson.databind.JsonNode;

import static com.zhixu.auth.SessionInterceptor.SESSION;
import static com.zhixu.course.AcademicSupport.id;

@RestController
@RequestMapping("/api/v1/practices")
public class PracticeController {
    private final PracticeService practices;
    private final GradingService grading;

    PracticeController(PracticeService practices, GradingService grading) {
        this.practices = practices;
        this.grading = grading;
    }

    @PostMapping("/{id}/submit")
    Submission submit(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        return grading.submit(session.owner(), id(id), key, body);
    }

    @GetMapping("/{id}/result")
    Result result(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return grading.result(session.owner(), id(id));
    }

    @GetMapping
    PageQuery.Page<Practice> list(@RequestAttribute(SESSION) Session session, @RequestParam(required = false) String courseId,
            @RequestParam(required = false) String paperId, @RequestParam(required = false) Status status, PageQuery page) {
        return practices.list(session.owner(), courseId, paperId, status, page);
    }

    @PostMapping
    ResponseEntity<Detail> start(@RequestAttribute(SESSION) Session session,
            @RequestHeader("Idempotency-Key") String key, @RequestBody JsonNode body) {
        var created = practices.start(session.owner(), key, body);
        return detail(session.owner(), id(created.value().id()), created.replay() ? 200 : 201);
    }

    @GetMapping("/{id}")
    ResponseEntity<Detail> get(@RequestAttribute(SESSION) Session session, @PathVariable String id) {
        return detail(session.owner(), id(id), 200);
    }

    private ResponseEntity<Detail> detail(long owner, long practice, int status) {
        var result = practices.detail(owner, practice);
        return ResponseEntity.status(status).eTag(Revision.etag(result.practice().revision())).body(result);
    }

    @RequestMapping(path = "/{id}/position", method = {RequestMethod.PATCH, RequestMethod.PUT})
    ResponseEntity<Practice> position(@RequestAttribute(SESSION) Session session, @PathVariable String id,
            @RequestHeader(value = "If-Match", required = false) String match, @RequestBody JsonNode body) {
        var result = practices.position(session.owner(), id(id), match, body);
        return ResponseEntity.ok().eTag(Revision.etag(result.revision())).body(result);
    }

    @PutMapping("/{id}/answers/{itemId}")
    Saved save(@RequestAttribute(SESSION) Session session, @PathVariable String id,
               @PathVariable String itemId, @RequestBody JsonNode body) {
        return practices.save(session.owner(), id(id), id(itemId), body);
    }
}
